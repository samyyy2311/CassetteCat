package `in`.caffeinelabs.cassettecat.data.device

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.SystemClock
import android.util.Base64
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import `in`.caffeinelabs.cassettecat.data.library.LibraryRepository
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.playback.ROOM_SONG_PREFIX
import `in`.caffeinelabs.cassettecat.data.playback.toMediaItem
import `in`.caffeinelabs.cassettecat.data.playback.toSessionSong
import `in`.caffeinelabs.cassettecat.ui.components.loadSongArtwork
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CHECK_IN_MS = 1_500L
// Kept under the six seconds after which the computer stops showing the phone.
private const val BACKGROUND_CHECK_IN_MS = 4_000L
private const val IDLE_CHECK_IN_MS = 30_000L
private const val IDLE_AFTER_MS = 10 * 60 * 1000L
// The computer accepts check-ins up to 64 KB.
private const val ARTWORK_MAX_CHARS = 48_000
private const val HANDOFF_QUEUE_LIMIT = 100

/** After a long pause the check-ins slow down to save battery; the computer keeps showing the phone. */
internal fun checkInDelayMs(pausedForMs: Long, inFront: Boolean): Long = when {
    pausedForMs >= IDLE_AFTER_MS -> IDLE_CHECK_IN_MS
    inFront -> CHECK_IN_MS
    else -> BACKGROUND_CHECK_IN_MS
}

/** While this phone has a song and a computer is paired, the computer sees it and can send it commands, app open or not. */
@OptIn(UnstableApi::class)
internal class PhoneCheckIns(
    private val context: Context,
    private val player: Player,
    private val edited: (Song) -> Song,
    private val libraries: () -> List<LibraryRepository>
) : Player.Listener {
    private val desktop = DesktopRemoteRepository.getInstance(context)
    private val playing = MutableStateFlow(nowPlaying())
    private val audioManager = context.getSystemService(AudioManager::class.java)
    // Kept for the current song, so pausing and resuming doesn't load and encode the cover again.
    private var artworkFor: Pair<String, String?>? = null

    override fun onEvents(player: Player, events: Player.Events) {
        playing.value = nowPlaying()
    }

    private fun nowPlaying(): Pair<Song, Boolean>? = player.currentMediaItem
        ?.takeUnless { it.mediaId.startsWith(ROOM_SONG_PREFIX) || it.mediaId.startsWith(COMPUTER_SONG_PREFIX) }
        ?.let { edited(it.toSessionSong()) to player.isPlaying }

    suspend fun run() {
        player.addListener(this)
        playing.value = nowPlaying()
        try {
            combine(desktop.state, playing) { state, playing ->
                playing.takeIf { state.address != null && !state.controlling && !state.disconnected && !state.offlineBlackout }
            }.distinctUntilChanged().collectLatest { playing -> if (playing != null) checkIn(playing.first, playing.second) }
        } finally {
            player.removeListener(this)
        }
    }

    private suspend fun checkIn(song: Song, isPlaying: Boolean) = coroutineScope {
        val since = SystemClock.elapsedRealtime()
        // The first check-in goes out at once; the cover follows only when the computer asks for it.
        var sendArtwork = false
        while (true) {
            val cover = if (sendArtwork) artwork(song) else null
            val reply = desktop.checkIn(song, isPlaying, player.currentPosition, volumePercent(), cover)
            sendArtwork = reply.needsArtwork
            reply.commands.forEach { command ->
                // With the app closed no screen takes the request, so the song goes over from here.
                if (command == "handoff" && !desktop.handlesTransfers) launch { handOffHere() } else run(command)
            }
            if (reply.playNext.isNotEmpty()) launch { playNext(reply.playNext) }
            delay(checkInDelayMs(if (isPlaying) 0 else SystemClock.elapsedRealtime() - since, desktop.isInFront))
        }
    }

    private suspend fun playNext(tracks: List<HandoffTrack>) {
        val library = libraries().flatMap { library -> runCatching { library.getSongs() }.getOrDefault(emptyList()) }
        val songs = findAllInLibrary(tracks, library)
        if (songs.isNotEmpty() && player.currentMediaItem != null) {
            player.addMediaItems(player.currentMediaItemIndex + 1, songs.map { it.toMediaItem(context) })
        }
    }

    // Control moves only once the computer has taken the song, as from the app.
    private suspend fun handOffHere() {
        val (song, isPlaying) = nowPlaying() ?: return
        val upNext = (player.currentMediaItemIndex + 1 until player.mediaItemCount).take(HANDOFF_QUEUE_LIMIT)
            .map { edited(player.getMediaItemAt(it).toSessionSong()) }
        // Not cancelled by the next song's check-in, so a song the computer took is always let go of here.
        withContext(NonCancellable) {
            if (!desktop.handOff(listOf(song) + upNext, player.currentPosition, isPlaying)) return@withContext
            player.pause()
            desktop.setControlling(true)
        }
    }

    private fun run(command: String) {
        when (command) {
            "play" -> Util.handlePlayButtonAction(player)
            "pause" -> player.pause()
            // Skipping to another song while paused plays it, as the app's own buttons do.
            "next" -> { player.seekToNext(); player.play() }
            "previous" -> {
                val restarts = player.currentPosition > 3_000
                player.seekToPrevious()
                if (!restarts) player.play()
            }
            "handoff" -> desktop.requestTransfer(toDesktop = true)
            "disconnect" -> desktop.disconnect()
            "sync" -> desktop.syncSoon()
            else -> when {
                command.startsWith("seek:") -> command.removePrefix("seek:").toLongOrNull()?.let(player::seekTo)
                command.startsWith("volume:") -> command.removePrefix("volume:").toIntOrNull()?.let(::setVolumePercent)
            }
        }
    }

    private fun volumePercent(): Int {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }

    private fun setVolumePercent(percent: Int) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (percent.coerceIn(0, 100) * max + 50) / 100, 0)
    }

    // A cover that can't be loaded, or is too large for the computer to accept, is left out rather than failing
    // the check-in.
    private suspend fun artwork(song: Song): String? {
        artworkFor?.takeIf { it.first == song.id }?.let { return it.second }
        val encoded = runCatching {
            loadSongArtwork(context, song, thumbnail = true)?.let { cover ->
                withContext(Dispatchers.Default) {
                    val bytes = ByteArrayOutputStream().also { cover.compress(Bitmap.CompressFormat.JPEG, 75, it) }.toByteArray()
                    Base64.encodeToString(bytes, Base64.NO_WRAP).takeIf { it.length <= ARTWORK_MAX_CHARS }
                }
            }
        }.getOrElse {
            if (it is CancellationException) throw it
            null
        }
        artworkFor = song.id to encoded
        return encoded
    }
}
