package `in`.caffeinelabs.cassettecat.data.streaming

import java.util.concurrent.atomic.AtomicInteger
import android.graphics.Bitmap
import android.net.Uri
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val THUMBNAIL_CACHE_BYTES = 16 * 1024 * 1024
private const val SAVED_COVERS_BYTES = 200L * 1024 * 1024
private const val TRIM_EVERY_SAVES = 100
private const val FULL_CACHE_BYTES = 24 * 1024 * 1024

class RemoteAlbumArtLoader {
    private val cache = ArtworkCache(THUMBNAIL_CACHE_BYTES, FULL_CACHE_BYTES)

    fun clearCache() = cache.clear()

    fun trimCaches(level: Int) = cache.trim(level)

    fun peek(artUri: Uri, thumbnail: Boolean = true): Bitmap? = cache.get(signedIn(artUri.toString()), thumbnail)

    suspend fun load(artUri: Uri, thumbnail: Boolean = true): Bitmap? {
        val url = signedIn(artUri.toString())
        return cache.getOrLoad(url, thumbnail) { fetch(url, it) }
    }

    private fun fetch(url: String, maxDimension: Int): Bitmap? = runCatching {
        val saved = diskDir?.let { File(it, savedName(url)) }
        saved?.let { decodeSavedBitmap(it, maxDimension) }?.let { return@runCatching it }
        sharedHttpClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            val bytes = response.body.pictureBytes() ?: return@runCatching null
            saved?.let {
                saveWhole(it, bytes)
                // Reading the whole folder after each cover would slow down filling a screen with them.
                if (saves.incrementAndGet() % TRIM_EVERY_SAVES == 0) trimSaved()
            }
            decodeSampledBitmap(bytes, maxDimension = maxDimension)
        }
    }.getOrNull()

    companion object {
        @Volatile
        var diskDir: File? = null

        private val saves = AtomicInteger()

        fun trimSaved() {
            diskDir?.let { trimOldest(it, SAVED_COVERS_BYTES) }
        }

        // Named after the cover's address without the sign-in parts, which change between sign-ins. Covers are always
        // asked for at the server's home address, so the same cover keeps its name when you're away.
        internal fun savedName(url: String): String {
            val parsed = url.toHttpUrlOrNull() ?: return sha256(url)
            val kept = parsed.queryParameterNames.filterNot { it in SIGN_IN_PARAMETERS }.sorted()
                .joinToString("&") { name -> "$name=${parsed.queryParameterValues(name).joinToString(",")}" }
            return sha256("${parsed.host}:${parsed.port}${parsed.encodedPath}?$kept") + ".img"
        }

        // Every cover handed out without its sign-in this session, and the address that loads it.
        private val signedAddresses = ConcurrentHashMap<String, String>()

        private fun signedIn(url: String): String = signedAddresses[url] ?: url

        /** [artUri] as it can be shown to other apps. The app still loads the cover from it, as it keeps the sign-in. */
        fun withoutSignIn(artUri: Uri): Uri {
            val url = artUri.toString()
            val shown = withoutSignIn(url)
            if (shown == url) return artUri
            signedAddresses[shown] = url
            return Uri.parse(shown)
        }

        internal fun withoutSignIn(url: String): String {
            val parsed = url.toHttpUrlOrNull() ?: return url
            return parsed.newBuilder().username("").password("").apply {
                (SIGN_IN_PARAMETERS + "code").forEach { removeAllQueryParameters(it) }
            }.build().toString()
        }

        private val SIGN_IN_PARAMETERS = setOf("u", "t", "s", "p", "v", "c", "f", "api_key", "apiKey", "ApiKey")

        private fun sha256(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(40)

        @Volatile
        private var instance: RemoteAlbumArtLoader? = null

        fun getInstance(): RemoteAlbumArtLoader =
            instance ?: synchronized(this) {
                instance ?: RemoteAlbumArtLoader().also { instance = it }
            }
    }
}
