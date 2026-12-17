package `in`.caffeinelabs.cassettecat.data.stats

import kotlinx.serialization.json.decodeToSequence
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.ExperimentalSerializationApi
import java.io.IOException
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.FilterInputStream
import java.io.InputStream
import java.io.Reader
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream

private const val HOUR_MS = 3_600_000L
private const val DAY_MS = 24 * HOUR_MS

// Plays without a time of their own are spaced like songs, so they don't read as the same play twice.
private const val SLOT_MS = 180_000L

/** Plays of the same song this close together are one play, however each file timed it. */
private const val SAME_PLAY_MS = 75_000L
// A stream shorter than this was skipped at once; kept, it would count a day as one with music.
private const val HEARD_MS = 1_000L

private val BYTE_ORDER_MARK = intArrayOf(0xEF, 0xBB, 0xBF)
private const val MAX_JSON_BYTES = 512L * 1024 * 1024
// Read a row at a time, and years of Apple Music plays come to far more than any other file.
private const val MAX_CSV_BYTES = 512L * 1024 * 1024
private const val MAX_CSV_FIELD = 64 * 1024

internal class HistoryTooLargeException : IOException("The file is too large to import")

/**
 * Listening history downloaded from Spotify, Apple Music, YouTube Music and ListenBrainz, read into listens. A file
 * picked directly is read whatever it's called, recognised by what's in it. In a zip, including zips inside zips,
 * only the history files are read, as the downloads hold much else, some of it hundreds of megabytes.
 * [findSong] finds the library song a play was of, so it counts towards that song.
 */
class HistoryImport(private val findSong: (title: String, artist: String) -> Song?) {

    private val found = Found()

    /** Reads one of the chosen files; files chosen together are read into one import, as their plays may overlap. */
    fun add(name: String, input: InputStream) {
        if (name.endsWith(".zip", ignoreCase = true)) readZip(input, found, depth = 0) else readFile(input, found)
    }

    fun listens(): List<Listen> = found.listens()

    /** The playlists the files hold, in order, each song as its title and artist. Apple's list songs by library id. */
    fun playlists(): List<ImportedPlaylist> = found.playlists + found.applePlaylists.map { (name, ids) ->
        ImportedPlaylist(name, ids.mapNotNull(found.appleTracks::get), listed = ids.size)
    }

    /**
     * What a download holds. Apple Music keeps its plays twice: a day's plays of each song with the artist, timed to
     * the hour, and every play on its own, timed exactly but without the artist. The day's plays are counted, each
     * timed by a play of the same song in the same hour from the other file when it has one. Plays on days the daily
     * file doesn't cover are taken from the other file.
     */
    private inner class Found {
        val listens = mutableListOf<Listen>()
        val dailyRows = mutableListOf<DailyRow>()
        val exactStarts = HashMap<String, ArrayDeque<Long>>()
        val eachPlay = mutableListOf<Listen>()
        val playlists = mutableListOf<ImportedPlaylist>()
        val appleTracks = HashMap<Long, Pair<String, String>>()
        val applePlaylists = mutableListOf<Pair<String, List<Long>>>()

        fun listens(): List<Listen> {
            if (dailyRows.isEmpty()) return listens + eachPlay
            exactStarts.values.forEach { it.sort() }
            // The artists each title was played by on each day the daily file covers.
            val coveredDays = dailyRows.groupBy({ dayKey(it.title, it.hours.first()) }, { songMatchKey(it.title, it.artist) })
                .mapValues { (_, songs) -> songs.toSet() }
            // Times given to each song so far, so a play without an exact start isn't put where it would read as a
            // repeat. The computer times them the same way, so the same download gives the same listens on both.
            val taken = HashMap<String, MutableList<Long>>()
            // The exact starts have no artist, so where two artists' songs share a title in an hour, neither takes them.
            val shared = dailyRows.flatMap { row -> row.hours.map { hour -> "${row.title.lowercase()}:$hour" to row.artist.lowercase() } }
                .groupBy({ it.first }, { it.second }).filterValues { it.toSet().size > 1 }.keys
            dailyRows.forEach { row ->
                // Resuming after a pause logs another start of the same play; only starts far enough apart are plays.
                val starts = row.hours.map { hour -> "${row.title.lowercase()}:$hour" }.filter { it !in shared }
                    .flatMap { exactStarts[it].orEmpty() }.sorted()
                    .fold(mutableListOf<Long>()) { kept, start -> kept.apply { if (isEmpty() || start - last() > SAME_PLAY_MS) add(start) } }
                val times = taken.getOrPut(songMatchKey(row.title, row.artist)) { mutableListOf() }
                fun startOf(index: Int): Long {
                    starts.getOrNull(index)?.let { exact ->
                        row.hours.forEach { hour -> exactStarts["${row.title.lowercase()}:$hour"]?.remove(exact) }
                        times += exact
                        return exact
                    }
                    // Spread over the row's hours before doubling up within one, a whole play apart so a long song's
                    // plays don't read as one: a row for 9 and 10 with three short plays gets 9:00, 10:00 and 9:03.
                    val apart = maxOf(SLOT_MS, if (row.plays > 0) row.ms / row.plays else row.ms)
                    var step = 0L
                    while (true) {
                        val start = row.hours.map { it + step }.firstOrNull { start -> times.none { kotlin.math.abs(it - start) < apart } }
                        if (start != null) {
                            times += start
                            return start
                        }
                        step += apart
                    }
                }
                if (row.plays > 0) {
                    repeat(row.plays) { index -> counted(startOf(index), row.title, row.artist, null, row.ms / row.plays)?.let(listens::add) }
                } else {
                    // Time spent on a song skipped before it counted, without a play.
                    listens += play(startOf(0), row.title, row.artist, null, row.ms, mediaMs = null).copy(counted = false)
                }
            }
            // A play-by-play row's artist is the library's guess, so a day with one artist for the title is that
            // artist's; with several, a row is left out only when its artist is one of them.
            return listens + eachPlay.filter { play ->
                val songs = coveredDays[dayKey(play.title, play.at)] ?: return@filter true
                songs.size > 1 && songMatchKey(play.title, play.artist) !in songs
            }
        }

        // The song and the day, in UTC as the daily file counts them.
        private fun dayKey(title: String, at: Long) = "${title.lowercase()}:${Math.floorDiv(at, DAY_MS)}"
    }

    private data class DailyRow(val title: String, val artist: String, val hours: List<Long>, val plays: Int, val ms: Long)

    private fun readZip(input: InputStream, found: Found, depth: Int): Unit = ZipInputStream(NonClosing(input)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            val path = entry.name.lowercase()
            when {
                entry.isDirectory -> Unit
                // Some downloads wrap their files in further zips; two levels is as deep as they go.
                path.endsWith(".zip") && depth < 2 -> readZip(NonClosing(zip), found, depth + 1)
                isHistoryFile(path) -> readFile(NonClosing(zip), found)
            }
        }
    }

    private fun isHistoryFile(path: String): Boolean {
        val name = path.substringAfterLast('/')
        return name.startsWith("streaming_history_audio") || name.startsWith("endsong") ||
            (name.startsWith("streaminghistory") && "podcast" !in name && "video" !in name) ||
            name == "apple music - play history daily tracks.csv" || name == "apple music play activity.csv" ||
            name == "watch-history.json" ||
            name == "apple music library playlists.json" || name == "apple music library tracks.json" ||
            SPOTIFY_PLAYLISTS.matches(name) ||
            (name.endsWith(".jsonl") && "listens/" in path)
    }

    // A file inside a zip must leave the zip open when it's done.
    private class NonClosing(input: InputStream) : FilterInputStream(input) {
        override fun close() = Unit
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun readFile(input: InputStream, found: Found) {
        val limited = Limited(input, MAX_CSV_BYTES)
        val text = limited.buffered()
        text.mark(BYTE_ORDER_MARK.size)
        if (!BYTE_ORDER_MARK.all { text.read() == it }) text.reset()
        val first = text.peekNonBlank()
        if (first != '[' && first != '{') return readCsv(csvRows(text.bufferedReader()), found)
        limited.limit = MAX_JSON_BYTES
        // A list, or one record or several a line each, as in some exports. Anything that isn't a record stops the
        // import rather than leave a gap.
        val format = if (first == '[') DecodeSequenceMode.ARRAY_WRAPPED else DecodeSequenceMode.WHITESPACE_SEPARATED
        sharedJson.decodeToSequence(text, JsonElement.serializer(), format)
            .flatMap { recordsOf(if (first == '[') it else it.jsonObject) }.forEach { record ->
            when {
                "playlists" in record -> spotifyPlaylists(record, found)
                "Track Identifier" in record -> record.long("Track Identifier")?.let { id ->
                    val title = record.text("Title") ?: return@let
                    found.appleTracks[id] = title to record.text("Artist").orEmpty()
                }
                // Only playlists the person made: not favourites, subscribed playlists or folders.
                "Container Type" in record -> if (record.text("Container Type") == "Playlist") {
                    val name = record.text("Title") ?: return@forEach
                    val ids = (record["Playlist Item Identifiers"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.longOrNull }
                    if (!ids.isNullOrEmpty()) found.applePlaylists += name to ids
                }
                else -> listenOf(record)?.let(found.listens::add)
            }
        }
    }

    // Spotify's account data: songs saved from elsewhere and podcast episodes have no track, so they're left out.
    private fun spotifyPlaylists(record: JsonObject, found: Found) {
        (record["playlists"] as? JsonArray)?.filterIsInstance<JsonObject>()?.forEach { playlist ->
            val name = playlist.text("name") ?: return@forEach
            val songs = (playlist["items"] as? JsonArray)?.mapNotNull { item ->
                val track = (item as? JsonObject)?.get("track") as? JsonObject ?: return@mapNotNull null
                val title = track.text("trackName") ?: return@mapNotNull null
                title to track.text("artistName").orEmpty()
            }
            if (!songs.isNullOrEmpty()) found.playlists += ImportedPlaylist(name, songs)
        }
    }

    // A damaged file or a zip made to unpack without end would fill the phone's memory.
    private class Limited(input: InputStream, var limit: Long) : FilterInputStream(input) {
        private var count = 0L

        override fun read(): Int = super.read().also { if (it >= 0) counted(1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) counted(it) }

        private fun counted(bytes: Int) {
            count += bytes
            if (count > limit) throw HistoryTooLargeException()
        }
    }

    private fun InputStream.peekNonBlank(): Char? {
        while (true) {
            mark(1)
            val c = read()
            if (c < 0) return null
            if (!c.toChar().isWhitespace()) {
                reset()
                return c.toChar()
            }
        }
    }

    private fun recordsOf(element: JsonElement): List<JsonObject> = when (element) {
        is JsonObject -> (element["payload"] as? JsonObject)?.get("listens")?.jsonArray?.filterIsInstance<JsonObject>() ?: listOf(element)
        else -> emptyList()
    }

    private fun listenOf(record: JsonObject): Listen? = when {
        // Spotify's full history: one record a stream, timed at its end; podcasts have no track name.
        "ms_played" in record -> {
            val title = record.text("master_metadata_track_name")
            val artist = record.text("master_metadata_album_artist_name")
            val ms = record.long("ms_played") ?: 0L
            val end = record.text("ts")?.let(::parseTime)
            if (title == null || artist == null || end == null || ms < HEARD_MS) null
            else play(end - ms, title, artist, record.text("master_metadata_album_album_name"), ms, mediaMs = null)
        }
        // Spotify's past year, timed to the minute at its end.
        "msPlayed" in record -> {
            val title = record.text("trackName")
            val artist = record.text("artistName")
            val ms = record.long("msPlayed") ?: 0L
            val end = record.text("endTime")?.let(::parseTime)
            if (title == null || artist == null || end == null || ms < HEARD_MS) null else play(end - ms, title, artist, null, ms, mediaMs = null)
        }
        "track_metadata" in record -> scrobble(record)
        "titleUrl" in record || "header" in record -> watched(record)
        else -> null
    }

    // A scrobble was already a play; how long it lasted is only known when the scrobbler sent it.
    private fun scrobble(record: JsonObject): Listen? {
        val metadata = record["track_metadata"] as? JsonObject ?: return null
        val info = metadata["additional_info"] as? JsonObject
        // This app's own export keeps a play of a song without an artist, as the record it came from does.
        val ownExport = info?.text("submission_client") == OWN_EXPORT_CLIENT
        val title = metadata.text("track_name") ?: return null
        val artist = metadata.text("artist_name") ?: "".takeIf { ownExport } ?: return null
        val at = record.long("listened_at")?.times(1000) ?: return null
        val ms = info?.long("duration_played_ms") ?: info?.long("duration_played")?.times(1000)
            ?: info?.long("duration_ms") ?: info?.long("duration")?.times(1000)
        return counted(at, title, artist, metadata.text("release_name"), ms, ownExport)
    }

    // YouTube's watch history lists what was played on YouTube Music, by the artist's channel, but not for how long.
    private fun watched(record: JsonObject): Listen? {
        val isMusic = record.text("header")?.contains("Music") == true || record.text("titleUrl")?.contains("music.") == true
        if (!isMusic) return null
        val title = record.text("title")?.removePrefix("Watched ")?.trim() ?: return null
        val channel = (record["subtitles"] as? JsonArray)?.firstOrNull()?.jsonObject?.text("name") ?: return null
        val at = record.text("time")?.let(::parseTime) ?: return null
        return counted(at, title, channel.removeSuffix(" - Topic").trim(), null, null)
    }

    private fun readCsv(rows: Sequence<List<String>>, found: Found) {
        val iterator = rows.iterator()
        if (!iterator.hasNext()) return
        val header = iterator.next().map { it.trim() }
        fun column(vararg names: String) = names.firstNotNullOfOrNull { name -> header.indexOf(name).takeIf { it >= 0 } }
        fun List<String>.cell(index: Int?): String? = index?.let(::getOrNull)?.trim()?.takeIf { it.isNotEmpty() }
        val played = column("Play Duration Milliseconds")

        // A song's plays in a day, described as "Artist - Song", with the hours they fell in, in UTC.
        val description = column("Track Description")
        if (description != null) {
            val date = column("Date Played") ?: return
            val count = column("Play Count")
            val hours = column("Hours")
            // Two downloads chosen together repeat the days they share; a row the same as one from an earlier file is
            // that file's, so it's counted once.
            val earlier = found.dailyRows.toHashSet()
            iterator.forEach { row ->
                val parts = row.cell(description)?.split(" - ", limit = 2)?.takeIf { it.size == 2 } ?: return@forEach
                val day = row.cell(date)?.let { runCatching { LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() }
                    ?: return@forEach
                val plays = row.cell(count)?.toIntOrNull() ?: 0
                val ms = row.cell(played)?.number() ?: 0L
                if (plays <= 0 && ms <= 0) return@forEach
                val starts = (row.cell(hours)?.split(',')?.mapNotNull { it.trim().toIntOrNull()?.takeIf { hour -> hour in 0..23 } })
                    .orEmpty().ifEmpty { listOf(12) }
                    .map { hour -> day.atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli() }
                DailyRow(parts[1].trim(), parts[0].trim(), starts, plays, ms).takeIf { it !in earlier }?.let(found.dailyRows::add)
            }
            return
        }

        // One row a play, timed exactly.
        val title = column("Song Name", "Content Name", "Title") ?: return
        val artist = column("Artist Name", "Artist")
        val album = column("Album Name", "Container Album Name")
        val start = column("Event Start Timestamp", "Event Timestamp", "Event Received Timestamp") ?: return
        val length = column("Media Duration In Milliseconds")
        iterator.forEach { row ->
            val name = row.cell(title) ?: return@forEach
            val ms = row.cell(played)?.number()?.takeIf { it > 0 } ?: return@forEach
            val at = row.cell(start)?.let(::parseTime) ?: return@forEach
            found.exactStarts.getOrPut("${name.lowercase()}:${at - at % HOUR_MS}") { ArrayDeque() } += at
            // On its own, without an artist, the library can still say who it was.
            val by = row.cell(artist) ?: findSong(name, "")?.artist ?: return@forEach
            found.eachPlay += play(at, name, by, row.cell(album), ms, row.cell(length)?.number())
        }
    }

    // A stream of [ms], counted as a play by the same rule as playing here.
    private fun play(at: Long, title: String, artist: String, album: String?, ms: Long, mediaMs: Long?): Listen {
        val song = findSong(title, artist)
        return Listen(
            at = at,
            title = title,
            artist = artist,
            album = album ?: song?.album.orEmpty(),
            genre = song?.genres?.firstOrNull().orEmpty(),
            ms = ms,
            songId = song?.id,
            counted = countsAsPlay(ms, mediaMs ?: song?.durationMs ?: 0L),
            imported = true
        )
    }

    // A play the service already counted; without its length, the library's length of the song stands in.
    private fun counted(at: Long, title: String, artist: String, album: String?, ms: Long?, ownExport: Boolean = false): Listen? {
        if (title.isBlank() || (artist.isBlank() && !ownExport)) return null
        val song = findSong(title, artist)
        return Listen(
            at = at,
            title = title,
            artist = artist,
            album = album ?: song?.album.orEmpty(),
            genre = song?.genres?.firstOrNull().orEmpty(),
            ms = ms ?: song?.durationMs ?: 0L,
            songId = song?.id,
            counted = true,
            imported = true,
            ownExport = ownExport
        )
    }

    companion object {
        /**
         * [imported] without the plays already in [existing] or earlier in [imported]: the same song starting at the
         * same moment, or before the earlier one is half over, as two downloads of the same plays time them
         * differently, except that a skip and a play that close are one listen, and it was a play. A play after a
         * skip, or a short song played twice in a row, starts once the one before is done, so it's a play of its own.
         * A play this phone logged is timed when it ended, and its scrobble half way through, so an import timed inside
         * the logged play, past its first moments, is that play from ListenBrainz.
         */
        fun withoutRepeats(imported: List<Listen>, existing: List<Listen>): List<Listen> {
            // Plays compared by start: earlier imports, which are timed when they began, and this import's own.
            val seen = HashMap<String, java.util.TreeMap<Long, Seen>>()
            // The longest play of each song compared by start, so the search reaches as far as half of one can.
            val longestSeen = HashMap<String, Long>()
            fun mark(listen: Listen, entry: Seen) = keys(listen).forEach { key ->
                seen.getOrPut(key) { java.util.TreeMap() }[listen.at] = entry
                longestSeen[key] = maxOf(longestSeen[key] ?: 0L, entry.ms)
            }
            // Each logged listen by when it ended, with when it began: a listen logged here ends at its time, an imported
            // one begins there. A month's total isn't one listen, so it's neither a play to match nor one that covers any time.
            val logged = HashMap<String, java.util.TreeMap<Long, Span>>()
            // The longest logged span of each song, so the spans ending after a play are read only as far as one could reach it.
            val longest = HashMap<String, Long>()
            existing.filter { it.plays == null }.forEach { listen ->
                // Only plays timed by their start are compared by start; one logged here ends at its time, so a short
                // song played again right after it would read as the same play.
                if (listen.imported) mark(listen, Seen(listen.ms, listen.counted, index = -1))
                val ms = listen.ms.coerceAtLeast(0)
                // An imported play ends where the next play of it can begin, so its last moment isn't part of it.
                val (start, end) = if (listen.imported) listen.at to listen.at + ms - 1 else listen.at - ms to listen.at
                keys(listen).forEach { key ->
                    logged.getOrPut(key) { java.util.TreeMap() }[end] = Span(start, listen.counted)
                    longest[key] = maxOf(longest[key] ?: 0L, end - start)
                }
            }
            val added = mutableListOf<Listen>()
            imported.sortedBy { it.at }.forEach { listen ->
                val keys = keys(listen)
                // Past its first moments, so the play of the same song just before it is never inside it. A play inside a
                // logged skip is the listen the skip turned into, so it's kept. This app's own export gives the logged
                // play's start, cut to the second, so there it's the play starting within that second.
                val inLoggedPlay = keys.any { key ->
                    val spans = logged[key] ?: return@any false
                    spans.subMap(listen.at, true, listen.at + (longest[key] ?: 0L) + 1_000L, true).any { (end, span) ->
                        val inside = if (listen.ownExport) span.start - listen.at in 0 until 1_000L
                            else listen.at >= span.start + minOf((end - span.start) / 4, SAME_PLAY_MS)
                        inside && (span.counted || !listen.counted)
                    }
                }
                if (inLoggedPlay) return@forEach
                // The same play exactly, whatever its length, or one timed apart by less than half the earlier one. A
                // play found ends the search; a skip is the match only when there's no play.
                val matches = keys.asSequence().flatMap { key ->
                    val reach = maxOf(SAME_PLAY_MS, (longestSeen[key] ?: 0L) / 2, listen.ms / 2)
                    seen[key]?.subMap(listen.at - reach, true, listen.at + reach, true)?.entries.orEmpty().asSequence()
                }.filter { (at, earlier) ->
                    at == listen.at || kotlin.math.abs(listen.at - at) < (if (at <= listen.at) earlier.ms else listen.ms) / 2
                }.map { it.value }
                val near = matches.firstOrNull { it.counted } ?: matches.firstOrNull()
                when {
                    near == null -> {
                        mark(listen, Seen(listen.ms, listen.counted, added.size))
                        added += listen
                    }
                    !listen.counted || near.counted -> Unit
                    // A skip and a play of the same song this close are one listen, and it was a play.
                    near.index >= 0 -> {
                        val skip = added[near.index]
                        added[near.index] = listen
                        mark(skip, Seen(skip.ms, true, near.index))
                        mark(listen, Seen(listen.ms, true, near.index))
                    }
                    else -> {
                        mark(listen, Seen(listen.ms, true, added.size))
                        added += listen
                    }
                }
            }
            return added
        }

        /**
         * [played], listens another device recorded as it played them, without the ones [existing] already holds as an
         * import: an import timed inside the play, past its first moments, is that play, as a scrobble of it is. So is
         * one read from this app's own export, which gives the play's start, cut to the second, and its exact length.
         */
        fun withoutImportedCopies(played: List<Listen>, existing: List<Listen>): List<Listen> {
            val imported = HashMap<String, java.util.TreeSet<Long>>()
            val exported = HashSet<Triple<String, Long, Long>>()
            existing.filter { it.imported }.forEach { listen ->
                keys(listen).forEach {
                    imported.getOrPut(it) { java.util.TreeSet() } += listen.at
                    exported += Triple(it, listen.at, listen.ms)
                }
            }
            return played.filterNot { listen ->
                val ms = listen.ms.coerceAtLeast(0)
                val from = listen.at - ms + minOf(ms / 4, SAME_PLAY_MS)
                val exportedStart = Math.floorDiv(listen.at - ms, 1000L) * 1000L
                keys(listen).any { key ->
                    imported[key]?.subSet(from, true, listen.at, true)?.isNotEmpty() == true || Triple(key, exportedStart, listen.ms) in exported
                }
            }
        }

        // A play matched to a library song is that song however the download credits its artists.
        private fun keys(listen: Listen) = listOfNotNull(songMatchKey(listen.title, listen.artist), listen.songId?.let { "id:$it" })

        private class Seen(val ms: Long, val counted: Boolean, val index: Int)

        private class Span(val start: Long, val counted: Boolean)
    }
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

// A number past any real time or length is a broken field rather than one to count.
private fun String.number(): Long? = toLongOrNull()?.takeIf { it in SANE_NUMBERS }

// A number past any real time or length, or not a number at all, is a broken field rather than one to count.
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)
    ?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.takeIf(Double::isFinite)?.toLong() }
    ?.takeIf { it in SANE_NUMBERS }

private val SANE_NUMBERS = -999_999_999_999_999L..999_999_999_999_999L

private val SPOTIFY_PLAYLISTS = Regex("playlist\\d*\\.json")

/** A playlist as a service lists it: its [songs] by title and artist, of [listed], counting songs that couldn't be read. */
data class ImportedPlaylist(val name: String, val songs: List<Pair<String, String>>, val listed: Int = songs.size)

/** A time as written in exports: ISO with a zone, or plain date and time, which they give in UTC. */
internal fun parseTime(text: String): Long? {
    val value = text.trim()
    return runCatching { Instant.parse(value) }.getOrNull()?.toEpochMilli()
        ?: runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(value.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
}

/** Rows of comma-separated values read as they come, with quoted fields that may hold commas, quotes and line breaks. */
internal fun csvRows(reader: Reader): Sequence<List<String>> = sequence {
    var row = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var c = reader.read()
    while (c >= 0) {
        // A quote that never closes would read the rest of the file as one value.
        if (field.length > MAX_CSV_FIELD) throw HistoryTooLargeException()
        val ch = c.toChar()
        val next = reader.read()
        when {
            quoted && ch == '"' && next == '"'.code -> { field.append('"'); c = reader.read(); continue }
            ch == '"' -> quoted = !quoted
            quoted -> field.append(ch)
            ch == ',' -> { row += field.toString(); field.clear() }
            ch == '\n' || ch == '\r' -> {
                row += field.toString(); field.clear()
                if (row.any { it.isNotEmpty() }) yield(row)
                row = mutableListOf()
                if (ch == '\r' && next == '\n'.code) { c = reader.read(); continue }
            }
            else -> field.append(ch)
        }
        c = next
    }
    if (field.length > MAX_CSV_FIELD) throw HistoryTooLargeException()
    row += field.toString()
    if (row.any { it.isNotEmpty() }) yield(row)
}
