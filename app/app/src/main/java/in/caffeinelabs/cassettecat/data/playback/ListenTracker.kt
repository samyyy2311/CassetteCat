package `in`.caffeinelabs.cassettecat.data.playback

import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.countsAsPlay

private const val SCROBBLE_MAX_WAIT_MS = 4 * 60 * 1000L
private const val SCROBBLE_MIN_LENGTH_MS = 30_000L
private const val REPLAY_START_MS = 5_000L

internal fun countsAsScrobble(listenedMs: Long, durationMs: Long): Boolean =
    durationMs > SCROBBLE_MIN_LENGTH_MS && listenedMs >= minOf(durationMs / 2, SCROBBLE_MAX_WAIT_MS)

internal class ListenTracker(
    private val onStarted: (Song) -> Unit,
    private val onScrobble: (song: Song, startedAtMs: Long) -> Unit,
    private val onFinished: (Listen) -> Unit
) {
    private class Current(val song: Song, val startedAtMs: Long) {
        var listenedMs = 0L
        var durationMs = song.durationMs
        var positionMs = 0L
        var counted = false
        var scrobbled = false
    }

    private var current: Current? = null

    /** [heardMs] belongs to the song playing at the last call. A new song starts only once it's [playing]. */
    fun advance(song: Song?, positionMs: Long, durationMs: Long, heardMs: Long, nowMs: Long, playing: Boolean = true) {
        current?.let {
            if (it.song.id == song?.id && durationMs > 0) it.durationMs = durationMs
            it.listenedMs += heardMs
            if (countsAsPlay(it.listenedMs, it.durationMs)) it.counted = true
            if (!it.scrobbled && countsAsScrobble(it.listenedMs, it.durationMs)) {
                it.scrobbled = true
                onScrobble(it.song, it.startedAtMs)
            }
        }
        val replayed = current?.let { it.counted && positionMs < REPLAY_START_MS && positionMs < it.positionMs } == true
        if (current?.song?.id != song?.id || replayed) {
            finish(nowMs)
            val next = song?.takeIf { playing }
            current = next?.let { Current(it, nowMs) }
            next?.let(onStarted)
        }
        current?.positionMs = positionMs
    }

    // Skips count toward listening time but aren't plays.
    fun finish(nowMs: Long) {
        val done = current ?: return
        current = null
        if (done.listenedMs <= 0) return
        val song = done.song
        onFinished(
            Listen(
                nowMs, song.title, song.artist, song.album, song.genres.firstOrNull().orEmpty(), done.listenedMs, song.id,
                counted = done.counted
            )
        )
    }
}
