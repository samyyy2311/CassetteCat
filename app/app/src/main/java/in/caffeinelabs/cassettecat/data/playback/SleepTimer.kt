package `in`.caffeinelabs.cassettecat.data.playback

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Pauses the phone's music after a while. It runs with the player rather than the app's screens, so it still works once they're closed. */
object SleepTimer {
    // Not the immediate one, so a timer that's over at once still ends after [job] is set.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var player: Player? = null
    private var setFade: (Float) -> Unit = {}
    private var setPauseAtSongEnd: (Boolean) -> Unit = {}

    private val _endMs = MutableStateFlow<Long?>(null)

    /** When the music pauses, or -1 for the end of the song playing. Null while the timer is off. */
    val endMs: StateFlow<Long?> = _endMs.asStateFlow()

    /** Until the music plays again. The last song ending this way isn't the queue running out, which would add more songs. */
    @Volatile
    var stoppedAtSongEnd = false
        private set

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            stoppedAtSongEnd = !playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
            if (stoppedAtSongEnd) cancel()
        }
    }

    /** [setPauseAtSongEnd] makes the player itself pause when a song ends, wherever it was moved to and however fast it plays. */
    fun attach(player: Player, setFade: (Float) -> Unit, setPauseAtSongEnd: (Boolean) -> Unit) {
        this.player = player
        this.setFade = setFade
        this.setPauseAtSongEnd = setPauseAtSongEnd
        player.addListener(listener)
    }

    fun detach() {
        cancel()
        player?.removeListener(listener)
        player = null
        setFade = {}
        setPauseAtSongEnd = {}
    }

    /** Starts the timer over. A [durationMs] of -1 is the end of the song playing now. */
    fun start(durationMs: Long, finishTrack: Boolean, fadeOut: Boolean, fadeSeconds: Int) {
        cancel()
        val player = player ?: return
        val fadeMs = if (fadeOut) fadeSeconds * 1000L else 0L
        _endMs.value = if (durationMs == -1L) -1L else SystemClock.elapsedRealtime() + durationMs
        job = scope.launch {
            if (durationMs != -1L) {
                if (!finishTrack) {
                    fadeOver(durationMs, fadeMs.coerceAtMost(durationMs / 2))
                    player.pause()
                    return@launch cancel()
                }
                delay(durationMs)
                _endMs.value = -1L
            }
            stopAtSongEnd(player, fadeMs)
        }
    }

    private suspend fun fadeOver(durationMs: Long, fadeMs: Long) {
        delay(durationMs - fadeMs)
        val steps = if (fadeMs > 0) 20 else 0
        for (i in 1..steps) {
            delay(fadeMs / steps)
            setFade(1f - i.toFloat() / steps)
        }
    }

    // The listener ends the timer once the player has paused.
    private suspend fun stopAtSongEnd(player: Player, wantedFadeMs: Long) {
        setPauseAtSongEnd(true)
        // Asked for near the end, the fade takes half of what's left rather than starting halfway down.
        val fadeMs = wantedFadeMs.coerceAtMost((player.leftInSongMs() ?: wantedFadeMs * 2) / 2)
        while (true) {
            val leftMs = player.leftInSongMs()
            if (leftMs == null && player.playbackState == Player.STATE_READY) {
                // Radio has no end to wait for.
                player.pause()
                return cancel()
            }
            setFade(sleepFade(leftMs, fadeMs))
            delay(SONG_TICK_MS)
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _endMs.value = null
        setPauseAtSongEnd(false)
        setFade(1f)
    }
}

private const val SONG_TICK_MS = 100L

// A stream may not know its length yet, so the song's own length stands in.
private fun Player.leftInSongMs(): Long? {
    val duration = duration.takeIf { it != C.TIME_UNSET } ?: currentMediaItem?.mediaMetadata?.durationMs?.takeIf { it > 0 } ?: return null
    return ((duration - currentPosition) / playbackParameters.speed).toLong().coerceAtLeast(0L)
}

/** How loud the music is with [leftMs] of the song to go, fading over the last [fadeMs] of it. */
internal fun sleepFade(leftMs: Long?, fadeMs: Long): Float =
    if (leftMs == null || fadeMs <= 0L) 1f else (leftMs.toFloat() / fadeMs).coerceIn(0f, 1f)
