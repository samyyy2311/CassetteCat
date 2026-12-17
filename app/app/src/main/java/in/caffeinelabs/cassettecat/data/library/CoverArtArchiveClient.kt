package `in`.caffeinelabs.cassettecat.data.library

import android.graphics.Bitmap
import android.util.LruCache
import `in`.caffeinelabs.cassettecat.data.streaming.decodeSampledBitmap
import `in`.caffeinelabs.cassettecat.data.streaming.pictureBytes
import `in`.caffeinelabs.cassettecat.data.streaming.sharedHttpClient
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import java.net.URLEncoder
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.Request

private const val MAX_CACHE_BYTES = 36 * 1024 * 1024

// Shared by every MusicBrainz lookup, since MusicBrainz allows about one request a second.
internal object MusicBrainzRateLimiter {
    private const val MIN_INTERVAL_MS = 1100L
    private val mutex = Mutex()
    private var lastRequestAtMs = 0L

    suspend fun await() {
        mutex.withLock {
            val elapsed = System.currentTimeMillis() - lastRequestAtMs
            if (elapsed < MIN_INTERVAL_MS) delay(MIN_INTERVAL_MS - elapsed)
            lastRequestAtMs = System.currentTimeMillis()
        }
    }
}

@Serializable
private data class ITunesSearchResponse(
    val resultCount: Int = 0,
    val results: List<ITunesAlbum> = emptyList()
)

@Serializable
private data class ITunesAlbum(
    val collectionName: String? = null,
    val artistName: String? = null,
    val artworkUrl100: String? = null
)

@Serializable
private data class DeezerAlbumSearchResponse(
    val data: List<DeezerAlbum> = emptyList()
)

@Serializable
private data class DeezerAlbum(
    val title: String? = null,
    val cover_xl: String? = null,
    val cover_big: String? = null,
    val cover_medium: String? = null,
    val artist: CreditedArtist? = null
)

@Serializable
private data class MusicBrainzSearchResponse(
    val releases: List<MusicBrainzRelease> = emptyList()
)

@Serializable
private data class MusicBrainzRelease(
    val id: String,
    val title: String? = null,
    val score: Int? = null,
    @SerialName("artist-credit") val artists: List<CreditedArtist> = emptyList()
)

@Serializable
private data class CreditedArtist(val name: String? = null)

private val EDITION_PATTERNS = listOf(
    Regex("(?i)\\[(remastered|deluxe|bonus|explicit|expanded|anniversary|edition|version|mono|stereo|reissue|feat|ft|featuring)\\b[^\\]]*\\]"),
    Regex("(?i)\\((remastered|deluxe|bonus|explicit|expanded|anniversary|edition|version|mono|stereo|reissue|feat|ft|featuring)\\b[^\\)]*\\)"),
    Regex("(?i)-\\s*(remastered|deluxe|bonus|expanded|anniversary)\\b.*$")
)
private val RELEASE_KIND = Regex("(?i)\\s-\\s(single|ep)$")
private val ARTIST_SEPARATOR = Regex("(?i)\\s*[,;/&+]\\s*|\\s+(?:feat\\.?|ft\\.?|featuring|and|with|x)\\s+")

private fun withoutEdition(name: String): String = EDITION_PATTERNS.fold(name) { left, pattern -> left.replace(pattern, "") }.trim()

// Compared by letters and digits with accents left out, except for a name made of signs alone.
private fun comparable(name: String): String =
    Normalizer.normalize(name, Normalizer.Form.NFD).lowercase().filter(Char::isLetterOrDigit).ifEmpty { name.trim().lowercase() }

/** Whether a search's result is the album looked for: the same title, whatever the edition, by at least one of the same artists. */
internal fun isSameAlbum(album: String, artist: String, foundAlbum: String, foundArtist: String): Boolean {
    fun title(name: String) = comparable(withoutEdition(name).replace(RELEASE_KIND, ""))
    fun artists(names: String) = withoutEdition(names).split(ARTIST_SEPARATOR).map(::comparable).filterTo(mutableSetOf()) { it.isNotEmpty() }
    return title(album) == title(foundAlbum) &&
        (comparable(artist).let { it.isNotEmpty() && it == comparable(foundArtist) } || artists(artist).any(artists(foundArtist)::contains))
}

class CoverArtArchiveClient private constructor() {
    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    // Kept while hidden, as it may be all there is offline; dropped only when the system is short of memory.
    fun trim(level: Int) {
        if (`in`.caffeinelabs.cassettecat.data.streaming.shouldClearArtworkThumbnails(level)) cache.evictAll()
    }

    fun peek(album: String, artist: String, maxDimension: Int = 1440): Bitmap? =
        cache.get("$album|$artist|$maxDimension".lowercase())

    suspend fun fetchCoverArt(album: String, artist: String, maxDimension: Int, deezerEnabled: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$album|$artist|$maxDimension".lowercase()
        cache.get(key)?.let { return@withContext it }
        val bitmap = fetchFromITunes(album, artist, maxDimension)
            ?: (if (deezerEnabled) fetchFromDeezer(album, artist, maxDimension) else null)
            ?: fetchFromMusicBrainz(album, artist, maxDimension)

        if (bitmap != null) {
            cache.put(key, bitmap)
        }
        bitmap
    }

    private fun fetchFromITunes(album: String, artist: String, maxDimension: Int): Bitmap? = runCatching {
        val cleanAlbum = withoutEdition(album)
        val cleanArtist = withoutEdition(artist)
        val query = "$cleanAlbum $cleanArtist".trim()
        val url = "https://itunes.apple.com/search?term=${query.urlEncode()}&entity=album&limit=5"
        val body = getBody(url) ?: return@runCatching null
        val response = sharedJson.decodeFromString<ITunesSearchResponse>(body)
        val match = response.results.firstOrNull {
            it.artworkUrl100 != null && isSameAlbum(album, artist, it.collectionName.orEmpty(), it.artistName.orEmpty())
        } ?: return@runCatching null
        val url100 = match.artworkUrl100 ?: return@runCatching null
        val highResUrl = url100
            .replace(Regex("\\d+x\\d+bb[^\"]*"), "1400x1400bb.jpg")
            .replace(Regex("/\\d+x\\d+[^\"]*"), "/1400x1400bb.jpg")
        downloadImage(highResUrl, maxDimension) ?: downloadImage(url100, maxDimension)
    }.getOrNull()

    private fun fetchFromDeezer(album: String, artist: String, maxDimension: Int): Bitmap? = runCatching {
        val cleanAlbum = withoutEdition(album)
        val cleanArtist = withoutEdition(artist)
        val query = "$cleanAlbum $cleanArtist".trim()
        val url = "https://api.deezer.com/search/album?q=${query.urlEncode()}&limit=5"
        val body = getBody(url) ?: return@runCatching null
        val response = sharedJson.decodeFromString<DeezerAlbumSearchResponse>(body)
        val match = response.data.firstOrNull {
            isSameAlbum(album, artist, it.title.orEmpty(), it.artist?.name.orEmpty())
        } ?: return@runCatching null
        val coverUrl = match.cover_xl ?: match.cover_big ?: match.cover_medium ?: return@runCatching null
        downloadImage(coverUrl, maxDimension)
    }.getOrNull()

    private suspend fun fetchFromMusicBrainz(album: String, artist: String, maxDimension: Int): Bitmap? = runCatching {
        val cleanAlbum = withoutEdition(album)
        val cleanArtist = withoutEdition(artist)
        val query = "release:\"${cleanAlbum}\" AND artist:\"${cleanArtist}\""
        val mbUrl = "https://musicbrainz.org/ws/2/release/?query=${query.urlEncode()}&fmt=json&limit=3"
        MusicBrainzRateLimiter.await()
        val mbBody = getBody(mbUrl) ?: return@runCatching null
        val response = sharedJson.decodeFromString<MusicBrainzSearchResponse>(mbBody)
        val release = response.releases.firstOrNull { release ->
            isSameAlbum(album, artist, release.title.orEmpty(), release.artists.joinToString(" & ") { it.name.orEmpty() })
        } ?: return@runCatching null
        val caa1200 = "https://coverartarchive.org/release/${release.id}/front-1200"
        val caaOriginal = "https://coverartarchive.org/release/${release.id}/front"
        val caa500 = "https://coverartarchive.org/release/${release.id}/front-500"
        downloadImage(caa1200, maxDimension) ?: downloadImage(caaOriginal, maxDimension) ?: downloadImage(caa500, maxDimension)
    }.getOrNull()

    private fun getBody(url: String): String? =
        sharedHttpClient.newCall(
            Request.Builder()
                .url(url)
                .build()
        ).execute().use {
            if (!it.isSuccessful) null else it.body.string()
        }

    private fun downloadImage(url: String, maxDimension: Int = 1440): Bitmap? =
        sharedHttpClient.newCall(
            Request.Builder()
                .url(url)
                .build()
        ).execute().use {
            if (!it.isSuccessful) return null
            it.body.pictureBytes()?.let { bytes -> decodeSampledBitmap(bytes, maxDimension = maxDimension) }
        }

    private fun String.urlEncode(): String = URLEncoder.encode(this, "UTF-8")

    companion object {
        @Volatile private var instance: CoverArtArchiveClient? = null

        fun getInstance(): CoverArtArchiveClient =
            instance ?: synchronized(this) {
                instance ?: CoverArtArchiveClient().also { instance = it }
            }
    }
}
