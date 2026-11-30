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
import kotlinx.coroutines.flow.MutableStateFlow

private const val THUMBNAIL_CACHE_BYTES = 12 * 1024 * 1024
private const val FULL_CACHE_BYTES = 16 * 1024 * 1024
private const val MISS_KEPT_MS = 7L * 24 * 60 * 60 * 1000

@Serializable
private data class DeezerSearchResponse(val data: List<DeezerArtist> = emptyList())

@Serializable
private data class DeezerArtist(
    val id: Long? = null,
    val name: String? = null,
    val nb_fan: Int? = null,
    val picture_xl: String? = null,
    val picture_big: String? = null,
    val picture_medium: String? = null
)

@Serializable
private data class DeezerTrackSearchResponse(val data: List<DeezerTrack> = emptyList())

@Serializable
private data class DeezerTrack(val artist: DeezerArtist? = null)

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
// [songTitles] is chosen, or else the best known. A photo chosen on the phone, or the choice of none, is kept in
// [chosenDir] and comes before anything found.
class ArtistImageLoader(private val diskDir: File, private val chosenDir: File) {
    private val cache = ArtworkCache(THUMBNAIL_CACHE_BYTES, FULL_CACHE_BYTES)

    /** Counts changes made to the pictures by hand, so pictures on screen load again. */
    val changes = MutableStateFlow(0)

    fun choose(artist: String, bytes: ByteArray) {
        chosenDir.mkdirs()
        saveWhole(File(chosenDir, "${fileName(artist)}.img"), bytes)
        File(chosenDir, "${fileName(artist)}.none").delete()
        changed()
    }

    fun showNone(artist: String) {
        chosenDir.mkdirs()
        File(chosenDir, "${fileName(artist)}.img").delete()
        File(chosenDir, "${fileName(artist)}.none").writeText("")
        changed()
    }

    /** Drops what was chosen or found, so the artist is looked up again. */
    fun findAgain(artist: String) {
        val name = fileName(artist)
        File(chosenDir, "$name.img").delete()
        File(chosenDir, "$name.none").delete()
        diskDir.listFiles { file -> file.name.startsWith("$name.") }?.forEach { it.delete() }
        changed()
    }

    private fun changed() {
        cache.clear()
        changes.value++
    }

    private fun fileName(artist: String) = artist.canonicalArtistName().ifEmpty { "_" }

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
        val name = fileName(artist)
        decodeSavedBitmap(File(chosenDir, "$name.img"), maxDimension)?.let { return it }
        if (File(chosenDir, "$name.none").exists()) return null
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
            val url = runCatching { find(artist) }.onFailure { complete = false }.getOrNull() ?: continue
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

    // Of the artists sharing a name, the one a few of the library's songs by that name are found under, or else the one
    // with the most fans, as the others are mostly near-empty copies of the same artist.
    private fun recordedBy(artist: String, matches: List<DeezerArtist>, songTitles: List<String>): DeezerArtist {
        val ids = matches.mapNotNull { it.id }.toSet()
        for (title in songTitles.distinct().take(3)) {
            val query = "artist:\"$artist\" track:\"$title\""
            val body = getBody("https://api.deezer.com/search/track?q=${query.urlEncode()}")
            val id = sharedJson.decodeFromString<DeezerTrackSearchResponse>(body).data
                .firstNotNullOfOrNull { track -> track.artist?.id?.takeIf { it in ids } }
            if (id != null) return matches.first { it.id == id }
        }
        return matches.maxBy { it.nb_fan ?: 0 }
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
