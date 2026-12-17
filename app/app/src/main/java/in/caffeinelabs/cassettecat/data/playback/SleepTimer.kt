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

/** Runs with the player, so it works once the screens are closed. */
object SleepTimer {
    // Not Main.immediate, so a timer over at once still ends after [job] is set.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var player: Player? = null
    private var setFade: (Float) -> Unit = {}
    private var setPauseAtSongEnd: (Boolean) -> Unit = {}

    private val _endMs = MutableStateFlow<Long?>(null)

    /** -1 means the end of the current song; null while off. */
    val endMs: StateFlow<Long?> = _endMs.asStateFlow()

    /** The last song ending this way isn't the queue running out. */
    @Volatile
    var stoppedAtSongEnd = false
        private set

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            stoppedAtSongEnd = !playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
            if (stoppedAtSongEnd) cancel()
        }
    }

    /** The player itself pauses at the song end, wherever it was moved and however fast it plays. */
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

    // The listener ends the timer once paused.
    private suspend fun stopAtSongEnd(player: Player, wantedFadeMs: Long) {
        setPauseAtSongEnd(true)
        // Near the end, the fade takes half of what's left.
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

// A stream may not know its length yet.
private fun Player.leftInSongMs(): Long? {
    val duration = duration.takeIf { it != C.TIME_UNSET } ?: currentMediaItem?.mediaMetadata?.durationMs?.takeIf { it > 0 } ?: return null
    return ((duration - currentPosition) / playbackParameters.speed).toLong().coerceAtLeast(0L)
}

internal fun sleepFade(leftMs: Long?, fadeMs: Long): Float =
    if (leftMs == null || fadeMs <= 0L) 1f else (leftMs.toFloat() / fadeMs).coerceIn(0f, 1f)
