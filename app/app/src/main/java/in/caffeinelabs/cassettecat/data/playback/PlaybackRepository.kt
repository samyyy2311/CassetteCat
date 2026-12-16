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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val HISTORY_LIMIT = 50
private const val HISTORY_MIN_PLAYED_MS = 30_000L
private const val ROOM_SONG_END_MS = 1_500L

@UnstableApi
class PlaybackRepository(private val context: Context) {
    private val appPreferencesRepository = `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository(context)
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var controller: MediaController? = null
    private var replayGainVolume = 1f
    private var replayGainJob: Job? = null
    private var volumeLimitMultiplier = 1f
    private var currentQueue: List<Song> = emptyList()
    // Snapshot of the order playQueue() was called with, untouched by shuffle
    // or manual drag-reorder: what toggling shuffle off restores.
    private var originalQueue: List<Song> = emptyList()
    private var shuffleEnabled = false
    private val history = ArrayDeque<Song>()
    private var historyJob: Job? = null
    private var historyAccumulatedMs: Long = 0L
    private var historyActiveSinceMs: Long? = null
    private var historySong: Song? = null
    val skipTracker = SessionSkipTracker()
    var onQueueExhausted: (() -> Unit)? = null
    var onQueueLowWatermark: (() -> Unit)? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    // Counts queues replaced wholesale, so an undo can tell it's still the queue a song came from.
    var queueGeneration = 0
        private set
    private var tracksSongId: String? = null
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    suspend fun connect() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        controller = MediaController.Builder(context, token)
            .setConnectionHints(Bundle().apply { putBoolean(PlaybackService.QUEUE_OWNER_HINT, true) })
            .buildAsync().awaitController(context)
        // Tracks already reported before the app connected belong to the song playing now.
        tracksSongId = controller?.currentMediaItem?.mediaId
        controller?.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateState()
                if (isPlaying) resumeHistoryTracking() else pauseHistoryTracking()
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
                if (currentIndex != C.INDEX_UNSET && currentIndex >= currentQueue.size - 2) {
                    onQueueLowWatermark?.invoke()
                }
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    val c = controller
                    val currentIndex = c?.currentMediaItemIndex ?: C.INDEX_UNSET
                    when {
                        c != null && currentIndex != C.INDEX_UNSET && currentIndex < currentQueue.size - 1 -> {
                            c.seekTo(currentIndex + 1, 0L)
                            c.prepare()
                            c.play()
                        }
                        c != null && c.repeatMode == Player.REPEAT_MODE_ALL && currentQueue.isNotEmpty() -> {
                            if (shuffleEnabled && originalQueue.isNotEmpty()) {
                                val justPlayed = currentQueue.getOrNull(currentIndex)
                                val freshShuffle = SmartShuffle.reShuffleCycle(
                                    originalQueue = originalQueue,
                                    justPlayed = justPlayed,
                                    skippedIds = skipTracker.skippedSongIds()
                                )
                                currentQueue = freshShuffle
                                queueGeneration++
                                val mediaItems = freshShuffle.map { it.toMediaItem(context) }
                                c.setMediaItems(mediaItems, 0, 0L)
                                c.prepare()
                                c.play()
                            } else {
                                c.seekTo(0, 0L)
                                c.prepare()
                                c.play()
                            }
                        }
                        else -> onQueueExhausted?.invoke()
                    }
                }
                updateState()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = updateState()
            override fun onPlayerErrorChanged(error: PlaybackException?) = updateState()
            override fun onRepeatModeChanged(repeatMode: Int) = updateState()
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                applyShuffleMode(shuffleModeEnabled)
            }
            override fun onAudioSessionIdChanged(audioSessionId: Int) = updateState()
            // Lyrics become known only once container tags parse during load, not at transition time.
            override fun onTracksChanged(tracks: Tracks) {
                tracksSongId = controller?.currentMediaItem?.mediaId
                replayGainJob?.cancel()
                replayGainJob = repositoryScope.launch {
                    val prefs = appPreferencesRepository.preferences.first()
                    replayGainVolume = extractReplayGain(tracks).volumeMultiplier(prefs.replayGainEnabled, prefs.replayGainPreAmpDb)
                    controller?.volume = replayGainVolume * volumeLimitMultiplier
                    updateState()
                }
            }
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                updateState()
                // Posted, because the app's own edits reach this before they update the queue kept here.
                repositoryScope.launch { followPlayerQueue() }
            }
        })
        repositoryScope.launch {
            appPreferencesRepository.preferences.collect { prefs ->
                // Squared, because loudness follows the level in decibels: a straight 50% sounds only a little
                // quieter, while this turns 50% down by about 12 dB.
                volumeLimitMultiplier = prefs.volumeLimit
                controller?.volume = replayGainVolume * volumeLimitMultiplier
            }
        }
        updateState()
    }

    // Offloads MediaItem mapping off the caller's thread (was a visible stall for large
    // libraries); controller calls stay on Main, which MediaController requires.
    suspend fun playQueue(
        songs: List<Song>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        startPositionMs: Long = 0L,
        playWhenReady: Boolean = true
    ) {
        if (songs.isEmpty()) return
        originalQueue = songs

        val (finalQueue, targetIndex) = if (shuffle) {
            SmartShuffle.shuffleAll(
                songs = songs,
                startIndex = if (startIndex in songs.indices) startIndex else null,
                recentHistory = history.toList(),
                skippedIds = skipTracker.skippedSongIds()
            )
        } else {
            songs to startIndex.coerceIn(0, songs.size - 1)
        }

        val generation = ++queueGeneration
        shuffleEnabled = shuffle
        resetHistoryTracking(finalQueue.getOrNull(targetIndex))
        val mediaItems = withContext(Dispatchers.Default) { finalQueue.map { it.toMediaItem(context) } }
        // A queue started while these were mapped replaces this one.
        if (generation != queueGeneration) return
        currentQueue = finalQueue
        // Again once in place, so nothing read from the queue it replaces while these were mapped counts as this one.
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

    // Play pressed on the notification or headphones after the app was closed starts the service with the saved queue on
    // its own. The app then has to take that queue on, or it shows no song and its controls act on a queue it doesn't have.
    // Stations, and songs the library no longer has, are taken on as the session describes them.
    fun adoptSessionQueue(songsById: Map<String, Song>): Boolean {
        val c = controller ?: return false
        if (currentQueue.isNotEmpty() || c.mediaItemCount == 0) return false
        val songs = (0 until c.mediaItemCount).map { index ->
            val item = c.getMediaItemAt(index)
            songsById[item.mediaId] ?: item.toSessionSong()
        }
        currentQueue = songs
        // Shuffled by the service while the app was closed, the queue's earlier order is what shuffle off goes back to.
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
        originalQueue = songs
        val mediaItems = withContext(Dispatchers.Default) { songs.map { it.toMediaItem(context) } }
        if (generation != queueGeneration) return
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
        // The address too, as the same song comes from a new one in another room.
        val sameQueue = currentQueue.map { it.id to it.contentUri } == songs.map { it.id to it.contentUri }
        // The host sets the pace, so the guest's own speed setting can't pull it out of step.
        val baseSpeed = hostSpeed ?: currentSpeed
        var catchUp = 0f
        if (!sameQueue) {
            val generation = ++queueGeneration
            originalQueue = songs
            shuffleEnabled = false
            val mediaItems = withContext(Dispatchers.Default) { songs.map { it.toMediaItem(context) } }
            if (generation != queueGeneration) return
            currentQueue = songs
            queueGeneration++
            val prepareStartedAtMs = SystemClock.elapsedRealtime()
            c.setMediaItems(mediaItems, 0, positionMs.coerceAtLeast(0L))
            c.prepare()
            if (isPlaying) correctPositionOnceReady(c, positionMs, prepareStartedAtMs, baseSpeed)
        } else if (c.currentMediaItemIndex != 0) {
            // A guest slightly ahead reaches the next song first, and the host is about to follow it there.
            if (positionMs < songs.first().durationMs - ROOM_SONG_END_MS) c.seekTo(0, positionMs.coerceAtLeast(0L))
        } else {
            // Small gaps close with a slight speed change, since a seek is audible and puts the guest behind again.
            val adjustment = roomCatchUp(c.currentPosition - positionMs, isPlaying)
            if (adjustment == null) c.seekTo(positionMs.coerceAtLeast(0L)) else catchUp = adjustment
            // A song that failed, such as when the Wi-Fi dropped, only plays again once it's prepared again.
            if (c.playerError != null) c.prepare()
        }
        c.playbackParameters = androidx.media3.common.PlaybackParameters(baseSpeed + catchUp, currentPitch)
        if (isPlaying) c.play() else c.pause()
        updateState()
    }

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

    // Unlike pausing, stopping closes the open stream, so playing again has to reconnect and pass the blackout check.
    fun stop() {
        controller?.stop()
    }

    // Checks the controller itself, which knows of a play just asked for, so a second play never pauses.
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

    // Prevents an in-flight replay-gain recalculation (from a track change racing
    // a sleep-timer fade) from clobbering the fade with a jump in volume.
    fun toggleShuffle() {
        val next = !shuffleEnabled
        controller?.shuffleModeEnabled = next
        applyShuffleMode(next)
    }

    // Every controller changes this session state; applying it here keeps the actual queue shared.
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

    // Translates upNext-list positions (what QueueList displays/drags) to absolute queue
    // indices, so the UI never needs to know where "current" sits in the full queue.
    fun moveInUpNext(fromIndexInUpNext: Int, toIndexInUpNext: Int) {
        val c = controller ?: return
        val currentIndex = c.currentMediaItemIndex
        if (currentIndex == C.INDEX_UNSET) return
        val from = currentIndex + 1 + fromIndexInUpNext
        val to = currentIndex + 1 + toIndexInUpNext
        if (from !in currentQueue.indices || to !in currentQueue.indices || from == to) return
        c.moveMediaItem(from, to)
        currentQueue = currentQueue.toMutableList().apply { add(to, removeAt(from)) }
        updateState()
    }

    /** Returns whether [songs] went into the queue; there's none to add to while nothing is loaded. */
    fun addToUpNext(songs: List<Song>): Boolean {
        if (songs.isEmpty()) return false
        val c = controller ?: return false
        val currentIndex = c.currentMediaItemIndex
        if (currentIndex == C.INDEX_UNSET || currentQueue.isEmpty()) return false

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

    /** Returns whether [songs] went into the queue; there's none to add to while nothing is loaded. */
    fun addToEndOfQueue(songs: List<Song>): Boolean {
        if (songs.isEmpty()) return false
        val c = controller ?: return false
        if (c.currentMediaItemIndex == C.INDEX_UNSET || currentQueue.isEmpty()) return false

        c.addMediaItems(songs.map { it.toMediaItem(context) })
        currentQueue = currentQueue + songs
        originalQueue = originalQueue + songs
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
        // Only this copy goes, so a song queued twice keeps its other copy in the unshuffled order.
        if (originalIndex >= 0) originalQueue = originalQueue.toMutableList().apply { removeAt(originalIndex) }
        updateState()
        return removal
    }

    fun restoreToUpNext(removal: QueueRemoval) {
        // A queue started since then is a different queue, and the song doesn't belong in it.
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

    // Seeks straight to the song's timeline index by id (source-prefixed, unique);
    // shuffle only changes traversal order, not each item's index.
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

    // The song shown is looked up by its place in the queue kept here, so a queue changed from outside the app (the
    // system's media controls, a car, a watch) would show the wrong song at every place until the app restarted.
    private fun followPlayerQueue() {
        val c = controller ?: return
        // An empty queue here is one the app hasn't taken on yet, which adoptSessionQueue does with the library's songs.
        if (currentQueue.isEmpty()) return
        val items = (0 until c.mediaItemCount).map(c::getMediaItemAt)
        if (items.map { it.mediaId } == currentQueue.map { it.id }) return
        val known = (currentQueue + originalQueue + history).associateBy { it.id }
        val songs = items.map { known[it.mediaId] ?: it.toSessionSong() }
        if (songs.map { it.id }.sorted() != originalQueue.map { it.id }.sorted()) originalQueue = songs
        currentQueue = songs
        updateState()
    }

    // currentQueue stays in lockstep with the real timeline via every reorder function
    // (playQueue, toggleShuffle, moveInUpNext) and followPlayerQueue, so a plain slice is correct here.
    private fun updateState() {
        val c = controller ?: return
        val index = c.currentMediaItemIndex
        val song = currentQueue.getOrNull(index)
        // Just after a song change the player still reports the previous file's tracks, tags included.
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
            // A file the player can't open never reports tracks, so its error counts as having looked.
            // An idle player isn't opening the file, after an error or with a restored queue not yet played, so
            // no tags are coming.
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
                    // MP4 files keep lyrics in a ©lyr atom that Media3 reads as text.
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

// ID3v2 USLT payload: 1-byte encoding, 3-byte language code, null-terminated
// descriptor (ignored), then lyrics text to the end of the frame.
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
    // Every app that can see what's playing is sent this address, so a server's or computer's sign-in stays out of it.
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

// Bridges Guava's ListenableFuture to a suspend call without a Guava/coroutines-guava
// dependency; ContextCompat.getMainExecutor is already available via androidx-core-ktx.
internal suspend fun ListenableFuture<MediaController>.awaitController(context: Context): MediaController =
    suspendCancellableCoroutine { cont ->
        addListener({
            runCatching { get() }
                .onSuccess { controller -> if (cont.isActive) cont.resume(controller) }
                .onFailure { ex -> if (cont.isActive) cont.resumeWithException(ex) }
        }, ContextCompat.getMainExecutor(context))
        // Also closes a connection that was just made, which cancelling alone leaves open.
        cont.invokeOnCancellation { MediaController.releaseFuture(this) }
    }
