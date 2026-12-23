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

/** New ids of [known] songs no longer in [library] under their own. The phone gives a file moved by another app a new one. */
internal fun movedSongs(known: List<BackupSong>, library: List<Song>): Map<String, String> {
    val ids = library.mapTo(HashSet()) { it.id }
    val gone = known.filterNot { it.id in ids }
    if (gone.isEmpty()) return emptyMap()
    val knownIds = known.mapTo(HashSet()) { it.id }
    val byKey = library.filterNot { it.id in knownIds }.groupBy { songMatchKey(it.title, it.artist) }
    return gone.mapNotNull { song ->
        byKey[songMatchKey(song.title, song.artist)]
            ?.filter { abs(it.durationMs - song.durationMs) <= SAME_LENGTH_MS }
            ?.closestTo(song)
            ?.let { song to it }
    }.groupBy { (_, new) -> new }.mapNotNull { (new, claims) ->
        // Two missing songs that both look like it: only the same album tells which one it is.
        val olds = claims.map { (old, _) -> old }
        (olds.singleOrNull() ?: olds.singleOrNull { it.album == new.album })?.let { it.id to new.id }
    }.toMap()
}

/** [moved], also from the ids an [unfinished] earlier move may have given the same songs. */
internal fun withUnfinished(moved: Map<String, String>, unfinished: Map<String, String>): Map<String, String> {
    val onwards = unfinished.mapNotNull { (old, between) -> moved[old]?.let { between to it } }.toMap()
    return (unfinished.mapValues { (_, between) -> onwards[between] ?: between } + onwards + moved).filter { (old, new) -> old != new }
}

private inline fun <reified T> File.readJson(): T? =
    if (exists()) runCatching { sharedJson.decodeFromString<T>(readText()) }.getOrNull() else null

private inline fun <reified T> File.writeJson(value: T) {
    val next = File("$path.new")
    next.writeText(sharedJson.encodeToString(value))
    if (!next.renameTo(this)) throw IOException("Couldn't save $name")
}

/** Moves likes, playlists, plays and edited details to songs' new ids. False if that has to be tried again. */
internal suspend fun followMovedSongs(context: Context, library: List<Song>): Boolean {
    // Empty also when music access was taken away.
    if (library.isEmpty()) return true
    val knownFile = File(context.filesDir, "local_songs.json")
    val unfinishedFile = File(context.filesDir, "local_songs_moving.json")
    val known = knownFile.readJson<List<BackupSong>>().orEmpty()
    try {
        val moved = movedSongs(known, library)
        if (moved.isNotEmpty()) {
            val changes = withUnfinished(moved, unfinishedFile.readJson<Map<String, String>>().orEmpty())
            unfinishedFile.writeJson(changes)
            val newId = { id: String -> changes[id] ?: id }
            FavoritesRepository(context).moveToServer(changes::containsKey, newId) { false }
            PlaylistRepository(context).changeSongIds(newId)
            SongMetadataOverridesRepository.getInstance(context).changeSongIds(newId)
            ListeningStatsRepository(context).changeSongIds(ofListen = { it.songId?.let(newId) }, ofTotal = newId)
        }
        // Missing songs are kept, as a memory card may be out.
        val names = withMissingNames(library.map { BackupSong(it.id, it.title, it.artist, it.album, it.durationMs) }, known.filterNot { it.id in moved })
        if (names != known) knownFile.writeJson(names)
        if (moved.isNotEmpty()) unfinishedFile.delete()
        return true
    } catch (e: IOException) {
        Log.w("MovedSongs", "Songs moved by another app weren't followed", e)
        return false
    }
}
