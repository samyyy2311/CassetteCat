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

    /** Drops what was chosen or found, so the artist is looked up again. */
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

    // A photo chosen by hand is for that exact name, so names alike once simplified, such as M.I.A. and MIA, keep their
    // own. It's named by a hash of the name, which fits a file name however long the name is or whatever its script.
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
        // A picture guessed without the artist's songs is checked against them once they're known, and every picture
        // on screen loads again if that settles on another.
        val guess = File(diskDir, "$name.guess.img")
        val unchecked = songTitles.isNotEmpty() && withContext(Dispatchers.IO) { guess.exists() && !File(diskDir, "$name.v2.img").exists() }
        if (unchecked) {
            return withContext(Dispatchers.IO) {
                val checked = fetch(artist, deezerEnabled, audioDbEnabled, maxDimensionFor(thumbnail), songTitles)
                // It couldn't be checked just now, so the guess stands until next time.
                if (guess.exists()) decodeSavedBitmap(guess, maxDimensionFor(thumbnail)) else checked
            }.also { if (!withContext(Dispatchers.IO) { guess.exists() }) changed() }
        }
        // A lookup that began before a photo was chosen by hand doesn't put the old one back afterwards.
        val generation = changes.value
        return cache.getOrLoad(artist, thumbnail, keep = { changes.value == generation }) {
            fetch(artist, deezerEnabled, audioDbEnabled, it, songTitles)
        }
    }

    private fun fetch(artist: String, deezerEnabled: Boolean, audioDbEnabled: Boolean, maxDimension: Int, songTitles: List<String>): Bitmap? {
        val name = fileName(artist)
        // A photo chosen before they were kept under the hash of the exact name moves over.
        for (kind in listOf("img", "none")) {
            val chosen = File(chosenDir, "${chosenName(artist)}.$kind")
            for (earlierName in listOf(name, URLEncoder.encode(artist.trim(), "UTF-8"))) {
                val earlier = File(chosenDir, "$earlierName.$kind")
                if (earlier.exists() && !chosen.exists()) earlier.renameTo(chosen)
            }
        }
        decodeSavedBitmap(File(chosenDir, "${chosenName(artist)}.img"), maxDimension)?.let { return it }
        if (File(chosenDir, "${chosenName(artist)}.none").exists()) return null
        // Pictures saved before artists sharing a name were told apart may be of the wrong one, so they're found again.
        File(diskDir, "$name.img").delete()
        val saved = File(diskDir, "$name.v2.img")
        // A miss is kept for the services that were asked, so switching another one on asks again.
        val asked = (if (deezerEnabled) "d" else "") + (if (audioDbEnabled) "a" else "")
        val missing = File(diskDir, "${saved.nameWithoutExtension}.$asked.none")
        // A pick made without the artist's songs to go on is kept apart, and only used while there are none.
        val guessed = File(diskDir, "$name.guess.img")
        decodeSavedBitmap(saved, maxDimension)?.let { return it }
        if (songTitles.isEmpty()) decodeSavedBitmap(guessed, maxDimension)?.let { return it }
        if (missing.exists() && System.currentTimeMillis() - missing.lastModified() < MISS_KEPT_MS) return null
        // It's only a miss when every service answered without the artist; one that couldn't be reached is asked again.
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

    // A picture's address, and whether it was picked from artists sharing the name without the songs to tell them apart.
    private class Found(val url: String, val guessed: Boolean)

    // The picture, or null when the service doesn't have the artist; throws when it can't be reached.
    private fun deezerPicture(artist: String, songTitles: List<String>): Found? {
        val body = getBody("https://api.deezer.com/search/artist?q=${artist.urlEncode()}")
        val matches = sharedJson.decodeFromString<DeezerSearchResponse>(body).data.filter { it.name?.isSameArtistAs(artist) == true }
        val (match, guessed) = if (matches.size <= 1) (matches.firstOrNull() ?: return null) to false else recordedBy(artist, matches, songTitles)
        val url = match.picture_xl ?: match.picture_big ?: match.picture_medium ?: return null
        // With the songs looked through, the pick is as good as it gets, so it's kept for good either way.
        return Found(url, guessed && songTitles.isEmpty())
    }

    // Of the artists sharing a name, the one a few of the library's songs by that name are found under, or else the one
    // with the most fans, as the others are mostly near-empty copies of the same artist.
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

// Names are compared by their letters and digits only, so a search's near misses don't count as the artist.
internal fun String.isSameArtistAs(other: String): Boolean =
    canonicalArtistName() == other.canonicalArtistName()

private fun String.canonicalArtistName(): String =
    lowercase().filter(Char::isLetterOrDigit)
