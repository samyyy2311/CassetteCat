package `in`.caffeinelabs.cassettecat.data.library

data class M3uEntry(val title: String?, val artist: String?, val path: String)

// Local songs only: stream URLs contain credentials.
fun buildM3u(songs: List<Song>): Pair<String, Int> {
    val local = songs.filter { it.source == MusicSource.Local && !it.filePath.isNullOrEmpty() }
    val skipped = songs.size - local.size
    val text = buildString {
        appendLine("#EXTM3U")
        local.forEach { song ->
            appendLine("#EXTINF:${song.durationMs / 1000},${song.artist} - ${song.title}")
            appendLine(song.filePath)
        }
    }
    return text to skipped
}

fun parseM3u(text: String): List<M3uEntry> {
    val entries = mutableListOf<M3uEntry>()
    var pendingTitle: String? = null
    var pendingArtist: String? = null
    // Some apps start the file with a byte order mark.
    text.removePrefix("\uFEFF").lineSequence().map { it.trim() }.forEach { line ->
        when {
            line.startsWith("#EXTINF:") -> {
                val meta = line.substringAfter(",", "")
                val parts = meta.split(" - ", limit = 2)
                pendingArtist = parts.takeIf { it.size == 2 }?.first()?.trim()?.ifEmpty { null }
                pendingTitle = parts.last().trim().ifEmpty { null }
            }
            line.isEmpty() || line.startsWith("#") -> Unit
            else -> {
                entries += M3uEntry(pendingTitle, pendingArtist, line)
                pendingTitle = null
                pendingArtist = null
            }
        }
    }
    return entries
}

fun List<Song>.matchM3uEntries(entries: List<M3uEntry>): List<String> {
    val local = filter { it.source == MusicSource.Local && it.filePath != null }
    val byPath = local.associateBy { it.filePath!! }
    val byFileName = local.groupBy { fileName(it.filePath!!) }

    return entries.mapNotNull { entry ->
        fun Song.isNamed(title: String) =
            this.title.equals(title, ignoreCase = true) && (entry.artist == null || artist.equals(entry.artist, ignoreCase = true))
        val sameFile = byFileName[fileName(entry.path)].orEmpty()
        // Two folders can share a file name; the entry's title tells them apart.
        val byFile = byPath[entry.path] ?: sameFile.singleOrNull() ?: entry.title?.let { title -> sameFile.find { it.isNamed(title) } }
        (byFile ?: entry.title?.let { title -> find { it.isNamed(title) } })?.id
    }
}

// Windows playlists use backslashes.
private fun fileName(path: String): String = path.substringAfterLast('/').substringAfterLast('\\')
