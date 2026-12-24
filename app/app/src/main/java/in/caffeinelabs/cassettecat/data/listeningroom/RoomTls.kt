package `in`.caffeinelabs.cassettecat.data.listeningroom

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import `in`.caffeinelabs.cassettecat.data.streaming.sha256Fingerprint
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ServerSocketFactory
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val ROOM_KEY_ALIAS = "listening_room"

/** Encrypts one room and its audio, with a new key that never leaves Android's keystore. */
internal fun newRoomServerSocketFactory(): ServerSocketFactory {
    KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE).apply {
        initialize(
            KeyGenParameterSpec.Builder(ROOM_KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
                // TLS 1.2 hashes before it signs, so the key must also take a finished hash.
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                .build()
        )
    }.generateKeyPair()
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        .apply { init(keyStore, null) }.keyManagers
    return SSLContext.getInstance("TLS").apply { init(keyManagers, null, null) }.serverSocketFactory
}

/** Each room has a new certificate, so a guest trusts the first it meets there and then only that one. */
@Suppress("CustomX509TrustManager")
internal class RoomTrustManager(private val expectedFingerprint: String?) : X509TrustManager {
    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        val leaf = chain.firstOrNull() ?: throw CertificateException("The room sent no certificate")
        if (expectedFingerprint != null && leaf.sha256Fingerprint() != expectedFingerprint) {
            throw CertificateException("The room's certificate changed")
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
        throw CertificateException("Rooms don't accept client certificates")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    fun socketFactory(): SSLSocketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf(this@RoomTrustManager), null) }.socketFactory
}
