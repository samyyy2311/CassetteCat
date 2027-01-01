@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.ui.playback

import android.app.Application
import android.widget.Toast
import `in`.caffeinelabs.cassettecat.R
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.LibraryRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.streaming.ServerAddresses
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.isFromAnotherDevice
import `in`.caffeinelabs.cassettecat.data.library.local.LocalLibraryRepository
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteState
import `in`.caffeinelabs.cassettecat.data.device.PhoneCopies
import `in`.caffeinelabs.cassettecat.data.device.matchInLibrary
import `in`.caffeinelabs.cassettecat.data.listeningroom.ListeningRoomRole
import `in`.caffeinelabs.cassettecat.data.listeningroom.ListeningRoomState
import `in`.caffeinelabs.cassettecat.data.listeningroom.LocalListeningRoomRepository
import `in`.caffeinelabs.cassettecat.data.listeningroom.NearbyListeningRoom
import `in`.caffeinelabs.cassettecat.data.listeningroom.RoomSnapshot
import `in`.caffeinelabs.cassettecat.data.listeningroom.RoomTrack
import `in`.caffeinelabs.cassettecat.data.playback.EmbeddedLyricsLoader
import `in`.caffeinelabs.cassettecat.data.playback.LocalLrcLoader
import `in`.caffeinelabs.cassettecat.data.playback.LrcLibClient
import `in`.caffeinelabs.cassettecat.data.playback.LyricLine
import `in`.caffeinelabs.cassettecat.data.playback.AUTOPLAY_REFILL_AT
import `in`.caffeinelabs.cassettecat.data.playback.AutoplayPicker
import `in`.caffeinelabs.cassettecat.data.playback.fromSameSource
import `in`.caffeinelabs.cassettecat.data.playback.PlaybackRepository
import `in`.caffeinelabs.cassettecat.data.playback.ROOM_SONG_PREFIX
import `in`.caffeinelabs.cassettecat.data.playback.SleepTimer
import `in`.caffeinelabs.cassettecat.data.playback.PlaybackStateRepository
import `in`.caffeinelabs.cassettecat.data.playback.updateResumePositions
import `in`.caffeinelabs.cassettecat.data.playback.PlaybackUiState
import `in`.caffeinelabs.cassettecat.data.playback.QueueRemoval
import `in`.caffeinelabs.cassettecat.data.playback.lrcText
import `in`.caffeinelabs.cassettecat.data.playback.parseLrc
import `in`.caffeinelabs.cassettecat.data.playback.movedResumePosition
import `in`.caffeinelabs.cassettecat.data.radio.toRadioStation
import `in`.caffeinelabs.cassettecat.data.settings.ExternalService
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.stats.MonthlyStats
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.ServerSongs
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.savingLike
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinLibraryRepository
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicLibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private const val POSITION_TICK_ACTIVE_MS = 250L
private const val POSITION_TICK_IDLE_MS = 1000L
private const val SAVE_EVERY_N_TICKS = 40 // ~10s at POSITION_TICK_ACTIVE_MS.
private const val GIVEN_START_MS = 3_000L
private const val QUEUE_UNDO_MS = 5_000L

private data class LyricsRequest(val song: Song?, val embeddedLyrics: String?, val lrcLibEnabled: Boolean, val tracksLoaded: Boolean)

// Guests leave a room whose messages are too long for them.
private const val ROOM_QUEUE_LIMIT = 100

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = PlaybackRepository(app)
    private val connection: Job
    private val listeningRoomRepository = LocalListeningRoomRepository(app)
    private val desktop = DesktopRemoteRepository.getInstance(app)

    private val localState: StateFlow<PlaybackUiState> = repository.state

    val playbackState: StateFlow<PlaybackUiState> = combine(localState, desktop.controlledState) { local, remote ->
        remote?.copy(history = local.history) ?: local
    }.stateIn(viewModelScope, SharingStarted.Eagerly, repository.state.value)

    val controlledDesktop: StateFlow<DesktopRemoteState?> = combine(desktop.state, desktop.controlledState) { state, remote ->
        state.takeIf { remote != null }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val listeningRoom: StateFlow<ListeningRoomState> = listeningRoomRepository.state

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = combine(_positionMs, desktop.positionMs, desktop.controlledState) { local, remote, controlled ->
        if (controlled != null) remote else local
    }.stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    private val streamingServerRepository = StreamingServerRepository(app)
    private val credentialStore = CredentialStore(app)
    private val subsonicLibrary = SubsonicLibraryRepository(streamingServerRepository, credentialStore)
    private val librariesBySource: Map<MusicSource, LibraryRepository> = mapOf(
        MusicSource.Local to LocalLibraryRepository(app),
        MusicSource.Subsonic to subsonicLibrary,
        MusicSource.Jellyfin to JellyfinLibraryRepository(streamingServerRepository, credentialStore)
    )
    private val favoritesRepository = FavoritesRepository(app)
    private val radioFavoritesRepository = `in`.caffeinelabs.cassettecat.data.radio.RadioFavoritesRepository(app)

    private val _isCurrentSongFavorite = MutableStateFlow(false)
    val isCurrentSongFavorite: StateFlow<Boolean> = _isCurrentSongFavorite.asStateFlow()
    private val phoneCopies = MutableStateFlow<Pair<String, PhoneCopies>?>(null)
    val canLikeCurrentSong: StateFlow<Boolean> = combine(playbackState.map { it.currentSong }.distinctUntilChanged(), phoneCopies) { song, copies ->
        song != null && (song.source != MusicSource.Desktop || copies?.takeIf { it.first == song.id }?.second?.songs.orEmpty().isNotEmpty())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val lrcLibClient = LrcLibClient(app)
    private val localLrcLoader = LocalLrcLoader(app)
    private val embeddedLyricsLoader = EmbeddedLyricsLoader(app)
    private val serviceSettingsRepository = ServiceSettingsRepository(app)
    private val appPreferencesRepository = AppPreferencesRepository(app)
    private val appPreferences = appPreferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.Eagerly, `in`.caffeinelabs.cassettecat.data.settings.AppPreferences())
    val roomSoundOffsetMs: StateFlow<Int> = appPreferences.map { it.roomSoundOffsetMs }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    private val _syncedLyrics = MutableStateFlow<List<LyricLine>?>(null)
    val syncedLyrics: StateFlow<List<LyricLine>?> = _syncedLyrics.asStateFlow()
    // For a moment after a change the lyrics are still the previous song's.
    private val _lyricsSongId = MutableStateFlow<String?>(null)
    val lyricsSongId: StateFlow<String?> = _lyricsSongId.asStateFlow()
    private val _fallbackLyrics = MutableStateFlow<String?>(null)
    val fallbackLyrics: StateFlow<String?> = _fallbackLyrics.asStateFlow()
    private val _lyricsProvider = MutableStateFlow<String?>(null)
    val lyricsProvider: StateFlow<String?> = _lyricsProvider.asStateFlow()
    private val _isLoadingLyrics = MutableStateFlow(false)
    val isLoadingLyrics: StateFlow<Boolean> = _isLoadingLyrics.asStateFlow()

    private val stateRepository = PlaybackStateRepository(app)
    private val statsRepository = ListeningStatsRepository(app)
    private val autoplayPicker = AutoplayPicker(statsRepository)
    val monthlyStats: StateFlow<Map<String, MonthlyStats>> = statsRepository.monthlyStats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val listens: Flow<List<Listen>> = statsRepository.listens
    private val scrobbleManager = `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleManager(app, viewModelScope)
    private var hasAttemptedRestore = false

    private class HeardPlace(val songId: String, val positionMs: Long, val durationMs: Long)
    // Null until loaded, so nothing is saved over them.
    private var resumePositions: Map<String, Long>? = null
    // Two servers can share song ids, so places are kept per server.
    private val resumeServerFlow = streamingServerRepository.config(StreamingProtocol.SUBSONIC)
        .combine(streamingServerRepository.config(StreamingProtocol.JELLYFIN)) { subsonic, jellyfin ->
            mapOf(MusicSource.Subsonic to "${subsonic.serverUrl} ${subsonic.username}", MusicSource.Jellyfin to "${jellyfin.serverUrl} ${jellyfin.username}")
        }
    private var resumeServers: Map<MusicSource, String> = emptyMap()
    private fun resumeKey(song: Song) = resumeServers[song.source]?.let { "$it ${song.id}" } ?: song.id
    private var lastHeard: HeardPlace? = null
    private var resumeChecked: String? = null
    private var resumeCheckedKey: String? = null
    private fun placeKey(song: Song) = resumeCheckedKey?.takeIf { song.checkedAs() == resumeChecked } ?: resumeKey(song)
    private var givenStartId: String? = null

    // Media3 doesn't push position updates, so poll while playing.
    private var tickerJob: Job? = null
    private val queueSaves = Mutex()

    init {
        repository.onQueueExhausted = { viewModelScope.launch { maybeAutoplay(queueEnded = true) } }
        repository.onQueueLowWatermark = { viewModelScope.launch { maybeAutoplay(queueEnded = false) } }
        connection = viewModelScope.launch {
            repository.connect()
        }
        viewModelScope.launch {
            localState.collect { state ->
                if (state.isPlaying) startTicker() else { stopTicker(); rememberCurrentPlace(); savePlaybackState() }
                if (listeningRoom.value.role == ListeningRoomRole.HOST) publishRoomSnapshot()
            }
        }
        viewModelScope.launch { resumeServerFlow.collect { resumeServers = it } }
        viewModelScope.launch {
            localState.map { it.currentSong?.id }.distinctUntilChanged().collect { id ->
                // A brief gap while a new queue loads isn't leaving the mix.
                if (id != null && mix?.songIds?.contains(id) == false) mix = null
            }
        }
        viewModelScope.launch {
            desktop.state.map { it.controlling }.distinctUntilChanged().collect { controlling ->
                if (controlling && localState.value.isPlaying) repository.pause()
            }
        }
        viewModelScope.launch {
            listeningRoomRepository.snapshots.collect { snapshot ->
                if (listeningRoom.value.role == ListeningRoomRole.GUEST) applyRoomSnapshot(snapshot)
            }
        }
        viewModelScope.launch {
            // A paused host sends nothing, so a new guest would keep its own song.
            listeningRoom.map { if (it.role == ListeningRoomRole.HOST) it.participantCount else 0 }.distinctUntilChanged().collect { guests ->
                if (guests > 0) publishRoomSnapshot()
            }
        }
        viewModelScope.launch {
            listeningRoom.map { it.role == ListeningRoomRole.GUEST }.distinctUntilChanged().collect { guest ->
                if (!guest) repository.endRoomCatchUp()
            }
        }
        viewModelScope.launch {
            localState.map { it.currentSong?.id }.distinctUntilChanged().collect {
                _positionMs.value = repository.currentPositionMs()
            }
        }
        viewModelScope.launch {
            // Server song ids belong to the signed-in account, so a change of account looks them up again.
            playbackState.map { it.currentSong }.distinctUntilChanged().combine(resumeServerFlow.distinctUntilChanged()) { song, _ -> song }
                .collectLatest { song ->
                    phoneCopies.value = null
                    if (song?.source != MusicSource.Desktop) return@collectLatest
                    // A server's songs can finish loading after the song started.
                    ServerSongs.saves.collect { phoneCopies.value = song.id to desktop.phoneCopies(song.title, song.artist) }
                }
        }
        viewModelScope.launch {
            combine(
                playbackState.map { it.currentSong }.distinctUntilChanged(),
                favoritesRepository.favoriteIds,
                radioFavoritesRepository.favoriteStations,
                phoneCopies
            ) { song, favoriteIds, stations, copies ->
                when (song?.source) {
                    null -> false
                    MusicSource.Radio -> stations.any { it.uuid == song.id.removePrefix("radio:") }
                    MusicSource.Desktop -> copies?.takeIf { it.first == song.id }?.second?.songs.orEmpty().any { it.id in favoriteIds }
                    else -> song.id in favoriteIds
                }
            }.collect { _isCurrentSongFavorite.value = it }
        }
        viewModelScope.launch {
            localState.map { it.currentSong }.distinctUntilChanged().collect { song ->
                if (song != null) savePlaybackState()
            }
        }
        viewModelScope.launch {
            resumeServers = resumeServerFlow.first()
            resumePositions = stateRepository.loadResumePositions()
            // Saving tags republishes the same song, while servers or accounts can share an id.
            localState.map { it.currentSong }
                .distinctUntilChanged { a, b -> a?.checkedAs() == b?.checkedAs() }
                .collect(::resumeWhereLeft)
        }
        viewModelScope.launch {
            serviceSettingsRepository.settings.map { it.offlineBlackoutMode }
                .combine(localState.map { it.currentSong }) { offline, song -> offline to song }
                .collect { (offline, song) ->
                    if (offline && song != null && song.source != MusicSource.Local && !SongDownloadRepository.getInstance(app).isDownloaded(song.id)) {
                        pause()
                        repository.stop()
                    }
                }
        }
        viewModelScope.launch {
            playbackState.map { Triple(it.currentSong, it.currentLyrics, it.tracksLoaded) }
                .combine(serviceSettingsRepository.settings) { (song, embedded, tracksLoaded), settings ->
                    LyricsRequest(song, embedded, settings.isEnabled(ExternalService.LRCLIB), tracksLoaded || song?.source != MusicSource.Local)
                }
                .distinctUntilChanged()
                .collectLatest { request ->
                    val song = request.song
                    val embedded = request.embeddedLyrics
                    if (song?.id != _lyricsSongId.value) {
                        _syncedLyrics.value = null
                        _fallbackLyrics.value = null
                        _lyricsProvider.value = null
                        _isLoadingLyrics.value = true
                        _lyricsSongId.value = song?.id
                    }
                    val localSong = song?.takeIf { it.source == MusicSource.Local }
                    val picksBefore = manualLyricsPicks
                    suspend fun loadLocalFile(): Boolean {
                        val lrc = localSong?.let { localLrcLoader.loadFor(it) } ?: return false
                        if (manualLyricsPicks != picksBefore) return true
                        _syncedLyrics.value = lrc
                        _lyricsProvider.value = "Local file"
                        return true
                    }
                    suspend fun loadEmbedded(): Boolean {
                        val text = embedded?.takeIf { it.isNotBlank() }
                            ?: localSong?.let { embeddedLyricsLoader.loadFor(it) }?.takeIf { it.isNotBlank() }
                            ?: return false
                        if (manualLyricsPicks != picksBefore) return true
                        // Files often carry timed LRC rather than plain lyrics.
                        val timed = parseLrc(text)
                        if (timed.isNotEmpty()) _syncedLyrics.value = timed else _fallbackLyrics.value = text
                        _lyricsProvider.value = "Embedded metadata"
                        return true
                    }
                    suspend fun loadChosen(): Boolean {
                        val (chosen, provider) = song?.let {
                            withContext(Dispatchers.IO) { lrcLibClient.chosenLyrics(it.artist, it.title, it.album) }
                        } ?: return false
                        if (manualLyricsPicks != picksBefore) return true
                        _syncedLyrics.value = chosen.syncedLyrics
                        _fallbackLyrics.value = chosen.plainLyrics
                        _lyricsProvider.value = provider
                        return true
                    }
                    suspend fun loadFromServer(): Boolean {
                        val server = song?.takeIf { it.source == MusicSource.Subsonic || it.source == MusicSource.Jellyfin }
                            ?: return false
                        val text = librariesBySource[server.source]?.lyrics(server.id) ?: return false
                        if (manualLyricsPicks != picksBefore) return true
                        val timed = parseLrc(text)
                        if (timed.isNotEmpty()) _syncedLyrics.value = timed else _fallbackLyrics.value = text
                        _lyricsProvider.value = if (server.source == MusicSource.Jellyfin) "Jellyfin" else getApplication<Application>().getString(R.string.lyrics_provider_your_server)
                        return true
                    }
                    val found = loadChosen() || if (appPreferences.value.localLrcPriority) {
                        loadLocalFile() || loadEmbedded()
                    } else {
                        loadEmbedded() || loadLocalFile()
                    } || loadFromServer()
                    // Embedded lyrics are known only once the player opens the file; this reruns then.
                    if (!found && localSong != null && !request.tracksLoaded) return@collectLatest
                    if (found || song == null || !request.lrcLibEnabled) {
                        _isLoadingLyrics.value = false
                        return@collectLatest
                    }
                    _isLoadingLyrics.value = _syncedLyrics.value == null && _fallbackLyrics.value == null
                    try {
                        lrcLibClient.fetchLyrics(song.artist, song.title, song.album)
                            ?.takeIf { manualLyricsPicks == picksBefore }
                            ?.let { result ->
                                _syncedLyrics.value = result.syncedLyrics
                                _fallbackLyrics.value = result.plainLyrics
                                _lyricsProvider.value = "LRCLIB"
                            }
                    } finally {
                        _isLoadingLyrics.value = false
                    }
                }
        }
        viewModelScope.launch {
            localState.map { Triple(it.currentSong, it.isPlaying, it.upNext) }
                .distinctUntilChanged { old, new -> old.first?.id == new.first?.id && old.second == new.second && old.third == new.third }
                .collectLatest { (current, playing, upNext) ->
                    playedSinceLaunch = playedSinceLaunch || playing
                    if (!playedSinceLaunch || current?.source != MusicSource.Subsonic) return@collectLatest
                    do {
                        saveQueue(current, upNext, repository.currentPositionMs())
                        if (playing) delay(QUEUE_SAVE_INTERVAL_MS)
                    } while (playing)
                }
        }
    }

    fun playQueue(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false) {
        mixStart?.cancel()
        startQueue(songs, startIndex, shuffle)
    }

    private fun startQueue(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (isFollowingRoomHost()) return
        val picked = if (shuffle) songs.shuffled() else songs.drop(startIndex)
        viewModelScope.launch {
            // On a cold start the queue can arrive before the player connects.
            connection.join()
            if (!playOnControlledDesktop(picked)) repository.playQueue(songs, startIndex, shuffle)
        }
    }

    fun play(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false, onFirstPlay: () -> Unit) {
        if (songs.isEmpty()) return
        val wasIdle = playbackState.value.currentSong == null
        if (shuffle) shuffleAll(songs) else playQueue(songs, startIndex)
        if (wasIdle) onFirstPlay()
    }

    fun setFavorite(song: Song, favorite: Boolean) {
        viewModelScope.launch {
            runCatching { saveLike(song, favorite) }.onFailure { showLikeFailed() }
        }
    }

    private suspend fun saveLike(song: Song, liked: Boolean, account: StreamingServerConfig? = null) {
        when (song.source) {
            MusicSource.Desktop -> return
            MusicSource.Radio -> if (liked) {
                radioFavoritesRepository.add(song.toRadioStation())
            } else {
                radioFavoritesRepository.remove(song.id.removePrefix("radio:"))
            }
            MusicSource.Local -> keepLike(song, liked)
            else -> streamingServerRepository.savingLike(song.id, liked, librariesBySource[song.source], account) { keepLike(song, liked) }
        }
    }

    private suspend fun keepLike(song: Song, liked: Boolean) = likeEdits.withLock {
        favoritesRepository.setFavorite(song.id, liked)
        scrobbleManager.love(listOf(song), liked)
    }

    private fun showLikeFailed() = Toast.makeText(getApplication(), R.string.like_not_saved, Toast.LENGTH_SHORT).show()

    fun syncLikes(songs: List<Song>) {
        viewModelScope.launch {
            // Saved before the sync reads likes, or the sync sees it as newer.
            likeEdits.withLock {
                val saved = favoritesRepository.savedLikes()
                // Unliked songs are taken back, unless the phone lost its likes.
                scrobbleManager.syncLikes(
                    songs.filter { it.source != MusicSource.Desktop && it.source != MusicSource.Radio && (!saved.lost || it.id in saved.ids) },
                    saved.ids
                )
            }
        }
    }

    fun shuffleAll(songs: List<Song>) {
        mixStart?.cancel()
        if (isFollowingRoomHost() || songs.isEmpty()) return
        viewModelScope.launch {
            connection.join()
            if (!playOnControlledDesktop(songs.shuffled())) repository.shuffleAll(songs)
        }
    }

    private suspend fun playOnControlledDesktop(songs: List<Song>): Boolean {
        val first = songs.firstOrNull()
        if (controlledDesktop.value == null || first == null || first.source == MusicSource.Radio || first.isFromAnotherDevice) {
            desktop.setControlling(false)
            return false
        }
        if (handOff(songs, 0, true)) return true
        stopControllingDesktop()
        return false
    }

    private suspend fun stopControllingDesktop() {
        desktop.sendAction("pause")
        desktop.setControlling(false)
    }

    fun playInstantMix(seed: Song) = startMix { seed }

    fun playInstantMix(songs: List<Song>) {
        val mixable = songs.filterNot { it.isFromAnotherDevice }
        if (mixable.isEmpty()) return
        startMix {
            val plays = autoplayPicker.playCounts()
            mixable.maxBy { plays[it.id] ?: 0 }.takeIf { (plays[it.id] ?: 0) > 0 } ?: mixable.random()
        }
    }

    private fun startMix(pickSeed: suspend () -> Song) {
        if (isFollowingRoomHost()) return
        mixStart?.cancel()
        mixStart = viewModelScope.launch {
            val seed = pickSeed()
            val picks = pickSongs(listOf(seed), emptySet(), repository.skipTracker.skippedSongIds(), seed, soundsAlike(seed))
            if (!isActive) return@launch
            // Set first, so the mix's own first song isn't read as leaving it.
            mix = InstantMix(seed, picks.mapTo(mutableSetOf(seed.id)) { it.id })
            startQueue(listOf(seed) + picks)
            Toast.makeText(getApplication(), getApplication<Application>().getString(R.string.instant_mix_from, seed.title), Toast.LENGTH_SHORT).show()
        }
    }

    fun toggleInstantMix(song: Song) {
        if (mix != null || mixStart?.isActive == true) stopInstantMix() else playInstantMix(song)
    }

    private fun stopInstantMix() {
        mixStart?.cancel()
        mix = null
    }

    fun restoreIfNeeded(allSongs: List<Song>) {
        if (allSongs.isEmpty() || hasAttemptedRestore) return
        hasAttemptedRestore = true
        viewModelScope.launch {
            connection.join()
            val songsById = allSongs.associateBy { it.id }
            val resume = appPreferencesRepository.preferences.first().resumeQueueOnLaunch
            // History first: a paused queue saves state, history included.
            val saved = if (resume) stateRepository.load() else null
            if (saved != null && saved.historySongIds.isNotEmpty()) {
                val resolvedHistory = saved.historySongIds.mapNotNull { songsById[it] }
                if (resolvedHistory.isNotEmpty()) {
                    repository.restoreHistory(resolvedHistory)
                }
            }
            repository.adoptSessionQueue(songsById)
            if (saved == null || localState.value.currentSong != null) return@launch
            val resolvedSongs = saved.queueSongIds.mapNotNull { songsById[it] }
            if (resolvedSongs.isEmpty()) return@launch
            val adjustedIndex = saved.queueSongIds.take(saved.currentIndex).count { it in songsById }
            repository.restoreQueue(resolvedSongs, adjustedIndex.coerceIn(0, resolvedSongs.size - 1), saved.positionMs)
            // Otherwise the restored place wouldn't show until play.
            _positionMs.value = repository.currentPositionMs()
        }
    }
    val sleepTimerEndMs: StateFlow<Long?> = SleepTimer.endMs

    private val _sleepTimerFadeOut = MutableStateFlow(true)
    val sleepTimerFadeOut: StateFlow<Boolean> = _sleepTimerFadeOut.asStateFlow()

    private val _sleepTimerFinishTrack = MutableStateFlow(false)
    val sleepTimerFinishTrack: StateFlow<Boolean> = _sleepTimerFinishTrack.asStateFlow()

    private val _sleepTimerFadeSeconds = MutableStateFlow(30)
    val sleepTimerFadeSeconds: StateFlow<Int> = _sleepTimerFadeSeconds.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _playbackPitch = MutableStateFlow(1f)
    val playbackPitch: StateFlow<Float> = _playbackPitch.asStateFlow()

    fun setPlaybackSpeed(speed: Float) {
        _playbackSpeed.value = speed
        repository.setPlaybackSpeed(speed)
    }

    fun setPlaybackPitch(pitch: Float) {
        _playbackPitch.value = pitch
        repository.setPlaybackPitch(pitch)
    }

    fun setSleepTimerFadeOut(enabled: Boolean) {
        _sleepTimerFadeOut.value = enabled
    }

    fun setSleepTimerFinishTrack(enabled: Boolean) {
        _sleepTimerFinishTrack.value = enabled
    }

    fun setSleepTimerFadeSeconds(seconds: Int) {
        _sleepTimerFadeSeconds.value = seconds
    }

    fun startSleepTimer(durationMs: Long) =
        SleepTimer.start(durationMs, _sleepTimerFinishTrack.value, _sleepTimerFadeOut.value, _sleepTimerFadeSeconds.value)

    fun cancelSleepTimer() = SleepTimer.cancel()

    suspend fun transferToDesktop(): Boolean {
        val local = localState.value
        val current = local.currentSong
        val handedOver = current == null || current.source == MusicSource.Radio || current.isFromAnotherDevice ||
            handOff(listOf(current) + local.upNext, repository.currentPositionMs(), local.isPlaying)
        if (handedOver) desktop.setControlling(true)
        return handedOver
    }

    private suspend fun handOff(songs: List<Song>, positionMs: Long, playing: Boolean): Boolean {
        val taken = desktop.handOff(songs, positionMs, playing)
        if (taken in 1 until songs.size) {
            val message = getApplication<Application>().getString(R.string.toast_some_queued_on_computer, taken, songs.size)
            Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
        }
        return taken > 0
    }

    suspend fun transferToPhone(library: List<Song>) {
        mixStart?.cancel()
        var queue: List<Song>?
        // Again if the song changed meanwhile, so the queue is the one after it.
        do {
            val song = desktop.controlledState.value?.currentSong
            queue = desktop.wholeQueue()
        } while (queue != null && desktop.controlledState.value?.currentSong != song)
        val remote = desktop.controlledState.value
        val matched = remote?.currentSong?.let { matchInLibrary(listOf(it) + (queue ?: remote.upNext), library) }.orEmpty()
        desktop.setControlling(false)
        if (matched.isEmpty() || isFollowingRoomHost()) return
        desktop.sendAction("pause")
        val positionMs = desktop.positionMs.value
        val playing = remote?.isPlaying == true
        givenStartId = matched.first().id
        viewModelScope.launch {
            repository.playQueue(matched, startIndex = 0, startPositionMs = positionMs, playWhenReady = playing)
            _positionMs.value = repository.currentPositionMs()
        }
    }

    private fun sentToDesktop(action: String): Boolean {
        if (controlledDesktop.value == null) return false
        desktop.sendAction(action)
        return true
    }

    fun pause() { if (!sentToDesktop("pause") && !isFollowingRoomHost()) repository.pause() }
    fun togglePlayPause() {
        val action = if (playbackState.value.isPlaying) "pause" else "play"
        if (!sentToDesktop(action) && !isFollowingRoomHost()) repository.togglePlayPause()
    }
    fun skipNext() { if (!sentToDesktop("next") && !isFollowingRoomHost()) repository.skipNext() }
    fun skipPrevious() { if (!sentToDesktop("previous") && !isFollowingRoomHost()) repository.skipPrevious() }
    fun toggleShuffle() { if (!sentToDesktop("toggle_shuffle") && !isFollowingRoomHost()) repository.toggleShuffle() }
    fun cycleRepeatMode() { if (!sentToDesktop("cycle_repeat") && !isFollowingRoomHost()) repository.cycleRepeatMode() }
    fun playFromQueue(song: Song) {
        mixStart?.cancel()
        if (!desktop.playFromQueue(song) && !isFollowingRoomHost()) repository.playFromQueue(song)
    }

    fun loadMoreUpNext() {
        if (controlledDesktop.value != null) desktop.loadMoreQueue()
    }

    fun moveInUpNext(fromIndex: Int, toIndex: Int) {
        when {
            controlledDesktop.value != null -> desktop.moveInQueue(fromIndex, toIndex)
            !isFollowingRoomHost() -> repository.moveInUpNext(fromIndex, toIndex)
        }
    }
    // True once added to the phone's queue; the computer's answer comes later, with its own message.
    // Kept even while a mix is picked, which would otherwise replace the queue.
    fun addToUpNext(songs: List<Song>): Boolean {
        mixStart?.cancel()
        if (controlledDesktop.value != null) {
            queueOnDesktop(songs, last = false)
            return false
        }
        return !isFollowingRoomHost() && repository.addToUpNext(songs)
    }

    fun addToEndOfQueue(songs: List<Song>): Boolean {
        mixStart?.cancel()
        if (controlledDesktop.value != null) {
            queueOnDesktop(songs, last = true)
            return false
        }
        return !isFollowingRoomHost() && repository.addToEndOfQueue(songs)
    }

    fun queueOnDesktop(songs: List<Song>, last: Boolean) {
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val queued = desktop.addToQueue(songs, last)
            val message = when {
                queued == null -> app.getString(R.string.toast_computer_unreachable)
                queued == 0 -> app.getString(R.string.toast_not_queued_on_computer)
                queued < songs.size -> app.getString(R.string.toast_some_queued_on_computer, queued, songs.size)
                else -> app.getString(if (last) R.string.toast_added_to_computer_queue else R.string.toast_playing_next_on_computer)
            }
            Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
        }
    }

    fun removeFromUpNext(songId: String) {
        val song = playbackState.value.upNext.firstOrNull { it.id == songId }
        if (song != null && desktop.removeFromQueue(song)) return
        if (isFollowingRoomHost()) return
        val removal = repository.removeFromUpNext(songId) ?: return
        _queueRemoval.value = removal
        queueUndoExpiry?.cancel()
        queueUndoExpiry = viewModelScope.launch {
            delay(QUEUE_UNDO_MS)
            _queueRemoval.value = null
        }
    }

    private val _queueRemoval = MutableStateFlow<QueueRemoval?>(null)
    val queueRemoval: StateFlow<QueueRemoval?> = _queueRemoval.asStateFlow()
    private var queueUndoExpiry: Job? = null

    fun undoQueueRemoval() {
        val removal = _queueRemoval.value ?: return
        _queueRemoval.value = null
        queueUndoExpiry?.cancel()
        if (!isFollowingRoomHost()) repository.restoreToUpNext(removal)
    }
    fun clearHistory() { if (!isFollowingRoomHost()) repository.clearHistory() }

    // Saves run in order, so an older place can't reach the server last. Failures aren't retried.
    private suspend fun saveQueue(current: Song, upNext: List<Song>, positionMs: Long) =
        queueSaves.withLock { withContext(NonCancellable) { subsonicLibrary.saveQueue(current, upNext, positionMs) } }
    fun seekTo(positionMs: Long) {
        if (controlledDesktop.value != null) return desktop.seek(positionMs)
        if (isFollowingRoomHost()) return
        repository.seekTo(positionMs)
        _positionMs.value = positionMs
        val state = localState.value
        val current = state.currentSong
        if (playedSinceLaunch && !state.isPlaying && current?.source == MusicSource.Subsonic) {
            viewModelScope.launch { saveQueue(current, state.upNext, positionMs) }
        }
    }

    fun setRoomSoundOffset(offsetMs: Int) {
        viewModelScope.launch { appPreferencesRepository.setRoomSoundOffsetMs(offsetMs) }
    }

    fun startListeningRoom() = listeningRoomRepository.startRoom {
        localState.value.currentSong?.let { listOf(it) + localState.value.upNext } ?: emptyList()
    }
    fun findNearbyListeningRooms() = listeningRoomRepository.findNearbyRooms()
    fun stopFindingNearbyListeningRooms() = listeningRoomRepository.stopFindingNearbyRooms()
    fun joinListeningRoom(room: NearbyListeningRoom, code: String) = listeningRoomRepository.joinRoom(room, code)
    fun joinListeningRoomManually(address: String) = listeningRoomRepository.joinRoomManually(address)
    fun leaveListeningRoom() {
        cachedGuestLibrary = null
        guestQueue = null
        listeningRoomRepository.leaveRoom()
    }

    fun toggleFavoriteForCurrentSong() {
        val song = playbackState.value.currentSong ?: return
        val copies = phoneCopies.value?.takeIf { it.first == song.id }?.second
        val songs = if (song.source != MusicSource.Desktop) listOf(song) else copies?.songs?.takeIf { it.isNotEmpty() } ?: return
        val newValue = !_isCurrentSongFavorite.value
        _isCurrentSongFavorite.value = newValue
        viewModelScope.launch {
            runCatching { songs.forEach { saveLike(it, newValue, copies?.accounts?.get(it.source)) } }.onFailure {
                if (playbackState.value.currentSong?.id == song.id) _isCurrentSongFavorite.value =
                    if (song.source == MusicSource.Desktop) favoritesRepository.favoriteIds.first().let { ids -> songs.any { it.id in ids } } else !newValue
                showLikeFailed()
            }
        }
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = viewModelScope.launch {
            var tick = 0
            while (true) {
                val hasSubscribers = _positionMs.subscriptionCount.value > 0
                val tickDelay = if (hasSubscribers) POSITION_TICK_ACTIVE_MS else POSITION_TICK_IDLE_MS

                _positionMs.value = repository.currentPositionMs()

                val listenable = localState.value.currentSong?.takeIf { it.source != MusicSource.Radio }
                val positionMs = _positionMs.value
                // A guest hears the host's place, which isn't theirs to keep.
                val heard = listenable?.takeIf { listeningRoom.value.role != ListeningRoomRole.GUEST }
                    ?.let { HeardPlace(placeKey(it), positionMs, localState.value.durationMs) }
                lastHeard?.takeIf { it.songId != heard?.songId }?.let(::rememberPlace)
                lastHeard = heard
                tick++
                if (tick % 5 == 0 && listeningRoom.value.role == ListeningRoomRole.HOST) {
                    publishRoomSnapshot()
                }
                val saveInterval = if (hasSubscribers) SAVE_EVERY_N_TICKS else 10
                if (tick % saveInterval == 0) {
                    rememberCurrentPlace()
                    savePlaybackState()
                }
                delay(tickDelay)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun resumeWhereLeft(song: Song?) {
        resumeChecked = song?.checkedAs()
        resumeCheckedKey = song?.let(::resumeKey)
        val given = song != null && song.id == givenStartId
        givenStartId = null
        if (song == null) return
        val key = placeKey(song)
        val positions = resumePositions?.let { movedResumePosition(it, song.id, key) } ?: return
        if (positions != resumePositions) {
            resumePositions = positions
            viewModelScope.launch { stateRepository.saveResumePositions(positions) }
        }
        val resumeAt = positions[key] ?: return
        if (given || listeningRoom.value.role == ListeningRoomRole.GUEST || repository.currentPositionMs() > GIVEN_START_MS) return
        repository.seekTo(resumeAt)
        _positionMs.value = resumeAt
        val minutes = (resumeAt / 60_000).toInt()
        Toast.makeText(getApplication(), getApplication<Application>().resources.getQuantityString(R.plurals.resume_picking_up, minutes, minutes), Toast.LENGTH_SHORT).show()
    }

    private fun rememberCurrentPlace() {
        if (listeningRoom.value.role == ListeningRoomRole.GUEST) return
        val song = localState.value.currentSong?.takeIf { it.source != MusicSource.Radio && it.checkedAs() == resumeChecked } ?: return
        val place = HeardPlace(placeKey(song), repository.currentPositionMs(), localState.value.durationMs)
        // A pause can come before the ticker saves the previous song.
        lastHeard?.takeIf { it.songId != place.songId }?.let(::rememberPlace)
        // So a song change doesn't save the older ticker place over it.
        lastHeard = place
        rememberPlace(place)
    }

    private fun rememberPlace(place: HeardPlace) {
        val saved = resumePositions ?: return
        val updated = updateResumePositions(saved, place.songId, place.positionMs, place.durationMs)
        if (updated == resumePositions) return
        resumePositions = updated
        viewModelScope.launch { stateRepository.saveResumePositions(updated) }
    }

    private fun savePlaybackState() {
        if (localState.value.currentSong?.source == MusicSource.Radio) return
        val snapshot = repository.snapshotForSave() ?: return
        viewModelScope.launch { stateRepository.save(snapshot) }
    }

    private fun publishRoomSnapshot() {
        val current = localState.value.currentSong ?: return
        val queue = listOf(current) + localState.value.upNext.take(ROOM_QUEUE_LIMIT)
        listeningRoomRepository.publish(
            RoomSnapshot(
                tracks = queue.map { it.toRoomTrack() },
                positionMs = repository.currentPositionMs(),
                isPlaying = localState.value.isPlaying,
                capturedAtMs = SystemClock.elapsedRealtime(),
                speed = repository.playbackSpeed()
            )
        )
    }

    private class InstantMix(val seed: Song, val songIds: MutableSet<String>)
    private val _instantMixSeed = MutableStateFlow<Song?>(null)
    val instantMixSeed: StateFlow<Song?> = _instantMixSeed.asStateFlow()
    private var mix: InstantMix? = null
        set(value) {
            field = value
            _instantMixSeed.value = value?.seed
        }
    private var mixStart: Job? = null
    private val likeEdits = Mutex()

    private var autoplayInFlight = false
    private var queueEndedWhilePicking = false

    private suspend fun maybeAutoplay(queueEnded: Boolean) {
        if (autoplayInFlight) {
            if (queueEnded) queueEndedWhilePicking = true
            return
        }
        if (!appPreferences.value.autoplayEnabled && mix == null) return
        // Autoplay doesn't run in a room; a host's mix does.
        val role = listeningRoom.value.role
        if (role == ListeningRoomRole.GUEST || (role == ListeningRoomRole.HOST && mix == null)) return
        val state = localState.value
        if (state.upNext.size > AUTOPLAY_REFILL_AT || state.repeatMode != Player.REPEAT_MODE_OFF) return
        if (state.currentSong?.source == MusicSource.Radio) return
        autoplayInFlight = true
        var picksDropped = false
        var endedWhilePicking = false
        try {
            picksDropped = !performAutoplay(queueEnded)
            endedWhilePicking = queueEndedWhilePicking
        } finally {
            autoplayInFlight = false
            queueEndedWhilePicking = false
        }
        if (picksDropped) maybeAutoplay(endedWhilePicking)
    }

    private suspend fun performAutoplay(queueEnded: Boolean): Boolean {
        val state = localState.value
        val mix = mix
        val queue = repository.queueGeneration
        val earlier = repository.earlierInQueue()
        val exclude = (listOfNotNull(state.currentSong) + state.upNext).mapTo(mutableSetOf()) { it.id }
        val heard = (state.history + earlier).mapTo(mutableSetOf()) { it.id } + repository.skipTracker.skippedSongIds() + mix?.songIds.orEmpty()
        // Only songs heard in this queue count, so a new one sets its own mood.
        val seeds = mix?.let { listOf(it.seed) }
            ?: (listOfNotNull(state.currentSong) + state.history.filter { it != state.currentSong && it in earlier }.take(4))
        val previous = state.upNext.lastOrNull() ?: state.currentSong
        val picks = pickSongs(seeds, exclude, heard, previous, soundsAlike(seeds.firstOrNull()))
        if (mix !== this.mix || queue != repository.queueGeneration) return false
        mix?.songIds?.addAll(picks.map { it.id })
        if (picks.isNotEmpty()) {
            val latest = localState.value
            val isActivelyPlayingOrPreparing = latest.currentSong != null && (latest.isPlaying || latest.playWhenReady || latest.isBuffering)
            if (!(queueEnded || queueEndedWhilePicking) || isActivelyPlayingOrPreparing) {
                repository.addAutoplayPicks(picks)
            } else {
                repository.continueWithAutoplay(picks)
            }
        }
        return true
    }

    private suspend fun pickSongs(
        seeds: List<Song>, exclude: Set<String>, heard: Set<String>, previous: Song?, soundsAlike: Map<String, Double>
    ): List<Song> {
        val everySource = appPreferences.value.autoplayEverySource
        val library = librariesBySource.values.flatMap { library -> runCatching { library.getSongs() }.getOrDefault(emptyList()) }
        val songs = if (everySource) library else library.fromSameSource(seeds.firstOrNull())
        val picks = autoplayPicker.pick(library, seeds, exclude, heard, previous, soundsAlike, from = songs)
        return if (everySource == appPreferences.value.autoplayEverySource) picks else pickSongs(seeds, exclude, heard, previous, soundsAlike)
    }

    private suspend fun soundsAlike(seed: Song?): Map<String, Double> =
        seed?.takeIf { it.source == MusicSource.Subsonic && StreamingProtocol.SUBSONIC !in ServerAddresses.offline.value }
            ?.let { subsonicLibrary.soundsAlike(it.id) }.orEmpty()

    private var cachedGuestLibrary: List<Song>? = null
    private var guestQueue: Pair<List<Any?>, List<Song>>? = null

    private suspend fun applyRoomSnapshot(snapshot: RoomSnapshot) {
        val receivedAtElapsedMs = SystemClock.elapsedRealtime()
        val available = cachedGuestLibrary ?: librariesBySource.values.flatMap { library ->
            runCatching { library.getSongs() }.getOrDefault(emptyList())
        }.also { cachedGuestLibrary = it }
        val hostIp = listeningRoomRepository.guestHostAddress
        val sentQueue = listOf(snapshot.tracks, snapshot.audioPort, snapshot.roomToken, hostIp)
        val resolved = guestQueue?.takeIf { it.first == sentQueue }?.second ?: withContext(Dispatchers.Default) {
            val own = matchRoomTracks(snapshot.tracks, available)
            snapshot.tracks.mapNotNull { track ->
                own[track] ?: snapshot.audioPort?.let { port ->
                    snapshot.roomToken?.let { token -> hostIp?.let { ip -> track.toRelaySong(ip, port, token) } }
                }
            }
        }
        if (!isFollowingRoomHost()) return
        guestQueue = sentQueue to resolved
        val hostNowMs = listeningRoomRepository.hostElapsedRealtimeMs()
        // Older hosts send no speed.
        val hostSpeed = snapshot.speed ?: 1f
        val elapsedMs = when {
            !snapshot.isPlaying -> 0L
            hostNowMs != null && snapshot.capturedAtMs != null -> hostNowMs - snapshot.capturedAtMs
            else -> SystemClock.elapsedRealtime() - receivedAtElapsedMs
        }
        val soundOffsetMs = if (snapshot.isPlaying) roomSoundOffsetMs.value else 0
        val positionMs = (snapshot.positionMs + (elapsedMs * hostSpeed).toLong() + soundOffsetMs).coerceAtLeast(0L)
        if (resolved.isNotEmpty()) repository.applyRoomQueue(resolved, positionMs, snapshot.isPlaying, snapshot.speed)
    }

    private fun isFollowingRoomHost(): Boolean = listeningRoom.value.role == ListeningRoomRole.GUEST

    fun updateSongMetadata(updatedSong: Song) = repository.updateSongMetadata(updatedSong)

    data class QueueElsewhere(val from: String, val songs: List<Song>, val startIndex: Int, val positionMs: Long, val key: String)

    private val _queueElsewhere = MutableStateFlow<QueueElsewhere?>(null)
    val queueElsewhere: StateFlow<QueueElsewhere?> = _queueElsewhere.asStateFlow()
    private val answeredQueues = mutableSetOf<String>()
    // A restored queue isn't saved until it plays, so it can't replace another device's.
    private var playedSinceLaunch = false

    fun checkQueueElsewhere(library: List<Song>) {
        viewModelScope.launch {
            val saved = subsonicLibrary.queueFromElsewhere() ?: return@launch
            val key = (listOf(saved.changedBy, saved.current) + saved.entry.map { it.id }).joinToString("|")
            val byId = library.associateBy { it.id }
            val songs = saved.entry.mapNotNull { byId["subsonic:${it.id}"] }
            val startIndex = songs.indexOfFirst { it.id == "subsonic:${saved.current}" }
            val playingHere = localState.value.isPlaying && songs.getOrNull(startIndex)?.id == localState.value.currentSong?.id
            if (startIndex < 0 || playingHere) {
                _queueElsewhere.value = null
                return@launch
            }
            if (key in answeredQueues) {
                _queueElsewhere.value?.takeIf { it.key == key }?.let { shown -> _queueElsewhere.value = shown.copy(positionMs = saved.position) }
                return@launch
            }
            _queueElsewhere.value = QueueElsewhere(saved.changedBy.orEmpty(), songs, startIndex, saved.position, key)
            answeredQueues += key
        }
    }

    fun continueQueueElsewhere() {
        mixStart?.cancel()
        if (isFollowingRoomHost()) return
        val offer = _queueElsewhere.value ?: return
        _queueElsewhere.value = null
        viewModelScope.launch {
            connection.join()
            if (controlledDesktop.value != null) stopControllingDesktop()
            givenStartId = offer.songs.getOrNull(offer.startIndex)?.id
            repository.playQueue(offer.songs, offer.startIndex, startPositionMs = offer.positionMs)
        }
    }

    fun dismissQueueElsewhere() {
        _queueElsewhere.value = null
    }

    private var manualLyricsPicks = 0

    fun applyManualLyrics(song: Song, synced: List<LyricLine>?, plain: String?, provider: String = "LRCLIB") {
        if (playbackState.value.currentSong?.id == song.id) {
            manualLyricsPicks++
            _syncedLyrics.value = synced
            _fallbackLyrics.value = plain
            _lyricsProvider.value = provider
        }
        viewModelScope.launch(Dispatchers.IO) {
            lrcLibClient.saveLyricsToCache(song.artist, song.title, song.album, synced?.let(::lrcText), plain, provider)
        }
    }

    override fun onCleared() {
        stopTicker()
        listeningRoomRepository.release()
        repository.release()
    }
}

private fun Song.toRoomTrack() = RoomTrack(title, artist, album, durationMs)

internal fun matchRoomTracks(tracks: List<RoomTrack>, library: List<Song>): Map<RoomTrack, Song> {
    val byTitle = library.groupBy { roomKey(it.title) }
    return tracks.distinct().mapNotNull { track ->
        byTitle[roomKey(track.title)]?.firstOrNull { it.matchesRoomTrack(track) }?.let { track to it }
    }.toMap()
}

private fun Song.matchesRoomTrack(track: RoomTrack): Boolean =
    roomKey(artist) == roomKey(track.artist) &&
        roomKey(album) == roomKey(track.album) &&
        abs(durationMs - track.durationMs) <= 2_000L

private fun roomKey(value: String): String = value.trim().lowercase()

private fun RoomTrack.toRelaySong(hostIp: String, audioPort: Int, roomToken: String): Song {
    val id = "$ROOM_SONG_PREFIX${roomKey(title)}_${roomKey(artist)}_$durationMs"
    val uri = "https://$hostIp:$audioPort/stream".toUri().buildUpon()
        .appendQueryParameter("title", title)
        .appendQueryParameter("artist", artist)
        .appendQueryParameter("duration", durationMs.toString())
        .appendQueryParameter("token", roomToken)
        .build()
    return Song(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumId = id,
        durationMs = durationMs,
        contentUri = uri,
        source = MusicSource.ListeningRoomHost
    )
}

private const val QUEUE_SAVE_INTERVAL_MS = 30_000L

private fun Song.checkedAs() = "$id ${contentUri.authority} " +
    (contentUri.getQueryParameter("u") ?: contentUri.getQueryParameter("apiKey") ?: contentUri.getQueryParameter("ApiKey") ?: contentUri.getQueryParameter("api_key"))
