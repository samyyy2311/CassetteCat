package `in`.caffeinelabs.cassettecat.data.streaming

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Secrets only; encrypted values live in private SharedPreferences and the key stays in Android Keystore.
class CredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences("credentials", Context.MODE_PRIVATE)

    // A server account is signed in with one or the other, so saving one drops the other in the same write.
    fun saveSubsonicPassword(password: String) = save(KEY_SUBSONIC_PASSWORD, password, replacing = KEY_SUBSONIC_APP_KEY)
    fun getSubsonicPassword(): String? = load(KEY_SUBSONIC_PASSWORD)
    fun saveSubsonicAppKey(key: String) = save(KEY_SUBSONIC_APP_KEY, key, replacing = KEY_SUBSONIC_PASSWORD)
    fun getSubsonicAppKey(): String? = load(KEY_SUBSONIC_APP_KEY)

    fun saveJellyfinAccessToken(token: String) = save(KEY_JELLYFIN_TOKEN, token)
    fun getJellyfinAccessToken(): String? = load(KEY_JELLYFIN_TOKEN)

    fun saveListenBrainzToken(token: String) = save(KEY_LISTENBRAINZ_TOKEN, token)
    fun getListenBrainzToken(): String? = load(KEY_LISTENBRAINZ_TOKEN)
    fun clearListenBrainzToken() = prefs.edit { remove(KEY_LISTENBRAINZ_TOKEN) }
    fun saveScrobbleSessionKey(service: String, key: String) = save("${service}_session_key", key)
    fun getScrobbleSessionKey(service: String): String? = load("${service}_session_key")
    fun clearScrobbleSessionKey(service: String) = prefs.edit { remove("${service}_session_key") }

    fun clear(protocol: StreamingProtocol) {
        prefs.edit {
            when (protocol) {
                StreamingProtocol.SUBSONIC -> remove(KEY_SUBSONIC_PASSWORD).remove(KEY_SUBSONIC_APP_KEY)
                StreamingProtocol.JELLYFIN -> remove(KEY_JELLYFIN_TOKEN)
            }
        }
    }

    private fun save(key: String, value: String, replacing: String? = null) {
        val encoded = encrypt(value)
        prefs.edit {
            putString(key, encoded)
            if (replacing != null) remove(replacing)
        }
    }

    private fun load(key: String): String? = prefs.getString(key, null)?.let(::decrypt)

    /** For a secret that has to be saved together with other settings, in their own file. The result always has a ":" in it. */
    fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return "${cipher.iv.toBase64()}:${ciphertext.toBase64()}"
    }

    fun decrypt(encoded: String): String? = runCatching {
        val parts = encoded.split(":", limit = 2)
        require(parts.size == 2)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, parts[0].fromBase64()))
        }
        cipher.doFinal(parts[1].fromBase64()).toString(Charsets.UTF_8)
    }.getOrNull()

    // Two accounts saved at once on a new phone would otherwise each make a key, and the first one saved can't be read.
    private fun secretKey(): SecretKey = synchronized(CredentialStore::class.java) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@synchronized it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        generator.generateKey()
    }

    private fun ByteArray.toBase64(): String = Base64.encodeToString(this, Base64.NO_WRAP)
    private fun String.fromBase64(): ByteArray = Base64.decode(this, Base64.NO_WRAP)

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "cassettecat_credentials"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val KEY_SUBSONIC_PASSWORD = "subsonic_password"
        const val KEY_SUBSONIC_APP_KEY = "subsonic_app_key"
        const val KEY_JELLYFIN_TOKEN = "jellyfin_access_token"
        const val KEY_LISTENBRAINZ_TOKEN = "listenbrainz_token"
    }
}
