@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.ui.playback

import android.app.Application
import android.widget.Toast
import `in`.caffeinelabs.cassettecat.R
import android.graphics.Bitmap
import android.media.AudioManager
import android.util.Base64
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.LibraryRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.streaming.ServerAddresses
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.library.isFromAnotherDevice
import `in`.caffeinelabs.cassettecat.data.library.local.LocalLibraryRepository
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteState
import `in`.caffeinelabs.cassettecat.data.device.HandoffTrack
import `in`.caffeinelabs.cassettecat.data.device.findAllInLibrary
import `in`.caffeinelabs.cassettecat.data.device.matchInLibrary
import `in`.caffeinelabs.cassettecat.data.listeningroom.ListeningRoomRole
import `in`.caffeinelabs.cassettecat.data.listeningroom.ListeningRoomState
import `in`.caffeinelabs.cassettecat.data.listeningroom.LocalListeningRoomRepository
import `in`.caffeinelabs.cassettecat.data.listeningroom.NearbyListeningRoom
import `in`.caffeinelabs.cassettecat.data.listeningroom.RoomSnapshot
import `in`.caffeinelabs.cassettecat.data.listeningroom.RoomTrack
import `in`.caffeinelabs.cassettecat.data.playback.EmbeddedLyricsLoader
import `in`.caffeinelabs.cassettecat.data.playback.SmartShuffle
import `in`.caffeinelabs.cassettecat.data.playback.LocalLrcLoader
import `in`.caffeinelabs.cassettecat.data.playback.LrcLibClient
import `in`.caffeinelabs.cassettecat.data.playback.LyricLine
import `in`.caffeinelabs.cassettecat.data.playback.PlaybackRepository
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
import `in`.caffeinelabs.cassettecat.data.stats.countsAsPlay
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinLibraryRepository
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicLibraryRepository
import `in`.caffeinelabs.cassettecat.ui.components.loadSongArtwork
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import kotlinx.coroutines.CancellationException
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
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.random.Random

private const val POSITION_TICK_ACTIVE_MS = 250L
private const val POSITION_TICK_IDLE_MS = 1000L
private const val SAVE_EVERY_N_TICKS = 40 // ~10s at POSITION_TICK_ACTIVE_MS
// A song already past this when it starts was started there on purpose, so a saved place doesn't move it.
private const val GIVEN_START_MS = 3_000L
private const val SCROBBLE_MAX_WAIT_MS = 4 * 60 * 1000L
private const val QUEUE_UNDO_MS = 5_000L
private const val SCROBBLE_MIN_LENGTH_MS = 30_000L
private const val REPLAY_START_MS = 5_000L

internal fun countsAsScrobble(listenedMs: Long, durationMs: Long): Boolean =
    durationMs > SCROBBLE_MIN_LENGTH_MS && listenedMs >= minOf(durationMs / 2, SCROBBLE_MAX_WAIT_MS)
private const val AUTOPLAY_BATCH_SIZE = 20
private const val AUTOPLAY_SAME_ARTIST_WEIGHT = 4.0
private const val AUTOPLAY_COLLABORATION_WEIGHT = 2.5
private const val AUTOPLAY_SHARED_GENRE_WEIGHT = 2.0
private const val AUTOPLAY_RELATED_GENRE_WEIGHT = 1.0
private const val AUTOPLAY_ERA_PROXIMITY_WEIGHT = 1.0
private const val AUTOPLAY_FAVORITE_WEIGHT = 1.5
// Orders the server's sounds-alike picks by its 0-to-1 score, a close match counting about as much as the same artist.
private const val AUTOPLAY_SOUNDS_ALIKE_WEIGHT = 4.0

private class CurrentListen(val song: Song) {
    var listenedMs = 0L
    var counted = false
    var scrobbled = false
    var positionMs = 0L
}
private data class LyricsRequest(val song: Song?, val embeddedLyrics: String?, val lrcLibEnabled: Boolean, val tracksLoaded: Boolean)

private const val AUTOPLAY_PLAYED_TOGETHER_WEIGHT = 3.0
private const val PLAYED_TOGETHER_WINDOW_MS = 30 * 60 * 1000L
// Pushed down rather than left out, so a small library still has something to play.
private const val PLAYED_RECENTLY_FACTOR = 0.2
private const val PLAYED_RECENTLY_MS = 24 * 60 * 60 * 1000L

/** How many times each song, by [songMatchKey], was played within half an hour of a play of [seed]. */
internal fun playedNear(seed: Song, listens: List<Listen>): Map<String, Int> {
    val seedKey = songMatchKey(seed.title, seed.artist)
    // Monthly totals from before single listens were kept say nothing about what played together.
    val plays = listens.filter { it.counted && it.plays == null }.sortedBy { it.at }
    val keys = plays.map { songMatchKey(it.title, it.artist) }
    val counts = HashMap<String, Int>()
    keys.forEachIndexed { i, key ->
        if (key != seedKey) return@forEachIndexed
        val at = plays[i].at
        var j = i - 1
        while (j >= 0 && at - plays[j].at <= PLAYED_TOGETHER_WINDOW_MS) counts.merge(keys[j--], 1, Int::plus)
        j = i + 1
        while (j < plays.size && plays[j].at - at <= PLAYED_TOGETHER_WINDOW_MS) counts.merge(keys[j++], 1, Int::plus)
    }
    counts.remove(seedKey)
    return counts
}

// Enough to carry on listening without sending a whole library.
private const val HANDOFF_QUEUE_LIMIT = 100
private const val DESKTOP_CHECK_IN_MS = 1_500L
// Kept under the six seconds after which the computer stops showing the phone.
private const val DESKTOP_BACKGROUND_CHECK_IN_MS = 4_000L
private const val DESKTOP_PAUSED_CHECK_IN_MS = 10 * 60 * 1000L
private const val DESKTOP_IDLE_CHECK_IN_MS = 30_000L
// The computer accepts check-ins up to 64 KB.
private const val DESKTOP_ARTWORK_MAX_CHARS = 48_000

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = PlaybackRepository(app)
    private val connection: Job
    private val listeningRoomRepository = LocalListeningRoomRepository(app)
    private val desktop = DesktopRemoteRepository.getInstance(app)

    // The phone's own player. Stats, scrobbling, saving and autoplay always read this.
    private val localState: StateFlow<PlaybackUiState> = repository.state

    // What the app shows and controls: the paired computer while the phone controls it, otherwise this phone.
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

    private val lrcLibClient = LrcLibClient(app)
    private val localLrcLoader = LocalLrcLoader(app)
    private val embeddedLyricsLoader = EmbeddedLyricsLoader(app)
    private val serviceSettingsRepository = ServiceSettingsRepository(app)
    private val appPreferencesRepository = AppPreferencesRepository(app)
    private val appPreferences = appPreferencesRepository.preferences
        .stateIn(viewModelScope, SharingStarted.Eagerly, `in`.caffeinelabs.cassettecat.data.settings.AppPreferences())
    private val _syncedLyrics = MutableStateFlow<List<LyricLine>?>(null)
    val syncedLyrics: StateFlow<List<LyricLine>?> = _syncedLyrics.asStateFlow()
    // The song the lyrics above belong to; for a moment after a change they're still the previous song's.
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
    val monthlyStats: StateFlow<Map<String, MonthlyStats>> = statsRepository.monthlyStats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val listens: Flow<List<Listen>> = statsRepository.listens
    private val scrobbleManager = `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleManager(app, viewModelScope)
    private var hasAttemptedRestore = false
    private var currentListen: CurrentListen? = null

    private class HeardPlace(val songId: String, val positionMs: Long, val durationMs: Long)
    // Null until the saved places have loaded, so nothing is saved over them before then.
    private var resumePositions: Map<String, Long>? = null
    // Two servers can give a song the same id, so a server song's place is kept under its server too.
    private val resumeServerFlow = streamingServerRepository.config(StreamingProtocol.SUBSONIC)
        .combine(streamingServerRepository.config(StreamingProtocol.JELLYFIN)) { subsonic, jellyfin ->
            mapOf(MusicSource.Subsonic to "${subsonic.serverUrl} ${subsonic.username}", MusicSource.Jellyfin to "${jellyfin.serverUrl} ${jellyfin.username}")
        }
    private var resumeServers: Map<MusicSource, String> = emptyMap()
    private fun resumeKey(song: Song) = resumeServers[song.source]?.let { "$it ${song.id}" } ?: song.id
    private var lastHeard: HeardPlace? = null
    // A song's place is only kept once it has had its chance to pick up from the saved one.
    // By id and account, so a same-id song from another account isn't taken for the one checked.
    private var resumeChecked: String? = null
    // Taken when the song starts, so a change of server settings while it plays can't move its place to another server.
    private var resumeCheckedKey: String? = null
    private fun placeKey(song: Song) = resumeCheckedKey?.takeIf { song.checkedAs() == resumeChecked } ?: resumeKey(song)
    // A song started at a place it was given, such as one moved from the computer, doesn't jump to its saved place.
    private var givenStartId: String? = null

    // Media3 doesn't push continuous position updates, so poll while playing.
    private var tickerJob: Job? = null
    private val queueSaves = Mutex()

    init {
        repository.onQueueExhausted = { viewModelScope.launch { maybeAutoplay(queueEnded = true) } }
        // Nearing the end only tops the queue up, so a paused or just-restored queue stays where it is.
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
        // Playing anything outside the mix ends it.
        viewModelScope.launch {
            localState.map { it.currentSong?.id }.distinctUntilChanged().collect { id ->
                // No song for a moment, such as while a new queue is put in place, isn't leaving the mix.
                if (id != null && mix?.songIds?.contains(id) == false) mix = null
            }
        }
        viewModelScope.launch {
            desktop.state.map { it.controlling }.distinctUntilChanged().collect { controlling ->
                if (controlling && localState.value.isPlaying) repository.pause()
            }
        }
        // While this phone plays and a computer is paired, the computer sees it and can send it commands.
        viewModelScope.launch {
            combine(desktop.state, localState) { state, local ->
                local.currentSong?.takeIf { state.address != null && !state.controlling && !state.disconnected && !state.offlineBlackout && !it.isFromAnotherDevice }
                    ?.let { it to local.isPlaying }
            }.distinctUntilChanged().collectLatest { playing ->
                val (song, isPlaying) = playing ?: return@collectLatest
                // After a long pause the check-ins slow down to save battery; the computer keeps showing the phone.
                val idleAt = if (isPlaying) Long.MAX_VALUE else SystemClock.elapsedRealtime() + DESKTOP_PAUSED_CHECK_IN_MS
                // The first check-in goes out at once; the cover follows only when the computer asks for it.
                var sendArtwork = false
                while (true) {
                    val artwork = if (sendArtwork) desktopArtwork(song) else null
                    val reply = desktop.checkIn(song, isPlaying, repository.currentPositionMs(), mediaVolumePercent(), artwork)
                    sendArtwork = reply.needsArtwork
                    reply.commands.forEach(::runDesktopCommand)
                    if (reply.playNext.isNotEmpty()) launch { playNextFromDesktop(reply.playNext) }
                    delay(
                        when {
                            SystemClock.elapsedRealtime() >= idleAt -> DESKTOP_IDLE_CHECK_IN_MS
                            desktop.isInFront -> DESKTOP_CHECK_IN_MS
                            else -> DESKTOP_BACKGROUND_CHECK_IN_MS
                        }
                    )
                }
            }
        }
        viewModelScope.launch {
            listeningRoomRepository.snapshots.collect { snapshot ->
                if (listeningRoom.value.role == ListeningRoomRole.GUEST) applyRoomSnapshot(snapshot)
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
            combine(
                playbackState.map { it.currentSong }.distinctUntilChanged(),
                favoritesRepository.favoriteIds,
                radioFavoritesRepository.favoriteStations
            ) { song, favoriteIds, stations ->
                when (song?.source) {
                    null -> false
                    MusicSource.Radio -> stations.any { it.uuid == song.id.removePrefix("radio:") }
                    else -> song.id in favoriteIds
                }
            }.collect { _isCurrentSongFavorite.value = it }
        }
        viewModelScope.launch {
            localState.map { it.currentSong }.distinctUntilChanged().collect { song ->
                if (song != null) {
                    if (song.source != MusicSource.Radio) scrobbleManager.onTrackStarted(song)
                    savePlaybackState()
                }
            }
        }
        viewModelScope.launch {
            resumeServers = resumeServerFlow.first()
            resumePositions = stateRepository.loadResumePositions()
            // By id and account, as saving a song's tags publishes the same song again, while two servers, or two
            // accounts on one, can share an id.
            localState.map { it.currentSong }
                .distinctUntilChanged { a, b -> a?.checkedAs() == b?.checkedAs() }
                .collect(::resumeWhereLeft)
        }
        viewModelScope.launch {
            serviceSettingsRepository.settings.map { it.offlineBlackoutMode }
                .combine(localState.map { it.currentSong }) { offline, song -> offline to song }
                .collect { (offline, song) ->
                    if (offline && song != null && song.source != MusicSource.Local) {
                        pause()
                        repository.stop()
                    }
                }
        }
        viewModelScope.launch {
            playbackState.map { Triple(it.currentSong, it.currentLyrics, it.tracksLoaded) }
                .combine(serviceSettingsRepository.settings) { (song, embedded, tracksLoaded), settings ->
                    // Only a song on the phone waits for its file's tags before going online.
                    LyricsRequest(song, embedded, settings.isEnabled(ExternalService.LRCLIB), tracksLoaded || song?.source != MusicSource.Local)
                }
                .distinctUntilChanged()
                .collectLatest { request ->
                    val song = request.song
                    val embedded = request.embeddedLyrics
                    // Lyrics stay up while the same song is looked at again, and a new song shows nothing
                    // until its lyrics are known, so neither the instrumental view nor stale text flashes.
                    if (song?.id != _lyricsSongId.value) {
                        _syncedLyrics.value = null
                        _fallbackLyrics.value = null
                        _lyricsProvider.value = null
                        _isLoadingLyrics.value = true
                        _lyricsSongId.value = song?.id
                    }
                    val localSong = song?.takeIf { it.source == MusicSource.Local }
                    suspend fun loadLocalFile(): Boolean {
                        val lrc = localSong?.let { localLrcLoader.loadFor(it) } ?: return false
                        _syncedLyrics.value = lrc
                        _lyricsProvider.value = "Local file"
                        return true
                    }
                    suspend fun loadEmbedded(): Boolean {
                        val text = embedded?.takeIf { it.isNotBlank() }
                            ?: localSong?.let { embeddedLyricsLoader.loadFor(it) }?.takeIf { it.isNotBlank() }
                            ?: return false
                        // Files often carry timed LRC text rather than plain lyrics; those follow the song.
                        val timed = parseLrc(text)
                        if (timed.isNotEmpty()) _syncedLyrics.value = timed else _fallbackLyrics.value = text
                        _lyricsProvider.value = "Embedded metadata"
                        return true
                    }
                    // Lyrics picked by hand come first, so a pick isn't undone by the song's own lyrics next time.
                    // Lyrics picked while this loads are newer than anything it finds, so they're left on screen.
                    val picksBefore = manualLyricsPicks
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
                    // A song on the phone may carry its own lyrics, which are only known once the player has
                    // opened the file; this runs again then.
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
            // On a cold start, such as Open with, the queue can arrive before the player is connected.
            connection.join()
            if (!playOnControlledDesktop(picked)) repository.playQueue(songs, startIndex, shuffle)
        }
    }

    /** Starts [songs], shuffled or from [startIndex]; [onFirstPlay] runs when nothing was playing, to open Now Playing. */
    fun play(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false, onFirstPlay: () -> Unit) {
        if (songs.isEmpty()) return
        val wasIdle = playbackState.value.currentSong == null
        if (shuffle) shuffleAll(songs) else playQueue(songs, startIndex)
        if (wasIdle) onFirstPlay()
    }

    fun setFavorite(song: Song, favorite: Boolean) {
        viewModelScope.launch {
            likeEdits.withLock {
                favoritesRepository.setFavorite(song.id, favorite)
                // Stations aren't songs, and the computer's songs are loved by the computer.
                if (song.source != MusicSource.Radio && song.source != MusicSource.Desktop) scrobbleManager.love(listOf(song), favorite)
            }
        }
    }

    fun syncLikes(songs: List<Song>) {
        viewModelScope.launch {
            // A like is saved and queued before the sync reads the likes, or else the sync sees it as newer.
            likeEdits.withLock {
                val liked = favoritesRepository.favoriteIds.first()
                scrobbleManager.syncLikes(songs.filter { it.source != MusicSource.Desktop && it.source != MusicSource.Radio }, liked)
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

    // While this phone controls the computer, picked songs play there. When the computer doesn't have them they play
    // here instead, and the computer stops, so only one device plays.
    private suspend fun playOnControlledDesktop(songs: List<Song>): Boolean {
        val first = songs.firstOrNull()
        if (controlledDesktop.value == null || first == null || first.source == MusicSource.Radio || first.isFromAnotherDevice) {
            desktop.setControlling(false)
            return false
        }
        if (desktop.handOff(songs.take(HANDOFF_QUEUE_LIMIT), 0, true)) return true
        stopControllingDesktop()
        return false
    }

    private suspend fun stopControllingDesktop() {
        desktop.sendAction("pause")
        desktop.setControlling(false)
    }

    fun playInstantMix(seed: Song) = startMix { seed }

    /** Starts from the most-played of [songs], such as an album or playlist, or any of them when none was played. */
    fun playInstantMix(songs: List<Song>) {
        val mixable = songs.filterNot { it.isFromAnotherDevice }
        if (mixable.isEmpty()) return
        startMix {
            val plays = playCounts()
            mixable.maxBy { plays[it.id] ?: 0 }.takeIf { (plays[it.id] ?: 0) > 0 } ?: mixable.random()
        }
    }

    // Choosing the seed is part of the pending start, so a newer queue or mix cancels it too.
    private fun startMix(pickSeed: suspend () -> Song) {
        if (isFollowingRoomHost()) return
        mixStart?.cancel()
        mixStart = viewModelScope.launch {
            val seed = pickSeed()
            val picks = pickSongs(seed, setOf(seed.id) + repository.skipTracker.skippedSongIds(), seed, soundsAlike(seed))
            // Stopped, or something else was queued while the songs were picked, which wins.
            if (!isActive) return@launch
            // Set first, so the mix's own first song doesn't read as something else being played.
            mix = InstantMix(seed, picks.mapTo(mutableSetOf(seed.id)) { it.id })
            startQueue(listOf(seed) + picks)
            Toast.makeText(getApplication(), getApplication<Application>().getString(R.string.instant_mix_from, seed.title), Toast.LENGTH_SHORT).show()
        }
    }

    /** Stops a mix that's playing or still being picked, else starts one from [song]. */
    fun toggleInstantMix(song: Song) {
        if (mix != null || mixStart?.isActive == true) stopInstantMix() else playInstantMix(song)
    }

    /** Stops topping up the queue; the songs already in it stay. */
    private fun stopInstantMix() {
        mixStart?.cancel()
        mix = null
    }

    // Once per process: takes on a queue that's already playing, or restores the saved one into an idle session.
    fun restoreIfNeeded(allSongs: List<Song>) {
        if (allSongs.isEmpty() || hasAttemptedRestore) return
        hasAttemptedRestore = true
        viewModelScope.launch {
            // The player may already be playing, started from the notification while the app was closed.
            connection.join()
            val songsById = allSongs.associateBy { it.id }
            val resume = appPreferences.value.resumeQueueOnLaunch
            // History is restored before a queue is taken on: a paused one saves the playback state, history included.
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
            // The place is otherwise read on a song change or while playing, and the restored song can already be
            // showing from before the player had it, so the saved place wouldn't appear until play.
            _positionMs.value = repository.currentPositionMs()
        }
    }
    private var sleepTimerJob: Job? = null
    private val _sleepTimerEndMs = MutableStateFlow<Long?>(null)
    val sleepTimerEndMs: StateFlow<Long?> = _sleepTimerEndMs.asStateFlow()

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

    fun startSleepTimer(
        durationMs: Long,
        finishTrack: Boolean = _sleepTimerFinishTrack.value,
        fadeOut: Boolean = _sleepTimerFadeOut.value,
        fadeSeconds: Int = _sleepTimerFadeSeconds.value
    ) {
        sleepTimerJob?.cancel()
        val effectiveDurationMs = if (durationMs == -1L) {
            (localState.value.durationMs - _positionMs.value).coerceAtLeast(1_000L)
        } else {
            durationMs
        }
        _sleepTimerEndMs.value = SystemClock.elapsedRealtime() + effectiveDurationMs
        sleepTimerJob = viewModelScope.launch {
            var fadeStarted = false
            try {
                var remainingMs = effectiveDurationMs
                // Waiting for the song to finish moves the end to wherever the song playing then finishes.
                if (finishTrack && durationMs != -1L) {
                    delay(effectiveDurationMs)
                    remainingMs = (localState.value.durationMs - _positionMs.value).coerceAtLeast(1_000L)
                    _sleepTimerEndMs.value = SystemClock.elapsedRealtime() + remainingMs
                }
                val fadeMs = if (fadeOut) (fadeSeconds * 1000L).coerceAtMost(remainingMs / 2) else 0L
                val preFadeMs = (remainingMs - fadeMs).coerceAtLeast(0L)
                if (preFadeMs > 0) {
                    delay(preFadeMs)
                }
                if (fadeOut && fadeMs > 0) {
                    repository.setVolumeOverrideActive(true)
                    fadeStarted = true
                    val steps = 20
                    val stepDelay = fadeMs / steps
                    for (i in 1..steps) {
                        delay(stepDelay)
                        repository.setFadeFraction(1f - (i.toFloat() / steps.toFloat()))
                    }
                }
                if (localState.value.isPlaying) togglePlayPause()
            } finally {
                if (fadeStarted) {
                    repository.setFadeFraction(1f)
                    repository.setVolumeOverrideActive(false)
                }
                if (coroutineContext[Job] === sleepTimerJob) {
                    sleepTimerJob = null
                    _sleepTimerEndMs.value = null
                }
            }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _sleepTimerEndMs.value = null
    }

    suspend fun transferToDesktop(): Boolean {
        val local = localState.value
        val current = local.currentSong
        // With a song to carry over, control moves only once the computer has taken it.
        val handedOver = current == null || current.source == MusicSource.Radio || current.isFromAnotherDevice ||
            desktop.handOff(listOf(current) + local.upNext.take(HANDOFF_QUEUE_LIMIT), repository.currentPositionMs(), local.isPlaying)
        if (handedOver) desktop.setControlling(true)
        return handedOver
    }

    fun transferToPhone(library: List<Song>) {
        mixStart?.cancel()
        val remote = desktop.controlledState.value
        val matched = remote?.currentSong?.let { matchInLibrary(listOf(it) + remote.upNext, library) }.orEmpty()
        desktop.setControlling(false)
        if (matched.isEmpty() || isFollowingRoomHost()) return
        desktop.sendAction("pause")
        val positionMs = desktop.positionMs.value
        val playing = remote?.isPlaying == true
        givenStartId = matched.first().id
        viewModelScope.launch {
            repository.playQueue(matched, startIndex = 0, startPositionMs = positionMs, playWhenReady = playing)
        }
    }

    private suspend fun playNextFromDesktop(tracks: List<HandoffTrack>) {
        val library = librariesBySource.values.flatMap { library -> runCatching { library.getSongs() }.getOrDefault(emptyList()) }
        val songs = findAllInLibrary(tracks, library)
        if (songs.isNotEmpty()) addToUpNext(songs)
    }

    private fun runDesktopCommand(command: String) {
        when (command) {
            "play" -> repository.play()
            "pause" -> repository.pause()
            "next" -> repository.skipNext()
            "previous" -> repository.skipPrevious()
            "handoff" -> desktop.requestTransfer(toDesktop = true)
            "disconnect" -> desktop.disconnect()
            "sync" -> viewModelScope.launch { desktop.syncWithDesktop() }
            else -> when {
                command.startsWith("seek:") -> command.removePrefix("seek:").toLongOrNull()?.let(repository::seekTo)
                command.startsWith("volume:") -> command.removePrefix("volume:").toIntOrNull()?.let(::setMediaVolumePercent)
            }
        }
    }

    private val audioManager get() = getApplication<Application>().getSystemService(AudioManager::class.java)

    private fun mediaVolumePercent(): Int {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }

    private fun setMediaVolumePercent(percent: Int) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (percent.coerceIn(0, 100) * max + 50) / 100, 0)
    }

    // Kept for the current song, so pausing and resuming doesn't load and encode the cover again.
    private var desktopArtworkFor: Pair<String, String?>? = null

    // A cover that can't be loaded, or is too large for the computer to accept, is left out rather than failing
    // the check-in.
    private suspend fun desktopArtwork(song: Song): String? {
        desktopArtworkFor?.takeIf { it.first == song.id }?.let { return it.second }
        val encoded = runCatching {
            loadSongArtwork(getApplication(), song, thumbnail = true)?.let { cover ->
                withContext(Dispatchers.Default) {
                    val bytes = java.io.ByteArrayOutputStream()
                        .also { cover.compress(Bitmap.CompressFormat.JPEG, 75, it) }
                        .toByteArray()
                    Base64.encodeToString(bytes, Base64.NO_WRAP).takeIf { it.length <= DESKTOP_ARTWORK_MAX_CHARS }
                }
            }
        }.getOrElse {
            if (it is CancellationException) throw it
            null
        }
        desktopArtworkFor = song.id to encoded
        return encoded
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

    fun moveInUpNext(fromIndex: Int, toIndex: Int) {
        when {
            controlledDesktop.value != null -> desktop.moveInQueue(fromIndex, toIndex)
            !isFollowingRoomHost() -> repository.moveInUpNext(fromIndex, toIndex)
        }
    }
    // Changing the queue while a mix is still being picked keeps the change, as the mix would replace the queue.
    fun addToUpNext(songs: List<Song>): Boolean {
        mixStart?.cancel()
        return !isFollowingRoomHost() && repository.addToUpNext(songs)
    }

    fun addToEndOfQueue(songs: List<Song>): Boolean {
        mixStart?.cancel()
        return !isFollowingRoomHost() && repository.addToEndOfQueue(songs)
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

    // A save that's been sent finishes before the next starts, even when the song changes meanwhile, so an older
    // place can't reach the server last. One that fails isn't tried again: the next play, pause or song saves it.
    private suspend fun saveQueue(current: Song, upNext: List<Song>, positionMs: Long) =
        queueSaves.withLock { withContext(NonCancellable) { subsonicLibrary.saveQueue(current, upNext, positionMs) } }
    fun seekTo(positionMs: Long) {
        if (controlledDesktop.value != null) return desktop.seek(positionMs)
        if (isFollowingRoomHost()) return
        repository.seekTo(positionMs)
        _positionMs.value = positionMs
        // While a song plays, the half-minute save picks up the new place.
        val state = localState.value
        val current = state.currentSong
        if (playedSinceLaunch && !state.isPlaying && current?.source == MusicSource.Subsonic) {
            viewModelScope.launch { saveQueue(current, state.upNext, positionMs) }
        }
    }

    fun startListeningRoom() = listeningRoomRepository.startRoom {
        localState.value.currentSong?.let { listOf(it) + localState.value.upNext } ?: emptyList()
    }
    fun findNearbyListeningRooms() = listeningRoomRepository.findNearbyRooms()
    fun stopFindingNearbyListeningRooms() = listeningRoomRepository.stopFindingNearbyRooms()
    fun joinListeningRoom(room: NearbyListeningRoom) = listeningRoomRepository.joinRoom(room)
    fun joinListeningRoomManually(address: String) = listeningRoomRepository.joinRoomManually(address)
    fun leaveListeningRoom() {
        cachedGuestLibrary = null
        listeningRoomRepository.leaveRoom()
    }

    fun toggleFavoriteForCurrentSong() {
        val song = playbackState.value.currentSong?.takeIf { it.source != MusicSource.Desktop } ?: return
        val newValue = !_isCurrentSongFavorite.value
        _isCurrentSongFavorite.value = newValue
        viewModelScope.launch {
            runCatching {
                if (song.source == MusicSource.Radio) {
                    if (newValue) {
                        radioFavoritesRepository.add(song.toRadioStation())
                    } else {
                        radioFavoritesRepository.remove(song.id.removePrefix("radio:"))
                    }
                } else {
                    librariesBySource[song.source]?.setFavorite(song.id, newValue)
                    likeEdits.withLock {
                        favoritesRepository.setFavorite(song.id, newValue)
                        scrobbleManager.love(listOf(song), newValue)
                    }
                }
            }.onFailure { _isCurrentSongFavorite.value = !newValue }
        }
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = viewModelScope.launch {
            var tick = 0
            var lastTickRealtime = SystemClock.elapsedRealtime()
            while (true) {
                val hasSubscribers = _positionMs.subscriptionCount.value > 0
                val tickDelay = if (hasSubscribers) POSITION_TICK_ACTIVE_MS else POSITION_TICK_IDLE_MS

                _positionMs.value = repository.currentPositionMs()

                val nowRealtime = SystemClock.elapsedRealtime()
                val deltaMs = (nowRealtime - lastTickRealtime).coerceAtLeast(0L)
                lastTickRealtime = nowRealtime

                val listenable = localState.value.currentSong?.takeIf { it.source != MusicSource.Radio }
                val positionMs = _positionMs.value
                val replayed = currentListen?.let { it.counted && positionMs < REPLAY_START_MS && positionMs < it.positionMs } == true
                if (currentListen?.song?.id != listenable?.id || replayed) {
                    finishListen()
                    currentListen = listenable?.let(::CurrentListen)
                }
                currentListen?.let {
                    it.listenedMs += deltaMs
                    it.positionMs = positionMs
                }
                // A room's guest hears the host's place, which isn't theirs to keep.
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
                maybeRecordPlay()
                delay(tickDelay)
            }
        }
    }

    private fun maybeRecordPlay() {
        if (!appPreferences.value.listeningStatsEnabled) return
        val listen = currentListen ?: return
        val durationMs = localState.value.durationMs
        if (countsAsPlay(listen.listenedMs, durationMs)) listen.counted = true
        if (!listen.scrobbled && countsAsScrobble(listen.listenedMs, durationMs)) {
            listen.scrobbled = true
            scrobbleManager.onTrackPlayed(listen.song)
        }
    }

    private fun finishListen() {
        if (!appPreferences.value.listeningStatsEnabled) return
        // Skips are logged too, for listening time, but only a counted listen is a play.
        val current = currentListen?.takeIf { it.listenedMs > 0 } ?: return
        val song = current.song
        val listen = Listen(
            System.currentTimeMillis(), song.title, song.artist, song.album, song.genres.firstOrNull().orEmpty(), current.listenedMs, song.id,
            counted = current.counted
        )
        statsRepository.record(listen)
        desktop.queueListen(listen)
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
        // The song before keeps the place last heard in it, as a pause can come before the ticker saves it.
        lastHeard?.takeIf { it.songId != place.songId }?.let(::rememberPlace)
        // Kept as the last heard place too, so a song change doesn't save the older ticker place over it.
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
        // Radio keeps its own queue, so the saved music queue survives listening to a station.
        if (localState.value.currentSong?.source == MusicSource.Radio) return
        val snapshot = repository.snapshotForSave() ?: return
        viewModelScope.launch { stateRepository.save(snapshot) }
    }

    private fun publishRoomSnapshot() {
        val current = localState.value.currentSong ?: return
        val queue = listOf(current) + localState.value.upNext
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

    // Keeps topping up from the song it started with, whether or not Autoplay is on.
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
    // The queue ran out while songs were being picked, so the picks have to start playing again rather than wait.
    private var queueEndedWhilePicking = false

    private suspend fun maybeAutoplay(queueEnded: Boolean) {
        if (autoplayInFlight) {
            if (queueEnded) queueEndedWhilePicking = true
            return
        }
        if (!appPreferences.value.autoplayEnabled && mix == null) return
        // A host's own mix keeps going; Autoplay doesn't run in a room.
        val role = listeningRoom.value.role
        if (role == ListeningRoomRole.GUEST || (role == ListeningRoomRole.HOST && mix == null)) return
        if (localState.value.upNext.size > 1) return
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
        // The picks were for a queue since replaced, whose own call for songs was turned away while they were picked.
        if (picksDropped) maybeAutoplay(endedWhilePicking)
    }

    /** False when the songs picked were for a mix or queue that has since changed, and were dropped. */
    private suspend fun performAutoplay(queueEnded: Boolean): Boolean {
        val state = localState.value
        val mix = mix
        val queue = repository.queueGeneration
        val exclude = (state.history.map { it.id } + state.upNext.map { it.id } + repository.skipTracker.skippedSongIds() +
            listOfNotNull(state.currentSong?.id)).toSet()
        val seed = mix?.seed ?: state.currentSong
        val previous = state.upNext.lastOrNull() ?: state.currentSong
        // A long mix runs out of songs it hasn't played, and then may come back to the older ones.
        val soundsAlike = soundsAlike(seed)
        val picks = pickSongs(seed, exclude + mix?.songIds.orEmpty(), previous, soundsAlike)
            .ifEmpty { if (mix != null) pickSongs(seed, exclude, previous, soundsAlike) else emptyList() }
        // A mix or another queue was started, or the mix stopped, while these were picked.
        if (mix !== this.mix || queue != repository.queueGeneration) return false
        mix?.songIds?.addAll(picks.map { it.id })
        if (picks.isNotEmpty()) {
            val latest = localState.value
            val isActivelyPlayingOrPreparing = latest.currentSong != null && (latest.isPlaying || latest.playWhenReady || latest.isBuffering)
            if (!(queueEnded || queueEndedWhilePicking) || isActivelyPlayingOrPreparing) {
                repository.addToEndOfQueue(picks)
            } else {
                repository.continueWithAutoplay(picks)
            }
        }
        return true
    }

    private suspend fun playCounts(): Map<String, Int> {
        val playCounts = HashMap<String, Int>()
        statsRepository.monthlyStats.first().values.forEach { month ->
            month.songPlayCounts.forEach { (songId, count) -> playCounts[songId] = (playCounts[songId] ?: 0) + count }
        }
        return playCounts
    }

    private suspend fun soundsAlike(seed: Song?): Map<String, Double> =
        seed?.takeIf { it.source == MusicSource.Subsonic && StreamingProtocol.SUBSONIC !in ServerAddresses.offline.value }
            ?.let { subsonicLibrary.soundsAlike(it.id) }.orEmpty()

    private suspend fun pickSongs(seed: Song?, exclude: Set<String>, previous: Song?, soundsAlike: Map<String, Double>): List<Song> {
        val available = librariesBySource.values.flatMap { library ->
            runCatching { library.getSongs() }.getOrDefault(emptyList())
        }.filterNot { it.id in exclude }
        if (available.isEmpty()) return emptyList()

        val listens = statsRepository.listens.first()
        val playedTogether = seed?.let { playedNear(it, listens) }.orEmpty()
        val now = System.currentTimeMillis()
        val playedRecently = listens.filter { now - it.at < PLAYED_RECENTLY_MS }.mapTo(HashSet()) { songMatchKey(it.title, it.artist) }
        val playCounts = playCounts()
        val seedArtists = seed?.artist?.splitArtists()?.map { it.lowercase() }?.toSet().orEmpty()
        val seedGenres = seed?.genres?.map { it.lowercase() }?.toSet().orEmpty()
        val seedYear = seed?.releaseYear

        val weighted = available.map { song ->
            var weight = 1.0
            val candidateArtists = song.artist.splitArtists().map { it.lowercase() }.toSet()
            if (seed != null && song.artist.isNotBlank() && song.artist.equals(seed.artist, ignoreCase = true)) {
                weight += AUTOPLAY_SAME_ARTIST_WEIGHT
            } else if (candidateArtists.any { it in seedArtists }) {
                weight += AUTOPLAY_COLLABORATION_WEIGHT
            }
            if (song.genres.any { it.lowercase() in seedGenres }) {
                weight += AUTOPLAY_SHARED_GENRE_WEIGHT
            } else if (song.genres.any { cg -> seedGenres.any { sg -> cg.contains(sg, ignoreCase = true) || sg.contains(cg, ignoreCase = true) } }) {
                weight += AUTOPLAY_RELATED_GENRE_WEIGHT
            }
            if (seedYear != null && song.releaseYear != null && kotlin.math.abs(seedYear - song.releaseYear) <= 5) {
                weight += AUTOPLAY_ERA_PROXIMITY_WEIGHT
            }
            if (song.isFavorite) weight += AUTOPLAY_FAVORITE_WEIGHT
            weight += AUTOPLAY_SOUNDS_ALIKE_WEIGHT * (soundsAlike[song.id] ?: 0.0)
            weight += ln((playCounts[song.id] ?: 0) + 1.0)
            val key = songMatchKey(song.title, song.artist)
            weight += AUTOPLAY_PLAYED_TOGETHER_WEIGHT * ln((playedTogether[key] ?: 0) + 1.0)
            if (key in playedRecently) weight *= PLAYED_RECENTLY_FACTOR
            song to weight
        }
        // Songs the server says sound alike come first, as its picks are the best guess there is. The rest stay in reach
        // so spreading out artists can still pull one forward.
        val (matched, rest) = weighted.partition { it.first.id in soundsAlike }
        val picks = weightedSampleWithoutReplacement(matched, AUTOPLAY_BATCH_SIZE) +
            weightedSampleWithoutReplacement(rest, AUTOPLAY_BATCH_SIZE)
        return SmartShuffle.spreadArtists(picks.toMutableList(), previous).take(AUTOPLAY_BATCH_SIZE)
    }

    private fun <T> weightedSampleWithoutReplacement(items: List<Pair<T, Double>>, count: Int): List<T> =
        items.map { (item, weight) -> item to Random.nextDouble().pow(1.0 / weight) }
            .sortedByDescending { it.second }
            .take(count)
            .map { it.first }

    private var cachedGuestLibrary: List<Song>? = null

    private suspend fun applyRoomSnapshot(snapshot: RoomSnapshot) {
        val receivedAtElapsedMs = SystemClock.elapsedRealtime()
        val available = cachedGuestLibrary ?: librariesBySource.values.flatMap { library ->
            runCatching { library.getSongs() }.getOrDefault(emptyList())
        }.also { cachedGuestLibrary = it }
        val hostIp = listeningRoomRepository.guestHostAddress
        val resolved = snapshot.tracks.mapNotNull { track ->
            available.firstOrNull { it.matchesRoomTrack(track) }
                ?: snapshot.audioPort?.let { port ->
                    snapshot.roomToken?.let { token -> hostIp?.let { ip -> track.toRelaySong(ip, port, token) } }
                }
        }
        val hostNowMs = listeningRoomRepository.hostElapsedRealtimeMs()
        // The host's position moves at its speed; older hosts don't send one, so 1× is assumed as before.
        val hostSpeed = snapshot.speed ?: 1f
        val elapsedMs = when {
            !snapshot.isPlaying -> 0L
            // With the host's clock known, the time on the network counts too, not just the time spent here.
            hostNowMs != null && snapshot.capturedAtMs != null -> hostNowMs - snapshot.capturedAtMs
            else -> SystemClock.elapsedRealtime() - receivedAtElapsedMs
        }
        val positionMs = snapshot.positionMs + (elapsedMs * hostSpeed).toLong()
        if (resolved.isNotEmpty()) repository.applyRoomQueue(resolved, positionMs, snapshot.isPlaying, snapshot.speed)
    }

    private fun isFollowingRoomHost(): Boolean = listeningRoom.value.role == ListeningRoomRole.GUEST

    fun updateSongMetadata(updatedSong: Song) = repository.updateSongMetadata(updatedSong)

    data class QueueElsewhere(val from: String, val songs: List<Song>, val startIndex: Int, val positionMs: Long, val key: String)

    private val _queueElsewhere = MutableStateFlow<QueueElsewhere?>(null)
    val queueElsewhere: StateFlow<QueueElsewhere?> = _queueElsewhere.asStateFlow()
    // Each offer is made once: dismissing or taking it doesn't bring the same queue back.
    private val answeredQueues = mutableSetOf<String>()
    // A queue restored at launch isn't saved until it plays, so it can't replace one another device left.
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

    // Counts lyrics picked by hand, so a lyrics load that started before a pick doesn't put older lyrics back.
    private var manualLyricsPicks = 0

    fun applyManualLyrics(song: Song, synced: List<LyricLine>?, plain: String?, provider: String = "LRCLIB") {
        manualLyricsPicks++
        if (playbackState.value.currentSong?.id == song.id) {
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
        finishListen()
        listeningRoomRepository.release()
        repository.release()
    }
}

private fun Song.toRoomTrack() = RoomTrack(title, artist, album, durationMs)

private fun Song.matchesRoomTrack(track: RoomTrack): Boolean =
    roomKey(title) == roomKey(track.title) &&
        roomKey(artist) == roomKey(track.artist) &&
        roomKey(album) == roomKey(track.album) &&
        abs(durationMs - track.durationMs) <= 2_000L

private fun roomKey(value: String): String = value.trim().lowercase()

private fun RoomTrack.toRelaySong(hostIp: String, audioPort: Int, roomToken: String): Song {
    val id = "listeningroom:${roomKey(title)}_${roomKey(artist)}_$durationMs"
    val uri = "http://$hostIp:$audioPort/stream".toUri().buildUpon()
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

// The song's id with its server and, for a Subsonic or Jellyfin song, the account it streams from.
private fun Song.checkedAs() = "$id ${contentUri.authority} " +
    (contentUri.getQueryParameter("u") ?: contentUri.getQueryParameter("apiKey") ?: contentUri.getQueryParameter("api_key"))
