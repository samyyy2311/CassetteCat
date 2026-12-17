package `in`.caffeinelabs.cassettecat.data.playback

import android.content.Context
import `in`.caffeinelabs.cassettecat.data.streaming.sharedHttpClient
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request

private val LRC_TIME_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
private val LRC_LINE_REGEX = Regex("""((?:\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?]\s*)+)(.*)""")
private val WORD_TIME_REGEX = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
private val CLEAN_TITLE_REGEX = Regex("""\s*[\(\[\{](?:feat\.?|ft\.?|remaster(?:ed)?|bonus|explicit|version|deluxe|edit|live|mono|stereo|single).*?[\)\]\}]""", RegexOption.IGNORE_CASE)

// Where a word sits in its line's text, and when it's sung, counted from the line's own time.
data class TimedWord(val range: IntRange, val offsetMs: Long)

// Words and the end of the last one are known only for lyrics that time each word.
data class LyricLine(val timestampMs: Long, val text: String, val words: List<TimedWord>? = null, val wordsEndOffsetMs: Long? = null)

@Serializable
data class CachedLyrics(
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    // Set on a miss; the library fetch skips the song until MISSING_RETRY_MS has passed.
    val missingAt: Long? = null,
    // Where lyrics picked or written by hand came from. They're shown before the song's own lyrics and never
    // replaced by a lookup.
    val chosenFrom: String? = null
)

enum class LibraryLookup { FOUND, MISSING, FAILED }

// Shared by every client, since the playback and library-fetch clients write the same files.
private val cacheLock = Any()

// Misses are retried after this, since LRCLIB keeps growing.
private const val MISSING_RETRY_MS = 30L * 24 * 60 * 60 * 1000

data class LyricsLookupResult(val syncedLyrics: List<LyricLine>? = null, val plainLyrics: String? = null)

@Serializable
data class LrcLibSearchResultItem(
    val id: Long? = null,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean = false,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null
)

@Serializable
private data class LrcLibResponse(
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    val albumName: String? = null
)

// Free, no-auth synced-lyrics lookup with fallback query cleaning. Lyrics live in filesDir, not cacheDir: the system
// may clear the cache, and some were picked by hand.
class LrcLibClient(context: Context) {
    private val lyricsDir by lazy {
        File(context.filesDir, "lyrics").apply {
            mkdirs()
            File(context.cacheDir, "lyrics").listFiles()?.forEach { old ->
                val target = File(this, old.name)
                if (target.exists() || old.renameTo(target) || runCatching { old.copyTo(target) }.isSuccess) old.delete()
            }
        }
    }

    suspend fun search(query: String, artist: String = ""): List<LrcLibSearchResultItem> = withContext(Dispatchers.IO) {
        runCatching {
            val url = if (artist.isNotBlank()) {
                "https://lrclib.net/api/search?track_name=${query.urlEncode()}&artist_name=${artist.urlEncode()}"
            } else {
                "https://lrclib.net/api/search?q=${query.urlEncode()}"
            }
            val response = sharedHttpClient.newCall(Request.Builder().url(url).build()).execute()
            val initialResults = response.use {
                if (!it.isSuccessful) emptyList()
                else sharedJson.decodeFromString<List<LrcLibSearchResultItem>>(it.body.string())
            }
            if (initialResults.isEmpty() && artist.isNotBlank()) {
                val fallbackUrl = "https://lrclib.net/api/search?q=${"$query $artist".urlEncode()}"
                val fallbackResponse = sharedHttpClient.newCall(Request.Builder().url(fallbackUrl).build()).execute()
                fallbackResponse.use {
                    if (!it.isSuccessful) emptyList()
                    else sharedJson.decodeFromString(it.body.string())
                }
            } else {
                initialResults
            }
        }.getOrDefault(emptyList())
    }

    fun saveLyricsToCache(
        artist: String,
        title: String,
        album: String,
        syncedLyrics: String?,
        plainLyrics: String?,
        provider: String
    ) {
        writeToCache(keyFor(artist, title, album), CachedLyrics(syncedLyrics, plainLyrics, chosenFrom = provider))
    }

    fun chosenLyrics(artist: String, title: String, album: String): Pair<LyricsLookupResult, String>? {
        val cacheKey = keyFor(artist, title, album)
        // Read under the lock, so the lyrics and where they came from are from the same save.
        return synchronized(cacheLock) {
            val provider = readCached(cacheKey)?.chosenFrom ?: return null
            readFromCache(cacheKey)?.let { it to provider }
        }
    }

    suspend fun fetchLyrics(artist: String, title: String, album: String): LyricsLookupResult? =
        withContext(Dispatchers.IO) {
            val cacheKey = keyFor(artist, title, album)
            readFromCache(cacheKey)?.let { return@withContext it }
            runCatching { lookUp(artist, title, album, cacheKey) }.getOrNull()
        }

    fun storedLyrics(artist: String, title: String, album: String): String? =
        readCached(keyFor(artist, title, album))?.let { it.syncedLyrics ?: it.plainLyrics }?.ifBlank { null }

    fun missingRecently(artist: String, title: String, album: String): Boolean {
        val missingAt = readCached(keyFor(artist, title, album))?.missingAt ?: return false
        return System.currentTimeMillis() - missingAt < MISSING_RETRY_MS
    }

    /** Like fetchLyrics, but tells a miss apart from a failed request. */
    suspend fun lookUpForLibrary(artist: String, title: String, album: String): LibraryLookup =
        withContext(Dispatchers.IO) {
            val cacheKey = keyFor(artist, title, album)
            runCatching { lookUp(artist, title, album, cacheKey) }.fold(
                onSuccess = { found ->
                    if (found != null) {
                        LibraryLookup.FOUND
                    } else {
                        synchronized(cacheLock) {
                            // Lyrics saved by hand during the lookup take precedence.
                            if (readFromCache(cacheKey) == null) {
                                writeToCache(cacheKey, CachedLyrics(missingAt = System.currentTimeMillis()))
                            }
                        }
                        LibraryLookup.MISSING
                    }
                },
                onFailure = { LibraryLookup.FAILED }
            )
        }

    // Throws when LRCLIB can't be reached; null when it has no lyrics for the song.
    private fun lookUp(artist: String, title: String, album: String, cacheKey: String): LyricsLookupResult? {
        val exactUrl = "https://lrclib.net/api/get?artist_name=${artist.urlEncode()}" +
            "&track_name=${title.urlEncode()}&album_name=${album.urlEncode()}"
        val searchUrl = "https://lrclib.net/api/search?artist_name=${artist.urlEncode()}" +
            "&track_name=${title.urlEncode()}"

        val exact = request(exactUrl) ?: emptyList()
        // Synced lyrics for this album already win the ranking below, so the search can be skipped.
        val exactIsBest = exact.any { it.toResult()?.syncedLyrics != null && it.albumName.equals(album, ignoreCase = true) }
        var candidates = if (exactIsBest) exact else exact + (request(searchUrl, isSearch = true) ?: emptyList())

        val cleanTitle = cleanTitle(title)
        if (candidates.isEmpty() && cleanTitle != title) {
            val cleanSearchUrl = "https://lrclib.net/api/search?artist_name=${artist.urlEncode()}" +
                "&track_name=${cleanTitle.urlEncode()}"
            candidates = request(cleanSearchUrl, isSearch = true) ?: emptyList()
        }

        if (candidates.isEmpty()) {
            val titleSearchUrl = "https://lrclib.net/api/search?q=${title.urlEncode()}"
            candidates = request(titleSearchUrl, isSearch = true) ?: emptyList()
        }
        if (candidates.isEmpty() && cleanTitle != title) {
            val cleanTitleSearchUrl = "https://lrclib.net/api/search?q=${cleanTitle.urlEncode()}"
            candidates = request(cleanTitleSearchUrl, isSearch = true) ?: emptyList()
        }

        val best = candidates
            .mapNotNull { response -> response.toResult()?.let { result -> result to response } }
            .maxWithOrNull(
                compareBy<Pair<LyricsLookupResult, LrcLibResponse>> { it.first.syncedLyrics != null }
                    .thenBy { it.second.albumName.equals(album, ignoreCase = true) }
            )

        return best?.let { (result, raw) ->
            synchronized(cacheLock) {
                // Lyrics picked by hand while the lookup ran are kept.
                if (readCached(cacheKey)?.chosenFrom == null) writeToCache(cacheKey, CachedLyrics(raw.syncedLyrics, raw.plainLyrics))
            }
            result
        }
    }

    private fun keyFor(artist: String, title: String, album: String) = hashKey("$artist|$title|$album".lowercase())

    private fun readCached(cacheKey: String): CachedLyrics? {
        val file = File(lyricsDir, "$cacheKey.json")
        if (!file.exists()) return null
        return runCatching { sharedJson.decodeFromString<CachedLyrics>(file.readText()) }.getOrNull()
    }

    private fun readFromCache(cacheKey: String): LyricsLookupResult? {
        val cached = readCached(cacheKey) ?: return null
        val synced = cached.syncedLyrics?.let(::parseLrc)?.takeIf { it.isNotEmpty() }
        val plain = cached.plainLyrics?.trim()?.ifEmpty { null }
        return if (synced != null || plain != null) LyricsLookupResult(synced, plain) else null
    }

    private fun writeToCache(cacheKey: String, payload: CachedLyrics) {
        synchronized(cacheLock) {
            runCatching { File(lyricsDir, "$cacheKey.json").writeText(sharedJson.encodeToString(payload)) }
        }
    }

    private fun cleanTitle(title: String): String {
        return title.replace(CLEAN_TITLE_REGEX, "").trim()
    }

    private fun hashKey(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(input.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun request(url: String, isSearch: Boolean = false): List<LrcLibResponse>? {
        val response = sharedHttpClient.newCall(
            Request.Builder()
                .url(url)
                .build()
        ).execute()
        response.use {
            // The exact lookup answers 404 with no match and 503 for some album queries; a failed search is a real failure.
            if (!it.isSuccessful) {
                if (isSearch) throw IOException("LRCLIB search failed: ${it.code}") else return null
            }
            val body = it.body.string()
            return if (isSearch) sharedJson.decodeFromString<List<LrcLibResponse>>(body) else listOf(sharedJson.decodeFromString(body))
        }
    }

    suspend fun publishLyrics(
        trackName: String,
        artistName: String,
        albumName: String,
        durationSeconds: Int,
        plainLyrics: String?,
        syncedLyrics: String?
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val challengeUrl = "https://lrclib.net/api/request-challenge"
            val challengeBody = sharedHttpClient.newCall(
                Request.Builder().url(challengeUrl).build()
            ).execute().use { if (!it.isSuccessful) null else it.body.string() } ?: return@withContext false

            val challenge = sharedJson.decodeFromString<LrcLibChallenge>(challengeBody)
            val token = solveChallenge(challenge.prefix, challenge.target)

            val publishUrl = "https://lrclib.net/api/publish"
            val payload = sharedJson.encodeToString(
                LrcLibPublishPayload(
                    trackName = trackName,
                    artistName = artistName,
                    albumName = albumName,
                    duration = durationSeconds,
                    plainLyrics = plainLyrics,
                    syncedLyrics = syncedLyrics
                )
            )

            val request = Request.Builder()
                .url(publishUrl)
                .header("X-Publish-Token", "${challenge.prefix}:$token")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            sharedHttpClient.newCall(request).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    // Takes millions of tries, as the service means it to, so it only stops early when the sheet is closed.
    private suspend fun solveChallenge(prefix: String, target: String): String {
        var nonce = 0L
        val targetBytes = target.hexToByteArray()
        val md = MessageDigest.getInstance("SHA-256")
        while (true) {
            val nonceStr = nonce.toString()
            val input = (prefix + nonceStr).toByteArray()
            val hash = md.digest(input)
            if (isHashValid(hash, targetBytes)) {
                return nonceStr
            }
            nonce++
            if (nonce % 10_000 == 0L) currentCoroutineContext().ensureActive()
        }
    }

    private fun isHashValid(hash: ByteArray, target: ByteArray): Boolean {
        for (i in 0 until minOf(hash.size, target.size)) {
            val h = hash[i].toInt() and 0xFF
            val t = target[i].toInt() and 0xFF
            if (h < t) return true
            if (h > t) return false
        }
        return true
    }

    private fun String.hexToByteArray(): ByteArray {
        val result = ByteArray(length / 2)
        for (i in result.indices) {
            result[i] = substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return result
    }

    private fun LrcLibResponse.toResult(): LyricsLookupResult? {
        val synced = syncedLyrics?.let(::parseLrc)?.takeIf { it.isNotEmpty() }
        val plain = plainLyrics?.trim()?.ifEmpty { null }
        return if (synced != null || plain != null) LyricsLookupResult(synced, plain) else null
    }

    private fun String.urlEncode(): String = URLEncoder.encode(this, "UTF-8")
}

@Serializable
private data class LrcLibChallenge(val prefix: String, val target: String)

@Serializable
private data class LrcLibPublishPayload(
    val trackName: String,
    val artistName: String,
    val albumName: String,
    val duration: Int,
    val plainLyrics: String?,
    val syncedLyrics: String?
)

fun adjustLyricsSync(syncedLyrics: List<LyricLine>, offsetMs: Long): List<LyricLine> =
    syncedLyrics.map { line ->
        line.copy(timestampMs = maxOf(0L, line.timestampMs + offsetMs))
    }

fun parseLrc(lrc: String): List<LyricLine> =
    lrc.lineSequence()
        .mapNotNull { LRC_LINE_REGEX.find(it) }
        .flatMap { match ->
            val (stamps, text) = match.destructured
            // A repeated line, such as a chorus, has one time for each repeat.
            val times = LRC_TIME_REGEX.findAll(stamps).map { time ->
                val (min, sec, fraction) = time.destructured
                stampMs(min, sec, fraction)
            }.toList()
            // The words are timed for one of the repeats, whichever order those are in: the last to start before them.
            val firstWordMs = WORD_TIME_REGEX.find(text)?.let { word ->
                val (min, sec, fraction) = word.destructured
                stampMs(min, sec, fraction)
            }
            val line = lyricLine(times.filter { firstWordMs != null && it <= firstWordMs }.maxOrNull() ?: times.first(), text)
            times.mapNotNull { line?.copy(timestampMs = it) }
        }
        .sortedBy { it.timestampMs }
        .toList()

private fun stampMs(minutes: String, seconds: String, fraction: String): Long =
    minutes.toLong() * 60_000 + seconds.toLong() * 1000 + fraction.ifBlank { "0" }.padEnd(3, '0').take(3).toLong()

// Enhanced LRC times each word, as in "<00:12.30>Hello <00:12.80>world<00:13.50>"; a closing time with no word after
// it says when the last word ends.
private fun lyricLine(timestampMs: Long, raw: String): LyricLine? {
    val tags = WORD_TIME_REGEX.findAll(raw).toList()
    if (tags.isEmpty()) return raw.trim().takeIf { it.isNotEmpty() }?.let { LyricLine(timestampMs, it) }
    val text = StringBuilder()
    val words = mutableListOf<TimedWord>()
    var startMs: Long? = null
    fun take(chunk: String) {
        val leading = chunk.indexOfFirst { !it.isWhitespace() }
        val sungAt = startMs
        if (leading >= 0 && sungAt != null) {
            val start = text.length + leading
            words += TimedWord(start until start + chunk.trim().length, (sungAt - timestampMs).coerceAtLeast(0))
        }
        text.append(chunk)
    }
    var last = 0
    tags.forEach { tag ->
        take(raw.substring(last, tag.range.first))
        val (min, sec, fraction) = tag.destructured
        startMs = stampMs(min, sec, fraction)
        last = tag.range.last + 1
    }
    val tail = raw.substring(last)
    take(tail)
    val trimmed = text.indexOfFirst { !it.isWhitespace() }
    if (trimmed < 0) return null
    val endOffsetMs = startMs?.takeIf { tail.isBlank() && words.isNotEmpty() }?.let { (it - timestampMs).coerceAtLeast(0) }
    return LyricLine(
        timestampMs,
        text.toString().trim(),
        words.map { it.copy(range = it.range.first - trimmed..it.range.last - trimmed) }.takeIf { it.isNotEmpty() },
        endOffsetMs
    )
}

/** Writes lines back as LRC with each word's time, so lyrics timed by the word read back the same. */
fun lrcText(lines: List<LyricLine>): String = lines.joinToString("\n") { line ->
    val text = line.words?.let { words ->
        buildString {
            var last = 0
            words.forEach { word ->
                append(line.text, last, word.range.first)
                append(lrcStamp(line.timestampMs + word.offsetMs, '<', '>'))
                last = word.range.first
            }
            append(line.text, last, line.text.length)
            line.wordsEndOffsetMs?.let { append(lrcStamp(line.timestampMs + it, '<', '>')) }
        }
    } ?: line.text
    lrcStamp(line.timestampMs, '[', ']') + text
}

private fun lrcStamp(ms: Long, open: Char, close: Char) =
    "%c%02d:%02d.%02d%c".format(java.util.Locale.US, open, ms / 60_000, (ms / 1000) % 60, (ms % 1000) / 10, close)

fun lyricsText(lines: List<Pair<Long?, String>>, timed: Boolean): String? {
    val shown = lines.filter { it.second.isNotBlank() }
    // A line without a time would be dropped from LRC, so then they're all kept as plain lines.
    val allTimed = timed && shown.all { it.first != null }
    val text = shown.joinToString("\n") { (startMs, line) ->
        if (!allTimed || startMs == null) {
            line
        } else {
            // A server's offset can put the first line before the start, which LRC can't write.
            val ms = startMs.coerceAtLeast(0)
            "[%02d:%02d.%02d]%s".format(java.util.Locale.US, ms / 60_000, (ms / 1000) % 60, (ms % 1000) / 10, line)
        }
    }
    return text.ifBlank { null }
}
