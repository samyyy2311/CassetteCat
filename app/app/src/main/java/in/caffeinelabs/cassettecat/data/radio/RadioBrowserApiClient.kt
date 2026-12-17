package `in`.caffeinelabs.cassettecat.data.radio

import `in`.caffeinelabs.cassettecat.data.streaming.checkBlackout
import `in`.caffeinelabs.cassettecat.data.streaming.sharedHttpClient
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import java.net.InetAddress
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request

private const val DISCOVERY_HOST = "all.api.radio-browser.info"

@Serializable
private data class RadioBrowserStationResponse(
    val stationuuid: String,
    val name: String,
    val url_resolved: String,
    val favicon: String? = null,
    val tags: String = "",
    val country: String = "",
    val bitrate: Int = 0
)

@Serializable
private data class RadioBrowserNamedCountResponse(val name: String, val stationcount: Int = 0, val iso_3166_1: String = "")

private object RadioBrowserServers {
    @Volatile private var cached: List<String> = emptyList()
    private val mutex = Mutex()

    suspend fun list(): List<String> {
        cached.takeIf { it.isNotEmpty() }?.let { return it }
        return mutex.withLock {
            cached.takeIf { it.isNotEmpty() }?.let { return@withLock it }
            val discovered = runCatching {
                // Looked up outside the shared client, so blackout has to be checked here.
                checkBlackout(DISCOVERY_HOST)
                radioBrowserMirrors(InetAddress.getAllByName(DISCOVERY_HOST).map { it.canonicalHostName })
            }.getOrDefault(emptyList())
            val servers = discovered + DISCOVERY_HOST
            // A failed lookup is retried next time instead of pinning every request to the fallback.
            if (discovered.isNotEmpty()) cached = servers
            servers
        }
    }
}

// Reverse DNS often fails on mobile networks and returns the bare IP, which then fails the TLS
// hostname check, so only real mirror names are kept.
internal fun radioBrowserMirrors(hostNames: List<String>): List<String> =
    hostNames.filter { it.endsWith(".api.radio-browser.info") && it != DISCOVERY_HOST }.distinct().shuffled()

class RadioBrowserApiClient {
    suspend fun search(
        query: String = "",
        country: String? = null,
        state: String? = null,
        language: String? = null,
        tag: String? = null,
        sort: RadioSortOrder = RadioSortOrder.POPULARITY,
        reverse: Boolean = true,
        limit: Int = 100
    ): List<RadioStation>? {
        val params = buildString {
            append("order=${sort.apiValue}&reverse=$reverse&lastcheckok=1")
            if (query.isNotBlank()) append("&name=${query.urlEncode()}")
            if (!country.isNullOrBlank()) append("&country=${country.urlEncode()}")
            if (!state.isNullOrBlank()) append("&state=${state.urlEncode()}")
            if (!language.isNullOrBlank()) append("&language=${language.urlEncode()}")
            if (!tag.isNullOrBlank()) append("&tag=${tag.urlEncode()}")
            append("&limit=$limit")
        }
        return get("/search?$params")
    }

    suspend fun topStations(
        country: String? = null,
        state: String? = null,
        language: String? = null,
        tag: String? = null,
        sort: RadioSortOrder = RadioSortOrder.POPULARITY,
        reverse: Boolean = true,
        limit: Int = 100
    ): List<RadioStation>? =
        search(country = country, state = state, language = language, tag = tag, sort = sort, reverse = reverse, limit = limit)

    /** Each country's two-letter code by the name stations are found under. */
    suspend fun countries(): Map<String, String> = getNamed("/countries").associate { it.name to it.iso_3166_1 }

    suspend fun languages(): List<String> = getNames("/languages")

    suspend fun tags(): List<String> = getNames("/tags")

    suspend fun states(country: String? = null): List<String> =
        // Without the last slash the name is taken as a state to look for, not a country.
        getNames(if (country.isNullOrBlank()) "/states" else "/states/${country.pathEncode()}/")

    // Best-effort click telemetry requested by Radio Browser to maintain station popularity ranking.
    suspend fun trackClick(uuid: String) {
        withContext(Dispatchers.IO) {
            tryServers(path = "/json/url/${uuid.pathEncode()}", parse = { it })
        }
    }

    private suspend fun getNames(path: String): List<String> = getNamed(path).map { it.name }.distinct().sorted()

    private suspend fun getNamed(path: String): List<RadioBrowserNamedCountResponse> = withContext(Dispatchers.IO) {
        tryServers(
            path = "/json$path",
            parse = { body ->
                sharedJson.decodeFromString<List<RadioBrowserNamedCountResponse>>(body)
                    .filter { it.stationcount > 0 && it.name.isNotBlank() }
            }
        ) ?: emptyList()
    }

    private suspend fun get(path: String): List<RadioStation>? = withContext(Dispatchers.IO) {
        tryServers(
            path = "/json/stations$path",
            parse = { body ->
                sharedJson.decodeFromString<List<RadioBrowserStationResponse>>(body)
                    // One unplayable scheme (rtsp, mms) in the queue makes the player reject the whole list.
                    .filter { it.url_resolved.startsWith("http://") || it.url_resolved.startsWith("https://") }
                    .map {
                        RadioStation(
                            uuid = it.stationuuid,
                            name = it.name,
                            streamUrl = it.url_resolved,
                            favicon = it.favicon,
                            tags = it.tags,
                            country = it.country,
                            bitrate = it.bitrate
                        )
                    }
            }
        )
    }

    private suspend fun <T> tryServers(path: String, parse: (String) -> T): T? {
        for (server in RadioBrowserServers.list()) {
            val request = Request.Builder()
                .url("https://$server$path")
                .build()
            val result = runCatching {
                val body = sharedHttpClient.newCall(request).execute().use {
                    if (!it.isSuccessful) return@runCatching null
                    it.body.string()
                }
                parse(body)
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    private fun String.urlEncode(): String = URLEncoder.encode(this, "UTF-8")

    // A + is a space only in a query, so a path writes spaces as %20; a real + is already %2B.
    private fun String.pathEncode(): String = urlEncode().replace("+", "%20")
}
