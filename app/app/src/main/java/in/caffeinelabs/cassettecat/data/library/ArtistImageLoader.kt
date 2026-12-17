package `in`.caffeinelabs.cassettecat.data.library

import android.graphics.Bitmap
import `in`.caffeinelabs.cassettecat.data.streaming.ArtworkCache
import `in`.caffeinelabs.cassettecat.data.streaming.decodeSampledBitmap
import `in`.caffeinelabs.cassettecat.data.streaming.decodeSavedBitmap
import `in`.caffeinelabs.cassettecat.data.streaming.maxDimensionFor
import `in`.caffeinelabs.cassettecat.data.streaming.saveWhole
import `in`.caffeinelabs.cassettecat.data.streaming.sharedHttpClient
import java.net.URLEncoder
import kotlinx.serialization.Serializable
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import `in`.caffeinelabs.cassettecat.data.streaming.pictureBytes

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

// Misses are kept for a week. When artists share a name, the one who recorded [songTitles] wins.
class ArtistImageLoader(private val diskDir: File, private val chosenDir: File) {
    private val cache = ArtworkCache(THUMBNAIL_CACHE_BYTES, FULL_CACHE_BYTES)

    val changes = MutableStateFlow(0)

    fun choose(artist: String, bytes: ByteArray) {
        chosenDir.mkdirs()
        saveWhole(File(chosenDir, "${chosenName(artist)}.img"), bytes)
        File(chosenDir, "${chosenName(artist)}.none").delete()
        changed()
    }

    fun showNone(artist: String) {
        chosenDir.mkdirs()
        File(chosenDir, "${chosenName(artist)}.img").delete()
        File(chosenDir, "${chosenName(artist)}.none").writeText("")
        changed()
    }

    fun findAgain(artist: String) {
        val name = fileName(artist)
        File(chosenDir, "${chosenName(artist)}.img").delete()
        File(chosenDir, "${chosenName(artist)}.none").delete()
        diskDir.listFiles { file -> file.name.startsWith("$name.") }?.forEach { it.delete() }
        changed()
    }

    private fun changed() {
        cache.clear()
        changes.update { it + 1 }
    }

    private fun fileName(artist: String) = artist.canonicalArtistName().ifEmpty { "_" }

    // Named by a hash of the exact name, so M.I.A. and MIA keep their own.
    private fun chosenName(artist: String) =
        MessageDigest.getInstance("SHA-1").digest(artist.trim().toByteArray()).joinToString("") { "%02x".format(it) }

    fun clearCache() = cache.clear()

    fun trimCaches(level: Int) = cache.trim(level)

    fun peek(artist: String, thumbnail: Boolean = true): Bitmap? = cache.get(artist, thumbnail)

    suspend fun load(
        artist: String,
        deezerEnabled: Boolean,
        audioDbEnabled: Boolean,
        thumbnail: Boolean = true,
        songTitles: List<String> = emptyList()
    ): Bitmap? {
        val name = fileName(artist)
        val guess = File(diskDir, "$name.guess.img")
        val unchecked = songTitles.isNotEmpty() && withContext(Dispatchers.IO) { guess.exists() && !File(diskDir, "$name.v2.img").exists() }
        if (unchecked) {
            return withContext(Dispatchers.IO) {
                val checked = fetch(artist, deezerEnabled, audioDbEnabled, maxDimensionFor(thumbnail), songTitles)
                if (guess.exists()) decodeSavedBitmap(guess, maxDimensionFor(thumbnail)) else checked
            }.also { if (!withContext(Dispatchers.IO) { guess.exists() }) changed() }
        }
        // A lookup begun before a manual pick doesn't put the old picture back.
        val generation = changes.value
        return cache.getOrLoad(artist, thumbnail, keep = { changes.value == generation }) {
            fetch(artist, deezerEnabled, audioDbEnabled, it, songTitles)
        }
    }

    private fun fetch(artist: String, deezerEnabled: Boolean, audioDbEnabled: Boolean, maxDimension: Int, songTitles: List<String>): Bitmap? {
        val name = fileName(artist)
        for (kind in listOf("img", "none")) {
            val chosen = File(chosenDir, "${chosenName(artist)}.$kind")
            for (earlierName in listOf(name, URLEncoder.encode(artist.trim(), "UTF-8"))) {
                val earlier = File(chosenDir, "$earlierName.$kind")
                if (earlier.exists() && !chosen.exists()) earlier.renameTo(chosen)
            }
        }
        decodeSavedBitmap(File(chosenDir, "${chosenName(artist)}.img"), maxDimension)?.let { return it }
        if (File(chosenDir, "${chosenName(artist)}.none").exists()) return null
        // Pictures saved before namesakes were told apart may be of the wrong artist.
        File(diskDir, "$name.img").delete()
        val saved = File(diskDir, "$name.v2.img")
        // Misses are per service, so switching another one on asks again.
        val asked = (if (deezerEnabled) "d" else "") + (if (audioDbEnabled) "a" else "")
        val missing = File(diskDir, "${saved.nameWithoutExtension}.$asked.none")
        val guessed = File(diskDir, "$name.guess.img")
        decodeSavedBitmap(saved, maxDimension)?.let { return it }
        if (songTitles.isEmpty()) decodeSavedBitmap(guessed, maxDimension)?.let { return it }
        if (missing.exists() && System.currentTimeMillis() - missing.lastModified() < MISS_KEPT_MS) return null
        // Only a miss when every service answered; an unreachable one is asked again.
        var complete = deezerEnabled || audioDbEnabled
        for ((enabled, find) in listOf<Pair<Boolean, (String) -> Found?>>(
            deezerEnabled to { deezerPicture(it, songTitles) },
            audioDbEnabled to { audioDbPictureUrl(it)?.let { url -> Found(url, guessed = false) } }
        )) {
            if (!enabled) continue
            val found = runCatching { find(artist) }.onFailure { complete = false }.getOrNull() ?: continue
            val bytes = runCatching { downloadBytes(found.url) }.getOrNull()
            val bitmap = bytes?.let { decodeSampledBitmap(it, maxDimension = maxDimension) }
            if (bitmap == null) {
                complete = false
                continue
            }
            if (found.guessed) {
                saveWhole(guessed, bytes)
            } else {
                saveWhole(saved, bytes)
                guessed.delete()
            }
            return bitmap
        }
        if (complete) runCatching { diskDir.mkdirs(); missing.writeText("") }
        return null
    }

    private class Found(val url: String, val guessed: Boolean)

    // Null when the service lacks the artist; throws when unreachable.
    private fun deezerPicture(artist: String, songTitles: List<String>): Found? {
        val body = getBody("https://api.deezer.com/search/artist?q=${artist.urlEncode()}")
        val matches = sharedJson.decodeFromString<DeezerSearchResponse>(body).data.filter { it.name?.isSameArtistAs(artist) == true }
        val (match, guessed) = if (matches.size <= 1) (matches.firstOrNull() ?: return null) to false else recordedBy(artist, matches, songTitles)
        val url = match.picture_xl ?: match.picture_big ?: match.picture_medium ?: return null
        return Found(url, guessed && songTitles.isEmpty())
    }

    // Others sharing the name are mostly near-empty copies, so fall back to the one with most fans.
    private fun recordedBy(artist: String, matches: List<DeezerArtist>, songTitles: List<String>): Pair<DeezerArtist, Boolean> {
        val ids = matches.mapNotNull { it.id }.toSet()
        for (title in songTitles.distinct().take(3)) {
            val query = "artist:\"$artist\" track:\"$title\""
            val body = getBody("https://api.deezer.com/search/track?q=${query.urlEncode()}")
            val id = sharedJson.decodeFromString<DeezerTrackSearchResponse>(body).data
                .firstNotNullOfOrNull { track -> track.artist?.id?.takeIf { it in ids } }
            if (id != null) return matches.first { it.id == id } to false
        }
        return matches.maxBy { it.nb_fan ?: 0 } to true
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
            if (it.isSuccessful) it.body.pictureBytes() else null
        }

    private fun String.urlEncode(): String = URLEncoder.encode(this, "UTF-8")
}

internal fun String.isSameArtistAs(other: String): Boolean =
    canonicalArtistName() == other.canonicalArtistName()

private fun String.canonicalArtistName(): String =
    lowercase().filter(Char::isLetterOrDigit)
