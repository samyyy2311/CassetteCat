package `in`.caffeinelabs.cassettecat.data.streaming

import kotlinx.coroutines.flow.update
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Uses whichever of home or away answers, home first, rechecked on network changes. */
object ServerAddresses {
    private class Server(val protocol: StreamingProtocol, val home: String, val away: String, val active: String?)

    @Volatile
    private var servers: List<Server> = emptyList()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recheck = Channel<Unit>(Channel.CONFLATED)
    private var started = false
    private var nextCheck: Job? = null
    private val misses = mutableMapOf<StreamingProtocol, Int>()
    private val _offline = MutableStateFlow<Set<StreamingProtocol>>(emptySet())

    val offline: StateFlow<Set<StreamingProtocol>> = _offline.asStateFlow()
    private val _untrustedAway = MutableStateFlow<Map<StreamingProtocol, UntrustedCertificateException>>(emptyMap())

    val untrustedAway: StateFlow<Map<StreamingProtocol, UntrustedCertificateException>> = _untrustedAway.asStateFlow()

    fun rewrite(url: String): String = target(url) ?: url

    /** Null when every address of the server answers as a different one, so nothing may be sent to it. */
    private fun target(url: String): String? {
        // The away address is outside the home network, so blackout keeps each server on its home one.
        if (blackoutActive) return url
        // Longest match, as two servers can share a host under different paths.
        val (server, base) = servers.flatMap { server -> listOf(server.home, server.away).filter { it.isNotEmpty() }.map { server to it } }
            .filter { (_, base) -> startsWithBase(url, base) }
            .maxByOrNull { (_, base) -> base.length } ?: return url
        val active = server.active ?: return null
        return if (base == active) url else active + url.substring(base.length)
    }

    fun checkAgain() {
        recheck.trySend(Unit)
    }

    fun start(context: Context) {
        synchronized(this) {
            if (started) return
            started = true
        }
        val app = context.applicationContext
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    recheck.trySend(Unit)
                }

                override fun onLost(network: Network) {
                    recheck.trySend(Unit)
                }
            }
        )
        val repository = StreamingServerRepository(app)
        scope.launch {
            combine(repository.config(StreamingProtocol.SUBSONIC), repository.config(StreamingProtocol.JELLYFIN)) { _, _ -> }
                .collect { recheck.trySend(Unit) }
        }
        scope.launch {
            while (true) {
                recheck.receive()
                // A network change comes as several callbacks a moment apart.
                delay(SETTLE_MS)
                refresh(repository)
            }
        }
    }

    private suspend fun refresh(repository: StreamingServerRepository) {
        // Blackout blocking an address isn't the server being down.
        if (blackoutActive) {
            misses.clear()
            _offline.value = emptySet()
            return
        }
        val answered = mutableMapOf<StreamingProtocol, String?>()
        servers = StreamingProtocol.entries.mapNotNull { protocol ->
            val config = repository.config(protocol).first()
            val home = normalizedBase(config.serverUrl)
            val away = normalizedBase(config.awayUrl)
            if (_untrustedAway.value[protocol]?.host != away.toHttpUrlOrNull()?.host || !config.connected) noteAwayCertificate(protocol, null)
            if (!config.connected || home.isBlank()) return@mapNotNull null
            val identities = mutableMapOf<String, String?>()
            var untrusted: UntrustedCertificateException? = null
            val picked = pickAddress(byHomeNetworkFirst(listOfNotNull(home, away.ifBlank { null })), config.serverId) { base ->
                identities.getOrPut(base) {
                    runCatching { identityAt(protocol, base) }
                        .onFailure { if (base == away) untrusted = it.findUntrustedCertificateCause() }
                        .getOrNull()
                }
            }
            if (away in identities) noteAwayCertificate(protocol, untrusted)
            val checked = identities.entries.firstOrNull { (base, id) -> id != null && base.startsWith("https:") }?.value
            if (protocol == StreamingProtocol.JELLYFIN && config.serverId == null && checked != null) repository.learnServerId(protocol, config, checked)
            val found = picked?.address
            answered[protocol] = found.takeIf { picked?.answers == true }
            // Nothing answering, as between networks, keeps the current address.
            val previous = servers.firstOrNull { it.protocol == protocol && it.home == home && it.away == away }
            Server(protocol, home, away, nextActive(picked, previous != null, previous?.active, home))
        }
        misses.keys.retainAll(answered.keys)
        answered.forEach { (protocol, found) -> misses[protocol] = if (found != null) 0 else (misses[protocol] ?: 0) + 1 }
        _offline.value = misses.filterValues { it >= OFFLINE_AFTER_MISSES }.keys
        // Retried soon after a first miss, then every half minute while offline.
        val retryMs = when {
            _offline.value.isNotEmpty() -> OFFLINE_RETRY_MS
            misses.values.any { it > 0 } -> CONFIRM_MS
            answered.isNotEmpty() -> HEALTHY_RECHECK_MS
            else -> return
        }
        // Only the latest check schedules the next.
        nextCheck?.cancel()
        nextCheck = scope.launch {
            delay(retryMs)
            recheck.trySend(Unit)
        }
    }

    // Faster at home, and doesn't answer elsewhere.
    internal fun byHomeNetworkFirst(addresses: List<String>): List<String> =
        addresses.sortedByDescending { isHomeNetworkHost(hostOf(it)) }

    /**
     * The address to use after a check. A server turned away stays so until an address answers as it again, not when
     * the next check only fails to reach one.
     */
    internal fun nextActive(picked: Picked?, checkedBefore: Boolean, before: String?, home: String): String? = when {
        picked == null -> if (checkedBefore) before else home
        !picked.answers && checkedBefore && before == null -> null
        else -> picked.address
    }

    /** A null [address] means every address answered as some other server. */
    internal data class Picked(val address: String?, val answers: Boolean)

    /**
     * The first of [addresses] that answers as this server. When the server signed in to is [known], every address has
     * to answer as it, and one answering as another is never used. Otherwise one without HTTPS has to match the other.
     */
    internal fun pickAddress(addresses: List<String>, known: String?, identity: (String) -> String?): Picked? {
        if (known != null) {
            val quiet = mutableListOf<String>()
            for (address in addresses) when (identity(address)) {
                known -> return Picked(address, answers = true)
                null -> quiet += address
            }
            return if (quiet.size == addresses.size) null else Picked(quiet.firstOrNull(), answers = false)
        }
        val first = addresses.first()
        val other = addresses.getOrNull(1)
        val found = identity(first) ?: return other?.takeIf { identity(it) != null }?.let { Picked(it, answers = true) }
        if (other == null || first.startsWith("https:")) return Picked(first, answers = true)
        val expected = identity(other) ?: return Picked(first, answers = true)
        return Picked(if (found == expected) first else other, answers = true)
    }

    // The body is read because a home address on another network can be a router.
    private fun identityAt(protocol: StreamingProtocol, base: String): String? {
        val path = if (protocol == StreamingProtocol.JELLYFIN) "/System/Info/Public" else "/rest/ping.view"
        val request = Request.Builder().url(base + path).tag(Probe::class.java, Probe).build()
        return probeClient.newCall(request).execute().use { if (it.isSuccessful) serverIdentity(protocol, it.peekBody(MAX_PROBE_BYTES).string()) else null }
    }

    /** Null when it isn't a music server's answer. */
    internal fun serverIdentity(protocol: StreamingProtocol, body: String): String? = when {
        protocol == StreamingProtocol.JELLYFIN ->
            if ("\"ServerName\"" in body) JELLYFIN_ID.find(body)?.groupValues?.get(1).orEmpty() else null
        "subsonic-response" in body -> SUBSONIC_RESPONSE.find(body)?.value ?: "subsonic-response"
        else -> null
    }

    // Kept so Settings can offer to trust it.
    private fun noteAwayCertificate(protocol: StreamingProtocol, untrusted: UntrustedCertificateException?) =
        _untrustedAway.update { if (untrusted?.host != null) it + (protocol to untrusted) else it - protocol }

    fun awayCertificateTrusted(protocol: StreamingProtocol) {
        noteAwayCertificate(protocol, null)
        checkAgain()
    }

    /** Fails on an untrusted certificate; returns whether it answered. */
    suspend fun checkCertificate(address: String): Boolean = withContext(Dispatchers.IO) {
        try {
            probeClient.newCall(Request.Builder().url(normalizedBase(address)).tag(Probe::class.java, Probe).build()).execute().close()
            true
        } catch (e: Exception) {
            if (e.findUntrustedCertificateCause() != null) throw e
            false
        }
    }

    private object Probe

    private val probeClient by lazy { sharedHttpClient.newBuilder().callTimeout(PROBE_TIMEOUT_S, TimeUnit.SECONDS).build() }

    /** A probe goes where it was asked to. */
    internal object Rewriter : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            if (request.tag(Probe::class.java) != null) return chain.proceed(request)
            val url = request.url.toString()
            val rewritten = target(url) ?: throw IOException("No address answers as the server signed in to")
            return chain.proceed(if (rewritten == url) request else request.newBuilder().url(rewritten).build())
        }
    }

    // Ends at a path, query or nothing, so :4533 isn't taken for :45330.
    internal fun startsWithBase(url: String, base: String): Boolean =
        url.startsWith(base) && (url.length == base.length || url[base.length] in "/?#")

    // Lower-case host, no default port, to match how requests write it.
    internal fun normalizedBase(url: String): String = (url.trim().toHttpUrlOrNull()?.toString() ?: url).trimEnd('/')

    private fun hostOf(url: String): String {
        val afterScheme = url.substringAfter("://")
        val hostAndPort = afterScheme.substringBefore('/')
        return if (hostAndPort.startsWith("[")) hostAndPort.substringAfter('[').substringBefore(']') else hostAndPort.substringBefore(':')
    }

    private val JELLYFIN_ID = Regex(""""Id"\s*:\s*"([^"]*)"""")
    private val SUBSONIC_RESPONSE = Regex("<subsonic-response[^>]*>")
    private const val MAX_PROBE_BYTES = 64L * 1024
    private const val SETTLE_MS = 1_000L
    private const val OFFLINE_AFTER_MISSES = 2
    private const val CONFIRM_MS = 10_000L
    private const val OFFLINE_RETRY_MS = 30_000L
    private const val HEALTHY_RECHECK_MS = 5 * 60_000L
    private const val PROBE_TIMEOUT_S = 4L
}
