@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class)

package `in`.caffeinelabs.cassettecat.data.playback

import `in`.caffeinelabs.cassettecat.data.library.local.LocalLibraryRepository
import `in`.caffeinelabs.cassettecat.data.device.PhoneCheckIns
import androidx.media3.session.SessionError
import android.annotation.SuppressLint
import android.util.Log
import `in`.caffeinelabs.cassettecat.data.library.decodeLocalArtwork
import `in`.caffeinelabs.cassettecat.data.radio.RadioFavoritesRepository
import `in`.caffeinelabs.cassettecat.data.radio.RadioStation
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleManager
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinLibraryRepository
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicLibraryRepository
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.service.quicksettings.TileService
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import androidx.core.graphics.scale
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.Timeline
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import `in`.caffeinelabs.cassettecat.MainActivity
import `in`.caffeinelabs.cassettecat.R
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.device.DesktopSessionPlayer
import `in`.caffeinelabs.cassettecat.data.device.FlipDetector
import `in`.caffeinelabs.cassettecat.data.device.ProximityWaveDetector
import `in`.caffeinelabs.cassettecat.data.device.ShakeDetector
import `in`.caffeinelabs.cassettecat.data.download.DownloadCache
import `in`.caffeinelabs.cassettecat.data.download.StreamCacheKeyFactory
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.SongMetadataOverridesRepository
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.ui.widget.CassetteWidgetProvider
import `in`.caffeinelabs.cassettecat.ui.widget.PlaybackTileService
import `in`.caffeinelabs.cassettecat.data.streaming.blackoutActive
import `in`.caffeinelabs.cassettecat.data.streaming.decodeSampledBitmap
import `in`.caffeinelabs.cassettecat.data.streaming.ServerAddresses
import `in`.caffeinelabs.cassettecat.data.streaming.StreamQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet
import androidx.media3.common.PlaybackException
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol

@UnstableApi
class PlaybackService : MediaLibraryService() {
    private var mediaSession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val scrobbleManager by lazy { ScrobbleManager(this, serviceScope) }
    private lateinit var favoritesRepository: FavoritesRepository
    private lateinit var libraryTree: MediaLibraryTree
    private var currentFavoriteIds: Set<String> = emptySet()
    private val radioFavoritesRepository by lazy { RadioFavoritesRepository(this) }
    private val streamingLibraries by lazy {
        val servers = StreamingServerRepository(this)
        val credentials = CredentialStore(this)
        mapOf(
            "subsonic:" to SubsonicLibraryRepository(servers, credentials),
            "jellyfin:" to JellyfinLibraryRepository(servers, credentials)
        )
    }
    private var shakeDetector: ShakeDetector? = null
    private var flipDetector: FlipDetector? = null
    private var proximityWaveDetector: ProximityWaveDetector? = null
    private var isShakeToSkipEnabled: Boolean = false
    private var isFlipToPauseEnabled: Boolean = false
    private var isProximityWaveSkipEnabled: Boolean = false
    private var isPauseOnDisconnectEnabled: Boolean = true
    private var isPauseForOtherAppsEnabled: Boolean = true
    private var isListeningStatsEnabled: Boolean = true
    private var keepPlayingWhenClosed: Boolean = false
    private val listenTracker = ListenTracker(
        onStarted = { scrobbleManager.onTrackStarted(it) },
        onScrobble = { song, startedAtMs -> scrobbleManager.onTrackPlayed(song, startedAtMs) },
        onFinished = { listen ->
            if (isListeningStatsEnabled) {
                ListeningStatsRepository(this).record(listen)
                DesktopRemoteRepository.getInstance(this).queueListen(listen)
            }
        }
    )
    private var listeningJob: Job? = null
    // When the time heard was last counted up to, or null while nothing plays.
    private var heardUntilMs: Long? = null
    private var pausedForCall = false
    private var inCall = false
    private var stopWatchingCalls: () -> Unit = {}
    // Without audio focus Android doesn't tell the player about other sounds, so it watches what is playing instead.
    private val otherSounds = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            updateDucking(configs)
            // Music often moves to a new output a moment after the device appears, and is reported here once it has.
            useCurrentOutput()
        }
    }
    private var wasPausedByFlip: Boolean = false
    private var flipTimeoutJob: Job? = null
    private var isHapticFeedbackEnabled: Boolean = true
    private var lastShakeSkipTime: Long = 0L
    private var lastWaveSkipTime: Long = 0L
    private var sequentialNavigationPlayer: SequentialNavigationPlayer? = null
    private val queueOwners = mutableSetOf<MediaSession.ControllerInfo>()
    private var autoplayJob: Job? = null
    private var songVolume: (Tracks) -> Float = { 1f }
    private var desktopSession: MediaSession? = null

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // The player fades out before it pauses and puts its volume back only once paused.
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isPauseOnDisconnectEnabled) {
                // Unplugged during a call, the music would otherwise resume through the speaker when it ends.
                pausedForCall = false
                mediaSession?.player?.pause()
            }
        }
    }

    // Android sends ACTION_AUDIO_BECOMING_NOISY only while some app holds audio focus, which this one doesn't with Pause
    // for Other Apps off, so the headphones going away are watched for as well.
    private val headphonesRemoved = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (!isPauseOnDisconnectEnabled || removed.none { it.isSink && it.type in HEADPHONE_OUTPUTS }) return
            // During a call the earbuds may carry only the call, which still counts as them being there.
            val left = getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            if (left.any { it.type in HEADPHONE_OUTPUTS || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }) return
            // Unplugged during a call, the music would otherwise resume through the speaker when it ends.
            pausedForCall = false
            mediaSession?.player?.takeIf { it.playWhenReady }?.pause()
        }
    }

    // Registering reports every output already there as added, so this also picks the first one.
    private val outputChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = useCurrentOutput()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = useCurrentOutput()
    }

    // The output last asked for. It's cleared if saving fails, so the next change of outputs tries again.
    private var requestedOutput: String? = null

    private fun useCurrentOutput() {
        val audioManager = getSystemService(AudioManager::class.java)
        val output = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            audioManager.getAudioDevicesForAttributes(MUSIC_ATTRIBUTES.audioAttributesV21.audioAttributes).firstOrNull()
        } else {
            // Before Android 13 there's no asking where music plays, so with more than one pair of headphones
            // connected the output is left as it was rather than guessed.
            val headphones = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type in HEADPHONE_OUTPUTS }
            if (headphones.size > 1) return
            headphones.singleOrNull()
        }
        val key = when {
            output == null || output.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
            // A Bluetooth device's address tells apart two of the same model; wired headphones have none.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && output.address.isNotBlank() -> "${output.type}:${output.address}"
            else -> "${output.type}:${output.productName}"
        }
        if (key == requestedOutput) return
        requestedOutput = key
        serviceScope.launch {
            val saved = runCatching { EqualizerSettingsRepository(this@PlaybackService).useOutput(key) }.isSuccess
            if (!saved && requestedOutput == key) requestedOutput = null
        }
    }

    // The phone's own effects follow the player's audio session here, so they're on however playback started, even
    // from the widget with the app closed.
    private fun attachEffects(sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return
        serviceScope.launch {
            val levels = EqualizerSettingsRepository(this@PlaybackService).levels.first()
            EqualizerController.attach(sessionId, levels.bassBoostStrength > 0, levels.virtualizerStrength > 0, levels.loudnessNormalization)
            applyEffects(levels)
        }
    }

    private fun applyEffects(levels: EqualizerLevels) {
        EqualizerController.setMasterEnabled(levels.enabled)
        EqualizerController.setBassBoostStrength(levels.bassBoostStrength)
        EqualizerController.setVirtualizerStrength(levels.virtualizerStrength)
        EqualizerController.setLoudnessNormalization(levels.loudnessNormalization)
    }

    override fun onCreate() {
        super.onCreate()
        CassetteWidgetProvider.onWidgetsAdded = { mediaSession?.player?.let(::syncWidgetState) }
        favoritesRepository = FavoritesRepository(this)
        libraryTree = MediaLibraryTree(this)

        val directFactory = streamingDataSourceFactory(this)
        // What the cache holds is the original, so a read that runs past what's cached carries on from the original
        // too, whatever the connection has changed to meanwhile, rather than from a lower quality.
        val originalFactory = ResolvingDataSource.Factory(DefaultDataSource.Factory(this)) { spec ->
            if (spec.uri.scheme != "http" && spec.uri.scheme != "https") return@Factory spec
            if (blackoutActive) throw IOException("Blackout mode is on")
            val url = spec.uri.toString()
            val rewritten = ServerAddresses.rewrite(url)
            if (rewritten == url) spec else spec.withUri(Uri.parse(rewritten))
        }
        // Read-only: DownloadManager is the only intended writer to this cache; a concurrent
        // write from playback stalls the download instead of erroring.
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(DownloadCache.get(this))
            .setCacheKeyFactory(StreamCacheKeyFactory)
            .setUpstreamDataSourceFactory(originalFactory)
            .setCacheWriteDataSinkFactory(null)
        val downloads = DownloadCache.get(this)
        val routedFactory = DataSource.Factory {
            // A download part-way through may be at another quality than the stream, so only a whole one stands in for it.
            StreamOnlyCacheDataSource(cacheDataSourceFactory.createDataSource(), directFactory.createDataSource()) { spec ->
                StreamCacheKeyFactory.buildCacheKey(spec).let { key ->
                    val length = ContentMetadata.getContentLength(downloads.getContentMetadata(key))
                    length > 0 && downloads.isCached(key, 0, length)
                }
            }
        }

        val player = ExoPlayer.Builder(this, audioOnlyRenderersFactory(this))
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(routedFactory))
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                        DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                        1500,
                        DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
                    )
                    .build()
            )
            .setAudioAttributes(MUSIC_ATTRIBUTES, true)
            .setHandleAudioBecomingNoisy(false)
            // Keeps Wi-Fi awake while the screen is off, for streams and for check-ins with a paired computer.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // Otherwise its position can be 300 ms old, which puts phones in a Listening Room and lyrics out of step.
            .experimentalSetDynamicSchedulingEnabled(false)
            .build()
        val navigationPlayer = SequentialNavigationPlayer(player, serviceScope)
        sequentialNavigationPlayer = navigationPlayer
        attachEffects(player.audioSessionId)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) = attachEffects(audioSessionId)
        })

        registerReceiver(becomingNoisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(headphonesRemoved, Handler(Looper.getMainLooper()))
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(outputChanged, Handler(Looper.getMainLooper()))
        watchCalls()
        getSystemService(AudioManager::class.java).registerAudioPlaybackCallback(otherSounds, Handler(Looper.getMainLooper()))
        navigationPlayer.addListener(object : Player.Listener {
            // Music started again during a call is no longer the call's to resume, so a later pause stays paused.
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) pausedForCall = false
            }
        })

        shakeDetector = ShakeDetector(this) {
            serviceScope.launch(Dispatchers.Main) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastShakeSkipTime < 1000L) return@launch
                lastShakeSkipTime = now

                val p = mediaSession?.player
                if (p != null && (p.isPlaying || p.playWhenReady)) {
                    if (isHapticFeedbackEnabled) {
                        triggerShakeHaptic()
                    }
                    p.seekToNextMediaItem()
                    p.play()
                }
            }
        }

        proximityWaveDetector = ProximityWaveDetector(this) {
            serviceScope.launch(Dispatchers.Main) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastWaveSkipTime < 1500L) return@launch
                lastWaveSkipTime = now

                val p = mediaSession?.player
                if (p != null && (p.isPlaying || p.playWhenReady)) {
                    if (isHapticFeedbackEnabled) {
                        triggerShakeHaptic()
                    }
                    p.seekToNextMediaItem()
                    p.play()
                }
            }
        }

        flipDetector = FlipDetector(
            context = this,
            onFlipDown = {
                serviceScope.launch(Dispatchers.Main) {
                    val p = mediaSession?.player
                    if (p != null && (p.isPlaying || p.playWhenReady)) {
                        wasPausedByFlip = true
                        if (isHapticFeedbackEnabled) {
                            triggerShakeHaptic()
                        }
                        p.pause()
                        scheduleFlipTimeout()
                    }
                }
            },
            onFlipUp = {
                serviceScope.launch(Dispatchers.Main) {
                    cancelFlipTimeout()
                    val p = mediaSession?.player
                    if (p != null && wasPausedByFlip && !p.isPlaying) {
                        wasPausedByFlip = false
                        if (isHapticFeedbackEnabled) {
                            triggerShakeHaptic()
                        }
                        p.play()
                    }
                }
            }
        )

        // Android 10's AAC decoder gives up partway through some files, and the player then flickers between playing
        // and buffering for ever. Preparing again gives it a fresh decoder, and it pauses if that doesn't get it past there.
        player.addListener(object : Player.Listener {
            private var stuckAtMs = C.TIME_UNSET
            private var times = 0

            override fun onPlaybackStateChanged(playbackState: Int) {
                val songIsLoaded = player.duration != C.TIME_UNSET && player.totalBufferedDuration > 2_000
                if (playbackState != Player.STATE_BUFFERING || !songIsLoaded) return
                if (player.currentPosition != stuckAtMs) times = 0
                stuckAtMs = player.currentPosition
                when (++times) {
                    3 -> {
                        player.stop()
                        player.prepare()
                    }
                    8 -> player.pause()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                times = 0
            }

            // Going back to the same place again and again isn't the decoder giving up.
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) times = 0
            }
        })

        // A song from a server that's offline, and not downloaded, can't load, so the next song plays instead. It stops
        // once every song in the queue has been tried, rather than going round for ever.
        player.addListener(object : Player.Listener {
            private var skipped = 0
            // Where the app last skipped to itself. The player tells listeners of that move only after this one
            // returns, so it's told apart by where it went rather than by a flag set around the call.
            private var skippedTo = C.INDEX_UNSET

            private fun fromOfflineServer(): Boolean {
                val id = player.currentMediaItem?.mediaId.orEmpty()
                val offline = ServerAddresses.offline.value
                return (id.startsWith("subsonic:") && StreamingProtocol.SUBSONIC in offline) ||
                    (id.startsWith("jellyfin:") && StreamingProtocol.JELLYFIN in offline)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!fromOfflineServer() || !player.hasNextMediaItem() || ++skipped >= player.mediaItemCount) return
                player.seekToNextMediaItem()
                skippedTo = player.currentMediaItemIndex
                player.prepare()
                player.play()
            }

            // A song that played through, or one picked by hand, starts the count again; the app's own skips don't, or
            // with repeat-all it would go round the queue for ever.
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val skippedHere = reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && player.currentMediaItemIndex == skippedTo
                skippedTo = C.INDEX_UNSET
                if (!skippedHere) skipped = 0
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) skipped = 0
            }
        })

        navigationPlayer.addListener(object : Player.Listener {
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                updateNotificationLayout(navigationPlayer)
                syncWidgetState(navigationPlayer)
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                updateNotificationLayout(navigationPlayer)
                syncWidgetState(navigationPlayer)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncWidgetState(navigationPlayer)
                updateNotificationLayout(navigationPlayer)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                syncWidgetState(navigationPlayer)
                val shouldListen = isPlaying || player.playWhenReady
                if (shouldListen) {
                    wasPausedByFlip = false
                    if (isShakeToSkipEnabled) shakeDetector?.start()
                    if (isFlipToPauseEnabled) flipDetector?.start()
                    if (isProximityWaveSkipEnabled) proximityWaveDetector?.start()
                } else {
                    if (isShakeToSkipEnabled) shakeDetector?.stop()
                    if (isProximityWaveSkipEnabled) proximityWaveDetector?.stop()
                    if (!wasPausedByFlip && isFlipToPauseEnabled) flipDetector?.stop()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncWidgetState(navigationPlayer)
            }
        })

        navigationPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                followListening(navigationPlayer)
                if (isPlaying) autoplayWhileAppClosed(navigationPlayer) else saveQueueWhileAppClosed(navigationPlayer)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                advanceListen(navigationPlayer)
                saveQueueWhileAppClosed(navigationPlayer)
                autoplayWhileAppClosed(navigationPlayer)
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                // Shuffling or changing what's next while paused changes neither the song nor whether it plays.
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) saveQueueWhileAppClosed(navigationPlayer)
            }
        })

        SleepTimer.attach(navigationPlayer, navigationPlayer::fadeForSleep) { player.pauseAtEndOfMediaItems = it }

        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                navigationPlayer.volume = songVolume(tracks)
            }
        })

        val appPreferencesRepository = AppPreferencesRepository(this)

        serviceScope.launch {
            combine(favoritesRepository.favoriteIds, radioFavoritesRepository.favoriteStations) { ids, stations ->
                ids.filterNot { it.startsWith("radio:") }.toSet() + stations.map { "radio:${it.uuid}" }
            }.collect { ids ->
                currentFavoriteIds = ids
                mediaSession?.player?.let { p ->
                    updateNotificationLayout(p)
                    syncWidgetState(p)
                }
            }
        }

        serviceScope.launch {
            `in`.caffeinelabs.cassettecat.data.library.AlbumCoverRepository.getInstance(this@PlaybackService).albumCovers.collect {
                mediaSession?.player?.let { p -> syncWidgetState(p) }
            }
        }

        serviceScope.launch {
            EqualizerSettingsRepository(this@PlaybackService).levels.collect { levels ->
                EqualizerEngine.curve = levels.curve()
                // Switching output brings that output's settings for the phone's own effects too, not just the bands.
                applyEffects(levels)
            }
        }

        serviceScope.launch {
            appPreferencesRepository.preferences.collect { prefs ->
                isPauseOnDisconnectEnabled = prefs.pauseOnHeadphoneDisconnect
                isListeningStatsEnabled = prefs.listeningStatsEnabled
                keepPlayingWhenClosed = prefs.keepPlayingWhenClosed
                isPauseForOtherAppsEnabled = prefs.pauseForOtherApps
                player.setAudioAttributes(MUSIC_ATTRIBUTES, prefs.pauseForOtherApps)
                // Dropping audio focus mid-call lifts the player's own call pause, so the call takes it over.
                if (inCall) onCallChanged(true)
                updateDucking(getSystemService(AudioManager::class.java).activePlaybackConfigurations)
                player.skipSilenceEnabled = prefs.skipSilence
                sequentialNavigationPlayer?.autoplayEnabled = prefs.autoplayEnabled
                songVolume = { tracks ->
                    extractReplayGain(tracks).volumeMultiplier(prefs.replayGainEnabled, prefs.replayGainPreAmpDb) * prefs.volumeLimit
                }
                sequentialNavigationPlayer?.volume = songVolume(player.currentTracks)
                sequentialNavigationPlayer?.crossfadeMs = prefs.crossfadeSeconds * 1000L
                val maxChannels = if (prefs.monoAudio) 1 else Int.MAX_VALUE
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setMaxAudioChannelCount(maxChannels)
                    .build()

                isShakeToSkipEnabled = prefs.shakeToSkipEnabled
                isFlipToPauseEnabled = prefs.flipToPauseEnabled
                isProximityWaveSkipEnabled = prefs.proximityWaveSkipEnabled
                isHapticFeedbackEnabled = prefs.hapticFeedbackEnabled
                shakeDetector?.setSensitivity(prefs.shakeSensitivity)
                if (isShakeToSkipEnabled && player.isPlaying) {
                    shakeDetector?.start()
                } else {
                    shakeDetector?.stop()
                }
                if (isProximityWaveSkipEnabled && player.isPlaying) {
                    proximityWaveDetector?.start()
                } else {
                    proximityWaveDetector?.stop()
                }
                if (isFlipToPauseEnabled && (player.isPlaying || wasPausedByFlip)) {
                    flipDetector?.start()
                } else {
                    flipDetector?.stop()
                }
            }
        }

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bitmapLoader = MediaBitmapLoader(this, serviceScope)
        mediaSession = MediaLibrarySession.Builder(this, navigationPlayer, CustomMediaLibrarySessionCallback())
            .setSessionActivity(sessionActivity)
            .setCustomLayout(buildCustomLayout(navigationPlayer, false, false))
            .setBitmapLoader(bitmapLoader)
            .build()
        navigationPlayer.onUnshuffledOrder = { ids ->
            mediaSession?.setSessionExtras(Bundle().apply { putStringArrayList(UNSHUFFLED_ORDER, ArrayList(ids)) })
        }

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelName(R.string.app_name)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_notification_small)
        setMediaNotificationProvider(notificationProvider)
        serviceScope.launch { presentControlledDesktop(sessionActivity, bitmapLoader) }
        val checkIns = PhoneCheckIns(this, navigationPlayer, SongMetadataOverridesRepository.getInstance(this)::applyTo) {
            listOf(LocalLibraryRepository(this)) + streamingLibraries.values
        }
        serviceScope.launch { checkIns.run() }
    }

    // While this phone controls the computer, the computer takes the phone's place in the notification, lock screen
    // and volume keys. The phone's session stays as it is, so the app's own controller keeps working.
    private suspend fun presentControlledDesktop(sessionActivity: PendingIntent, bitmapLoader: BitmapLoader) {
        val desktop = DesktopRemoteRepository.getInstance(this)
        desktop.state.map { it.controlling }.distinctUntilChanged().collectLatest { controlling ->
            if (!controlling) return@collectLatest
            val commands = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
            val player = DesktopSessionPlayer(this, desktop) { commands.tryEmit(Unit) }
            // Nothing plays on the phone meanwhile, so some phones (Motorola's freezer) suspend the app once it locks.
            val wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CassetteCat:desktopRemote")
                .apply { setReferenceCounted(false) }
            val session = MediaSession.Builder(this, player)
                .setId(DESKTOP_SESSION_ID)
                .setSessionActivity(sessionActivity)
                .setBitmapLoader(bitmapLoader)
                .build()
            desktopSession = session
            addSession(session)
            try {
                coroutineScope {
                    launch { player.follow() }
                    // Polling stops once the computer has been paused a while; a command from the notification restarts it.
                    commands.onStart { emit(Unit) }.collectLatest {
                        desktop.startPolling()
                        try {
                            do {
                                wakeLock.acquire(DESKTOP_IDLE_POLL_MS + WAKE_LOCK_MARGIN_MS)
                                delay(DESKTOP_IDLE_POLL_MS)
                            } while (desktop.status.value?.isPlaying == true)
                        } finally {
                            desktop.stopPolling()
                            if (wakeLock.isHeld) wakeLock.release()
                        }
                    }
                }
            } finally {
                desktopSession = null
                removeSession(session)
                session.release()
                player.release()
                mediaSession?.player?.let(::updateNotificationLayout)
            }
        }
    }

    // Without audio focus the player isn't paused for calls, so that is done here.
    private fun watchCalls() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val audioManager = getSystemService(AudioManager::class.java)
            val listener = AudioManager.OnModeChangedListener { onCallChanged(it != AudioManager.MODE_NORMAL) }
            audioManager.addOnModeChangedListener(mainExecutor, listener)
            stopWatchingCalls = { audioManager.removeOnModeChangedListener(listener) }
        } else {
            val telephony = getSystemService(TelephonyManager::class.java)
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) =
                    onCallChanged(state != TelephonyManager.CALL_STATE_IDLE)
            }
            @Suppress("DEPRECATION")
            telephony.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            @Suppress("DEPRECATION")
            stopWatchingCalls = { telephony.listen(listener, PhoneStateListener.LISTEN_NONE) }
        }
    }

    private fun updateDucking(configs: List<AudioPlaybackConfiguration>) {
        sequentialNavigationPlayer?.duck(!isPauseForOtherAppsEnabled && configs.any { it.audioAttributes.usage in DUCK_FOR })
    }

    private fun onCallChanged(inCall: Boolean) {
        this.inCall = inCall
        val p = mediaSession?.player ?: return
        // playWhenReady rather than isPlaying, so a stream still buffering doesn't start during the call.
        if (inCall && !isPauseForOtherAppsEnabled && p.playWhenReady) {
            pausedForCall = true
            p.pause()
        } else if (!inCall && pausedForCall) {
            pausedForCall = false
            p.play()
        }
    }

    private fun followListening(player: Player) {
        listeningJob?.cancel()
        advanceListen(player)
        if (!player.isPlaying) return
        listeningJob = serviceScope.launch {
            var seconds = 0
            while (true) {
                delay(1_000)
                advanceListen(player)
                if (++seconds % QUEUE_SAVE_SECONDS == 0) saveQueueWhileAppClosed(player)
            }
        }
    }

    private fun advanceListen(player: Player) {
        val now = SystemClock.elapsedRealtime()
        val heardMs = heardUntilMs?.let { now - it } ?: 0L
        val playing = player.isPlaying
        heardUntilMs = now.takeIf { playing }
        // A song only loaded, such as a queue restored at launch, hasn't been listened to.
        if (!playing && heardMs == 0L) return
        val song = player.currentMediaItem?.takeUnless { it.mediaId.startsWith("radio:") }
            ?.let { SongMetadataOverridesRepository.getInstance(this).applyTo(it.toSessionSong()) }
        listenTracker.advance(song, player.currentPosition, player.duration, heardMs, System.currentTimeMillis(), playing)
    }

    // The app saves its own queue while it's open, with the history that only it keeps.
    private fun saveQueueWhileAppClosed(player: Player) {
        if (queueOwners.isNotEmpty() || player.mediaItemCount == 0) return
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        val index = player.currentMediaItemIndex
        // Radio keeps its own queue, so the saved music queue survives listening to a station.
        if (ids[index].startsWith("radio:")) return
        val positionMs = player.currentPosition
        serviceScope.launch { PlaybackStateRepository(this@PlaybackService).saveQueue(ids, index, positionMs) }
    }

    // The open app tops the queue up itself. With it closed, only the phone's own songs are picked from, the same ones
    // that can be resumed then.
    private fun autoplayWhileAppClosed(player: SequentialNavigationPlayer) {
        val current = player.currentMediaItem ?: return
        if (queueOwners.isNotEmpty() || !player.autoplayEnabled || player.repeatMode != Player.REPEAT_MODE_OFF) return
        if (player.hasNextMediaItem() || current.mediaId.startsWith("radio:") || autoplayJob?.isActive == true) return
        autoplayJob = serviceScope.launch {
            val queued = (0 until player.mediaItemCount).mapTo(mutableSetOf()) { player.getMediaItemAt(it).mediaId }
            val picks = runCatching { libraryTree.autoplayItems(current.toSessionSong(), queued) }.getOrDefault(emptyList())
            // The app was opened, or something else was queued, while these were picked.
            if (picks.isEmpty() || queueOwners.isNotEmpty() || player.currentMediaItem?.mediaId != current.mediaId || player.hasNextMediaItem()) return@launch
            val ended = player.playbackState == Player.STATE_ENDED
            player.addMediaItems(picks)
            if (ended && player.playWhenReady) player.seekToNextMediaItem()
        }
    }

    override fun onDestroy() {
        SleepTimer.detach()
        listenTracker.finish(System.currentTimeMillis())
        CassetteWidgetProvider.onWidgetsAdded = null
        cancelFlipTimeout()
        shakeDetector?.stop()
        flipDetector?.stop()
        proximityWaveDetector?.stop()
        runCatching { unregisterReceiver(becomingNoisyReceiver) }
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(headphonesRemoved)
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(outputChanged)
        stopWatchingCalls()
        getSystemService(AudioManager::class.java).unregisterAudioPlaybackCallback(otherSounds)
        serviceScope.cancel()
        EqualizerController.release()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    // Both sessions share one notification, which shows the computer while it is being controlled.
    override fun onUpdateNotificationAsync(session: MediaSession, startInForegroundRequired: Boolean): ListenableFuture<Void?> {
        if (desktopSession != null && session !== desktopSession) return Futures.immediateVoidFuture()
        return super.onUpdateNotificationAsync(session, startInForegroundRequired)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player != null &&
            carriesOnWhenClosed(keepPlayingWhenClosed, player.playWhenReady, player.playbackState, player.currentMediaItem?.mediaId)
        ) return
        autoplayJob?.cancel()
        // Stopping the player by hand let its notification come back for the stopped song after it was taken down.
        // The computer's session is taken out first, so closing the app doesn't pause the computer too.
        desktopSession?.let(::removeSession)
        pauseAllPlayersAndStopSelf()
    }

    private suspend fun savedQueue(): MediaSession.MediaItemsWithStartPosition? {
        val saved = PlaybackStateRepository(this).load() ?: return null
        val found = libraryTree.localSongItems(saved.queueSongIds)
        val (items, index) = resumableQueue(saved.queueSongIds, saved.currentIndex, found) ?: return null
        // The place belongs to the song it was saved on, so a song standing in for it starts from the beginning.
        val positionMs = if (saved.queueSongIds.getOrNull(saved.currentIndex) in found) saved.positionMs else 0L
        return MediaSession.MediaItemsWithStartPosition(items, index, positionMs)
    }

    private suspend fun toggleFavorite(player: Player) {
        val currentItem = player.currentMediaItem ?: return
        val currentMediaId = currentItem.mediaId
        val favorite = currentMediaId !in currentFavoriteIds
        if (currentMediaId.startsWith("radio:")) {
            if (favorite) radioFavoritesRepository.add(currentItem.toRadioStation())
            else radioFavoritesRepository.remove(currentMediaId.removePrefix("radio:"))
            return
        }
        val streamingLibrary = streamingLibraries.entries.firstOrNull { currentMediaId.startsWith(it.key) }?.value
        runCatching { streamingLibrary?.setFavorite(currentMediaId, favorite) }
            .onSuccess {
                favoritesRepository.setFavorite(currentMediaId, favorite)
                scrobbleManager.love(listOf(currentItem.toSessionSong()), favorite)
            }
            .onFailure { Log.w("PlaybackService", "Couldn't update the like on the server", it) }
            .getOrThrow()
    }

    private fun updateNotificationLayout(player: Player) {
        val currentMediaId = player.currentMediaItem?.mediaId
        val isFav = currentMediaId != null && currentMediaId in currentFavoriteIds
        mediaSession?.setCustomLayout(buildCustomLayout(player, isFav, player.shuffleModeEnabled))
    }

    private fun buildCustomLayout(
        player: Player,
        isFavorite: Boolean,
        isShuffle: Boolean = player.shuffleModeEnabled
    ): List<CommandButton> {
        val favoriteIconRes = if (isFavorite) {
            R.drawable.ic_notification_heart_filled
        } else {
            R.drawable.ic_notification_heart_outline
        }
        val favoriteButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(favoriteIconRes)
            .setSessionCommand(SessionCommand(ACTION_CUSTOM_FAVORITE, Bundle.EMPTY))
            .setDisplayName(getString(if (isFavorite) R.string.notification_unfavorite else R.string.notification_favorite))
            .build()

        val shuffleIconRes = if (isShuffle) {
            R.drawable.ic_notification_shuffle_on
        } else {
            R.drawable.ic_notification_shuffle_off
        }
        val shuffleButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(shuffleIconRes)
            .setSessionCommand(SessionCommand(ACTION_CUSTOM_SHUFFLE, Bundle.EMPTY))
            .setDisplayName(getString(if (isShuffle) R.string.notification_shuffle_on else R.string.notification_shuffle_off))
            .build()

        return listOf(favoriteButton, shuffleButton)
    }

    private inner class CustomMediaLibrarySessionCallback : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val availableSessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SessionCommand(ACTION_CUSTOM_FAVORITE, Bundle.EMPTY))
                .add(SessionCommand(ACTION_CUSTOM_SHUFFLE, Bundle.EMPTY))
                .build()
            val currentMediaId = session.player.currentMediaItem?.mediaId
            val isFav = currentMediaId != null && currentMediaId in currentFavoriteIds
            val result = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(availableSessionCommands)
            // Apps Android hides from this one, such as floating players working through notification access, count
            // as untrusted and may only read by default. They still need to play, pause, skip and seek, but not to
            // browse the library or change likes.
            if (!controller.isTrusted) {
                result.setAvailableSessionCommands(SessionCommands.Builder().add(SessionCommand(ACTION_CUSTOM_SHUFFLE, Bundle.EMPTY)).build())
                result.setAvailablePlayerCommands(
                    MediaSession.ConnectionResult.DEFAULT_UNTRUSTED_PLAYER_COMMANDS.buildUpon().addAll(
                        Player.COMMAND_PLAY_PAUSE,
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM
                    ).build()
                )
            }
            if (controller.connectionHints.getBoolean(QUEUE_OWNER_HINT)) {
                queueOwners += controller
                autoplayJob?.cancel()
                sequentialNavigationPlayer?.appOwnsQueue = true
            }
            return result
                .setCustomLayout(buildCustomLayout(session.player, isFav, session.player.shuffleModeEnabled))
                .build()
        }

        override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
            if (!queueOwners.remove(controller)) return
            sequentialNavigationPlayer?.appOwnsQueue = queueOwners.isNotEmpty()
            // The app may have been closed during the last song, before it added more.
            sequentialNavigationPlayer?.takeIf { it.playWhenReady }?.let(::autoplayWhileAppClosed)
        }

        // Android sends headset buttons to this app's session that matches whether the phone is playing audio,
        // which is this paused one while the computer plays. They are passed on to the computer meanwhile.
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent
        ): Boolean {
            val desktop = desktopSession?.player ?: return false
            val event = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
            val press: () -> Unit = when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK ->
                    { { if (desktop.playWhenReady) desktop.pause() else desktop.play() } }
                KeyEvent.KEYCODE_MEDIA_PLAY -> desktop::play
                KeyEvent.KEYCODE_MEDIA_PAUSE -> desktop::pause
                KeyEvent.KEYCODE_MEDIA_NEXT -> desktop::seekToNext
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> desktop::seekToPrevious
                else -> return false
            }
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) press()
            return true
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == ACTION_CUSTOM_FAVORITE) {
                // Answered once the like is saved, as with the app closed the widget's connection is all that keeps this running.
                val future = SettableFuture.create<SessionResult>()
                serviceScope.launch {
                    val saved = runCatching { toggleFavorite(session.player) }.isSuccess
                    future.set(SessionResult(if (saved) SessionResult.RESULT_SUCCESS else SessionError.ERROR_UNKNOWN))
                }
                return future
            }
            if (customCommand.customAction == ACTION_CUSTOM_SHUFFLE) {
                session.player.shuffleModeEnabled = !session.player.shuffleModeEnabled
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val player = mediaSession.player
            if (player.currentMediaItem != null) {
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(
                        (0 until player.mediaItemCount).map(player::getMediaItemAt),
                        player.currentMediaItemIndex,
                        player.currentPosition
                    )
                )
            }
            // Nothing is loaded when play is pressed on the widget, headphones or the system's media controls after
            // the app was closed, so pick up the queue the app saved.
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                runCatching { savedQueue() }
                    .onSuccess { queue ->
                        if (queue != null) future.set(queue)
                        else future.setException(IllegalStateException("No saved queue to resume"))
                    }
                    .onFailure { future.setException(it) }
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            val future = SettableFuture.create<List<MediaItem>>()
            serviceScope.launch {
                runCatching {
                    mediaItems.map { item ->
                        val searchQuery = item.requestMetadata.searchQuery
                        when {
                            item.localConfiguration != null -> item
                            !searchQuery.isNullOrBlank() -> libraryTree.search(searchQuery).firstOrNull() ?: item
                            else -> libraryTree.item(item.mediaId) ?: item
                        }
                    }
                }.onSuccess { future.set(it) }.onFailure { future.setException(it) }
            }
            return future
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(libraryTree.rootItem, params))

        @Suppress("WrongConstant")
        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch {
                runCatching { libraryTree.item(mediaId) }
                    .onSuccess { item ->
                        future.set(
                            if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                        )
                    }
                    .onFailure { future.setException(it) }
            }
            return future
        }

        @Suppress("WrongConstant")
        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                runCatching { libraryTree.children(parentId) }
                    .onSuccess { children ->
                        future.set(
                            if (children != null) {
                                val start = (page.toLong() * pageSize).coerceIn(0L, children.size.toLong()).toInt()
                                val end = (start.toLong() + pageSize).coerceIn(start.toLong(), children.size.toLong()).toInt()
                                LibraryResult.ofItemList(ImmutableList.copyOf(children.subList(start, end)), params)
                            } else {
                                LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                            }
                        )
                    }
                    .onFailure { future.setException(it) }
            }
            return future
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val future = SettableFuture.create<LibraryResult<Void>>()
            serviceScope.launch {
                runCatching { libraryTree.search(query) }
                    .onSuccess { results ->
                        session.notifySearchResultChanged(browser, query, results.size, params)
                        future.set(LibraryResult.ofVoid(params))
                    }
                    .onFailure { future.setException(it) }
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                runCatching { libraryTree.search(query) }
                    .onSuccess { results ->
                        val start = (page.toLong() * pageSize).coerceIn(0L, results.size.toLong()).toInt()
                        val end = (start.toLong() + pageSize).coerceIn(start.toLong(), results.size.toLong()).toInt()
                        future.set(LibraryResult.ofItemList(ImmutableList.copyOf(results.subList(start, end)), params))
                    }
                    .onFailure { future.setException(it) }
            }
            return future
        }
    }

    private var syncWidgetJob: Job? = null

    private fun syncWidgetState(player: Player) {
        val metadata = player.mediaMetadata
        val title = metadata.title?.toString()
        val artist = metadata.artist?.toString()
        val album = metadata.albumTitle?.toString()
        val isPlaying = player.isPlaying
        val isShuffle = player.shuffleModeEnabled
        val repeatMode = player.repeatMode
        val isFavorite = player.currentMediaItem?.mediaId?.let { it in currentFavoriteIds } == true
        val artworkData = metadata.artworkData
        val artworkUri = metadata.artworkUri

        val generation = SystemClock.elapsedRealtimeNanos()
        syncWidgetJob?.cancel()
        syncWidgetJob = serviceScope.launch(Dispatchers.Default) {
            val hasWidgets = CassetteWidgetProvider.hasActiveWidgets(this@PlaybackService)
            val artBitmap = if (hasWidgets) {
                artworkData?.let { data ->
                    runCatching {
                        decodeSampledBitmap(data, maxDimension = CassetteWidgetProvider.COVER_SIZE)
                            ?.scale(CassetteWidgetProvider.COVER_SIZE, CassetteWidgetProvider.COVER_SIZE)
                    }.getOrNull()
                } ?: resolveArtworkBitmap(this@PlaybackService, artworkUri, artist, album)
                    ?.scale(CassetteWidgetProvider.COVER_SIZE, CassetteWidgetProvider.COVER_SIZE)
            } else null

            if (hasWidgets) {
                runCatching {
                    CassetteWidgetProvider.updateAllWidgets(
                        this@PlaybackService,
                        generation,
                        CassetteWidgetProvider.WidgetState(
                            title = title,
                            artist = artist,
                            isPlaying = isPlaying,
                            art = artBitmap,
                            isShuffle = isShuffle,
                            repeatMode = repeatMode,
                            isFavorite = isFavorite
                        )
                    )
                }
            }
            runCatching {
                TileService.requestListeningState(this@PlaybackService, ComponentName(this@PlaybackService, PlaybackTileService::class.java))
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun triggerShakeHaptic() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                getSystemService(VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator?.vibrate(
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                )
            } else {
                vibrator?.vibrate(65L)
            }
        } catch (_: Exception) {
        }
    }

    private fun scheduleFlipTimeout() {
        flipTimeoutJob?.cancel()
        flipTimeoutJob = serviceScope.launch {
            delay(FLIP_PAUSE_TIMEOUT_MS)
            if (wasPausedByFlip) {
                wasPausedByFlip = false
                flipDetector?.stop()
            }
        }
    }

    private fun cancelFlipTimeout() {
        flipTimeoutJob?.cancel()
        flipTimeoutJob = null
    }

    companion object {
        private const val QUEUE_SAVE_SECONDS = 10
        private const val FLIP_PAUSE_TIMEOUT_MS = 20 * 60 * 1000L
        private const val DESKTOP_IDLE_POLL_MS = 10 * 60 * 1000L
        private const val WAKE_LOCK_MARGIN_MS = 60 * 1000L
        private const val DESKTOP_SESSION_ID = "desktop"
        const val ACTION_CUSTOM_FAVORITE = "in.caffeinelabs.cassettecat.action.CUSTOM_FAVORITE"
        const val ACTION_CUSTOM_SHUFFLE = "in.caffeinelabs.cassettecat.action.CUSTOM_SHUFFLE"
        // Marks the app's own controller, which shuffles the queue itself while it's connected.
        const val QUEUE_OWNER_HINT = "in.caffeinelabs.cassettecat.QUEUE_OWNER"
        // The queue's order before the service shuffled it, so the app can turn shuffle off once it takes the queue on.
        const val UNSHUFFLED_ORDER = "in.caffeinelabs.cassettecat.UNSHUFFLED_ORDER"
    }
}

private class StreamOnlyCacheDataSource(
    private val cached: DataSource,
    private val direct: DataSource,
    private val canUseCache: (DataSpec) -> Boolean
) : DataSource {
    private var active: DataSource = direct

    override fun open(dataSpec: DataSpec): Long {
        val remote = dataSpec.uri.scheme == "http" || dataSpec.uri.scheme == "https"
        active = if (remote && canUseCache(dataSpec)) cached else direct
        return active.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = active.read(buffer, offset, length)

    override fun addTransferListener(transferListener: TransferListener) {
        cached.addTransferListener(transferListener)
        direct.addTransferListener(transferListener)
    }

    override fun getUri(): Uri? = active.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active.responseHeaders

    override fun close() {
        active.close()
    }
}

private fun audioOnlyRenderersFactory(context: Context): DefaultRenderersFactory =
    object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(EqualizerProcessor(), TeeAudioProcessor(AudioSpectrum)))
                .build()

        override fun buildVideoRenderers(
            context: Context,
            extensionRendererMode: Int,
            mediaCodecSelector: MediaCodecSelector,
            enableDecoderFallback: Boolean,
            eventHandler: Handler,
            eventListener: VideoRendererEventListener,
            allowedVideoJoiningTimeMs: Long,
            out: ArrayList<Renderer>
        ) = Unit

        override fun buildTextRenderers(
            context: Context,
            output: TextOutput,
            outputLooper: Looper,
            extensionRendererMode: Int,
            out: ArrayList<Renderer>
        ) = Unit

        override fun buildCameraMotionRenderers(
            context: Context,
            extensionRendererMode: Int,
            out: ArrayList<Renderer>
        ) = Unit

        override fun buildImageRenderers(context: Context, out: ArrayList<Renderer>) = Unit
    }

private const val FADE_MS = 150L
private const val FADE_STEPS = 10
private const val CROSSFADE_TICK_MS = 100L
private const val DUCK_VOLUME = 0.2f
private const val DUCK_MS = 300L
// Short sounds that music is lowered under. Videos and games play as media, so music carries on over them.
private val DUCK_FOR = setOf(
    C.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, C.USAGE_NOTIFICATION, C.USAGE_NOTIFICATION_EVENT, C.USAGE_ASSISTANT, C.USAGE_ALARM
)
// Outputs whose leaving would move the music to the phone's speaker. The newer types are plain numbers older Android ignores.
@SuppressLint("InlinedApi")
private val HEADPHONE_OUTPUTS = setOf(
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_HEARING_AID
)
internal const val ROOM_SONG_PREFIX = "listeningroom:"
private val MUSIC_ATTRIBUTES = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
    .build()

/** Whether the music goes on after the app is swiped away. A Listening Room's songs come from the host, and the room ends with the app. */
internal fun carriesOnWhenClosed(enabled: Boolean, playWhenReady: Boolean, playbackState: Int, mediaId: String?): Boolean =
    enabled && playWhenReady && (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) &&
        mediaId?.startsWith(ROOM_SONG_PREFIX) == false

private class SequentialNavigationPlayer(player: Player, private val scope: CoroutineScope) : ForwardingPlayer(player) {
    var autoplayEnabled: Boolean = false
    // While the app is open it shuffles the queue with what it knows of the listening; otherwise, as when shuffle is
    // pressed on the widget or notification, the songs to come are shuffled here.
    var appOwnsQueue: Boolean = false
    private val listeners = CopyOnWriteArraySet<Player.Listener>()
    private var internalShuffleModeEnabled: Boolean = false
    private var unshuffledIds: List<String> = emptyList()
        set(value) {
            field = value
            onUnshuffledOrder(value)
        }
    var onUnshuffledOrder: (List<String>) -> Unit = {}
    private var baseVolume = 1f
    private var fadeMultiplier = 1f
    private var sleepMultiplier = 1f
    private var fadeJob: Job? = null
    // Faded here rather than in the app, so songs still fade in and out with the app closed.
    var crossfadeMs = 0L
        set(value) {
            field = value
            updateCrossfade()
        }
    private var crossfadeMultiplier = 1f
    private var crossfadeJob: Job? = null
    private var duckMultiplier = 1f
    private var duckTarget = 1f
    private var duckJob: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = updateCrossfade()
        })
    }
    // Paused as far as controllers know from the moment the fade-out starts, so the app's
    // button doesn't flick back to Pause while the volume falls. The session only applies
    // the changes it is told about, so the switch is announced both ways.
    private var pausing = false
        set(value) {
            if (field == value) return
            field = value
            val playWhenReady = getPlayWhenReady()
            val playing = isPlaying()
            listeners.forEach {
                it.onPlayWhenReadyChanged(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                it.onIsPlayingChanged(playing)
            }
        }

    override fun getPlayWhenReady(): Boolean = !pausing && super.getPlayWhenReady()

    override fun isPlaying(): Boolean = !pausing && super.isPlaying()

    override fun getVolume(): Float = baseVolume

    override fun setVolume(volume: Float) {
        baseVolume = volume
        applyVolume()
    }

    override fun play() {
        val fadingOut = fadeJob?.isActive == true
        pausing = false
        if (!fadingOut && !isPlaying) {
            fadeMultiplier = 0f
            applyVolume()
        }
        super.play()
        fadeTo(1f) {}
    }

    override fun pause() {
        // Silent already, as at the end of the sleep timer's fade, so a fade would only hold off a volume set just after.
        if (baseVolume * sleepMultiplier == 0f) return super.pause()
        if (pausing) return
        if (!isPlaying) return super.pause()
        pausing = true
        fadeTo(0f) {
            pauseNow()
            pausing = false
            fadeMultiplier = 1f
            applyVolume()
        }
    }

    private fun pauseNow() = super.pause()

    private fun applyVolume() = super.setVolume(baseVolume * fadeMultiplier * sleepMultiplier * crossfadeMultiplier * duckMultiplier)

    fun fadeForSleep(fraction: Float) {
        sleepMultiplier = fraction
        applyVolume()
    }

    fun duck(ducked: Boolean) {
        val target = if (ducked) DUCK_VOLUME else 1f
        if (target == duckTarget) return
        duckTarget = target
        duckJob?.cancel()
        val start = duckMultiplier
        duckJob = scope.launch {
            for (step in 1..FADE_STEPS) {
                delay(DUCK_MS / FADE_STEPS)
                duckMultiplier = start + (target - start) * step / FADE_STEPS
                applyVolume()
            }
        }
    }

    // Fades out over the end of each song and in over the start of the next, rather than overlapping them.
    private fun updateCrossfade() {
        crossfadeJob?.cancel()
        if (crossfadeMs <= 0L) {
            crossfadeMultiplier = 1f
            applyVolume()
            return
        }
        if (!wrappedPlayer.isPlaying) return
        crossfadeJob = scope.launch {
            while (true) {
                // A stream may not know its length yet, so the song's own length stands in.
                val duration = duration.takeIf { it != C.TIME_UNSET } ?: currentMediaItem?.mediaMetadata?.durationMs ?: C.TIME_UNSET
                val position = currentPosition
                crossfadeMultiplier = if (duration == C.TIME_UNSET) 1f else {
                    (minOf(position, duration - position).toFloat() / crossfadeMs).coerceIn(0f, 1f)
                }
                applyVolume()
                delay(CROSSFADE_TICK_MS)
            }
        }
    }

    private fun fadeTo(target: Float, onDone: () -> Unit) {
        fadeJob?.cancel()
        val start = fadeMultiplier
        fadeJob = scope.launch {
            for (step in 1..FADE_STEPS) {
                delay(FADE_MS / FADE_STEPS)
                fadeMultiplier = start + (target - start) * step / FADE_STEPS
                applyVolume()
            }
            onDone()
        }
    }

    override fun addListener(listener: Player.Listener) {
        listeners.add(listener)
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners.remove(listener)
        super.removeListener(listener)
    }

    override fun getShuffleModeEnabled(): Boolean = internalShuffleModeEnabled

    override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
        if (internalShuffleModeEnabled != shuffleModeEnabled) {
            internalShuffleModeEnabled = shuffleModeEnabled
            if (!appOwnsQueue) reorderUpcoming(shuffleModeEnabled)
            listeners.forEach { it.onShuffleModeEnabledChanged(shuffleModeEnabled) }
        }
    }

    // Turning shuffle off puts the songs still to come back in the order they had before it was turned on.
    private fun reorderUpcoming(shuffle: Boolean) {
        val index = currentMediaItemIndex
        if (index == C.INDEX_UNSET) return
        val items = (0 until mediaItemCount).map(::getMediaItemAt)
        val upcoming = items.drop(index + 1)
        val reordered = if (shuffle) {
            unshuffledIds = items.map { it.mediaId }
            upcoming.shuffled()
        } else {
            // A song queued twice goes back to each of its places, so its copies are told apart by how many came before,
            // counting the ones already played.
            val positions = unshuffledIds.withIndex().groupBy({ it.value }, { it.index })
            val seen = items.take(index + 1).groupingBy { it.mediaId }.eachCount().toMutableMap()
            val keys = upcoming.map { item ->
                val copy = seen.merge(item.mediaId, 1, Int::plus)!! - 1
                positions[item.mediaId]?.getOrNull(copy) ?: Int.MAX_VALUE
            }
            upcoming.indices.sortedBy { keys[it] }.map { upcoming[it] }.also { unshuffledIds = emptyList() }
        }
        replaceMediaItems(index + 1, items.size, reordered)
    }

    override fun hasNextMediaItem(): Boolean {
        val index = currentMediaItemIndex
        return index != C.INDEX_UNSET && (index < mediaItemCount - 1 || repeatMode == Player.REPEAT_MODE_ALL)
    }

    override fun hasPreviousMediaItem(): Boolean {
        val index = currentMediaItemIndex
        return index != C.INDEX_UNSET && index > 0
    }

    override fun getAvailableCommands(): Player.Commands {
        val builder = Player.Commands.Builder().addAll(super.getAvailableCommands())
        // Expose seek-next for Autoplay without altering queue bounds in hasNextMediaItem().
        if (hasNextMediaItem() || autoplayEnabled) {
            builder.add(Player.COMMAND_SEEK_TO_NEXT)
            builder.add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        } else {
            builder.remove(Player.COMMAND_SEEK_TO_NEXT)
            builder.remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        }
        // Previous restarts the song when nothing comes before it, so it's offered whenever a song is loaded. Swipe
        // controls in other apps only turn on when both directions are.
        if (currentMediaItem != null) builder.add(Player.COMMAND_SEEK_TO_PREVIOUS) else builder.remove(Player.COMMAND_SEEK_TO_PREVIOUS)
        if (hasPreviousMediaItem()) {
            builder.add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        } else {
            builder.remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        }
        return builder.build()
    }

    override fun seekToNext() = seekToNextMediaItem()

    override fun seekToPrevious() {
        if (currentPosition > 3000L || !hasPreviousMediaItem()) seekTo(0L) else seekToPreviousMediaItem()
    }

    override fun seekToNextMediaItem() {
        val index = currentMediaItemIndex
        if (index == C.INDEX_UNSET) return
        if (index < mediaItemCount - 1) {
            seekTo(index + 1, 0L)
        } else if (repeatMode == Player.REPEAT_MODE_ALL && mediaItemCount > 0) {
            seekTo(0, 0L)
        } else if (autoplayEnabled) {
            val dur = duration
            if (dur > 0 && dur != C.TIME_UNSET) seekTo(index, dur)
        }
    }

    override fun seekToPreviousMediaItem() {
        val index = currentMediaItemIndex
        if (index != C.INDEX_UNSET && index > 0) seekTo(index - 1, 0L)
    }
}

private class MediaBitmapLoader(
    private val context: Context,
    private val scope: CoroutineScope
) : BitmapLoader {
    override fun supportsMimeType(mimeType: String): Boolean = true

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        scope.launch(Dispatchers.IO) {
            val bitmap = runCatching { decodeSampledBitmap(data, maxDimension = 720) }.getOrNull()
            if (bitmap != null) future.set(bitmap) else future.setException(IllegalArgumentException("Failed to decode artwork"))
        }
        return future
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        scope.launch(Dispatchers.IO) {
            val bitmap = resolveArtworkBitmap(context, uri, null, null)
            if (bitmap != null) future.set(bitmap) else future.setException(IllegalArgumentException("Artwork not found for $uri"))
        }
        return future
    }

    override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap> {
        val data = metadata.artworkData
        if (data != null) return decodeBitmap(data)

        val uri = metadata.artworkUri
        val artist = metadata.artist?.toString()
        val album = metadata.albumTitle?.toString()

        val future = SettableFuture.create<Bitmap>()
        scope.launch(Dispatchers.IO) {
            val bitmap = resolveArtworkBitmap(context, uri, artist, album)
            if (bitmap != null) future.set(bitmap) else future.setException(IllegalArgumentException("Artwork not found for metadata"))
        }
        return future
    }
}

private suspend fun resolveArtworkBitmap(
    context: Context,
    uri: Uri?,
    artist: String?,
    album: String?
): Bitmap? {
    val customPath = if (album != null && artist != null) {
        `in`.caffeinelabs.cassettecat.data.library.AlbumCoverRepository.getInstance(context).getCoverPath(album, artist)
    } else null
    if (customPath != null) {
        val file = java.io.File(customPath)
        val bitmap = decodeSampledBitmap(file, 360)
        if (bitmap != null) return bitmap
    }

    if (uri != null) {
        when (uri.scheme) {
            "file" -> {
                val path = uri.path
                if (path != null) {
                    val bitmap = decodeSampledBitmap(java.io.File(path), 360)
                    if (bitmap != null) return bitmap
                }
            }
            "http", "https" -> {
                val bitmap = `in`.caffeinelabs.cassettecat.data.streaming.RemoteAlbumArtLoader.getInstance().load(uri, thumbnail = true)
                if (bitmap != null) return bitmap
            }
            "content" -> {
                decodeLocalArtwork(context, uri, 360)?.let { return it }

                // A song without a cover gives its own address here, and reading that would load the whole song.
                val streamBitmap = runCatching {
                    if (context.contentResolver.getType(uri)?.startsWith("image/") != true) null
                    else context.contentResolver.openInputStream(uri)?.use { stream ->
                        decodeSampledBitmap(stream.readBytes(), maxDimension = 360)
                    }
                }.getOrNull()
                if (streamBitmap != null) return streamBitmap
            }
        }
    }

    if (album != null && artist != null) {
        val settingsRepo = `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository(context.applicationContext)
        val settings = settingsRepo.settings.first()
        if (settings.isEnabled(`in`.caffeinelabs.cassettecat.data.settings.ExternalService.COVER_ART_ARCHIVE)) {
            val archiveBitmap = `in`.caffeinelabs.cassettecat.data.library.CoverArtArchiveClient.getInstance().fetchCoverArt(
                album, artist, 360,
                deezerEnabled = settings.isEnabled(`in`.caffeinelabs.cassettecat.data.settings.ExternalService.DEEZER)
            )
            if (archiveBitmap != null) return archiveBitmap
        }
    }

    return null
}

private fun MediaItem.toRadioStation() = RadioStation(
    uuid = mediaId.removePrefix("radio:"),
    name = mediaMetadata.title?.toString().orEmpty(),
    streamUrl = localConfiguration?.uri?.toString().orEmpty(),
    favicon = mediaMetadata.artworkUri?.toString(),
    tags = mediaMetadata.artist?.toString().orEmpty()
)

internal fun <T> resumableQueue(ids: List<String>, currentIndex: Int, found: Map<String, T>): Pair<List<T>, Int>? {
    val items = ids.mapNotNull { found[it] }
    if (items.isEmpty()) return null
    return items to ids.take(currentIndex).count { it in found }.coerceAtMost(items.lastIndex)
}

/**
 * Reads songs the way the player does: a server song streams from whichever of its addresses answers where you are
 * now, at the quality chosen for the connection in use. Blackout pauses every song that isn't on the phone, so nothing
 * comes from the network then, whatever started it; redirects are followed by the player, so no host is trusted.
 */
internal fun streamingDataSourceFactory(context: Context): DataSource.Factory =
    ResolvingDataSource.Factory(DefaultDataSource.Factory(context)) { spec ->
        if (spec.uri.scheme != "http" && spec.uri.scheme != "https") return@Factory spec
        if (blackoutActive) throw IOException("Blackout mode is on")
        val url = spec.uri.toString()
        val rewritten = StreamQuality.limit(ServerAddresses.rewrite(url), StreamQuality.currentKbps(context))
        if (rewritten == url) spec else spec.withUri(Uri.parse(rewritten))
    }
