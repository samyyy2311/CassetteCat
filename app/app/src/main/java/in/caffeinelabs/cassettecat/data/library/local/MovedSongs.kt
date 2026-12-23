package `in`.caffeinelabs.cassettecat.data.library.local

import android.content.Context
import android.util.Log
import `in`.caffeinelabs.cassettecat.data.backup.BackupSong
import `in`.caffeinelabs.cassettecat.data.backup.SAME_LENGTH_MS
import `in`.caffeinelabs.cassettecat.data.backup.closestTo
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.PlaylistRepository
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.SongMetadataOverridesRepository
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import `in`.caffeinelabs.cassettecat.data.streaming.withMissingNames
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val following = Mutex()

/** New ids of [known] songs no longer in [library] under their own. The phone gives a file moved by another app a new one. */
internal fun movedSongs(known: List<BackupSong>, library: List<Song>): Map<String, String> {
    val ids = library.mapTo(HashSet()) { it.id }
    val gone = known.filterNot { it.id in ids }
    if (gone.isEmpty()) return emptyMap()
    val byKey = library.groupBy { songMatchKey(it.title, it.artist) }
    return gone.mapNotNull { song ->
        byKey[songMatchKey(song.title, song.artist)]
            ?.filter { abs(it.durationMs - song.durationMs) <= SAME_LENGTH_MS }
            ?.closestTo(song)
            ?.let { song.id to it.id }
    }.toMap()
}

/** Moves likes, playlists, plays and edited details to songs' new ids. */
internal suspend fun followMovedSongs(context: Context, library: List<Song>) {
    // Empty also when music access was taken away.
    if (library.isEmpty()) return
    following.withLock {
        val file = File(context.filesDir, "local_songs.json")
        val known = if (file.exists()) {
            runCatching { sharedJson.decodeFromString<List<BackupSong>>(file.readText()) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        try {
            val moved = movedSongs(known, library)
            if (moved.isNotEmpty()) {
                val newId = { id: String -> moved[id] ?: id }
                FavoritesRepository(context).moveToServer(moved::containsKey, newId) { false }
                PlaylistRepository(context).changeSongIds(newId)
                SongMetadataOverridesRepository.getInstance(context).changeSongIds(newId)
                ListeningStatsRepository(context).changeSongIds(ofListen = { it.songId?.let(newId) }, ofTotal = newId)
            }
            // Missing songs are kept, as a memory card may be out.
            val names = withMissingNames(library.map { BackupSong(it.id, it.title, it.artist, it.album, it.durationMs) }, known.filterNot { it.id in moved })
            if (names == known) return
            val next = File(file.path + ".new")
            next.writeText(sharedJson.encodeToString(names))
            if (!next.renameTo(file)) throw IOException("Couldn't save the phone's song names")
        } catch (e: IOException) {
            Log.w("MovedSongs", "Songs moved by another app weren't followed", e)
        }
    }
}
