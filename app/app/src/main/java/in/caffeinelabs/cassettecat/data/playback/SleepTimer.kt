package `in`.caffeinelabs.cassettecat.data.playback

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlin.coroutines.coroutineContext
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var player: Player? = null
    private var setFade: (Float) -> Unit = {}

    private val _endMs = MutableStateFlow<Long?>(null)

    /** When the music pauses, or -1 for the end of the song playing. Null while the timer is off. */
    val endMs: StateFlow<Long?> = _endMs.asStateFlow()

    fun attach(player: Player, setFade: (Float) -> Unit) {
        this.player = player
        this.setFade = setFade
    }

    fun detach() {
        cancel()
        player = null
        setFade = {}
    }

    private fun leftInSongMs(): Long {
        val duration = player?.duration?.takeIf { it != C.TIME_UNSET } ?: 0L
        return (duration - (player?.currentPosition ?: 0L)).coerceAtLeast(1_000L)
    }

    /** Starts the timer over. A [durationMs] of -1 is the end of the song playing now. */
    fun start(durationMs: Long, finishTrack: Boolean, fadeOut: Boolean, fadeSeconds: Int) {
        cancel()
        val effectiveDurationMs = if (durationMs == -1L) leftInSongMs() else durationMs
        _endMs.value = if (durationMs == -1L) -1L else SystemClock.elapsedRealtime() + effectiveDurationMs
        val setFade = setFade
        job = scope.launch {
            var fadeStarted = false
            try {
                var remainingMs = effectiveDurationMs
                // Waiting for the song to finish moves the end to wherever the song playing then finishes.
                if (finishTrack && durationMs != -1L) {
                    delay(effectiveDurationMs)
                    remainingMs = leftInSongMs()
                    _endMs.value = SystemClock.elapsedRealtime() + remainingMs
                }
                val fadeMs = if (fadeOut) (fadeSeconds * 1000L).coerceAtMost(remainingMs / 2) else 0L
                delay(remainingMs - fadeMs)
                if (fadeMs > 0) {
                    fadeStarted = true
                    val steps = 20
                    for (i in 1..steps) {
                        delay(fadeMs / steps)
                        setFade(1f - i.toFloat() / steps)
                    }
                }
                player?.pause()
            } finally {
                if (fadeStarted) setFade(1f)
                if (coroutineContext[Job] === job) {
                    job = null
                    _endMs.value = null
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _endMs.value = null
    }
}
