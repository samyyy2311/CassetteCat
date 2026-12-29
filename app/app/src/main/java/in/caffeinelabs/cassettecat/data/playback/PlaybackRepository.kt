@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.data.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import `in`.caffeinelabs.cassettecat.data.library.AlbumCoverRepository
import `in`.caffeinelabs.cassettecat.data.streaming.RemoteAlbumArtLoader
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.withoutCopies
import `in`.caffeinelabs.cassettecat.data.listeningroom.roomCatchUp
import com.google.common.util.concurrent.ListenableFuture
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private const val HISTORY_LIMIT = 50
private const val HISTORY_MIN_PLAYED_MS = 30_000L
private const val ROOM_SONG_END_MS = 1_500L

@UnstableApi
// Ahead of upcoming songs autoplay picked, so songs added by hand play first.
internal fun endOfChosen(queue: List<Song>, currentIndex: Int, picked: Set<String>): Int =
    (queue.indexOfLast { it.id !in picked } + 1).coerceIn(currentIndex + 1, queue.size)

class PlaybackRepository(private val context: Context) {
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private var currentQueue: List<Song> = emptyList()
    // The order before shuffle or drags; shuffle off restores it.
    private var originalQueue: List<Song> = emptyList()
    private var shuffleEnabled = false
    private val history = ArrayDeque<Song>()
    private var historyJob: Job? = null
    private var historyAccumulatedMs: Long = 0L
    private var historyActiveSinceMs: Long? = null
    private var historySong: Song? = null
    val skipTracker = SessionSkipTracker()
    private var autoplayIds = emptySet<String>()
    var onQueueExhausted: (() -> Unit)? = null
    var onQueueLowWatermark: (() -> Unit)? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    var queueGeneration = 0
        private set
    private var tracksSongId: String? = null
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    suspend fun connect() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        controller = MediaController.Builder(context, token)
            .setConnectionHints(Bundle().apply { putBoolean(PlaybackService.QUEUE_OWNER_HINT, true) })
            .buildAsync().awaitController(context)
        tracksSongId = controller?.currentMediaItem?.mediaId
        controller?.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateState()
                if (isPlaying) resumeHistoryTracking() else pauseHistoryTracking()
                if (isPlaying) reportLowQueue()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                    val prevSong = historySong
                    if (prevSong != null) {
                        val activeTime = historyActiveSinceMs?.let { SystemClock.elapsedRealtime() - it } ?: 0L
                        val totalElapsed = historyAccumulatedMs + activeTime
                        skipTracker.recordSkip(prevSong.id, totalElapsed, prevSong.durationMs)
                    }
                }
                updateState()
                resetHistoryTracking(_state.value.currentSong)
                if (controller?.isPlaying == true) resumeHistoryTracking()

                val c = controller
                val currentIndex = c?.currentMediaItemIndex ?: C.INDEX_UNSET
                if (c?.isPlaying == true) reportLowQueue()
                // Without this each round of a reshuffled repeat starts with the same song.
                if (c != null && shuffleEnabled && c.repeatMode == Player.REPEAT_MODE_ALL && currentIndex > 1 && currentIndex == currentQueue.lastIndex) {
                    val next = (0 until currentIndex).random()
                    currentQueue = currentQueue.toMutableList().apply { add(0, removeAt(next)) }
                    c.moveMediaItem(next, 0)
                }
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && !SleepTimer.stoppedAtSongEnd) {
                    val c = controller
                    val currentIndex = c?.currentMediaItemIndex ?: C.INDEX_UNSET
                    when {
                        c != null && currentIndex != C.INDEX_UNSET && currentIndex < currentQueue.size - 1 -> {
                            c.seekTo(currentIndex + 1, 0L)
                            c.prepare()
                            c.play()
                        }
                        c != null && c.repeatMode == Player.REPEAT_MODE_ALL && currentQueue.isNotEmpty() -> {
                            c.seekTo(0, 0L)
                            c.prepare()
                            c.play()
                        }
                        else -> onQueueExhausted?.invoke()
                    }
                }
                updateState()
            }
            // The player wraps to the first song itself, so reshuffle here.
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                val c = controller ?: return
                val movedOn = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION || reason == Player.DISCONTINUITY_REASON_SEEK
                if (!movedOn || !shuffleEnabled || c.repeatMode != Player.REPEAT_MODE_ALL) return
                if (new.mediaItemIndex == 0 && old.mediaItemIndex > 0 && old.mediaItemIndex == currentQueue.lastIndex) {
                    shuffleUpNext(c)
                    updateState()
                }
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = updateState()
            override fun onPlayerErrorChanged(error: PlaybackException?) = updateState()
            override fun onRepeatModeChanged(repeatMode: Int) = updateState()
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                applyShuffleMode(shuffleModeEnabled)
            }
            override fun onAudioSessionIdChanged(audioSessionId: Int) = updateState()
            // Lyrics are known only once tags parse during load.
            override fun onTracksChanged(tracks: Tracks) {
                tracksSongId = controller?.currentMediaItem?.mediaId
                updateState()
            }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                updateState()
                // Posted, as the app's own edits arrive before the queue here updates.
                repositoryScope.launch { followPlayerQueue() }
            }
        })
        updateState()
    }

    // MediaController calls must stay on Main.
    suspend fun playQueue(
        songs: List<Song>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        startPositionMs: Long = 0L,
        playWhenReady: Boolean = true
    ) {
        if (songs.isEmpty()) return

        val generation = ++queueGeneration
        val (chosenSongs, chosenIndex) = withContext(Dispatchers.Default) { songs.withoutCopies(startIndex) }
        if (generation != queueGeneration) return
        val (finalQueue, targetIndex) = if (shuffle) {
            SmartShuffle.shuffleAll(
                songs = chosenSongs,
                startIndex = chosenIndex.takeIf { startIndex in songs.indices },
                recentHistory = history.toList(),
                skippedIds = skipTracker.skippedSongIds()
            )
        } else {
            chosenSongs to chosenIndex.coerceIn(0, chosenSongs.size - 1)
        }

        val mediaItems = withContext(Dispatchers.Default) { finalQueue.map { it.toMediaItem(context) } }
        if (generation != queueGeneration) return
        // Not before, as the old queue is still in use while these are mapped.
        originalQueue = chosenSongs
        shuffleEnabled = shuffle
        autoplayIds = emptySet()
        resetHistoryTracking(finalQueue.getOrNull(targetIndex))
        currentQueue = finalQueue
        queueGeneration++
        controller?.apply {
            shuffleModeEnabled = shuffle
            setMediaItems(mediaItems, targetIndex, startPositionMs)
            prepare()
            if (playWhenReady) play()
        }
        updateState()
    }

    suspend fun shuffleAll(songs: List<Song>) = playQueue(songs, startIndex = songs.size, shuffle = true)

    // Play from the notification after the app closed starts the saved queue in the service, so the app must adopt it.
    fun adoptSessionQueue(songsById: Map<String, Song>): Boolean {
        val c = controller ?: return false
        if (currentQueue.isNotEmpty() || c.mediaItemCount == 0) return false
        val songs = (0 until c.mediaItemCount).map { index ->
            val item = c.getMediaItemAt(index)
            songsById[item.mediaId] ?: item.toSessionSong()
        }
        currentQueue = songs
        val unshuffled = c.sessionExtras.getStringArrayList(PlaybackService.UNSHUFFLED_ORDER)
            ?.takeIf { c.shuffleModeEnabled && it.sorted() == songs.map { song -> song.id }.sorted() }
        originalQueue = unshuffled?.let { ids -> songs.associateBy { it.id }.let { byId -> ids.map(byId::getValue) } } ?: songs
        queueGeneration++
        shuffleEnabled = c.shuffleModeEnabled
        updateState()
        resetHistoryTracking(_state.value.currentSong)
        if (c.isPlaying) resumeHistoryTracking()
        return true
    }

    suspend fun restoreQueue(songs: List<Song>, startIndex: Int, positionMs: Long) {
        if (songs.isEmpty() || controller?.currentMediaItem != null) return
        val generation = ++queueGeneration
        val mediaItems = withContext(Dispatchers.Default) { songs.map { it.toMediaItem(context) } }
        if (generation != queueGeneration) return
        originalQueue = songs
        currentQueue = songs
        queueGeneration++
        controller?.apply {
            setMediaItems(mediaItems, startIndex.coerceIn(0, mediaItems.size - 1), positionMs)
            prepare()
        }
    }

    suspend fun applyRoomQueue(songs: List<Song>, positionMs: Long, isPlaying: Boolean, hostSpeed: Float?) {
        if (songs.isEmpty()) return
        val c = controller ?: return
        // Addresses too, as another room serves the same song from a new one.
        val sameQueue = currentQueue.map { it.id to it.contentUri } == songs.map { it.id to it.contentUri }
        val baseSpeed = hostSpeed ?: currentSpeed
        var catchUp = 0f
        if (!sameQueue) {
            val generation = ++queueGeneration
            val mediaItems = withContext(Dispatchers.Default) { songs.map { it.toMediaItem(context) } }
            if (generation != queueGeneration) return
            originalQueue = songs
            shuffleEnabled = false
            autoplayIds = emptySet()
            currentQueue = songs
            queueGeneration++
            val prepareStartedAtMs = SystemClock.elapsedRealtime()
            c.setMediaItems(mediaItems, 0, positionMs.coerceAtLeast(0L))
            c.prepare()
            if (isPlaying) correctPositionOnceReady(c, positionMs, prepareStartedAtMs, baseSpeed)
        } else if (c.currentMediaItemIndex != 0) {
            // A guest slightly ahead reaches the next song first; the host follows.
            if (positionMs < songs.first().durationMs - ROOM_SONG_END_MS) c.seekTo(0, positionMs.coerceAtLeast(0L))
        } else {
            // A seek is audible and puts the guest behind again, so small gaps close by speed.
            val adjustment = roomCatchUp(c.currentPosition - positionMs, isPlaying)
            if (adjustment == null) c.seekTo(positionMs.coerceAtLeast(0L)) else catchUp = adjustment
            // A failed song only plays again once prepared again.
            if (c.playerError != null) c.prepare()
        }
        c.playbackParameters = androidx.media3.common.PlaybackParameters(baseSpeed + catchUp, currentPitch)
        if (isPlaying) c.play() else c.pause()
        updateState()
    }

    private var readyListener: Player.Listener? = null

    private fun correctPositionOnceReady(c: MediaController, basePositionMs: Long, startedAtMs: Long, speed: Float) {
        val mediaId = c.currentMediaItem?.mediaId
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (mediaItem?.mediaId != mediaId) c.removeListener(this)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        c.removeListener(this)
                        if (c.currentMediaItem?.mediaId != mediaId) return
                        val bufferedForMs = SystemClock.elapsedRealtime() - startedAtMs
                        if (bufferedForMs > 150L) c.seekTo(basePositionMs + (bufferedForMs * speed).toLong())
                    }
                    Player.STATE_IDLE -> c.removeListener(this)
                    else -> {}
                }
            }
        }
        readyListener?.let(c::removeListener)
        readyListener = listener
        c.addListener(listener)
    }

    fun snapshotForSave(): SavedPlaybackState? {
        val c = controller
        val currentIndex = c?.currentMediaItemIndex ?: C.INDEX_UNSET
        val pos = c?.currentPosition ?: 0L
        if (currentQueue.isEmpty() && history.isEmpty()) return null
        return SavedPlaybackState(
            queueSongIds = currentQueue.map { it.id },
            currentIndex = if (currentIndex != C.INDEX_UNSET) currentIndex else 0,
            positionMs = pos,
            historySongIds = history.map { it.id }
        )
    }

    fun pause() {
        val c = controller ?: return
        c.pause()
    }

    // Stopping closes the stream, so playing again reconnects and passes the blackout check.
    fun stop() {
        controller?.stop()
    }

    // Asks the controller, which knows of a play just requested, so a second play never pauses.
    fun play() {
        if (controller?.isPlaying == false) togglePlayPause()
    }

    fun togglePlayPause() {
        controller?.let { c ->
            if (c.isPlaying) {
                c.pause()
            } else {
                if (c.playbackState == Player.STATE_IDLE) {
                    c.prepare()
                } else if (c.playbackState == Player.STATE_ENDED) {
                    val currentIndex = c.currentMediaItemIndex
                    if (currentIndex != C.INDEX_UNSET && currentIndex < currentQueue.size - 1) {
                        c.seekTo(currentIndex + 1, 0L)
                    } else {
                        c.seekTo(0, 0L)
                    }
                }
                c.play()
            }
        }
    }

    fun skipNext() {
        val c = controller ?: return
        val currentIndex = c.currentMediaItemIndex
        val currentSong = currentQueue.getOrNull(currentIndex)
        if (currentSong != null) {
            val elapsedMs = c.currentPosition
            skipTracker.recordSkip(currentSong.id, elapsedMs, currentSong.durationMs)
        }
        if (currentIndex != C.INDEX_UNSET && currentIndex < currentQueue.size - 1) {
            c.seekTo(currentIndex + 1, 0L)
            c.play()
        } else if (c.repeatMode == Player.REPEAT_MODE_ALL && currentQueue.isNotEmpty()) {
            c.seekTo(0, 0L)
            c.play()
        } else {
            onQueueExhausted?.invoke()
        }
    }

    fun skipPrevious() {
        val c = controller ?: return
        if (c.currentPosition > 3000L) {
            c.seekTo(0L)
        } else {
            val currentIndex = c.currentMediaItemIndex
            if (currentIndex != C.INDEX_UNSET && currentIndex > 0) {
                c.seekTo(currentIndex - 1, 0L)
                c.play()
            } else if (c.hasPreviousMediaItem()) {
                c.seekToPreviousMediaItem()
                c.play()
            } else {
                c.seekTo(0L)
            }
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
    }

    private var currentSpeed: Float = 1f
    private var currentPitch: Float = 1f

    fun setPlaybackSpeed(speed: Float) {
        currentSpeed = speed.coerceIn(0.5f, 2f)
        controller?.playbackParameters = androidx.media3.common.PlaybackParameters(currentSpeed, currentPitch)
    }

    fun endRoomCatchUp() = setPlaybackSpeed(currentSpeed)

    fun playbackSpeed(): Float = currentSpeed

    fun setPlaybackPitch(pitch: Float) {
        currentPitch = pitch.coerceIn(0.7f, 1.3f)
        controller?.playbackParameters = androidx.media3.common.PlaybackParameters(currentSpeed, currentPitch)
    }

    fun toggleShuffle() {
        val next = !shuffleEnabled
        controller?.shuffleModeEnabled = next
        applyShuffleMode(next)
    }

    private fun applyShuffleMode(enabled: Boolean) {
        if (enabled == shuffleEnabled) return
        shuffleEnabled = enabled
        val c = controller ?: return
        if (c.shuffleModeEnabled != enabled) {
            c.shuffleModeEnabled = enabled
        }
        if (enabled) shuffleUpNext(c) else restoreOriginalOrder(c)
        updateState()
    }

    private fun originalIndexOf(currentIndex: Int, currentSong: Song): Int {
        val occurrence = currentQueue.subList(0, currentIndex + 1).count { it.id == currentSong.id } - 1
        val matches = originalQueue.withIndex().filter { it.value.id == currentSong.id }.map { it.index }
        return matches.getOrNull(occurrence) ?: matches.lastOrNull() ?: -1
    }

    private fun shuffleUpNext(c: MediaController) {
        val currentIndex = c.currentMediaItemIndex
        if (currentIndex == C.INDEX_UNSET || currentQueue.isEmpty()) return
        val currentSong = currentQueue.getOrNull(currentIndex) ?: return

        val upcoming = if (originalQueue.isNotEmpty()) {
            val playedIds = currentQueue.take(currentIndex + 1).map { it.id }.toMutableList()
            val remaining = mutableListOf<Song>()
            for (song in originalQueue) {
                if (!playedIds.remove(song.id)) {
                    remaining.add(song)
                }
            }
            if (remaining.isNotEmpty()) remaining else originalQueue.filter { it.id != currentSong.id }
        } else {
            currentQueue.drop(currentIndex + 1)
        }

        val shuffledUpcoming = SmartShuffle.shuffleUpcoming(
            upcoming = upcoming,
            recentHistory = history.toList(),
            skippedIds = skipTracker.skippedSongIds(),
            previousSong = currentSong
        )
        currentQueue = currentQueue.take(currentIndex + 1) + shuffledUpcoming
        val fromIndex = (currentIndex + 1).coerceAtMost(c.mediaItemCount)
        val toIndex = c.mediaItemCount
        c.replaceMediaItems(fromIndex, toIndex, shuffledUpcoming.map { it.toMediaItem(context) })
    }

    private fun restoreOriginalOrder(c: MediaController) {
        val currentIndex = c.currentMediaItemIndex
        if (currentIndex == C.INDEX_UNSET || currentQueue.isEmpty() || originalQueue.isEmpty()) return
        val currentSong = currentQueue.getOrNull(currentIndex) ?: return

        val originalIndex = originalIndexOf(currentIndex, currentSong)
        val playedIds = currentQueue.take(currentIndex + 1).map { it.id }.toMutableList()
        val restoredUpcoming = if (originalIndex >= 0) {
            val after = originalQueue.subList(originalIndex + 1, originalQueue.size).filter { !playedIds.remove(it.id) }
            val before = originalQueue.subList(0, originalIndex).filter { !playedIds.remove(it.id) }
            val unplayed = after + before
            if (unplayed.isNotEmpty()) unplayed else {
                originalQueue.subList(originalIndex + 1, originalQueue.size) + originalQueue.subList(0, originalIndex)
            }
        } else {
            val unplayed = originalQueue.filter { !playedIds.remove(it.id) }
            if (unplayed.isNotEmpty()) unplayed else originalQueue.filter { it.id != currentSong.id }
        }

        currentQueue = currentQueue.take(currentIndex + 1) + restoredUpcoming
        val fromIndex = (currentIndex + 1).coerceAtMost(c.mediaItemCount)
        val toIndex = c.mediaItemCount
        c.replaceMediaItems(fromIndex, toIndex, restoredUpcoming.map { it.toMediaItem(context) })
    }

    fun moveInUpNext(fromIndexInUpNext: Int, toIndexInUpNext: Int) {
        val c = controller ?: return
        val currentIndex = c.currentMediaItemIndex
        if (currentIndex == C.INDEX_UNSET) return
        val from = currentIndex + 1 + fromIndexInUpNext
        val to = currentIndex + 1 + toIndexInUpNext
        if (from !in currentQueue.indices || to !in currentQueue.indices || from == to) return
        c.moveMediaItem(from, to)
        markChosen(listOf(currentQueue[from]))
        currentQueue = currentQueue.toMutableList().apply { add(to, removeAt(from)) }
        updateState()
    }

    fun addToUpNext(songs: List<Song>): Boolean {
        if (songs.isEmpty()) return false
        val c = controller ?: return false
        val currentIndex = c.currentMediaItemIndex
        if (currentIndex == C.INDEX_UNSET || currentQueue.isEmpty()) return false

        markChosen(songs)
        val insertAt = (currentIndex + 1).coerceAtMost(currentQueue.size)
        c.addMediaItems(insertAt, songs.map { it.toMediaItem(context) })
        currentQueue = currentQueue.toMutableList().apply { addAll(insertAt, songs) }
        val currentSong = currentQueue.getOrNull(currentIndex)
        val origIdx = if (currentSong != null) originalQueue.indexOfFirst { it.id == currentSong.id } else -1
        originalQueue = if (origIdx >= 0) {
            originalQueue.toMutableList().apply { addAll(origIdx + 1, songs) }
        } else {
            originalQueue + songs
        }
        updateState()
        return true
    }

    private fun reportLowQueue() {
        val index = controller?.currentMediaItemIndex ?: return
        if (currentQueue.size - index - 1 <= AUTOPLAY_REFILL_AT) onQueueLowWatermark?.invoke()
    }

    /** Songs already played or passed in this queue. */
    fun earlierInQueue(): List<Song> = currentQueue.take(controller?.currentMediaItemIndex?.coerceAtLeast(0) ?: 0)

    fun addToEndOfQueue(songs: List<Song>): Boolean =
        addToEnd(songs, autoplayIds).also { added -> if (added) markChosen(songs) }

    // Songs moved or added by hand no longer count as autoplay's.
    private fun markChosen(songs: List<Song>) {
        autoplayIds = autoplayIds - songs.mapTo(HashSet()) { it.id }
    }

    fun addAutoplayPicks(songs: List<Song>) {
        if (addToEnd(songs, emptySet())) autoplayIds = autoplayIds + songs.map { it.id }
    }

    private fun addToEnd(songs: List<Song>, picked: Set<String>): Boolean {
        if (songs.isEmpty()) return false
        val c = controller ?: return false
        val currentSong = currentQueue.getOrNull(c.currentMediaItemIndex) ?: return false

        val insertAt = endOfChosen(currentQueue, c.currentMediaItemIndex, picked)
        val originalAt = endOfChosen(originalQueue, originalQueue.indexOfFirst { it.id == currentSong.id }, picked)
        c.addMediaItems(insertAt, songs.map { it.toMediaItem(context) })
        currentQueue = currentQueue.toMutableList().apply { addAll(insertAt, songs) }
        originalQueue = originalQueue.toMutableList().apply { addAll(originalAt, songs) }
        updateState()
        return true
    }

    fun continueWithAutoplay(songs: List<Song>) {
        if (songs.isEmpty()) return
        val c = controller ?: return
        val currentIndex = c.currentMediaItemIndex
        val insertAt = if (currentIndex == C.INDEX_UNSET) currentQueue.size else (currentIndex + 1).coerceAtMost(currentQueue.size)
        c.addMediaItems(insertAt, songs.map { it.toMediaItem(context) })
        currentQueue = currentQueue.toMutableList().apply { addAll(insertAt, songs) }
        originalQueue = originalQueue + songs
        autoplayIds = autoplayIds + songs.map { it.id }
        val isActivelyPlayingOrBuffering = c.playWhenReady && (c.playbackState == Player.STATE_BUFFERING || c.playbackState == Player.STATE_READY)
        if (!isActivelyPlayingOrBuffering) {
            c.seekTo(insertAt, 0L)
            c.prepare()
            c.play()
        }
        updateState()
    }

    fun removeFromUpNext(songId: String): QueueRemoval? {
        val c = controller ?: return null
        val currentIndex = c.currentMediaItemIndex
        if (currentIndex == C.INDEX_UNSET) return null
        val upNextIndex = currentQueue.drop(currentIndex + 1).indexOfFirst { it.id == songId }.takeIf { it >= 0 } ?: return null
        val absoluteIndex = currentIndex + 1 + upNextIndex
        val originalIndex = originalQueue.indexOfFirst { it.id == songId }
        val removal = QueueRemoval(currentQueue[absoluteIndex], absoluteIndex, originalIndex, queueGeneration)
        c.removeMediaItem(absoluteIndex)
        currentQueue = currentQueue.toMutableList().apply { removeAt(absoluteIndex) }
        // Only this copy, so a song queued twice keeps its other one.
        if (originalIndex >= 0) originalQueue = originalQueue.toMutableList().apply { removeAt(originalIndex) }
        updateState()
        return removal
    }

    fun restoreToUpNext(removal: QueueRemoval) {
        if (removal.queueGeneration != queueGeneration) return
        val c = controller ?: return
        val currentIndex = c.currentMediaItemIndex
        if (currentIndex == C.INDEX_UNSET) return
        val index = removal.queueIndex.coerceIn(currentIndex + 1, currentQueue.size)
        c.addMediaItem(index, removal.song.toMediaItem(context))
        currentQueue = currentQueue.toMutableList().apply { add(index, removal.song) }
        if (removal.originalIndex >= 0) {
            originalQueue = originalQueue.toMutableList().apply { add(removal.originalIndex.coerceAtMost(size), removal.song) }
        }
        updateState()
    }

    fun cycleRepeatMode() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun currentPositionMs(): Long = controller?.currentPosition ?: 0L

    // By id; shuffle changes traversal order, not indices.
    fun playFromQueue(song: Song) {
        val index = currentQueue.indexOfFirst { it.id == song.id }
        if (index != -1) controller?.seekTo(index, 0L)
    }

    private fun resetHistoryTracking(song: Song?) {
        historyJob?.cancel()
        historyJob = null
        historyAccumulatedMs = 0L
        historyActiveSinceMs = null
        historySong = song
    }

    private fun pauseHistoryTracking() {
        historyActiveSinceMs?.let { since -> historyAccumulatedMs += SystemClock.elapsedRealtime() - since }
        historyActiveSinceMs = null
        historyJob?.cancel()
        historyJob = null
    }

    private fun resumeHistoryTracking() {
        val song = historySong ?: return
        if (historyActiveSinceMs != null) return
        historyActiveSinceMs = SystemClock.elapsedRealtime()
        val remaining = (HISTORY_MIN_PLAYED_MS - historyAccumulatedMs).coerceAtLeast(0L)
        historyJob = repositoryScope.launch {
            delay(remaining)
            recordPlayed(song)
        }
    }

    fun recordPlayed(song: Song) {
        if (song.source == MusicSource.Radio) return
        val remaining = history.filterNot { it.id == song.id }
        history.clear()
        history.addFirst(song)
        history.addAll(remaining.take(HISTORY_LIMIT - 1))
        updateState()
    }

    fun restoreHistory(songs: List<Song>) {
        history.clear()
        history.addAll(songs)
        updateState()
    }

    fun clearHistory() {
        history.clear()
        updateState()
    }

    fun updateSongMetadata(updatedSong: Song) {
        currentQueue = currentQueue.map { if (it.id == updatedSong.id) updatedSong else it }
        originalQueue = originalQueue.map { if (it.id == updatedSong.id) updatedSong else it }
        val patchedHistory = history.map { if (it.id == updatedSong.id) updatedSong else it }
        history.clear()
        history.addAll(patchedHistory)
        updateState()
    }

    fun release() {
        repositoryScope.cancel()
        controller?.release()
        controller = null
    }

    private fun followPlayerQueue() {
        val c = controller ?: return
        if (currentQueue.isEmpty()) return
        val items = (0 until c.mediaItemCount).map(c::getMediaItemAt)
        if (items.map { it.mediaId } == currentQueue.map { it.id }) return
        val known = (currentQueue + originalQueue + history).associateBy { it.id }
        val songs = items.map { known[it.mediaId] ?: it.toSessionSong() }
        if (songs.map { it.id }.sorted() != originalQueue.map { it.id }.sorted()) {
            val added = songs.filterNot { song -> originalQueue.any { it.id == song.id } }
            originalQueue = if (shuffleEnabled && originalQueue.size + added.size == songs.size) originalQueue + added else songs
        }
        currentQueue = songs
        updateState()
    }

    private fun updateState() {
        val c = controller ?: return
        val index = c.currentMediaItemIndex
        val song = currentQueue.getOrNull(index)
        // Just after a song change the player still reports the previous file's tracks.
        val tracksCurrent = song != null && tracksSongId == song.id && !c.currentTracks.isEmpty
        _state.value = PlaybackUiState(
            currentSong = song,
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            playWhenReady = c.playWhenReady && c.playbackState != Player.STATE_ENDED,
            durationMs = c.duration.takeIf { it > 0L } ?: song?.durationMs ?: 0L,
            isShuffleEnabled = shuffleEnabled,
            repeatMode = c.repeatMode,
            audioSessionId = c.audioSessionId,
            upNext = currentQueue.drop(index + 1),
            previousInQueue = currentQueue.getOrNull(index - 1),
            history = history.toList(),
            currentLyrics = if (tracksCurrent) extractLyrics(c.currentTracks) else null,
            // A file that can't open never reports tracks, and an idle player isn't opening one.
            tracksLoaded = tracksCurrent || c.playbackState == Player.STATE_IDLE,
            audioFormat = extractAudioFormat(c.currentTracks, song)
        )
    }
}

internal fun extractAudioFormat(tracks: Tracks, song: Song?): AudioTrackFormat? {
    for (group in tracks.groups) {
        if (group.type == C.TRACK_TYPE_AUDIO && group.isSelected) {
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    val format = group.getTrackFormat(i)
                    val mime = format.sampleMimeType ?: format.containerMimeType
                    val sampleRate = format.sampleRate
                    val pcmEncoding = format.pcmEncoding
                    val bitrate = format.bitrate.takeIf { it > 0 } ?: format.averageBitrate.takeIf { it > 0 } ?: (song?.bitrateKbps?.takeIf { it > 0 }?.let { it * 1000 }) ?: -1

                    val (codecName, isLossless) = when {
                        mime?.contains("flac", ignoreCase = true) == true -> "FLAC" to true
                        mime?.contains("alac", ignoreCase = true) == true -> "ALAC" to true
                        mime?.contains("wav", ignoreCase = true) == true || mime?.contains("raw", ignoreCase = true) == true -> "WAV" to true
                        mime?.contains("opus", ignoreCase = true) == true -> "Opus" to false
                        mime?.contains("mp4a", ignoreCase = true) == true || mime?.contains("aac", ignoreCase = true) == true -> "AAC" to false
                        mime?.contains("mpeg", ignoreCase = true) == true || mime?.contains("mp3", ignoreCase = true) == true -> "MP3" to false
                        mime?.contains("vorbis", ignoreCase = true) == true -> "Vorbis" to false
                        else -> {
                            val ext = song?.filePath?.substringAfterLast('.', "")?.uppercase()
                            if (!ext.isNullOrBlank()) {
                                ext to (ext in listOf("FLAC", "ALAC", "WAV", "AIFF", "APE"))
                            } else {
                                (mime?.substringAfter("audio/")?.uppercase() ?: "AUDIO") to false
                            }
                        }
                    }

                    val bitDepth = when (pcmEncoding) {
                        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
                        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
                        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
                        else -> if (isLossless && sampleRate > 48000) 24 else if (isLossless) 16 else 0
                    }

                    val rateStr = when {
                        sampleRate >= 1000 && sampleRate % 1000 == 0 -> "${sampleRate / 1000} kHz"
                        sampleRate > 1000 -> "%.1f kHz".format(java.util.Locale.US, sampleRate / 1000f)
                        sampleRate > 0 -> "$sampleRate Hz"
                        else -> ""
                    }

                    val bitrateStr = if (bitrate > 0 && !isLossless) "${bitrate / 1000} kbps" else ""

                    val labelParts = mutableListOf<String>()
                    if (bitDepth > 0) labelParts.add("${bitDepth}-bit")
                    if (rateStr.isNotBlank()) labelParts.add(rateStr)
                    if (bitrateStr.isNotBlank()) labelParts.add(bitrateStr)
                    labelParts.add(codecName)

                    val isHiRes = isLossless && (sampleRate > 48000 || bitDepth > 16)
                    val badgeLabel = when {
                        isHiRes -> "Hi-Res Lossless"
                        isLossless -> "Lossless"
                        else -> codecName
                    }

                    return AudioTrackFormat(
                        label = labelParts.joinToString(" · "),
                        badgeLabel = badgeLabel,
                        codecName = codecName,
                        sampleRateHz = sampleRate,
                        bitDepth = bitDepth,
                        bitrateKbps = if (bitrate > 0) bitrate / 1000 else 0,
                        isLossless = isLossless,
                        isHiRes = isHiRes
                    )
                }
            }
        }
    }
    val ext = song?.filePath?.substringAfterLast('.', "")?.uppercase()
    if (!ext.isNullOrBlank()) {
        val isLossless = ext in listOf("FLAC", "ALAC", "WAV", "AIFF", "APE")
        return AudioTrackFormat(
            label = if (isLossless) "Lossless · $ext" else ext,
            badgeLabel = if (isLossless) "Lossless" else ext,
            codecName = ext,
            isLossless = isLossless,
            isHiRes = false
        )
    }
    return null
}

private fun extractLyrics(tracks: Tracks): String? {
    for (group in tracks.groups) {
        for (i in 0 until group.length) {
            val metadata = group.getTrackFormat(i).metadata ?: continue
            for (j in 0 until metadata.length()) {
                when (val entry = metadata.get(j)) {
                    is BinaryFrame -> if (entry.id == "USLT") parseUsltFrame(entry.data)?.let { return it }
                    // MP4 keeps lyrics in a ©lyr atom that Media3 reads as text.
                    is TextInformationFrame -> if (entry.id == "USLT") {
                        entry.values.joinToString("\n").trim().ifEmpty { null }?.let { return it }
                    }
                    is VorbisComment -> if (entry.key == "LYRICS" || entry.key == "UNSYNCEDLYRICS") {
                        return entry.value.trim().ifEmpty { null }
                    }
                }
            }
        }
    }
    return null
}

// 1-byte encoding, 3-byte language, null-terminated descriptor, then the lyrics.
internal fun parseUsltFrame(data: ByteArray): String? {
    if (data.size < 4) return null
    val charset = when (data[0].toInt()) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }
    val terminatorWidth = if (data[0].toInt() == 1 || data[0].toInt() == 2) 2 else 1
    var textStart = data.size
    var i = 4
    while (i + terminatorWidth <= data.size) {
        val atTerminator = data[i] == 0.toByte() && (terminatorWidth == 1 || data[i + 1] == 0.toByte())
        if (atTerminator) {
            textStart = i + terminatorWidth
            break
        }
        i += terminatorWidth
    }
    if (textStart >= data.size) return null
    return String(data, textStart, data.size - textStart, charset).trim().ifEmpty { null }
}

private val SIGNED_IN_SOURCES = setOf(MusicSource.Subsonic, MusicSource.Jellyfin, MusicSource.Computer)

internal fun Song.toMediaItem(context: Context? = null): MediaItem {
    val customCoverPath = context?.let {
        AlbumCoverRepository.getInstance(it).getCoverPath(album, artist, albumId)
    }
    // Every app that sees what's playing gets this address, so it carries no sign-in.
    val resolvedArtUri = when {
        customCoverPath != null -> Uri.fromFile(java.io.File(customCoverPath))
        artUri != null && source in SIGNED_IN_SOURCES -> RemoteAlbumArtLoader.withoutSignIn(artUri)
        artUri != null -> artUri
        source == MusicSource.Local -> contentUri
        else -> null
    }
    val extras = android.os.Bundle().apply {
        putString("mediaId", id)
    }
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(contentUri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setGenre(genres.firstOrNull())
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setArtworkUri(resolvedArtUri)
                .setDurationMs(durationMs.takeIf { it > 0L })
                .setExtras(extras)
                .build()
        )
        .build()
}

data class QueueRemoval(val song: Song, val queueIndex: Int, val originalIndex: Int, val queueGeneration: Int)

internal fun MediaItem.toSessionSong(): Song {
    val source = when {
        mediaId.startsWith("radio:") -> MusicSource.Radio
        mediaId.startsWith("subsonic:") -> MusicSource.Subsonic
        mediaId.startsWith("jellyfin:") -> MusicSource.Jellyfin
        else -> MusicSource.Local
    }
    return Song(
        id = mediaId,
        title = mediaMetadata.title?.toString().orEmpty(),
        artist = mediaMetadata.artist?.toString().orEmpty(),
        album = mediaMetadata.albumTitle?.toString().orEmpty(),
        albumId = "",
        durationMs = mediaMetadata.durationMs ?: 0L,
        contentUri = localConfiguration?.uri ?: Uri.EMPTY,
        source = source,
        artUri = mediaMetadata.artworkUri,
        genres = listOfNotNull(mediaMetadata.genre?.toString())
    )
}

internal suspend fun ListenableFuture<MediaController>.awaitController(context: Context): MediaController =
    suspendCancellableCoroutine { cont ->
        addListener({
            runCatching { get() }
                .onSuccess { controller -> if (cont.isActive) cont.resume(controller) }
                .onFailure { ex -> if (cont.isActive) cont.resumeWithException(ex) }
        }, ContextCompat.getMainExecutor(context))
        // Also closes a connection just made, which cancelling alone leaves open.
        cont.invokeOnCancellation { MediaController.releaseFuture(this) }
    }
