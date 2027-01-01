@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.ui.screens.library

import android.provider.OpenableColumns
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.ui.navigation.AppBackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import android.widget.Toast
import `in`.caffeinelabs.cassettecat.data.device.DesktopPlaylist
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.device.findAllInLibrary
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.AlbumCoverRepository
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.FolderCoverRepository
import `in`.caffeinelabs.cassettecat.data.library.FolderCoverStorage
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.isFromAnotherDevice
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.matchM3uEntries
import `in`.caffeinelabs.cassettecat.data.library.parseM3u
import `in`.caffeinelabs.cassettecat.data.library.songsIn
import `in`.caffeinelabs.cassettecat.data.settings.DefaultLibraryTab
import `in`.caffeinelabs.cassettecat.ui.components.EmptyState
import `in`.caffeinelabs.cassettecat.ui.components.rememberMusicAccessRequest
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.util.shareSongs
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun LibraryScreen(
    playbackViewModel: PlaybackViewModel,
    onNavigateToNowPlaying: () -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToAlbum: (String) -> Unit,
    onNavigateToGenre: (String) -> Unit,
    onNavigateToPlaylist: (String) -> Unit,
    onNavigateToLikedSongs: () -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp,
    onNavigateToFolder: (String) -> Unit = {},
    onBrowseComputer: () -> Unit = {},
    onNavigateToSmartPlaylist: (SmartPlaylistType) -> Unit = {},
    viewModel: LibraryViewModel = viewModel(),
    playlistViewModel: PlaylistViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val sortDirection by viewModel.sortDirection.collectAsStateWithLifecycle()
    val playlists by playlistViewModel.playlists.collectAsStateWithLifecycle()
    val loadedState = uiState as? LibraryUiState.Loaded
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val appPreferencesRepository = remember { `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository(context) }
    val nullablePreferences: Flow<`in`.caffeinelabs.cassettecat.data.settings.AppPreferences?> = remember(appPreferencesRepository) {
        appPreferencesRepository.preferences.map { it }
    }
    val loadedPreferences by nullablePreferences.collectAsStateWithLifecycle(initialValue = null)
    val preferences = loadedPreferences ?: `in`.caffeinelabs.cassettecat.data.settings.AppPreferences()
    val preferencesLoaded = loadedPreferences != null

    var showRefineSheet by remember { mutableStateOf(false) }
    var showNewPlaylistSheet by remember { mutableStateOf(false) }
    var coverSearchSong by remember { mutableStateOf<Song?>(null) }
    val albumCoverRepo = remember { AlbumCoverRepository.getInstance(context) }
    val visibleModes = remember(preferences.libraryTabOrder, preferences.hiddenLibraryTabs) {
        preferences.libraryTabOrder
            .filterNot { it in preferences.hiddenLibraryTabs }
            .map { LibraryViewMode.valueOf(it.name) }
    }
    val defaultPage = remember(visibleModes, preferences.defaultLibraryTab, preferences.lastLibraryTab) {
        val initialTab = preferences.lastLibraryTab?.takeIf { tab -> visibleModes.any { it.name == tab.name } }
            ?: preferences.defaultLibraryTab
        visibleModes.indexOfFirst { it.name == initialTab.name }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = defaultPage) { visibleModes.size }
    var hasSyncedDefaultPage by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(defaultPage, preferencesLoaded) {
        if (!hasSyncedDefaultPage && preferencesLoaded) {
            pagerState.scrollToPage(defaultPage)
            hasSyncedDefaultPage = true
        }
    }
    val pagerScope = rememberCoroutineScope()
    val songListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val songGridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    val artistGridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    val albumGridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    val genreGridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    val folderGridState = rememberSaveable(saver = LazyGridState.Saver) { LazyGridState() }
    val artistListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val albumListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val genreListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val folderListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val playlistListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val viewMode = visibleModes.getOrElse(pagerState.currentPage) { visibleModes.first() }
    LaunchedEffect(viewMode, hasSyncedDefaultPage, preferencesLoaded) {
        // Until then the first tab only shows until the right one is known.
        if (hasSyncedDefaultPage && preferencesLoaded) {
            appPreferencesRepository.setLastLibraryTab(DefaultLibraryTab.valueOf(viewMode.name))
        }
    }
    val collectionLayout by viewModel.collectionLayout.collectAsStateWithLifecycle()
    val artistSortOrder by viewModel.artistSortOrder.collectAsStateWithLifecycle()
    val artistSortDirection by viewModel.artistSortDirection.collectAsStateWithLifecycle()
    val albumSortOrder by viewModel.albumSortOrder.collectAsStateWithLifecycle()
    val albumSortDirection by viewModel.albumSortDirection.collectAsStateWithLifecycle()
    val genreSortOrder by viewModel.genreSortOrder.collectAsStateWithLifecycle()
    val genreSortDirection by viewModel.genreSortDirection.collectAsStateWithLifecycle()
    val folderSortOrder by viewModel.folderSortOrder.collectAsStateWithLifecycle()
    val folderSortDirection by viewModel.folderSortDirection.collectAsStateWithLifecycle()
    var selectedIds by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val songFilter by viewModel.songFilter.collectAsStateWithLifecycle()
    val sourceFilter by viewModel.sourceFilter.collectAsStateWithLifecycle()
    val availableSources by viewModel.availableSources.collectAsStateWithLifecycle()
    val dismissedWarnings by viewModel.dismissedWarnings.collectAsStateWithLifecycle()
    var showPlaylistPicker by remember { mutableStateOf(false) }
    var songForMenu by remember { mutableStateOf<Song?>(null) }
    var songForTagEdit by remember { mutableStateOf<Song?>(null) }
    var songsForBatchTagEdit by remember { mutableStateOf<List<Song>>(emptyList()) }
    var importSummary by remember { mutableStateOf<M3uImportSummary?>(null) }
    val desktop = remember { DesktopRemoteRepository.getInstance(context) }
    val desktopState by desktop.state.collectAsStateWithLifecycle()
    var showComputerPlaylists by remember { mutableStateOf(false) }
    var computerPlaylists by remember { mutableStateOf<List<DesktopPlaylist>?>(null) }
    val selectionMode = selectedIds.isNotEmpty()
    AppBackHandler(enabled = selectionMode) {
        selectedIds = emptySet()
    }
    val favoritesRepository = remember { FavoritesRepository(context) }
    val favoriteIds by favoritesRepository.favoriteIds.collectAsStateWithLifecycle(initialValue = emptySet())
    val likedArtists by favoritesRepository.likedArtists.collectAsStateWithLifecycle(initialValue = emptySet())
    val downloadRepository = remember { SongDownloadRepository.getInstance(context) }
    val downloads by downloadRepository.downloads.collectAsStateWithLifecycle()
    val folderCoverRepository = remember { FolderCoverRepository.getInstance(context) }
    val folderCoverStorage = remember { FolderCoverStorage(context) }
    val folderCovers by folderCoverRepository.folderCovers.collectAsStateWithLifecycle(initialValue = emptyMap())
    var folderForCoverPath by rememberSaveable { mutableStateOf<String?>(null) }
    var folderCoverActions by remember { mutableStateOf<FolderGroup?>(null) }
    val folderCoverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val path = folderForCoverPath
        folderForCoverPath = null
        if (uri != null && path != null) {
            pagerScope.launch {
                folderCoverRepository.replaceCover(folderCoverStorage, path, uri)
            }
        }
    }
    val monthlyStats by playbackViewModel.monthlyStats.collectAsStateWithLifecycle()
    val playbackState by playbackViewModel.playbackState.collectAsStateWithLifecycle()
    val sourceFilteredSongs = remember(loadedState?.songs, sourceFilter) {
        loadedState?.songs.orEmpty().filterBySource(sourceFilter)
    }
    val favoriteSongs = remember(sourceFilteredSongs, favoriteIds) {
        sourceFilteredSongs.filter { it.isFavorite || it.id in favoriteIds }
    }
    val filteredSongs = remember(sourceFilteredSongs, songFilter, downloads, favoriteIds) {
        when (songFilter) {
            SongFilter.ALL -> sourceFilteredSongs
            SongFilter.FAVORITES -> favoriteSongs
            SongFilter.DOWNLOADED -> sourceFilteredSongs.filter { song ->
                song.source == MusicSource.Local || downloads[song.id]?.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED
            }
            SongFilter.RECENTLY_ADDED -> sourceFilteredSongs.sortedByDescending { it.dateAddedMs }
        }
    }

    // Grouped only when shown, so opening the library doesn't group every song four ways.
    val groupedArtists by remember(filteredSongs, songFilter, likedArtists, sourceFilteredSongs) {
        lazy {
            val fromSongs = filteredSongs.groupedByArtist()
            if (songFilter != SongFilter.FAVORITES || likedArtists.isEmpty()) return@lazy fromSongs
            val liked = sourceFilteredSongs.groupedByArtist().filter { it.artist in likedArtists }
            (fromSongs.filter { it.artist !in likedArtists } + liked).sortedWith(artistOrder)
        }
    }
    val groupedAlbums by remember(filteredSongs) { lazy { filteredSongs.groupedByAlbum() } }
    val groupedGenres by remember(filteredSongs) { lazy { filteredSongs.groupedByGenre() } }
    val groupedFolders by remember(filteredSongs, folderCovers) {
        lazy { filteredSongs.groupedByFolder().map { it.copy(customCoverPath = folderCovers[it.folderPath]) } }
    }

    val importedPlaylistName = stringResource(AppR.string.library_imported_playlist_name)
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val librarySongs = loadedState?.songs.orEmpty()
            pagerScope.launch {
                val resolver = context.contentResolver
                val result = withContext(Dispatchers.IO) {
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }?.substringBeforeLast(".") ?: importedPlaylistName
                    val text = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    text?.let { parseM3u(it) }?.let { entries -> Triple(name, librarySongs.matchM3uEntries(entries), entries.size) }
                }
                if (result != null) {
                    val (name, matchedIds, entryCount) = result
                    playlistViewModel.create(name) { playlist -> playlistViewModel.addSongs(playlist.id, matchedIds) }
                    importSummary = M3uImportSummary(name, matchedIds.size, entryCount)
                }
            }
        }
    }

    fun toggleSelected(songId: String) {
        selectedIds = if (songId in selectedIds) selectedIds - songId else selectedIds + songId
    }

    fun selectedSongs(): List<Song> = when (viewMode) {
        LibraryViewMode.SONGS -> filteredSongs.filter { it.id in selectedIds }
        LibraryViewMode.ARTISTS -> groupedArtists.filter { it.artist in selectedIds }.flatMap { it.songs }
        LibraryViewMode.ALBUMS -> groupedAlbums.filter { it.albumId in selectedIds }.flatMap { it.songs }
        LibraryViewMode.GENRES -> groupedGenres.filter { it.genre in selectedIds }.flatMap { it.songs }
        LibraryViewMode.FOLDERS -> groupedFolders.filter { it.folderPath in selectedIds }.flatMap { it.songs }
        LibraryViewMode.PLAYLISTS -> {
            val allSongs = loadedState?.songs.orEmpty()
            playlists.filter { it.id in selectedIds }.flatMap { it.songsIn(allSongs, favoriteIds) }
        }
    }.distinctBy { it.id }

    fun allIdsForCurrentTab(): Set<String> = when (viewMode) {
        LibraryViewMode.SONGS -> filteredSongs.map { it.id }.toSet()
        LibraryViewMode.ARTISTS -> groupedArtists.map { it.artist }.toSet()
        LibraryViewMode.ALBUMS -> groupedAlbums.map { it.albumId }.toSet()
        LibraryViewMode.GENRES -> groupedGenres.map { it.genre }.toSet()
        LibraryViewMode.PLAYLISTS -> playlists.map { it.id }.toSet()
        LibraryViewMode.FOLDERS -> groupedFolders.map { it.folderPath }.toSet()
    }

    fun shareSelected(songs: List<Song>) {
        shareSongs(context, songs)
        selectedIds = emptySet()
    }

    fun downloadSelected(songs: List<Song>) {
        songs.filter { it.source != MusicSource.Local }.forEach(downloadRepository::download)
        selectedIds = emptySet()
    }

    fun addSelectedToUpNext(songs: List<Song>) {
        playbackViewModel.addToUpNext(songs)
        selectedIds = emptySet()
    }

    fun addSelectedToQueue(songs: List<Song>) {
        playbackViewModel.addToEndOfQueue(songs)
        selectedIds = emptySet()
    }

    fun playGroup(songs: List<Song>) {
        playbackViewModel.play(songs, 0, onFirstPlay = onNavigateToNowPlaying)
    }

    fun playSong(song: Song) {
        playbackViewModel.play(filteredSongs, filteredSongs.indexOfFirst { it.id == song.id }, onFirstPlay = onNavigateToNowPlaying)
    }

    fun moveSortedListToStart(target: LibraryViewMode) {
        pagerScope.launch {
            delay(260)
            when (target) {
                LibraryViewMode.SONGS -> if (collectionLayout == CollectionLayout.GRID) songGridState.scrollToItem(0) else songListState.scrollToItem(0)
                LibraryViewMode.ARTISTS -> if (collectionLayout == CollectionLayout.GRID) artistGridState.scrollToItem(0) else artistListState.scrollToItem(0)
                LibraryViewMode.ALBUMS -> if (collectionLayout == CollectionLayout.GRID) albumGridState.scrollToItem(0) else albumListState.scrollToItem(0)
                LibraryViewMode.GENRES -> if (collectionLayout == CollectionLayout.GRID) genreGridState.scrollToItem(0) else genreListState.scrollToItem(0)
                LibraryViewMode.FOLDERS -> if (collectionLayout == CollectionLayout.GRID) folderGridState.scrollToItem(0) else folderListState.scrollToItem(0)
                LibraryViewMode.PLAYLISTS -> Unit
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(top = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectionMode) {
                    PressDepthIconButton(
                        iconRes = R.drawable.lucide_ic_x,
                        contentDescription = stringResource(AppR.string.library_cancel_selection),
                        onClick = { selectedIds = emptySet() }
                    )
                    Text(
                        pluralStringResource(AppR.plurals.library_selected, selectedIds.size, selectedIds.size),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                } else {
                    TitleBesideActions(Modifier.weight(1f)) {
                        Column {
                            Text(stringResource(AppR.string.library_title), style = MaterialTheme.typography.headlineSmall)
                            if (loadedState != null || viewMode == LibraryViewMode.PLAYLISTS) {
                                val count = when (viewMode) {
                                    LibraryViewMode.SONGS -> filteredSongs.size
                                    LibraryViewMode.ARTISTS -> groupedArtists.size
                                    LibraryViewMode.ALBUMS -> groupedAlbums.size
                                    LibraryViewMode.GENRES -> groupedGenres.size
                                    LibraryViewMode.FOLDERS -> groupedFolders.size
                                    LibraryViewMode.PLAYLISTS -> playlists.size + 1 + SmartPlaylistType.entries.size
                                }
                                val baseCountText = when (viewMode) {
                                    LibraryViewMode.SONGS -> pluralStringResource(AppR.plurals.library_songs, count, count)
                                    LibraryViewMode.ARTISTS -> pluralStringResource(AppR.plurals.library_artists, count, count)
                                    LibraryViewMode.ALBUMS -> pluralStringResource(AppR.plurals.library_albums, count, count)
                                    LibraryViewMode.GENRES -> pluralStringResource(AppR.plurals.library_genres, count, count)
                                    LibraryViewMode.FOLDERS -> pluralStringResource(AppR.plurals.library_folders, count, count)
                                    LibraryViewMode.PLAYLISTS -> pluralStringResource(AppR.plurals.library_collections, count, count)
                                }
                                val isOffline by viewModel.isOfflineMode.collectAsStateWithLifecycle()
                                val offlineText = stringResource(AppR.string.library_offline)
                                val subtitleText = when {
                                    isOffline -> "$baseCountText · $offlineText"
                                    sourceFilter != LibrarySourceFilter.ALL && availableSources.size <= 1 -> "$baseCountText · ${sourceFilter.displayName()}"
                                    else -> baseCountText
                                }
                                Text(
                                    subtitleText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isOffline) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (viewMode == LibraryViewMode.PLAYLISTS) {
                                if (desktopState.address != null && !desktopState.offlineBlackout) {
                                    PressDepthIconButton(
                                        iconRes = R.drawable.lucide_ic_monitor,
                                        contentDescription = stringResource(AppR.string.library_get_from_computer),
                                        onClick = {
                                            computerPlaylists = null
                                            showComputerPlaylists = true
                                            pagerScope.launch {
                                                val found = desktop.computerPlaylists()
                                                if (found != null) {
                                                    computerPlaylists = found
                                                } else {
                                                    showComputerPlaylists = false
                                                    Toast.makeText(context, AppR.string.toast_computer_unreachable, Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    )
                                }
                                PressDepthIconButton(
                                    iconRes = R.drawable.lucide_ic_import,
                                    contentDescription = stringResource(AppR.string.library_import_playlist),
                                    onClick = { importLauncher.launch(arrayOf("*/*")) }
                                )
                                PressDepthIconButton(
                                    iconRes = R.drawable.lucide_ic_plus,
                                    contentDescription = stringResource(AppR.string.library_new_playlist),
                                    onClick = { showNewPlaylistSheet = true }
                                )
                            } else {
                                if (desktopState.address != null && !desktopState.offlineBlackout) {
                                    PressDepthIconButton(
                                        iconRes = R.drawable.lucide_ic_monitor,
                                        contentDescription = stringResource(AppR.string.library_browse_computer),
                                        onClick = onBrowseComputer
                                    )
                                }
                                if (loadedState != null && filteredSongs.isNotEmpty()) {
                                    PressDepthIconButton(
                                        iconRes = R.drawable.lucide_ic_play,
                                        contentDescription = stringResource(AppR.string.library_play_all),
                                        onClick = {
                                            playbackViewModel.play(filteredSongs, 0, shuffle = false, onFirstPlay = onNavigateToNowPlaying)
                                        }
                                    )
                                    PressDepthIconButton(
                                        iconRes = R.drawable.lucide_ic_shuffle,
                                        contentDescription = stringResource(AppR.string.library_shuffle_all),
                                        onClick = {
                                            playbackViewModel.play(filteredSongs, shuffle = true, onFirstPlay = onNavigateToNowPlaying)
                                        }
                                    )
                                }
                            }
                            PressDepthIconButton(
                                iconRes = if (collectionLayout == CollectionLayout.GRID) R.drawable.lucide_ic_layout_list else R.drawable.lucide_ic_layout_grid,
                                contentDescription = if (collectionLayout == CollectionLayout.GRID) {
                                    stringResource(AppR.string.library_use_list_layout)
                                } else {
                                    stringResource(AppR.string.library_use_artwork_layout)
                                },
                                onClick = {
                                    viewModel.setCollectionLayout(if (collectionLayout == CollectionLayout.GRID) CollectionLayout.LIST else CollectionLayout.GRID)
                                }
                            )
                            if (viewMode != LibraryViewMode.PLAYLISTS && loadedState != null) {
                                PressDepthIconButton(
                                    iconRes = R.drawable.lucide_ic_sliders_horizontal,
                                    contentDescription = stringResource(AppR.string.library_refine),
                                    tint = if (songFilter == SongFilter.ALL && sourceFilter == LibrarySourceFilter.ALL) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.tertiary
                                    },
                                    onClick = { showRefineSheet = true }
                                )
                            }
                        }
                    }
                }
            }
            if (selectionMode) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SelectionActionChip(
                        iconRes = R.drawable.lucide_ic_check_check,
                        label = stringResource(AppR.string.library_select_all),
                        onClick = { selectedIds = allIdsForCurrentTab() }
                    )
                    SelectionActionChip(
                        iconRes = R.drawable.lucide_ic_play,
                        label = stringResource(AppR.string.library_play_next),
                        onClick = { addSelectedToUpNext(selectedSongs()) }
                    )
                    SelectionActionChip(
                        iconRes = R.drawable.lucide_ic_list_plus,
                        label = stringResource(AppR.string.library_queue),
                        onClick = { addSelectedToQueue(selectedSongs()) }
                    )
                    val mixSeed = selectedSongs().singleOrNull()?.takeIf { viewMode == LibraryViewMode.SONGS && !it.isFromAnotherDevice }
                    if (mixSeed != null) {
                        SelectionActionChip(
                            iconRes = R.drawable.lucide_ic_audio_lines,
                            label = stringResource(AppR.string.library_instant_mix),
                            onClick = {
                                playbackViewModel.playInstantMix(mixSeed)
                                selectedIds = emptySet()
                            }
                        )
                    }
                    SelectionActionChip(
                        iconRes = R.drawable.lucide_ic_list_music,
                        label = stringResource(AppR.string.library_playlist),
                        onClick = { showPlaylistPicker = true }
                    )
                    SelectionActionChip(
                        iconRes = R.drawable.lucide_ic_pencil,
                        label = stringResource(AppR.string.library_edit_tags),
                        onClick = { songsForBatchTagEdit = selectedSongs() }
                    )
                    SelectionActionChip(
                        iconRes = R.drawable.lucide_ic_download,
                        label = stringResource(AppR.string.library_download),
                        onClick = { downloadSelected(selectedSongs()) }
                    )
                    SelectionActionChip(
                        iconRes = R.drawable.lucide_ic_share_2,
                        label = stringResource(AppR.string.library_share),
                        onClick = { shareSelected(selectedSongs()) }
                    )
                    val selSongs = if (selectionMode) selectedSongs() else emptyList()
                    val canAssignCover = (viewMode == LibraryViewMode.ALBUMS && selectedIds.size == 1) ||
                        (viewMode == LibraryViewMode.SONGS && selSongs.isNotEmpty() && selSongs.map { it.album.trim().lowercase() }.distinct().size == 1)
                    if (canAssignCover) {
                        SelectionActionChip(
                            iconRes = R.drawable.lucide_ic_image,
                            label = stringResource(AppR.string.library_cover),
                            onClick = {
                                val target = selSongs.firstOrNull()
                                if (target != null) {
                                    coverSearchSong = target
                                    selectedIds = emptySet()
                                }
                            }
                        )
                    }
                }
            }
            if (availableSources.size > 1 && !selectionMode) {
                Spacer(Modifier.height(8.dp))
                SourceFilterRow(
                    sources = availableSources,
                    selected = sourceFilter,
                    onSelect = viewModel::setSourceFilter,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
            Spacer(Modifier.height(12.dp))

            UnderlineTabs(
                modes = visibleModes,
                selected = viewMode,
                label = { stringResource(it.labelRes) },
                onSelect = { mode ->
                    if (!selectionMode) pagerScope.launch { pagerState.animateScrollToPage(visibleModes.indexOf(mode)) }
                }
            )

            val accessBannerClosed by appPreferencesRepository.musicAccessBannerClosed.collectAsStateWithLifecycle(true)
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f),
                userScrollEnabled = !selectionMode,
                beyondViewportPageCount = 1
            ) { page ->
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = { viewModel.refresh() },
                    modifier = Modifier.fillMaxSize()
                ) {
                    val pageMode = visibleModes.getOrElse(page) { visibleModes.first() }
                when (pageMode) {
                    LibraryViewMode.PLAYLISTS -> if (collectionLayout == CollectionLayout.GRID) {
                        PlaylistGrid(
                            playlists = playlists,
                            allSongs = loadedState?.songs.orEmpty(),
                            likedSongs = favoriteSongs,
                            favoriteIds = favoriteIds,
                            modifier = Modifier.fillMaxSize(),
                            listBottomPadding = listBottomPadding,
                            onClick = onNavigateToPlaylist,
                            onPlay = ::playGroup,
                            onOpenLikedSongs = onNavigateToLikedSongs,
                            onOpenSmartPlaylist = onNavigateToSmartPlaylist,
                            selectedIds = selectedIds,
                            selectionMode = selectionMode,
                            onToggleSelect = ::toggleSelected
                        )
                    } else {
                        PlaylistList(
                            playlists = playlists,
                            allSongs = loadedState?.songs.orEmpty(),
                            likedSongs = favoriteSongs,
                            favoriteIds = favoriteIds,
                            state = playlistListState,
                            modifier = Modifier.fillMaxSize(),
                            listBottomPadding = listBottomPadding,
                            onClick = onNavigateToPlaylist,
                            onPlay = ::playGroup,
                            onOpenLikedSongs = onNavigateToLikedSongs,
                            onOpenSmartPlaylist = onNavigateToSmartPlaylist,
                            selectedIds = selectedIds,
                            selectionMode = selectionMode,
                            onToggleSelect = ::toggleSelected
                        )
                    }

                    else -> Crossfade(
                        targetState = uiState,
                        animationSpec = tween(220),
                        label = "libraryUiStateCrossfade"
                    ) { state ->
                        when (state) {
                            is LibraryUiState.Loading -> {
                                val skeletonColor = rememberSkeletonColor()
                                if (pageMode == LibraryViewMode.SONGS && collectionLayout == CollectionLayout.LIST) {
                                    Column(modifier = Modifier.fillMaxSize()) { repeat(8) { SongRowSkeleton(skeletonColor) } }
                                } else if (collectionLayout == CollectionLayout.GRID) {
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(adaptiveColumns(2)),
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = listBottomPadding + 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(20.dp)
                                    ) {
                                        items(8) { GridCardSkeleton(skeletonColor) }
                                    }
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(top = 8.dp, bottom = listBottomPadding)
                                    ) {
                                        items(8) { SongRowSkeleton(skeletonColor) }
                                    }
                                }
                            }

                            is LibraryUiState.Empty -> {
                                val askForAccess = rememberMusicAccessRequest(onGranted = viewModel::refresh)
                                EmptyState(
                                    catRes = AppR.drawable.cat_black_cassette,
                                    title = stringResource(if (askForAccess != null) AppR.string.library_no_access_title else AppR.string.library_no_music_title),
                                    message = stringResource(if (askForAccess != null) AppR.string.library_no_access_message else AppR.string.library_no_music_message),
                                    actionLabel = stringResource(if (askForAccess != null) AppR.string.library_allow_access else AppR.string.library_scan_action),
                                    onAction = askForAccess ?: { viewModel.refresh() },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            is LibraryUiState.Loaded -> {
                                // Only the user can fix these, so they show among all songs too.
                                val needsUser = listOf(stringResource(AppR.string.library_server_different), stringResource(AppR.string.library_server_untrusted))
                                val visibleWarnings = remember(state.sourceWarnings, sourceFilter, dismissedWarnings) {
                                    state.sourceWarnings.filter { warning ->
                                        if (warning in dismissedWarnings) return@filter false
                                        when (sourceFilter) {
                                            LibrarySourceFilter.JELLYFIN -> warning.startsWith("Jellyfin:", ignoreCase = true)
                                            LibrarySourceFilter.SUBSONIC -> warning.startsWith("Subsonic:", ignoreCase = true)
                                            LibrarySourceFilter.LOCAL -> warning.startsWith("Local:", ignoreCase = true)
                                            LibrarySourceFilter.ALL -> needsUser.any(warning::endsWith)
                                        }
                                    }
                                }
                                val askForAccess = rememberMusicAccessRequest(onGranted = viewModel::refresh)
                                Column(modifier = Modifier.fillMaxSize()) {
                                    if (askForAccess != null && !accessBannerClosed && sourceFilter.showsPhoneSongs()) {
                                        MusicAccessBanner(onAllow = askForAccess, onDismiss = { pagerScope.launch { appPreferencesRepository.closeMusicAccessBanner() } })
                                    }
                                    if (visibleWarnings.isNotEmpty()) {
                                        SourceWarningBanner(
                                            warnings = visibleWarnings,
                                            onDismiss = viewModel::dismissWarning
                                        )
                                    }
                                    when (pageMode) {
                                        LibraryViewMode.SONGS -> SongsTabContent(
                                            filteredSongs = filteredSongs,
                                            songFilter = songFilter,
                                            sortOrder = sortOrder,
                                            collectionLayout = collectionLayout,
                                            selectedIds = selectedIds,
                                            selectionMode = selectionMode,
                                            songGridState = songGridState,
                                            songListState = songListState,
                                            listBottomPadding = listBottomPadding,
                                            onPlaySong = ::playSong,
                                            onToggleSelect = ::toggleSelected,
                                            onSongMore = { songForMenu = it },
                                            modifier = Modifier.weight(1f)
                                        )
                                        LibraryViewMode.ARTISTS -> ArtistsTabContent(
                                            groups = groupedArtists,
                                            sortOrder = artistSortOrder,
                                            sortDirection = artistSortDirection,
                                            collectionLayout = collectionLayout,
                                            gridState = artistGridState,
                                            listState = artistListState,
                                            listBottomPadding = listBottomPadding,
                                            onNavigateToArtist = onNavigateToArtist,
                                            selectedIds = selectedIds,
                                            selectionMode = selectionMode,
                                            onToggleSelect = ::toggleSelected,
                                            modifier = Modifier.weight(1f)
                                        )
                                        LibraryViewMode.ALBUMS -> AlbumsTabContent(
                                            groups = groupedAlbums,
                                            sortOrder = albumSortOrder,
                                            sortDirection = albumSortDirection,
                                            collectionLayout = collectionLayout,
                                            gridState = albumGridState,
                                            listState = albumListState,
                                            listBottomPadding = listBottomPadding,
                                            onNavigateToAlbum = onNavigateToAlbum,
                                            selectedIds = selectedIds,
                                            selectionMode = selectionMode,
                                            onToggleSelect = ::toggleSelected,
                                            modifier = Modifier.weight(1f)
                                        )
                                        LibraryViewMode.GENRES -> GenresTabContent(
                                            groups = groupedGenres,
                                            sortOrder = genreSortOrder,
                                            sortDirection = genreSortDirection,
                                            collectionLayout = collectionLayout,
                                            gridState = genreGridState,
                                            listState = genreListState,
                                            listBottomPadding = listBottomPadding,
                                            onNavigateToGenre = onNavigateToGenre,
                                            onPlayGroup = ::playGroup,
                                            selectedIds = selectedIds,
                                            selectionMode = selectionMode,
                                            onToggleSelect = ::toggleSelected,
                                            modifier = Modifier.weight(1f)
                                        )
                                        LibraryViewMode.FOLDERS -> {
                                            val folders = remember(groupedFolders, folderSortOrder, folderSortDirection) {
                                                val sorted = groupedFolders.sortedWith(folderSortOrder.comparator())
                                                if (folderSortDirection == SortDirection.DESCENDING) sorted.reversed() else sorted
                                            }
                                            FoldersTab(
                                                folders = folders,
                                                sortOrder = folderSortOrder,
                                                collectionLayout = collectionLayout,
                                                gridState = folderGridState,
                                                listState = folderListState,
                                                listBottomPadding = listBottomPadding,
                                                onNavigateToFolder = onNavigateToFolder,
                                                onPlayGroup = ::playGroup,
                                                onChangeCover = { folder -> folderCoverActions = folder },
                                                selectedIds = selectedIds,
                                                selectionMode = selectionMode,
                                                onToggleSelect = ::toggleSelected,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        LibraryViewMode.PLAYLISTS -> Unit
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRefineSheet) {
        when (viewMode) {
            LibraryViewMode.SONGS -> LibraryRefineSheet(
                filter = songFilter,
                onFilterSelect = viewModel::setSongFilter,
                sortOptions = SongSortOrder.entries,
                selectedSort = sortOrder,
                sortDirection = sortDirection,
                onSortSelect = { order ->
                    viewModel.setSortOrder(order)
                    moveSortedListToStart(LibraryViewMode.SONGS)
                },
                sourceFilter = sourceFilter,
                availableSources = availableSources,
                onSourceFilterSelect = viewModel::setSourceFilter,
                onDismiss = { showRefineSheet = false }
            )

            LibraryViewMode.ARTISTS -> LibraryRefineSheet(
                filter = songFilter,
                onFilterSelect = viewModel::setSongFilter,
                sortOptions = ArtistSortOrder.entries,
                selectedSort = artistSortOrder,
                sortDirection = artistSortDirection,
                onSortSelect = { order ->
                    viewModel.setArtistSortOrder(order)
                    moveSortedListToStart(LibraryViewMode.ARTISTS)
                },
                sourceFilter = sourceFilter,
                availableSources = availableSources,
                onSourceFilterSelect = viewModel::setSourceFilter,
                onDismiss = { showRefineSheet = false }
            )

            LibraryViewMode.ALBUMS -> LibraryRefineSheet(
                filter = songFilter,
                onFilterSelect = viewModel::setSongFilter,
                sortOptions = AlbumSortOrder.entries,
                selectedSort = albumSortOrder,
                sortDirection = albumSortDirection,
                onSortSelect = { order ->
                    viewModel.setAlbumSortOrder(order)
                    moveSortedListToStart(LibraryViewMode.ALBUMS)
                },
                sourceFilter = sourceFilter,
                availableSources = availableSources,
                onSourceFilterSelect = viewModel::setSourceFilter,
                onDismiss = { showRefineSheet = false }
            )

            LibraryViewMode.GENRES -> LibraryRefineSheet(
                filter = songFilter,
                onFilterSelect = viewModel::setSongFilter,
                sortOptions = GenreSortOrder.entries,
                selectedSort = genreSortOrder,
                sortDirection = genreSortDirection,
                onSortSelect = { order ->
                    viewModel.setGenreSortOrder(order)
                    moveSortedListToStart(LibraryViewMode.GENRES)
                },
                sourceFilter = sourceFilter,
                availableSources = availableSources,
                onSourceFilterSelect = viewModel::setSourceFilter,
                onDismiss = { showRefineSheet = false }
            )

            LibraryViewMode.FOLDERS -> LibraryRefineSheet(
                filter = songFilter,
                onFilterSelect = viewModel::setSongFilter,
                sortOptions = FolderSortOrder.entries,
                selectedSort = folderSortOrder,
                sortDirection = folderSortDirection,
                onSortSelect = { order ->
                    viewModel.setFolderSortOrder(order)
                    moveSortedListToStart(LibraryViewMode.FOLDERS)
                },
                sourceFilter = sourceFilter,
                availableSources = availableSources,
                onSourceFilterSelect = viewModel::setSourceFilter,
                onDismiss = { showRefineSheet = false }
            )

            LibraryViewMode.PLAYLISTS -> Unit
        }
    }

    if (showNewPlaylistSheet) {
        PlaylistNameSheet(
            title = stringResource(AppR.string.playlist_new_title),
            initialName = "",
            onConfirm = { name ->
                showNewPlaylistSheet = false
                playlistViewModel.create(name) { playlist -> onNavigateToPlaylist(playlist.id) }
            },
            onConfirmSmart = { name, criteria ->
                showNewPlaylistSheet = false
                playlistViewModel.createSmartPlaylist(name, criteria) { playlist -> onNavigateToPlaylist(playlist.id) }
            },
            onDismiss = { showNewPlaylistSheet = false }
        )
    }

    folderCoverActions?.let { folder ->
        FolderOptionsSheet(
            folder = folder,
            onPlayAll = { playGroup(folder.songs) },
            onShuffleAll = {
                playbackViewModel.play(folder.songs, shuffle = true, onFirstPlay = onNavigateToNowPlaying)
            },
            onChangeCover = {
                folderForCoverPath = folder.folderPath
                folderCoverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onRemoveCustomCover = if (folder.customCoverPath != null) {
                {
                    pagerScope.launch {
                        folderCoverRepository.clearCover(folder.folderPath)
                        folderCoverStorage.delete(folder.customCoverPath)
                    }
                }
            } else null,
            onDismiss = { folderCoverActions = null }
        )
    }

    if (showPlaylistPicker) {
        PlaylistPickerSheet(
            playlists = playlists,
            onSelect = { playlist ->
                val idsToAdd = if (songForMenu != null) listOf(songForMenu!!.id) else selectedSongs().map { it.id }
                playlistViewModel.addSongs(playlist.id, idsToAdd)
                selectedIds = emptySet()
                showPlaylistPicker = false
                songForMenu = null
            },
            onDismiss = {
                showPlaylistPicker = false
                songForMenu = null
            }
        )
    }

    if (!showPlaylistPicker) songForMenu?.let { song ->
        SongOptionsSheet(
            song = song,
            playbackViewModel = playbackViewModel,
            onAddToPlaylist = {
                showPlaylistPicker = true
            },
            onSearchCoverOnline = {
                coverSearchSong = song
                songForMenu = null
            },
            onRemoveCustomCover = if (albumCoverRepo.getCoverPath(song.album, song.artist, song.albumId) != null) {
                {
                    val target = song
                    pagerScope.launch {
                        resetAlbumCover(context, target)
                    }
                    songForMenu = null
                }
            } else null,
            onEditTags = {
                val s = song
                songForMenu = null
                songForTagEdit = s
            },
            onDismiss = { songForMenu = null }
        )
    }

    if (songsForBatchTagEdit.isNotEmpty()) {
        SongTagEditorSheet(
            songs = songsForBatchTagEdit,
            onDismiss = { songsForBatchTagEdit = emptyList() },
            onSaved = { updated ->
                updated.forEach {
                    viewModel.updateSongMetadata(it)
                    playbackViewModel.updateSongMetadata(it)
                }
                selectedIds = emptySet()
            }
        )
    }

    songForTagEdit?.let { song ->
        SongTagEditorSheet(
            songs = listOf(song),
            onDismiss = { songForTagEdit = null },
            onSaved = { updated ->
                updated.forEach {
                    viewModel.updateSongMetadata(it)
                    playbackViewModel.updateSongMetadata(it)
                }
                songForTagEdit = null
            }
        )
    }

    coverSearchSong?.let { song ->
        OnlineAlbumCoverSearchSheet(
            initialAlbum = song.album,
            initialArtist = song.artist,
            albumId = song.albumId,
            onDismiss = { coverSearchSong = null }
        )
    }

    if (showComputerPlaylists) {
        NamedPlaylistPickerSheet(
            title = stringResource(AppR.string.library_computer_playlists),
            emptyText = stringResource(
                if (computerPlaylists == null) AppR.string.library_computer_playlists_loading else AppR.string.library_computer_playlists_empty
            ),
            playlists = computerPlaylists.orEmpty(),
            name = { it.name },
            songCount = { it.tracks.size },
            onSelect = { picked ->
                val librarySongs = loadedState?.songs ?: return@NamedPlaylistPickerSheet
                showComputerPlaylists = false
                val songIds = findAllInLibrary(picked.tracks, librarySongs).map { it.id }
                val existing = playlists.firstOrNull { !it.isSmart && it.name.equals(picked.name, ignoreCase = true) }
                if (existing != null) {
                    if (songIds.isNotEmpty() || picked.tracks.isEmpty()) playlistViewModel.setSongs(existing.id, songIds)
                } else {
                    playlistViewModel.create(picked.name) { playlist -> playlistViewModel.addSongs(playlist.id, songIds) }
                }
                importSummary = M3uImportSummary(picked.name, songIds.size, picked.tracks.size)
            },
            onDismiss = { showComputerPlaylists = false }
        )
    }

    val summary = importSummary
    if (summary != null) {
        AppDialog(
            title = stringResource(AppR.string.library_playlist_imported),
            message = pluralStringResource(AppR.plurals.library_playlist_imported_message, summary.total, summary.name, summary.matched, summary.total),
            onDismiss = { importSummary = null },
            confirmLabel = stringResource(AppR.string.action_ok)
        )
    }

}

@Composable
private fun SelectionActionChip(iconRes: Int, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
            .tapScale(onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

// Title goes above the buttons when beside them a word would break or the count would wrap twice.
@Composable
private fun TitleBesideActions(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val extraLine = MaterialTheme.typography.bodyMedium.lineHeight
    Layout(content, modifier) { measurables, constraints ->
        val (title, actions) = measurables
        val width = constraints.maxWidth
        val actionsPlaceable = actions.measure(Constraints(maxWidth = width))
        val besideWidth = width - actionsPlaceable.width
        val fitsBeside = besideWidth >= title.minIntrinsicWidth(Constraints.Infinity) &&
            title.minIntrinsicHeight(besideWidth) <= title.minIntrinsicHeight(Constraints.Infinity) + extraLine.roundToPx()
        if (fitsBeside) {
            val titlePlaceable = title.measure(Constraints(maxWidth = besideWidth))
            val height = maxOf(titlePlaceable.height, actionsPlaceable.height)
            layout(width, height) {
                titlePlaceable.placeRelative(0, (height - titlePlaceable.height) / 2)
                actionsPlaceable.placeRelative(besideWidth, (height - actionsPlaceable.height) / 2)
            }
        } else {
            val titlePlaceable = title.measure(Constraints(maxWidth = width))
            layout(width, titlePlaceable.height + actionsPlaceable.height) {
                titlePlaceable.placeRelative(0, 0)
                actionsPlaceable.placeRelative(width - actionsPlaceable.width, titlePlaceable.height)
            }
        }
    }
}
