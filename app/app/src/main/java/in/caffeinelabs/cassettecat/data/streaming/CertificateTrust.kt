package `in`.caffeinelabs.cassettecat.data.streaming

import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class UntrustedCertificateException(
    val fingerprint: String,
    val host: String?,
    cause: Throwable
) : CertificateException(cause)

fun X509Certificate.sha256Fingerprint(): String =
    MessageDigest.getInstance("SHA-256").digest(encoded).joinToString(":") { "%02X".format(it) }

tailrec fun Throwable.findUntrustedCertificateCause(): UntrustedCertificateException? = when {
    this is UntrustedCertificateException -> this
    cause != null && cause !== this -> cause!!.findUntrustedCertificateCause()
    else -> null
}

/** Trusted only at the address of the computer or Listening Room host it came from. */
data class DesktopCertificate(val host: String, val fingerprint: String)

private object CertificatePinStore {
    // Host and fingerprint. Older pins without a host are still trusted anywhere.
    @Volatile var pinned: Set<String> = emptySet()
    // TODO(1.14): stop trusting fingerprints saved on their own, as by then the ones in use name their server.
    @Volatile var nameServer: (host: String, fingerprint: String) -> Unit = { _, _ -> }
    @Volatile var desktop: DesktopCertificate? = null
    @Volatile var pairingDesktop: DesktopCertificate? = null
    // Stays trusted after the party, as a resumed TLS session skips the trust check.
    @Volatile var partyDesktop: DesktopCertificate? = null
    @Volatile var roomHost: DesktopCertificate? = null
}

fun trustDesktopCertificate(certificate: DesktopCertificate?) {
    CertificatePinStore.desktop = certificate
}

fun trustPairingCertificate(certificate: DesktopCertificate?) {
    CertificatePinStore.pairingDesktop = certificate
}

fun pairingCertificateAt(host: String, fingerprint: String?): DesktopCertificate? {
    val trusted = listOfNotNull(CertificatePinStore.pairingDesktop, CertificatePinStore.partyDesktop, CertificatePinStore.desktop)
        .filter { it.host.equals(host, ignoreCase = true) }
    return if (fingerprint != null) trusted.firstOrNull { it.fingerprint == fingerprint } else trusted.firstOrNull()
}

fun trustPartyCertificate(certificate: DesktopCertificate?) {
    CertificatePinStore.partyDesktop = certificate
}

fun trustRoomHostCertificate(certificate: DesktopCertificate?) {
    CertificatePinStore.roomHost = certificate
}

private fun desktopCertificates() = listOfNotNull(CertificatePinStore.desktop, CertificatePinStore.pairingDesktop, CertificatePinStore.partyDesktop)

// Its audio address carries the room code, so nothing else trusted there may answer.
private fun roomCertificateAt(host: String?) = CertificatePinStore.roomHost?.takeIf { it.host.equals(host, ignoreCase = true) }

private fun pinEntry(host: String, fingerprint: String) = "${host.lowercase()} $fingerprint"

internal fun pinsWithout(pins: Set<String>, hosts: Collection<String>): Set<String> =
    pins.filterNotTo(mutableSetOf()) { pin -> hosts.any { pin.startsWith(pinEntry(it, "")) } }

private fun isPinnedAt(host: String, fingerprint: String) = pinEntry(host, fingerprint) in CertificatePinStore.pinned

private fun systemDefaultTrustManager(): X509TrustManager {
    val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    factory.init(null as KeyStore?)
    return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
}

// Extended so the pin can match the host; Android calls the host-named check by reflection.
@Suppress("CustomX509TrustManager")
internal class TofuTrustManager(private val systemDefault: X509TrustManager) : X509ExtendedTrustManager() {
    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
        systemDefault.checkClientTrusted(chain, authType)

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket?) =
        systemDefault.checkClientTrusted(chain, authType)

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine?) =
        systemDefault.checkClientTrusted(chain, authType)

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) =
        checkServer(chain, authType, host = null)

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket?) =
        checkServer(chain, authType, (socket as? SSLSocket)?.handshakeSession?.peerHost)

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine?) =
        checkServer(chain, authType, engine?.handshakeSession?.peerHost)

    private fun checkServer(chain: Array<out X509Certificate>, authType: String, host: String?) {
        roomCertificateAt(host)?.let { room ->
            if (chain.firstOrNull()?.sha256Fingerprint() != room.fingerprint) throw CertificateException("Not the room's certificate")
            return
        }
        try {
            systemDefault.checkServerTrusted(chain, authType)
        } catch (systemFailure: CertificateException) {
            val leaf = chain.firstOrNull() ?: throw systemFailure
            val fingerprint = leaf.sha256Fingerprint()
            val pinnedHere = host != null && isPinnedAt(host, fingerprint)
            val pinned = pinnedHere || fingerprint in CertificatePinStore.pinned
            if (pinned && !pinnedHere && host != null) CertificatePinStore.nameServer(host, fingerprint)
            // Only at its own address, so it can't stand in for a site it names.
            if (!pinned && desktopCertificates().none { it.fingerprint == fingerprint && it.host.equals(host, ignoreCase = true) }) {
                throw UntrustedCertificateException(fingerprint, host, systemFailure)
            }
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = systemDefault.acceptedIssuers

    // Found by X509TrustManagerExtensions, which OkHttp uses to name a chain's certificates.
    @Suppress("unused")
    fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, host: String?): List<X509Certificate> {
        checkServer(chain, authType, host)
        return chain.toList()
    }
}

val tofuTrustManager: X509TrustManager = TofuTrustManager(systemDefaultTrustManager())

private val systemHostnameVerifier: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()

/** The computer's certificate names no host, so it's matched by address instead. */
val pinnedHostnameVerifier = HostnameVerifier { host, session ->
    val fingerprint = runCatching { (session.peerCertificates.first() as X509Certificate).sha256Fingerprint() }.getOrNull()
        ?: return@HostnameVerifier false
    roomCertificateAt(host)?.let { return@HostnameVerifier it.fingerprint == fingerprint }
    systemHostnameVerifier.verify(host, session) ||
        desktopCertificates().any { it.host.equals(host, ignoreCase = true) && it.fingerprint == fingerprint } ||
        isPinnedAt(host, fingerprint) || fingerprint in CertificatePinStore.pinned
}

val tofuSslSocketFactory: SSLSocketFactory = SSLContext.getInstance("TLS").apply {
    init(null, arrayOf<TrustManager>(tofuTrustManager), null)
}.socketFactory

private val Context.certificatePinDataStore by preferencesDataStore(name = "certificate_pins", corruptionHandler = resetWhenDamaged)
private val PINNED_FINGERPRINTS = stringSetPreferencesKey("pinned_fingerprints")

class CertificatePinRepository(private val context: Context) {
    suspend fun loadIntoMemory() {
        CertificatePinStore.pinned =
            context.certificatePinDataStore.data.map { it[PINNED_FINGERPRINTS] ?: emptySet() }.first()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        CertificatePinStore.nameServer = { host, fingerprint -> scope.launch { runCatching { pin(host, fingerprint) } } }
    }

    suspend fun pin(host: String, fingerprint: String) {
        val entry = pinEntry(host, fingerprint)
        context.certificatePinDataStore.edit { prefs ->
            prefs[PINNED_FINGERPRINTS] = (prefs[PINNED_FINGERPRINTS] ?: emptySet()) + entry
        }
        CertificatePinStore.pinned = CertificatePinStore.pinned + entry
    }

    suspend fun forget(hosts: Collection<String>) {
        context.certificatePinDataStore.edit { prefs ->
            prefs[PINNED_FINGERPRINTS]?.let { prefs[PINNED_FINGERPRINTS] = pinsWithout(it, hosts) }
        }
        CertificatePinStore.pinned = pinsWithout(CertificatePinStore.pinned, hosts)
    }
}
