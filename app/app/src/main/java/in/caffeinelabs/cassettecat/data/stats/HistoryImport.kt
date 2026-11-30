package `in`.caffeinelabs.cassettecat.data.stats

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
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.InputStream
import java.io.Reader
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream

/**
 * Listening history downloaded from other music services, read into listens. A file picked on its own is read
 * whatever it's called, recognised by what's in it. In a zip, including zips inside zips, only the history files are
 * read, as the downloads hold much else, some of it hundreds of megabytes, and some the same plays twice.
 * [findSong] finds the library song a play was of, so it counts towards that song.
 */
class HistoryImport(private val findSong: (title: String, artist: String) -> Song?) {

    fun read(name: String, input: InputStream): List<Listen> =
        if (name.endsWith(".zip", ignoreCase = true)) readZip(input, depth = 0) else readFile(input)

    private fun readZip(input: InputStream, depth: Int): List<Listen> {
        val zip = ZipInputStream(input)
        return buildList {
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name.lowercase()
                when {
                    entry.isDirectory -> Unit
                    // Some downloads wrap their files in further zips; two levels is as deep as they go.
                    path.endsWith(".zip") && depth < 2 -> addAll(readZip(NonClosing(zip), depth + 1))
                    isHistoryFile(path) -> addAll(readFile(NonClosing(zip)))
                }
            }
        }
    }

    private fun isHistoryFile(path: String): Boolean {
        val name = path.substringAfterLast('/')
        return name.startsWith("streaming_history_audio") || name.startsWith("endsong") ||
            (name.startsWith("streaminghistory") && "podcast" !in name && "video" !in name) ||
            // The same plays are kept a second time, one row a play without the artist; the daily file has them.
            name == "apple music - play history daily tracks.csv" ||
            name == "watch-history.json" ||
            (name.endsWith(".jsonl") && "listens/" in path)
    }

    // A file inside a zip must leave the zip open when it's done.
    private class NonClosing(input: InputStream) : FilterInputStream(input) {
        override fun close() = Unit
    }

    private fun readFile(input: InputStream): List<Listen> {
        val reader = input.bufferedReader()
        reader.mark(1)
        if (reader.read() != 0xFEFF) reader.reset()
        val first = reader.peekNonBlank()
        if (first != '[' && first != '{') return readCsv(csvRows(reader))
        val text = reader.readText()
        val records = runCatching { sharedJson.parseToJsonElement(text) }.map(::recordsOf).getOrElse {
            // One record a line, as in some exports.
            text.lineSequence().filter { it.isNotBlank() }
                .mapNotNull { line -> runCatching { sharedJson.parseToJsonElement(line).jsonObject }.getOrNull() }.toList()
        }
        return records.mapNotNull(::listenOf)
    }

    private fun BufferedReader.peekNonBlank(): Char? {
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
        is JsonArray -> element.filterIsInstance<JsonObject>()
        is JsonObject -> (element["payload"] as? JsonObject)?.get("listens")?.jsonArray?.filterIsInstance<JsonObject>() ?: listOf(element)
        else -> emptyList()
    }

    private fun listenOf(record: JsonObject): Listen? = when {
        // Full history: one record a stream, timed at its end; podcasts have no track name.
        "ms_played" in record -> {
            val title = record.text("master_metadata_track_name")
            val artist = record.text("master_metadata_album_artist_name")
            val ms = record.long("ms_played") ?: 0L
            val end = record.text("ts")?.let(::parseTime)
            if (title == null || artist == null || end == null) null
            else play(end - ms, title, artist, record.text("master_metadata_album_album_name"), ms, mediaMs = null)
        }
        // The past year's history, timed to the minute at its end.
        "msPlayed" in record -> {
            val title = record.text("trackName")
            val artist = record.text("artistName")
            val ms = record.long("msPlayed") ?: 0L
            val end = record.text("endTime")?.let(::parseTime)
            if (title == null || artist == null || end == null) null else play(end - ms, title, artist, null, ms, mediaMs = null)
        }
        "track_metadata" in record -> scrobble(record)
        "titleUrl" in record || "header" in record -> watched(record)
        else -> null
    }

    // A scrobble was already a play; how long it lasted is only known when the scrobbler sent it.
    private fun scrobble(record: JsonObject): Listen? {
        val metadata = record["track_metadata"] as? JsonObject ?: return null
        val title = metadata.text("track_name") ?: return null
        val artist = metadata.text("artist_name") ?: return null
        val at = record.long("listened_at")?.times(1000) ?: return null
        val info = metadata["additional_info"] as? JsonObject
        val ms = info?.long("duration_played_ms") ?: info?.long("duration_played")?.times(1000)
            ?: info?.long("duration_ms") ?: info?.long("duration")?.times(1000)
        return counted(at, title, artist, metadata.text("release_name"), ms)
    }

    // Watch history lists what was played on the music app, with the artist's channel under it, but not for how long.
    private fun watched(record: JsonObject): Listen? {
        val isMusic = record.text("header")?.contains("Music") == true || record.text("titleUrl")?.contains("music.") == true
        if (!isMusic) return null
        val title = record.text("title")?.removePrefix("Watched ")?.trim() ?: return null
        val channel = (record["subtitles"] as? JsonArray)?.firstOrNull()?.jsonObject?.text("name") ?: return null
        val at = record.text("time")?.let(::parseTime) ?: return null
        return counted(at, title, channel.removeSuffix(" - Topic").trim(), null, null)
    }

    private fun readCsv(rows: Sequence<List<String>>): List<Listen> {
        val iterator = rows.iterator()
        if (!iterator.hasNext()) return emptyList()
        val header = iterator.next().map { it.trim() }
        fun column(vararg names: String) = names.firstNotNullOfOrNull { name -> header.indexOf(name).takeIf { it >= 0 } }
        fun List<String>.cell(index: Int?): String? = index?.let(::getOrNull)?.trim()?.takeIf { it.isNotEmpty() }
        val played = column("Play Duration Milliseconds")
        val description = column("Track Description")
        val listens = mutableListOf<Listen>()

        // A song's plays in an hour of a day, described as "Artist - Song".
        if (description != null) {
            val date = column("Date Played") ?: return emptyList()
            val count = column("Play Count")
            val hour = column("Hours")
            // Plays of the same song in the same hour each take a minute of their own, so none is mistaken for another.
            val taken = HashMap<String, Int>()
            iterator.forEach { row ->
                val parts = row.cell(description)?.split(" - ", limit = 2)?.takeIf { it.size == 2 } ?: return@forEach
                val artist = parts[0].trim()
                val title = parts[1].trim()
                val day = row.cell(date)?.let { runCatching { LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() }
                    ?: return@forEach
                val start = day.atTime(row.cell(hour)?.substringBefore(',')?.trim()?.toIntOrNull()?.coerceIn(0, 23) ?: 12, 0)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                val plays = row.cell(count)?.toIntOrNull() ?: 0
                val ms = row.cell(played)?.toLongOrNull() ?: 0L
                if (plays <= 0 && ms <= 0) return@forEach
                val key = "$start:${songMatchKey(title, artist)}"
                // Time spent on songs skipped before they counted, without a play.
                repeat(maxOf(plays, 1)) {
                    val minute = taken.getOrDefault(key, 0).also { taken[key] = it + 1 }
                    val at = start + minute * 60_000L
                    listens += if (plays > 0) {
                        counted(at, title, artist, null, ms / plays) ?: return@forEach
                    } else {
                        play(at, title, artist, null, ms, mediaMs = null).copy(counted = false)
                    }
                }
            }
            return listens
        }

        // One row a play, with its start time.
        val title = column("Song Name", "Content Name", "Title") ?: return emptyList()
        val artist = column("Artist Name", "Artist")
        val album = column("Album Name", "Container Album Name")
        val start = column("Event Start Timestamp", "Event Timestamp", "Event Received Timestamp") ?: return emptyList()
        val length = column("Media Duration In Milliseconds")
        iterator.forEach { row ->
            val name = row.cell(title) ?: return@forEach
            val ms = row.cell(played)?.toLongOrNull()?.takeIf { it > 0 } ?: return@forEach
            val at = row.cell(start)?.let(::parseTime) ?: return@forEach
            // Without an artist, the library can still say who it was.
            val by = row.cell(artist) ?: findSong(name, "")?.artist ?: return@forEach
            listens += play(at, name, by, row.cell(album), ms, row.cell(length)?.toLongOrNull())
        }
        return listens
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
            counted = countsAsPlay(ms, mediaMs ?: song?.durationMs ?: 0L)
        )
    }

    // A play the service already counted; without its length, the library's length of the song stands in.
    private fun counted(at: Long, title: String, artist: String, album: String?, ms: Long?): Listen? {
        if (title.isBlank() || artist.isBlank()) return null
        val song = findSong(title, artist)
        return Listen(
            at = at,
            title = title,
            artist = artist,
            album = album ?: song?.album.orEmpty(),
            genre = song?.genres?.firstOrNull().orEmpty(),
            ms = ms ?: song?.durationMs ?: 0L,
            songId = song?.id,
            counted = true
        )
    }
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }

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
    row += field.toString()
    if (row.any { it.isNotEmpty() }) yield(row)
}
