package `in`.caffeinelabs.cassettecat.ui.screens.library

import `in`.caffeinelabs.cassettecat.data.streaming.ServerSwitch
import `in`.caffeinelabs.cassettecat.R
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.inAlbumOrder
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.likeChangesSoFar
import `in`.caffeinelabs.cassettecat.data.library.serverLikes
import `in`.caffeinelabs.cassettecat.data.library.LibraryFolderRepository
import `in`.caffeinelabs.cassettecat.data.library.LibraryRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.playback.LibraryLyricsFetcher
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleManager
import `in`.caffeinelabs.cassettecat.data.settings.ExternalService
import `in`.caffeinelabs.cassettecat.data.library.SongMetadataOverridesRepository
import `in`.caffeinelabs.cassettecat.data.library.local.LocalLibraryRepository
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.DefaultSortMetric
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.ServerSongs
import `in`.caffeinelabs.cassettecat.data.streaming.DifferentServerException
import `in`.caffeinelabs.cassettecat.data.streaming.findUntrustedCertificateCause
import `in`.caffeinelabs.cassettecat.data.streaming.isSameAccountAs
import `in`.caffeinelabs.cassettecat.data.streaming.isSignedInAs
import `in`.caffeinelabs.cassettecat.data.streaming.isStill
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinLibraryRepository
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicLibraryRepository
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface LibraryUiState {
    data object Loading : LibraryUiState
    data object Empty : LibraryUiState
    data class Loaded(val songs: List<Song>, val sourceWarnings: List<String> = emptyList()) : LibraryUiState
}

enum class SongSortOrder(override val labelRes: Int, override val kind: SortKind) : SortOption {
    TITLE(AppR.string.library_sort_title, SortKind.TEXT),
    ARTIST(AppR.string.library_sort_artist, SortKind.ARTIST),
    ALBUM(AppR.string.library_sort_album, SortKind.ALBUM),
    DURATION(AppR.string.library_sort_duration, SortKind.DURATION)
}

enum class SortDirection { ASCENDING, DESCENDING }

fun SortDirection.flipped(): SortDirection =
    if (this == SortDirection.ASCENDING) SortDirection.DESCENDING else SortDirection.ASCENDING

private val LEADING_ARTICLE_REGEX = Regex("""^(the|an|a)\s+""", RegexOption.IGNORE_CASE)

// Sorting asks for the same keys thousands of times; sized for a large library.
private val sortKeys = LruCache<String, String>(8_192)

fun String.sortKey(): String = sortKeys.get(this) ?: run {
    val withoutArticle = LEADING_ARTICLE_REGEX.find(this)?.let { substring(it.value.length) } ?: this
    val clean = withoutArticle.trimStart('\'', '"', '[', '(', '{', '#', ' ', '\t', '.', '-', '_')
    clean.lowercase().ifEmpty { lowercase() }
}.also { sortKeys.put(this, it) }

private fun symbolOrNumberFirst(value: String): Int {
    val first = value.sortKey().firstOrNull() ?: return 0
    return if (first in 'a'..'z') 1 else 0
}

fun SongSortOrder.comparator(): Comparator<Song> = when (this) {
    SongSortOrder.TITLE -> compareBy<Song> { symbolOrNumberFirst(it.title) }
        .thenBy { it.title.sortKey() }
        .thenBy { it.artist.sortKey() }
    SongSortOrder.ARTIST -> compareBy<Song> { symbolOrNumberFirst(it.artist) }
        .thenBy { it.artist.sortKey() }
        .thenBy { it.title.sortKey() }
    SongSortOrder.ALBUM -> compareBy<Song> { symbolOrNumberFirst(it.album) }
        .thenBy { it.album.sortKey() }
        .thenBy { it.title.sortKey() }
    SongSortOrder.DURATION -> compareBy<Song> { it.durationMs }
        .thenBy { it.title.sortKey() }
}

data class ArtistGroup(val artist: String, val songs: List<Song>)
data class AlbumGroup(val albumId: String, val album: String, val artist: String, val songs: List<Song>)
data class GenreGroup(val genre: String, val songs: List<Song>)

data class FolderGroup(
    val folderName: String,
    val folderPath: String,
    val parentName: String?,
    val songs: List<Song>,
    val customCoverPath: String? = null
)

// Known limitation: splits band names containing delimiters (e.g. "Simon & Garfunkel").
// A slash splits only with a space beside it, so "AC/DC" stays one artist.
private val ARTIST_SPLIT_REGEX = Regex("""\s*(?:,|&|;|(?:\b(?:feat|ft)\b\.?)|\bfeaturing\b)\s*|\s+/\s*|\s*/\s+""", RegexOption.IGNORE_CASE)

fun String.splitArtists(): List<String> =
    ARTIST_SPLIT_REGEX.split(this).map { it.trim() }.filter { it.isNotEmpty() }

fun List<Song>.groupedByArtist(): List<ArtistGroup> {
    val byArtist = LinkedHashMap<String, MutableList<Song>>()
    forEach { song -> song.artist.splitArtists().forEach { name -> byArtist.getOrPut(name) { mutableListOf() }.add(song) } }
    return byArtist.map { (artist, songs) -> ArtistGroup(artist, songs) }.sortedWith(artistOrder)
}

internal val artistOrder = compareBy<ArtistGroup> { symbolOrNumberFirst(it.artist) }.thenBy { it.artist.sortKey() }

fun List<Song>.groupedByAlbum(): List<AlbumGroup> =
    groupBy { it.albumId }.map { (id, songs) -> AlbumGroup(id, songs.first().album, songs.first().artist, songs.inAlbumOrder()) }
        .sortedWith(compareBy<AlbumGroup> { symbolOrNumberFirst(it.album) }.thenBy { it.album.sortKey() })

fun Song.effectiveGenres(): List<String> = genres.ifEmpty { listOf("Unknown Genre") }

fun List<Song>.groupedByGenre(): List<GenreGroup> {
    val byGenre = LinkedHashMap<String, MutableList<Song>>()
    forEach { song -> song.effectiveGenres().forEach { genre -> byGenre.getOrPut(genre) { mutableListOf() }.add(song) } }
    return byGenre.map { (genre, songs) -> GenreGroup(genre, songs) }
        .sortedWith(compareBy<GenreGroup> { symbolOrNumberFirst(it.genre) }.thenBy { it.genre.sortKey() })
}

fun List<Song>.groupedByFolder(): List<FolderGroup> {
    val byFolder = LinkedHashMap<String, MutableList<Song>>()
    forEach { song ->
        val path = song.filePath
        if (path != null) {
            val parentFile = java.io.File(path).parentFile
            val folderPath = parentFile?.absolutePath ?: "Unknown"
            byFolder.getOrPut(folderPath) { mutableListOf() }.add(song)
        }
    }
    return byFolder.map { (path, songs) ->
        val file = java.io.File(path)
        val name = file.name.ifBlank { path }
        val parentName = file.parentFile?.name?.ifBlank { null }
        FolderGroup(name, path, parentName, songs)
    }.sortedWith(compareBy<FolderGroup> { symbolOrNumberFirst(it.folderName) }.thenBy { it.folderName.sortKey() })
}

private inline fun <reified T : Enum<T>> enumFromNameOrDefault(name: String, default: T): T =
    try { enumValueOf<T>(name) } catch (_: Exception) { default }

private data class LabeledSource(val label: String, val repository: LibraryRepository, val server: StreamingProtocol? = null)

@OptIn(FlowPreview::class)
class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val serverRepository = StreamingServerRepository(app)
    private val credentialStore = CredentialStore(app)
    private val serviceSettingsRepository = ServiceSettingsRepository(app)
    private val appPreferencesRepository = AppPreferencesRepository(app)
    private val metadataOverridesRepo = SongMetadataOverridesRepository.getInstance(app)
    private val favoritesRepository = FavoritesRepository(app)
    private val scrobbleManager = ScrobbleManager(app, viewModelScope)
    private var favoriteIds: Set<String>? = null
    private var refreshJob: Job? = null

    val isOfflineMode: StateFlow<Boolean> = serviceSettingsRepository.settings
        .map { it.offlineBlackoutMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val sources = listOf(
        LabeledSource("Local", LocalLibraryRepository(app)),
        LabeledSource("Subsonic", SubsonicLibraryRepository(serverRepository, credentialStore), StreamingProtocol.SUBSONIC),
        LabeledSource("Jellyfin", JellyfinLibraryRepository(serverRepository, credentialStore), StreamingProtocol.JELLYFIN)
    )

    private var rawSongs: List<Song> = emptyList()
    private val songsFrom = mutableMapOf<StreamingProtocol, StreamingServerConfig>()
    private var loadedSongs: List<Song> = emptyList()
    private var loadedWarnings: List<String> = emptyList()
    private var publishJob: Job? = null

    private val _sortOrder = MutableStateFlow(SongSortOrder.TITLE)
    val sortOrder: StateFlow<SongSortOrder> = _sortOrder.asStateFlow()

    private val _sortDirection = MutableStateFlow(SortDirection.ASCENDING)
    val sortDirection: StateFlow<SortDirection> = _sortDirection.asStateFlow()

    private val _collectionLayout = MutableStateFlow(CollectionLayout.GRID)
    val collectionLayout: StateFlow<CollectionLayout> = _collectionLayout.asStateFlow()

    private val _songFilter = MutableStateFlow(SongFilter.ALL)
    val songFilter: StateFlow<SongFilter> = _songFilter.asStateFlow()

    private val _sourceFilter = MutableStateFlow(LibrarySourceFilter.ALL)
    val sourceFilter: StateFlow<LibrarySourceFilter> = _sourceFilter.asStateFlow()

    private val _availableSources = MutableStateFlow<List<LibrarySourceFilter>>(listOf(LibrarySourceFilter.LOCAL))
    val availableSources: StateFlow<List<LibrarySourceFilter>> = _availableSources.asStateFlow()

    private var lastSubsonicConnected = false
    private var lastJellyfinConnected = false

    private fun updateAvailableSources(subsonicConnected: Boolean = lastSubsonicConnected, jellyfinConnected: Boolean = lastJellyfinConnected) {
        lastSubsonicConnected = subsonicConnected
        lastJellyfinConnected = jellyfinConnected
        val hasSubsonic = subsonicConnected || loadedSongs.any { it.source == MusicSource.Subsonic }
        val hasJellyfin = jellyfinConnected || loadedSongs.any { it.source == MusicSource.Jellyfin }
        val list = mutableListOf<LibrarySourceFilter>()
        if (hasSubsonic || hasJellyfin) {
            list.add(LibrarySourceFilter.ALL)
        }
        list.add(LibrarySourceFilter.LOCAL)
        if (hasSubsonic) list.add(LibrarySourceFilter.SUBSONIC)
        if (hasJellyfin) list.add(LibrarySourceFilter.JELLYFIN)
        _availableSources.value = list
        if (_sourceFilter.value !in list) {
            _sourceFilter.value = if (list.contains(LibrarySourceFilter.ALL)) LibrarySourceFilter.ALL else LibrarySourceFilter.LOCAL
        }
    }

    private val _artistSortOrder = MutableStateFlow(ArtistSortOrder.NAME)
    val artistSortOrder: StateFlow<ArtistSortOrder> = _artistSortOrder.asStateFlow()

    private val _artistSortDirection = MutableStateFlow(SortDirection.ASCENDING)
    val artistSortDirection: StateFlow<SortDirection> = _artistSortDirection.asStateFlow()

    private val _albumSortOrder = MutableStateFlow(AlbumSortOrder.ALBUM)
    val albumSortOrder: StateFlow<AlbumSortOrder> = _albumSortOrder.asStateFlow()

    private val _albumSortDirection = MutableStateFlow(SortDirection.ASCENDING)
    val albumSortDirection: StateFlow<SortDirection> = _albumSortDirection.asStateFlow()

    private val _genreSortOrder = MutableStateFlow(GenreSortOrder.NAME)
    val genreSortOrder: StateFlow<GenreSortOrder> = _genreSortOrder.asStateFlow()

    private val _genreSortDirection = MutableStateFlow(SortDirection.ASCENDING)
    val genreSortDirection: StateFlow<SortDirection> = _genreSortDirection.asStateFlow()

    private val _folderSortOrder = MutableStateFlow(FolderSortOrder.NAME)
    val folderSortOrder: StateFlow<FolderSortOrder> = _folderSortOrder.asStateFlow()

    private val _folderSortDirection = MutableStateFlow(SortDirection.ASCENDING)
    val folderSortDirection: StateFlow<SortDirection> = _folderSortDirection.asStateFlow()

    private val _uiState = MutableStateFlow<LibraryUiState>(LibraryUiState.Loading)
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()
    private val _lastRefreshAtMs = MutableStateFlow<Long?>(null)
    val lastRefreshAtMs: StateFlow<Long?> = _lastRefreshAtMs.asStateFlow()
    private val _dismissedWarnings = MutableStateFlow<Set<String>>(emptySet())
    val dismissedWarnings: StateFlow<Set<String>> = _dismissedWarnings.asStateFlow()

    fun dismissWarning(warning: String) {
        _dismissedWarnings.value = _dismissedWarnings.value + warning
    }

    init {
        viewModelScope.launch {
            val prefs = appPreferencesRepository.preferences.first()
            _sortOrder.value = SongSortOrder.valueOf(prefs.defaultSortMetric.name)
            _sortDirection.value = enumFromNameOrDefault(prefs.librarySortDirection, SortDirection.ASCENDING)
            _collectionLayout.value = enumFromNameOrDefault(prefs.libraryCollectionLayout, CollectionLayout.GRID)
            _songFilter.value = enumFromNameOrDefault(prefs.librarySongFilter, SongFilter.ALL)
            _sourceFilter.value = enumFromNameOrDefault(prefs.librarySourceFilter, LibrarySourceFilter.ALL)
            _artistSortOrder.value = enumFromNameOrDefault(prefs.libraryArtistSortOrder, ArtistSortOrder.NAME)
            _artistSortDirection.value = enumFromNameOrDefault(prefs.libraryArtistSortDirection, SortDirection.ASCENDING)
            _albumSortOrder.value = enumFromNameOrDefault(prefs.libraryAlbumSortOrder, AlbumSortOrder.ALBUM)
            _albumSortDirection.value = enumFromNameOrDefault(prefs.libraryAlbumSortDirection, SortDirection.ASCENDING)
            _genreSortOrder.value = enumFromNameOrDefault(prefs.libraryGenreSortOrder, GenreSortOrder.NAME)
            _genreSortDirection.value = enumFromNameOrDefault(prefs.libraryGenreSortDirection, SortDirection.ASCENDING)
            isOfflineMode.collect { refresh() }
        }
        viewModelScope.launch {
            combine(
                serverRepository.config(StreamingProtocol.SUBSONIC),
                serverRepository.config(StreamingProtocol.JELLYFIN)
            ) { sub, jelly -> sub to jelly }
                // Learning a server's id doesn't change its songs.
                .distinctUntilChangedBy { (sub, jelly) -> sub.copy(serverId = null) to jelly.copy(serverId = null) }
                .collectIndexed { index, (sub, jelly) ->
                    updateAvailableSources(sub.connected, jelly.connected)
                    if (index > 0) refresh()
                }
        }
        viewModelScope.launch {
            merge(
                LocalLibraryRepository.changes,
                LibraryFolderRepository(app).folderFilterConfig.distinctUntilChanged().drop(1),
                appPreferencesRepository.preferences.map { it.ignoreShortAudioClips }.distinctUntilChanged().drop(1)
            )
                // Copying an album sends a change per file.
                .debounce(2_000)
                .collect { reloadPhoneSongs() }
        }
        viewModelScope.launch {
            // Blackout lists only downloaded songs, so one removed meanwhile has to go.
            isOfflineMode.collectLatest { offline ->
                if (!offline) return@collectLatest
                val songDownloads = SongDownloadRepository.getInstance(app)
                songDownloads.downloads
                    .map { it.keys.filterTo(HashSet(), songDownloads::isDownloaded) }
                    .distinctUntilChanged().drop(1)
                    .collect { refresh() }
            }
        }
        viewModelScope.launch {
            favoritesRepository.favoriteIds.collect {
                favoriteIds = it
                if (loadedSongs.isNotEmpty()) publishLoadedSongs()
            }
        }
        viewModelScope.launch {
            combine(
                _uiState.mapNotNull { (it as? LibraryUiState.Loaded)?.songs },
                appPreferencesRepository.preferences.map { it.lyricsForSearch to it.lyricsForSearchOnMobileData },
                serviceSettingsRepository.settings.map { it.isEnabled(ExternalService.LRCLIB) }
            ) { songs, (wanted, onMobileData), lrcLibOn -> Triple(songs, wanted && lrcLibOn, onMobileData) }
                .distinctUntilChanged { old, new ->
                    old.second == new.second && old.third == new.third &&
                        old.first.map(Song::id).toSet() == new.first.map(Song::id).toSet()
                }
                .collect { (songs, enabled, onMobileData) ->
                    LibraryLyricsFetcher.update(getApplication(), songs, enabled, onMobileData)
                }
        }
        viewModelScope.launch {
            metadataOverridesRepo.overrides.collect {
                if (rawSongs.isNotEmpty()) {
                    loadedSongs = metadataOverridesRepo.applyTo(rawSongs)
                    publishLoadedSongs()
                }
            }
        }
    }

    fun refresh() {
        LocalLibraryRepository.invalidateCache()
        _dismissedWarnings.value = emptySet()
        refreshJob?.cancel()
        _isRefreshing.value = true
        refreshJob = viewModelScope.launch {
            val startMs = SystemClock.elapsedRealtime()
            try {
                loadSongs()
            } finally {
                val elapsedMs = SystemClock.elapsedRealtime() - startMs
                if (elapsedMs < 450L) {
                    delay(450L - elapsedMs)
                }
                _isRefreshing.value = false
            }
        }
    }

    private suspend fun reloadPhoneSongs() {
        val refresh = refreshJob
        refresh?.join()
        val phoneSongs = phoneSongs() ?: return
        // A newer refresh wins, unless it couldn't read the phone's songs.
        if (refreshJob !== refresh) return reloadPhoneSongs()
        loadedWarnings = loadedWarnings.filterNot { it.startsWith("Local: ") }
        rawSongs = phoneSongs + rawSongs.filter { it.source != MusicSource.Local }
        loadedSongs = metadataOverridesRepo.applyTo(rawSongs)
        publishLoadedSongs()
    }

    private suspend fun phoneSongs(): List<Song>? = runCatching { sources.first { it.label == "Local" }.repository.getSongs() }
        .onFailure { if (it is CancellationException) throw it }
        .getOrNull()

    private suspend fun savedSongs(source: LabeledSource, servers: Map<StreamingProtocol, StreamingServerConfig>): List<Song> {
        val server = servers[source.server ?: return emptyList()] ?: return emptyList()
        val library = ServerSongs.load(getApplication(), source.server)
            ?.takeIf { server.connected && it.server.isSameAccountAs(server) }?.library ?: return emptyList()
        return runCatching { source.repository.fromSaved(library) }.onFailure { if (it is CancellationException) throw it }.getOrNull().orEmpty()
    }

    private suspend fun loadSongs() {
        val offline = isOfflineMode.value
        val activeSources = if (offline) sources.filter { it.label == "Local" } else sources

        val servers = StreamingProtocol.entries.associateWith { serverRepository.config(it).first() }
        // Blackout lists only what's downloaded, so each server's full list is read again afterwards.
        if (offline) songsFrom.clear()
        val downloaded = if (offline) {
            val downloads = SongDownloadRepository.getInstance(getApplication())
            sources.flatMap { savedSongs(it, servers) }.filter { downloads.isDownloaded(it.id) }
        } else {
            emptyList()
        }
        // The songs saved at the last load show while each server not shown yet is asked again.
        val saved = activeSources.flatMap { source ->
            val protocol = source.server?.takeIf { it !in songsFrom } ?: return@flatMap emptyList()
            savedSongs(source, servers).also { if (it.isNotEmpty()) songsFrom[protocol] = servers.getValue(protocol) }
        }
        if (saved.isNotEmpty()) {
            // The last queue is put back from the first list shown, so the phone's songs have to be in it.
            val again = phoneSongs().orEmpty() + saved
            val sourcesAgain = again.mapTo(HashSet()) { it.source }
            rawSongs = rawSongs.filter { it.source !in sourcesAgain } + again
            loadedSongs = metadataOverridesRepo.applyTo(rawSongs)
            publishLoadedSongs()
        } else if (loadedSongs.isEmpty()) {
            publishJob?.cancel()
            _uiState.value = LibraryUiState.Loading
        }
        // Read first, as one added on the server while its library loads is missing from that load.
        val likesToAdd = favoritesRepository.likesToAddOnServer()
        val likeChangesBefore = likeChangesSoFar()
        val results = coroutineScope {
            activeSources.map { source -> async {
                source.label to runCatching { source.repository.load() }
                    .onFailure { if (it is CancellationException) throw it }
            } }
                .map { it.await() }
        }

        val resources = getApplication<Application>().resources
        val kept = activeSources.zip(results).associate { (source, labeled) ->
            val protocol = source.server
            val keep = protocol != null && labeled.second.isFailure && songsFrom[protocol]?.isSameAccountAs(servers.getValue(protocol)) == true
            val type = if (protocol == StreamingProtocol.SUBSONIC) MusicSource.Subsonic else MusicSource.Jellyfin
            source.label to if (keep) rawSongs.filter { it.source == type } else emptyList()
        }
        activeSources.zip(results).forEach { (source, labeled) ->
            val protocol = source.server ?: return@forEach
            if (labeled.second.isSuccess) songsFrom[protocol] = servers.getValue(protocol) else if (kept[source.label].isNullOrEmpty()) songsFrom.remove(protocol)
        }
        val allRaw = results.flatMap { (label, result) -> result.getOrNull()?.songs ?: kept[label].orEmpty() } + downloaded
        rawSongs = allRaw
        loadedSongs = metadataOverridesRepo.applyTo(allRaw)
        loadedWarnings = results.mapNotNull { (label, result) ->
            val missing = result.getOrNull()?.missingAlbums ?: 0
            result.exceptionOrNull()?.let {
                val reason = when {
                    label == "Local" -> it.message ?: it::class.simpleName ?: "couldn't connect"
                    it.findUntrustedCertificateCause() != null -> resources.getString(R.string.library_server_untrusted)
                    it is DifferentServerException -> resources.getString(R.string.library_server_different)
                    kept[label].isNullOrEmpty() -> resources.getString(R.string.library_server_unreachable)
                    else -> resources.getString(R.string.library_server_unreachable_kept)
                }
                "$label: $reason"
            }
                ?: if (missing > 0) {
                    "$label: ${resources.getQuantityString(R.plurals.library_albums_missing, missing, missing)}"
                } else {
                    null
                }
        }
        publishLoadedSongs().join()
        updateAvailableSources()
        _lastRefreshAtMs.value = System.currentTimeMillis()
        // Matching a large library against its likes takes seconds.
        withContext(Dispatchers.Default) {
            activeSources.zip(results) { source, (label, result) ->
                val load = result.getOrNull()
                val songs = load?.songs
                // A stale library would put its likes on the new server's songs.
                val server = source.server?.let(servers::get)
                if (server != null && songs != null) serverLikes.withLock {
                    if (serverRepository.config(source.server).first().isStill(server)) runCatching {
                        val ids = songs.mapTo(HashSet()) { it.id }
                        val onServer = songs.filter { it.isFavorite }.mapTo(HashSet()) { it.id }
                        // Songs missing from the list couldn't be found again after a change of server. Looked for first,
                        // so likes found again are sent now rather than taken back as not liked on the server.
                        val foundAgain = if (songs.isNotEmpty()) ServerSwitch.findSetAside(getApplication(), source.server, songs) else emptySet()
                        // Likes changed in the server's own app become loves and unloves too.
                        // Saved before they're queued, so Sync Likes never reads likes older than a queued change.
                        val before = favoritesRepository.favoriteIds.first()
                        val toAdd = (likesToAdd + foundAgain) intersect ids intersect before
                        val liked = onServer + toAdd
                        val changed = favoritesRepository.mirrorServer(ids, liked, likeChangesBefore)
                        scrobbleManager.love(songs.filter { it.id in liked && it.id !in before && it.id !in changed }, loved = true)
                        scrobbleManager.love(songs.filter { it.id !in liked && it.id in before && it.id !in changed }, loved = false)
                        if (toAdd.isNotEmpty()) addLikesOnServer(source, server, toAdd, onServer)
                        if (songs.isNotEmpty()) ServerSongs.save(getApplication(), source.server, server, songs, partial = load.missingAlbums > 0)
                    }.onFailure {
                        if (it is CancellationException) throw it
                        Log.w("LibraryViewModel", "Couldn't save $label likes", it)
                    }
                }
            }
        }
    }

    private fun addLikesOnServer(source: LabeledSource, server: StreamingServerConfig, songIds: Set<String>, onServer: Set<String>) {
        val protocol = source.server ?: return
        viewModelScope.launch {
            songIds.forEach { id ->
                serverLikes.withLock {
                    // The server or the like can change meanwhile.
                    if (!serverRepository.config(protocol).first().isSignedInAs(server)) return@launch
                    if (id !in favoritesRepository.likesToAddOnServer()) return@forEach
                    runCatching { id in onServer || source.repository.setFavorite(id, true, server) }
                        .onSuccess { sent -> if (sent && serverRepository.config(protocol).first().isStill(server)) favoritesRepository.likeAddedOnServer(id) }
                        .onFailure { if (it is CancellationException) throw it else if (it is IOException) return@launch }
                }
            }
        }
    }

    fun updateSongMetadata(updatedSong: Song) {
        rawSongs = rawSongs.map { if (it.id == updatedSong.id) updatedSong else it }
        loadedSongs = loadedSongs.map { if (it.id == updatedSong.id) updatedSong else it }
        publishLoadedSongs()
    }

    fun setSortOrder(order: SongSortOrder) {
        if (order == _sortOrder.value) {
            _sortDirection.value = _sortDirection.value.flipped()
        } else {
            _sortOrder.value = order
            _sortDirection.value = SortDirection.ASCENDING
        }
        if (loadedSongs.isNotEmpty()) publishLoadedSongs()
        viewModelScope.launch {
            appPreferencesRepository.setDefaultSortMetric(DefaultSortMetric.valueOf(_sortOrder.value.name))
            appPreferencesRepository.setLibrarySortDirection(_sortDirection.value.name)
        }
    }

    fun setCollectionLayout(layout: CollectionLayout) {
        _collectionLayout.value = layout
        viewModelScope.launch { appPreferencesRepository.setLibraryCollectionLayout(layout.name) }
    }

    fun setSongFilter(filter: SongFilter) {
        _songFilter.value = filter
        viewModelScope.launch { appPreferencesRepository.setLibrarySongFilter(filter.name) }
    }

    fun setSourceFilter(filter: LibrarySourceFilter) {
        _sourceFilter.value = filter
        viewModelScope.launch { appPreferencesRepository.setLibrarySourceFilter(filter.storageKey) }
    }

    fun setArtistSortOrder(order: ArtistSortOrder) {
        if (order == _artistSortOrder.value) {
            _artistSortDirection.value = _artistSortDirection.value.flipped()
        } else {
            _artistSortOrder.value = order
            _artistSortDirection.value = SortDirection.ASCENDING
        }
        viewModelScope.launch {
            appPreferencesRepository.setLibraryArtistSortOrder(_artistSortOrder.value.name)
            appPreferencesRepository.setLibraryArtistSortDirection(_artistSortDirection.value.name)
        }
    }

    fun setAlbumSortOrder(order: AlbumSortOrder) {
        if (order == _albumSortOrder.value) {
            _albumSortDirection.value = _albumSortDirection.value.flipped()
        } else {
            _albumSortOrder.value = order
            _albumSortDirection.value = SortDirection.ASCENDING
        }
        viewModelScope.launch {
            appPreferencesRepository.setLibraryAlbumSortOrder(_albumSortOrder.value.name)
            appPreferencesRepository.setLibraryAlbumSortDirection(_albumSortDirection.value.name)
        }
    }

    fun setGenreSortOrder(order: GenreSortOrder) {
        if (order == _genreSortOrder.value) {
            _genreSortDirection.value = _genreSortDirection.value.flipped()
        } else {
            _genreSortOrder.value = order
            _genreSortDirection.value = SortDirection.ASCENDING
        }
        viewModelScope.launch {
            appPreferencesRepository.setLibraryGenreSortOrder(_genreSortOrder.value.name)
            appPreferencesRepository.setLibraryGenreSortDirection(_genreSortDirection.value.name)
        }
    }

    fun setFolderSortOrder(order: FolderSortOrder) {
        if (order == _folderSortOrder.value) {
            _folderSortDirection.value = _folderSortDirection.value.flipped()
        } else {
            _folderSortOrder.value = order
            _folderSortDirection.value = SortDirection.ASCENDING
        }
    }

    /** Sorts away from the screen's thread, as a large library takes seconds. A newer call replaces an unfinished one. */
    private fun publishLoadedSongs(): Job {
        publishJob?.cancel()
        val loaded = loadedSongs
        val warnings = loadedWarnings
        val liked = favoriteIds
        val comparator = _sortOrder.value.comparator()
            .let { if (_sortDirection.value == SortDirection.DESCENDING) it.reversed() else it }
        return viewModelScope.launch {
            if (loaded.isEmpty() && warnings.isEmpty()) {
                _uiState.value = LibraryUiState.Empty
                return@launch
            }
            val (songs, sorted) = withContext(Dispatchers.Default) {
                val songs = if (liked == null) loaded else loaded.map { song ->
                    if (song.isFavorite == (song.id in liked)) song else song.copy(isFavorite = song.id in liked)
                }
                songs to songs.sortedWith(comparator)
            }
            // Download rules pick from the full list.
            if (!isOfflineMode.value) SongDownloadRepository.getInstance(getApplication()).useLibrary(songs)
            _uiState.value = LibraryUiState.Loaded(sorted, warnings)
        }.also { publishJob = it }
    }
}
