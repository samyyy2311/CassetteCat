package `in`.caffeinelabs.cassettecat.data.library

import android.graphics.Bitmap
import `in`.caffeinelabs.cassettecat.data.streaming.ArtworkCache
import `in`.caffeinelabs.cassettecat.data.streaming.decodeSampledBitmap
import `in`.caffeinelabs.cassettecat.data.streaming.decodeSavedBitmap
import `in`.caffeinelabs.cassettecat.data.streaming.saveWhole
import `in`.caffeinelabs.cassettecat.data.streaming.sharedHttpClient
import java.net.URLEncoder
import kotlinx.serialization.Serializable
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import okhttp3.Request
import java.io.File
import java.io.IOException

private const val THUMBNAIL_CACHE_BYTES = 12 * 1024 * 1024
private const val FULL_CACHE_BYTES = 16 * 1024 * 1024
private const val MISS_KEPT_MS = 7L * 24 * 60 * 60 * 1000

@Serializable
private data class DeezerSearchResponse(val data: List<DeezerArtist> = emptyList())

@Serializable
private data class DeezerArtist(
    val id: Long? = null,
    val name: String? = null,
    val picture_xl: String? = null,
    val picture_big: String? = null,
    val picture_medium: String? = null
)

@Serializable
private data class DeezerTrackSearchResponse(val data: List<DeezerTrack> = emptyList())

@Serializable
private data class DeezerTrack(val artist: DeezerArtist? = null)

// More than one artist goes by the name, and nothing says which one this is.
private class AmbiguousArtist : Exception()

@Serializable
private data class AudioDbSearchResponse(val artists: List<AudioDbArtist>? = null)

@Serializable
private data class AudioDbArtist(
    val strArtist: String? = null,
    val strArtistFanart: String? = null,
    val strArtistThumb: String? = null
)

// Artist pictures from Deezer and TheAudioDB. A picture found is also kept on the phone, in
// [diskDir], so it isn't downloaded again each time the app starts; so is a miss, for a week, as artists the
// services don't know rarely appear there soon after. When several artists share a name, the one who recorded
// [songTitles] is chosen; without them none is, rather than showing someone else.
class ArtistImageLoader(private val diskDir: File) {
    private val cache = ArtworkCache(THUMBNAIL_CACHE_BYTES, FULL_CACHE_BYTES)

    fun clearCache() = cache.clear()

    fun trimCaches(level: Int) = cache.trim(level)

    fun peek(artist: String, thumbnail: Boolean = true): Bitmap? = cache.get(artist, thumbnail)

    suspend fun load(
        artist: String,
        deezerEnabled: Boolean,
        audioDbEnabled: Boolean,
        thumbnail: Boolean = true,
        songTitles: List<String> = emptyList()
    ): Bitmap? = cache.getOrLoad(artist, thumbnail) { fetch(artist, deezerEnabled, audioDbEnabled, it, songTitles) }

    private fun fetch(artist: String, deezerEnabled: Boolean, audioDbEnabled: Boolean, maxDimension: Int, songTitles: List<String>): Bitmap? {
        val name = artist.canonicalArtistName().ifEmpty { "_" }
        // Pictures saved before artists sharing a name were told apart may be of the wrong one, so they're found again.
        File(diskDir, "$name.img").delete()
        val saved = File(diskDir, "$name.v2.img")
        // A miss is kept for the services that were asked, so switching another one on asks again.
        val asked = (if (deezerEnabled) "d" else "") + (if (audioDbEnabled) "a" else "")
        val missing = File(diskDir, "${saved.nameWithoutExtension}.$asked.none")
        decodeSavedBitmap(saved, maxDimension)?.let { return it }
        if (missing.exists() && System.currentTimeMillis() - missing.lastModified() < MISS_KEPT_MS) return null
        // It's only a miss when every service answered without the artist; one that couldn't be reached is asked again.
        var complete = deezerEnabled || audioDbEnabled
        for ((enabled, find) in listOf<Pair<Boolean, (String) -> String?>>(
            deezerEnabled to { deezerPictureUrl(it, songTitles) },
            audioDbEnabled to ::audioDbPictureUrl
        )) {
            if (!enabled) continue
            val result = runCatching { find(artist) }
            // A name the services can't settle on is left for a page that knows the artist's songs.
            if (result.exceptionOrNull() is AmbiguousArtist) return null
            val url = result.onFailure { complete = false }.getOrNull() ?: continue
            val bytes = runCatching { downloadBytes(url) }.getOrNull()
            val bitmap = bytes?.let { decodeSampledBitmap(it, maxDimension = maxDimension) }
            if (bitmap == null) {
                complete = false
                continue
            }
            saveWhole(saved, bytes)
            return bitmap
        }
        if (complete) runCatching { diskDir.mkdirs(); missing.writeText("") }
        return null
    }

    // The picture's address, or null when the service doesn't have the artist; throws when it can't be reached.
    private fun deezerPictureUrl(artist: String, songTitles: List<String>): String? {
        val body = getBody("https://api.deezer.com/search/artist?q=${artist.urlEncode()}")
        val matches = sharedJson.decodeFromString<DeezerSearchResponse>(body).data.filter { it.name?.isSameArtistAs(artist) == true }
        val match = if (matches.size <= 1) matches.firstOrNull() ?: return null else recordedBy(artist, matches, songTitles)
        return match.picture_xl ?: match.picture_big ?: match.picture_medium
    }

    // Of the artists sharing a name, the one a few of the library's songs by that name are found under.
    private fun recordedBy(artist: String, matches: List<DeezerArtist>, songTitles: List<String>): DeezerArtist {
        val ids = matches.mapNotNull { it.id }.toSet()
        for (title in songTitles.distinct().take(3)) {
            val query = "artist:\"$artist\" track:\"$title\""
            val body = getBody("https://api.deezer.com/search/track?q=${query.urlEncode()}")
            val id = sharedJson.decodeFromString<DeezerTrackSearchResponse>(body).data
                .firstNotNullOfOrNull { track -> track.artist?.id?.takeIf { it in ids } }
            if (id != null) return matches.first { it.id == id }
        }
        throw AmbiguousArtist()
    }

    private fun audioDbPictureUrl(artist: String): String? {
        val body = getBody("https://www.theaudiodb.com/api/v1/json/123/search.php?s=${artist.urlEncode()}")
        val match = sharedJson.decodeFromString<AudioDbSearchResponse>(body).artists
            ?.firstOrNull { it.strArtist?.isSameArtistAs(artist) == true } ?: return null
        return match.strArtistFanart ?: match.strArtistThumb
    }

    private fun getBody(url: String): String =
        sharedHttpClient.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw IOException("${it.code} from $url")
            it.body.string()
        }

    private fun downloadBytes(url: String): ByteArray? =
        sharedHttpClient.newCall(Request.Builder().url(url).build()).execute().use {
            if (it.isSuccessful) it.body.bytes() else null
        }

    private fun String.urlEncode(): String = URLEncoder.encode(this, "UTF-8")

    // Names are compared by their letters and digits only, so a search's near misses don't count as the artist.
    private fun String.isSameArtistAs(other: String): Boolean =
        canonicalArtistName() == other.canonicalArtistName()

    private fun String.canonicalArtistName(): String =
        lowercase().filter(Char::isLetterOrDigit)
}
