package `in`.caffeinelabs.cassettecat.data.stats

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.Writer
import java.time.Instant

// A month's total from before single listens were kept has no time of its own, so neither format can hold it.
private val Listen.isSingle get() = plays == null

// A listen logged here is timed when it ended, an imported one when it began; both formats give the start.
private val Listen.startSeconds get() = (if (imported) at else at - ms) / 1000

/** Every listen as a CSV row, oldest first, for spreadsheets and other tools. */
fun writeListensCsv(listens: List<Listen>, out: Writer) {
    out.write("played_at,title,artist,album,duration_listened_ms,counted,imported\r\n")
    listens.filter { it.isSingle }.sortedBy { it.startSeconds }.forEach { listen ->
        val cells = listOf(
            Instant.ofEpochSecond(listen.startSeconds).toString(),
            asText(listen.title),
            asText(listen.artist),
            asText(listen.album),
            listen.ms.toString(),
            listen.counted.toString(),
            listen.imported.toString()
        )
        out.write(cells.joinToString(",", postfix = "\r\n", transform = ::csvCell))
    }
}

/** The plays in ListenBrainz's format, one a line, which ListenBrainz and this app can import. Skips aren't plays. */
fun writeListensJsonl(listens: List<Listen>, out: Writer) {
    listens.filter { it.isSingle && it.counted }.sortedBy { it.startSeconds }.forEach { listen ->
        val line = buildJsonObject {
            put("listened_at", listen.startSeconds)
            putJsonObject("track_metadata") {
                put("artist_name", listen.artist)
                put("track_name", listen.title)
                if (listen.album.isNotBlank()) put("release_name", listen.album)
                putJsonObject("additional_info") {
                    put("duration_played_ms", listen.ms)
                    put("submission_client", OWN_EXPORT_CLIENT)
                }
            }
        }
        out.write(line.toString())
        out.write("\n")
    }
}

// Names come from imported files, and a spreadsheet would run one starting like a formula; the apostrophe keeps it text.
private fun asText(name: String): String = if (name.firstOrNull() in FORMULA_STARTS) "'$name" else name

internal const val OWN_EXPORT_CLIENT = "CassetteCat"

private val FORMULA_STARTS = setOf('=', '+', '-', '@', '\t', '\r')

private fun csvCell(value: String): String =
    if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value
