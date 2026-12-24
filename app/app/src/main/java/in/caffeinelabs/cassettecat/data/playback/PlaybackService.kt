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
import `in`.caffeinelabs.cassettecat.data.streaming.savingLike
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinLibraryRepository
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicLibraryRepository
import android.app.NotificationChannel
import android.app.NotificationManager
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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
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
import androidx.media3.datasource.HttpDataSource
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
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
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
import `in`.caffeinelabs.cassettecat.data.streaming.serverBusy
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
    private var startedByButton = false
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
    private var heardUntilMs: Long? = null
    private var pausedForCall = false
    private var inCall = false
    private var stopWatchingCalls: () -> Unit = {}
    // Without audio focus Android doesn't tell the player about other sounds.
    private val otherSounds = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            updateDucking(configs)
            // Music often moves to a new output a moment after the device appears.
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
            // The player fades out first and restores its volume once paused.
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isPauseOnDisconnectEnabled) {
                // Otherwise music resumes through the speaker when the call ends.
                pausedForCall = false
                mediaSession?.player?.pause()
            }
        }
    }

    // Android sends BECOMING_NOISY only while an app holds audio focus, which this one may not.
    private val headphonesRemoved = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (!isPauseOnDisconnectEnabled || removed.none { it.isSink && it.type in HEADPHONE_OUTPUTS }) return
            // During a call the earbuds may carry only the call.
            val left = getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            if (left.any { it.type in HEADPHONE_OUTPUTS || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }) return
            pausedForCall = false
            mediaSession?.player?.takeIf { it.playWhenReady }?.pause()
        }
    }

    // Registering reports existing outputs as added, so this picks the first one too.
    private val outputChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = useCurrentOutput()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = useCurrentOutput()
    }

    private var requestedOutput: String? = null

    private fun useCurrentOutput() {
        val audioManager = getSystemService(AudioManager::class.java)
        val output = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            audioManager.getAudioDevicesForAttributes(MUSIC_ATTRIBUTES.audioAttributesV21.audioAttributes).firstOrNull()
        } else {
            // Before Android 13 the output can't be asked, so with several headphones it isn't guessed.
            val headphones = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type in HEADPHONE_OUTPUTS }
            if (headphones.size > 1) return
            headphones.singleOrNull()
        }
        val key = when {
            output == null || output.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
            // A Bluetooth address tells apart two of the same model.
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

    // Follows the player's session, so effects apply however playback started.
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
        // The cache holds the original, so reads past it continue at the original quality.
        val originalFactory = ResolvingDataSource.Factory(DefaultDataSource.Factory(this)) { spec ->
            if (spec.uri.scheme != "http" && spec.uri.scheme != "https") return@Factory spec
            if (blackoutActive) throw IOException("Blackout mode is on")
            val url = spec.uri.toString()
            val rewritten = ServerAddresses.rewrite(url)
            if (rewritten == url) spec else spec.withUri(Uri.parse(rewritten))
        }
        // Read-only: DownloadManager is the only writer; a playback write would stall the download.
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(DownloadCache.get(this))
            .setCacheKeyFactory(StreamCacheKeyFactory)
            .setUpstreamDataSourceFactory(originalFactory)
            .setCacheWriteDataSinkFactory(null)
        val downloads = DownloadCache.get(this)
        val routedFactory = DataSource.Factory {
            // A partial download may be another quality, so only a whole one stands in.
            StreamOnlyCacheDataSource(cacheDataSourceFactory.createDataSource(), directFactory.createDataSource()) { spec ->
                StreamCacheKeyFactory.buildCacheKey(spec).let { key ->
                    val length = ContentMetadata.getContentLength(downloads.getContentMetadata(key))
                    length > 0 && downloads.isCached(key, 0, length)
                }
            }
        }

        val player = ExoPlayer.Builder(this, audioOnlyRenderersFactory(this))
            .setMediaSourceFactory(SteadyServerSongs(this, routedFactory))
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
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // Otherwise the position can be 300 ms old, putting rooms and lyrics out of step.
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

        // Android 10's AAC decoder can stall mid-file; preparing again gives a fresh one.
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

            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) times = 0
            }
        })

        player.addListener(object : Player.Listener {
            private var skipped = 0
            // The player reports this move only after the call returns, so it's told apart by position.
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

            // The app's own skips don't reset the count, or repeat-all would loop forever.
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
                // Dropping focus mid-call lifts the player's call pause, so the call takes it over.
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

    private suspend fun presentControlledDesktop(sessionActivity: PendingIntent, bitmapLoader: BitmapLoader) {
        val desktop = DesktopRemoteRepository.getInstance(this)
        desktop.state.map { it.controlling }.distinctUntilChanged().collectLatest { controlling ->
            if (!controlling) return@collectLatest
            val commands = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
            val player = DesktopSessionPlayer(this, desktop) { commands.tryEmit(Unit) }
            // Nothing plays on the phone, so some phones suspend the app once locked.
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
        // playWhenReady, so a buffering stream doesn't start during the call.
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
        if (!playing && heardMs == 0L) return
        val song = player.currentMediaItem?.takeUnless { it.mediaId.startsWith("radio:") }
            ?.let { SongMetadataOverridesRepository.getInstance(this).applyTo(it.toSessionSong()) }
        listenTracker.advance(song, player.currentPosition, player.duration, heardMs, System.currentTimeMillis(), playing)
    }

    // The open app saves its own queue, with history only it keeps.
    private fun saveQueueWhileAppClosed(player: Player) {
        if (queueOwners.isNotEmpty() || player.mediaItemCount == 0) return
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        val index = player.currentMediaItemIndex
        // Radio keeps its own queue, so the music queue survives a station.
        if (ids[index].startsWith("radio:")) return
        val positionMs = player.currentPosition
        serviceScope.launch { PlaybackStateRepository(this@PlaybackService).saveQueue(ids, index, positionMs) }
    }

    private fun autoplayWhileAppClosed(player: SequentialNavigationPlayer) {
        val current = player.currentMediaItem ?: return
        if (queueOwners.isNotEmpty() || !player.autoplayEnabled || player.repeatMode != Player.REPEAT_MODE_OFF) return
        val runsLow = { player.mediaItemCount - player.currentMediaItemIndex - 1 <= AUTOPLAY_REFILL_AT }
        if (!runsLow() || current.mediaId.startsWith("radio:") || autoplayJob?.isActive == true) return
        autoplayJob = serviceScope.launch {
            val queue = { (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId } to player.currentMediaItemIndex }
            val picked = queue()
            val (ids, index) = picked
            val picks = runCatching { libraryTree.autoplayItems(current.toSessionSong(), ids.drop(index).toSet(), ids.take(index).toSet()) }.getOrDefault(emptyList())
            if (queue() != picked) {
                autoplayJob = null
                autoplayWhileAppClosed(player)
                return@launch
            }
            if (picks.isEmpty() || queueOwners.isNotEmpty()) return@launch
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON) startedByButton = true
        return super.onStartCommand(intent, flags, startId)
    }

    // Android crashes the app if a service started by a button never shows a notification.
    private fun closeWithNothingToPlay() {
        val channel = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW)
        )
        val notification = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_notification_small)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .build()
        try {
            startForeground(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID, notification)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (e: IllegalStateException) {
            Log.w("PlaybackService", "Couldn't close cleanly with nothing to play", e)
        }
        stopSelf()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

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
        runCatching {
            StreamingServerRepository(this).savingLike(currentMediaId, favorite, streamingLibrary) {
                favoritesRepository.setFavorite(currentMediaId, favorite)
                scrobbleManager.love(listOf(currentItem.toSessionSong()), favorite)
            }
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
            // Untrusted apps, such as floating players, may play, pause, skip and seek, but not browse or like.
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
            // The app may have closed during the last song before adding more.
            sequentialNavigationPlayer?.takeIf { it.playWhenReady }?.let(::autoplayWhileAppClosed)
        }

        // While the computer plays, headset buttons reach this paused session, so they're passed on.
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
                // Answered once saved, as with the app closed the widget's connection keeps this running.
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
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                val queue = runCatching { savedQueue() }
                    .onFailure { Log.w("PlaybackService", "Couldn't load the saved queue", it) }
                    .getOrNull()
                if (queue != null) {
                    future.set(queue)
                } else {
                    future.setException(IllegalStateException("No saved queue to resume"))
                    // The app may have started playing something while the queue loaded.
                    if (player.currentMediaItem == null) {
                        // Media3 leaves the empty player set to play, which would turn the next press into a pause.
                        player.pause()
                        if (startedByButton) closeWithNothingToPlay()
                    }
                }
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
        const val QUEUE_OWNER_HINT = "in.caffeinelabs.cassettecat.QUEUE_OWNER"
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

/** Waits out a dropped connection on server songs. Everything else keeps the player's own few retries. */
private class SteadyServerSongs(
    context: Context,
    data: DataSource.Factory,
    private val usual: MediaSource.Factory = DefaultMediaSourceFactory(context).setDataSourceFactory(data)
) : MediaSource.Factory by usual {
    private val steady = DefaultMediaSourceFactory(context).setDataSourceFactory(data).setLoadErrorHandlingPolicy(
        object : DefaultLoadErrorHandlingPolicy() {
            // getRetryDelayMsFor decides when to give up.
            override fun getMinimumLoadableRetryCount(dataType: Int) = Int.MAX_VALUE

            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                if (super.getRetryDelayMsFor(loadErrorInfo) == C.TIME_UNSET) return C.TIME_UNSET
                // The server may answer on its other address.
                if (loadErrorInfo.errorCount == 2) ServerAddresses.checkAgain()
                return serverRetryDelayMs(
                    loadErrorInfo.errorCount,
                    dropped = isConnectionDrop(loadErrorInfo.exception),
                    started = loadErrorInfo.loadEventInfo.dataSpec.position > 0,
                    serverOffline = ServerAddresses.offline.value.isNotEmpty()
                ) ?: C.TIME_UNSET
            }
        }
    )

    override fun createMediaSource(mediaItem: MediaItem): MediaSource =
        (if (isServerSong(mediaItem.mediaId)) steady else usual).createMediaSource(mediaItem)
}

private fun isServerSong(id: String) = id.startsWith("subsonic:") || id.startsWith("jellyfin:")

private fun isConnectionDrop(error: IOException): Boolean = when (error) {
    is HttpDataSource.InvalidResponseCodeException -> serverBusy(error.responseCode)
    else -> error is HttpDataSource.HttpDataSourceException
}

/**
 * How long to wait before trying a server song again, or null to give up. A song not [started] on a server known to be
 * offline fails quickly, so the queue can move on to one that plays.
 */
internal fun serverRetryDelayMs(errorCount: Int, dropped: Boolean, started: Boolean, serverOffline: Boolean): Long? {
    val tries = if (dropped && (started || !serverOffline)) DROPPED_TRIES else USUAL_TRIES
    if (errorCount > tries) return null
    return (1_000L shl (errorCount - 1).coerceAtMost(4)).coerceAtMost(LONGEST_RETRY_WAIT_MS)
}

private const val USUAL_TRIES = 3
// Over two minutes with the waits between them.
private const val DROPPED_TRIES = 12
private const val LONGEST_RETRY_WAIT_MS = 15_000L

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
private val DUCK_FOR = setOf(
    C.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, C.USAGE_NOTIFICATION, C.USAGE_NOTIFICATION_EVENT, C.USAGE_ASSISTANT, C.USAGE_ALARM
)
// Newer types are plain numbers older Android ignores.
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

internal fun carriesOnWhenClosed(enabled: Boolean, playWhenReady: Boolean, playbackState: Int, mediaId: String?): Boolean =
    enabled && playWhenReady && (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) &&
        mediaId?.startsWith(ROOM_SONG_PREFIX) == false

private class SequentialNavigationPlayer(player: Player, private val scope: CoroutineScope) : ForwardingPlayer(player) {
    var autoplayEnabled: Boolean = false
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
    // Reported as paused from the fade's start, so the app's button doesn't flick back.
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

    private fun reorderUpcoming(shuffle: Boolean) {
        val index = currentMediaItemIndex
        if (index == C.INDEX_UNSET) return
        val items = (0 until mediaItemCount).map(::getMediaItemAt)
        val upcoming = items.drop(index + 1)
        val reordered = if (shuffle) {
            unshuffledIds = items.map { it.mediaId }
            upcoming.shuffled()
        } else {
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
        // Offers next for Autoplay without changing hasNextMediaItem().
        if (hasNextMediaItem() || autoplayEnabled) {
            builder.add(Player.COMMAND_SEEK_TO_NEXT)
            builder.add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        } else {
            builder.remove(Player.COMMAND_SEEK_TO_NEXT)
            builder.remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        }
        // Previous restarts the song, so offer it whenever one is loaded; swipe controls need both directions.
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

                // A song without a cover gives its own address, and reading that loads the whole song.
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

internal fun streamingDataSourceFactory(context: Context): DataSource.Factory =
    ResolvingDataSource.Factory(DefaultDataSource.Factory(context)) { spec ->
        if (spec.uri.scheme != "http" && spec.uri.scheme != "https") return@Factory spec
        if (blackoutActive) throw IOException("Blackout mode is on")
        val url = spec.uri.toString()
        val rewritten = StreamQuality.limit(ServerAddresses.rewrite(url), StreamQuality.currentKbps(context))
        if (rewritten == url) spec else spec.withUri(Uri.parse(rewritten))
    }
