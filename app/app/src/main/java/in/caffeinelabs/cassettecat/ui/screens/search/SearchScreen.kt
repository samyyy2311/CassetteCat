package `in`.caffeinelabs.cassettecat.ui.screens.search

import `in`.caffeinelabs.cassettecat.ui.screens.library.FolderGroup
import `in`.caffeinelabs.cassettecat.ui.screens.library.AlbumGroup
import kotlinx.coroutines.delay
import `in`.caffeinelabs.cassettecat.data.playback.LrcLibClient
import `in`.caffeinelabs.cassettecat.data.settings.TrackRowDensity
import `in`.caffeinelabs.cassettecat.ui.util.LocalAppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import `in`.caffeinelabs.cassettecat.ui.navigation.AppBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.ui.components.SourceTag
import `in`.caffeinelabs.cassettecat.data.library.SearchHistoryRepository
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.ui.components.ArtistImage
import `in`.caffeinelabs.cassettecat.ui.components.EmptyState
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.ArtistGroup
import `in`.caffeinelabs.cassettecat.ui.screens.library.GenreGroup
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryUiState
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.PlaylistPickerSheet
import `in`.caffeinelabs.cassettecat.ui.screens.library.PlaylistViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.SongOptionsSheet
import `in`.caffeinelabs.cassettecat.ui.screens.library.SongRow
import `in`.caffeinelabs.cassettecat.ui.screens.library.SongTagEditorSheet
import `in`.caffeinelabs.cassettecat.ui.screens.library.groupedByAlbum
import `in`.caffeinelabs.cassettecat.ui.screens.library.groupedByArtist
import `in`.caffeinelabs.cassettecat.ui.screens.library.groupedByFolder
import `in`.caffeinelabs.cassettecat.ui.screens.library.groupedByGenre
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import kotlinx.coroutines.launch

/**
 * How well [name] matches [query], best first: the whole name, its start, the start of one of its words, then
 * anywhere in it. Null when it doesn't match.
 */
internal fun nameMatchRank(name: String, query: String): Int? {
    val n = name.trim().lowercase()
    val q = query.trim().lowercase()
    return when {
        q.isEmpty() -> null
        n == q -> 0
        n.startsWith(q) -> 1
        n.split(' ', '-', '_', '/', '(', '.').any { it.startsWith(q) } -> 2
        n.contains(q) -> 3
        else -> null
    }
}

// An album only matched through its artist comes after every album matched by its own name.
private const val ALBUM_BY_ARTIST = 10

private const val SEARCH_DEBOUNCE_MS = 150L

/** The library sorted into what a search looks through. Albums and folders are only grouped once there's a query. */
internal class LibraryGroups(val songs: List<Song>) {
    val artists = songs.groupedByArtist()
    val albums by lazy { songs.groupedByAlbum() }
    val genres = songs.groupedByGenre()
    val folders by lazy { songs.groupedByFolder() }
}

internal class SearchResults(
    val query: String,
    val songs: List<Song> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val genres: List<GenreGroup> = emptyList(),
    val folders: List<FolderGroup> = emptyList()
) {
    companion object {
        val NONE = SearchResults("")
    }
}

internal fun searchLibrary(library: LibraryGroups, query: String): SearchResults {
    val tokens = query.lowercase().split("\\s+".toRegex()).filter { it.isNotEmpty() }
    return SearchResults(
        query,
        songs = library.songs.map { it to scoreSongMatch(it, query, tokens) }.filter { it.second > 0 }
            .sortedByDescending { it.second }.map { it.first },
        // An artist matches by their own name, so a collaborator credited beside them isn't listed in their place.
        artists = library.artists.mapNotNull { group -> nameMatchRank(group.artist, query)?.let { group to it } }
            .sortedWith(compareBy<Pair<ArtistGroup, Int>> { it.second }.thenByDescending { it.first.songs.size })
            .map { it.first },
        albums = library.albums.mapNotNull { album ->
            val byName = nameMatchRank(album.album, query)
            val byArtist = (album.artist.splitArtists() + album.artist).mapNotNull { nameMatchRank(it, query) }.minOrNull()
            (byName ?: byArtist?.plus(ALBUM_BY_ARTIST))?.let { album to it }
        }.sortedBy { it.second }.map { it.first },
        genres = library.genres.filter { it.genre.contains(query, ignoreCase = true) },
        folders = library.folders.filter {
            it.folderName.contains(query, ignoreCase = true) || it.folderPath.contains(query, ignoreCase = true)
        }
    )
}

private fun scoreSongMatch(song: Song, query: String, tokens: List<String>): Int {
    val q = query.trim().lowercase()
    val title = song.title.lowercase()
    val artist = song.artist.lowercase()
    val album = song.album.lowercase()

    if (title == q) return 1000
    if (artist == q) return 800
    if (title.startsWith(q)) return 600
    if (artist.startsWith(q)) return 500

    var score = 0
    if (title.contains(q)) score += 300
    if (artist.contains(q)) score += 200
    if (album.contains(q)) score += 100

    val allFields = "$title $artist $album"
    val allTokensMatch = tokens.all { token -> allFields.contains(token) }
    if (!allTokensMatch && score == 0) return 0

    tokens.forEach { token ->
        if (title.contains(token)) score += 60
        if (artist.contains(token)) score += 50
        if (album.contains(token)) score += 25
        if (title.split(" ", "-", "_", "/").any { it.startsWith(token) }) score += 40
        if (artist.split(" ", "-", "_", "/").any { it.startsWith(token) }) score += 35
    }

    return score
}

@Composable
fun SearchScreen(
    playbackViewModel: PlaybackViewModel,
    libraryViewModel: LibraryViewModel,
    playlistViewModel: PlaylistViewModel = viewModel(),
    onNavigateToNowPlaying: () -> Unit,
    onNavigateToArtist: (String) -> Unit = {},
    onNavigateToAlbum: (String) -> Unit = {},
    onNavigateToGenre: (String) -> Unit = {},
    onNavigateToFolder: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    focusRequestId: Int = 0,
    listBottomPadding: Dp = 0.dp
) {
    val context = LocalContext.current
    val searchHistoryRepo = remember { SearchHistoryRepository.getInstance(context) }
    val recentQueries by searchHistoryRepo.recentQueries.collectAsStateWithLifecycle(initialValue = emptyList())
    val libraryState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val playlists by playlistViewModel.playlists.collectAsStateWithLifecycle()
    val favoritesRepository = remember { FavoritesRepository(context) }
    val favoriteIds by favoritesRepository.favoriteIds.collectAsStateWithLifecycle(initialValue = emptySet())
    val coroutineScope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(SearchCategory.ALL) }
    var showPlaylistPicker by remember { mutableStateOf(false) }
    var songForOptions by remember { mutableStateOf<Song?>(null) }
    var songForTagEdit by remember { mutableStateOf<Song?>(null) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    AppBackHandler(enabled = query.isNotEmpty()) {
        query = ""
        selectedCategory = SearchCategory.ALL
        keyboardController?.hide()
    }

    LaunchedEffect(focusRequestId) {
        if (focusRequestId > 0) {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val allSongs = (libraryState as? LibraryUiState.Loaded)?.songs.orEmpty()

    val trimmed = query.trim()
    val groups by produceState<LibraryGroups?>(null, allSongs) { value = withContext(Dispatchers.Default) { LibraryGroups(allSongs) } }
    val results by produceState(SearchResults.NONE, trimmed, groups) {
        val library = groups
        if (library == null || trimmed.isEmpty()) {
            value = SearchResults.NONE
        } else {
            delay(SEARCH_DEBOUNCE_MS)
            value = withContext(Dispatchers.Default) { searchLibrary(library, trimmed) }
        }
    }
    val matchedSongs = results.songs
    val matchedArtists = results.artists
    val matchedAlbums = results.albums
    val matchedGenres = results.genres
    val matchedFolders = results.folders

    // Loaded on the first lyric search, released when the query is cleared.
    val lrcLibClient = remember { LrcLibClient(context) }
    var lyricsIndex by remember(allSongs) { mutableStateOf<List<SongLyrics>?>(null) }
    val searchingLyrics = trimmed.length >= 3
    LaunchedEffect(searchingLyrics, trimmed.isEmpty(), allSongs) {
        if (trimmed.isEmpty()) lyricsIndex = null
        if (!searchingLyrics || lyricsIndex != null) return@LaunchedEffect
        lyricsIndex = withContext(Dispatchers.IO) {
            allSongs.mapNotNull { song ->
                lrcLibClient.storedLyrics(song.artist, song.title, song.album)?.let { songLyrics(song, it) }
            }
        }
    }
    val lyricHits by produceState(emptyList<LyricMatch>(), trimmed, lyricsIndex) {
        val index = lyricsIndex
        value = if (index == null) emptyList() else withContext(Dispatchers.Default) { lyricMatches(index, trimmed) }
    }
    val lyricLineIndent = if (LocalAppPreferences.current.trackRowDensity == TrackRowDensity.COMPACT) 80.dp else 86.dp

    val topArtists = remember(groups) {
        groups?.artists.orEmpty().sortedByDescending { it.songs.size }.take(10)
    }

    val popularGenres = remember(groups) {
        groups?.genres.orEmpty().sortedByDescending { it.songs.size }.take(8)
    }

    fun recordQuery() {
        if (query.isNotBlank()) {
            coroutineScope.launch { searchHistoryRepo.addQuery(query) }
        }
    }

    fun playSong(songs: List<Song>, song: Song) {
        recordQuery()
        val index = songs.indexOfFirst { it.id == song.id }
        if (index == -1) return
        playbackViewModel.play(songs, index, onFirstPlay = onNavigateToNowPlaying)
    }

    fun playGroup(songs: List<Song>, shuffle: Boolean = false) {
        recordQuery()
        playbackViewModel.play(songs, shuffle = shuffle, onFirstPlay = onNavigateToNowPlaying)
    }

    Column(modifier = modifier.fillMaxSize().padding(top = 8.dp)) {
        Column(modifier = Modifier.padding(horizontal = 24.dp)) {
            Text(
                stringResource(AppR.string.search_title),
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                stringResource(AppR.string.search_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                if (it.isBlank()) selectedCategory = SearchCategory.ALL
            },
            placeholder = {
                Text(
                    stringResource(AppR.string.search_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_search),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    PressDepthIconButton(
                        iconRes = R.drawable.lucide_ic_x,
                        contentDescription = stringResource(AppR.string.action_clear),
                        onClick = {
                            query = ""
                            selectedCategory = SearchCategory.ALL
                        }
                    )
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    keyboardController?.hide()
                    recordQuery()
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .focusRequester(focusRequester)
        )
        Spacer(Modifier.height(14.dp))

        when {
            query.isBlank() && recentQueries.isEmpty() && topArtists.isEmpty() && popularGenres.isEmpty() -> {
                SearchPrompt(
                    iconRes = R.drawable.lucide_ic_search,
                    title = stringResource(AppR.string.search_start_title),
                    subtitle = stringResource(AppR.string.search_start_message),
                    modifier = Modifier.weight(1f)
                )
            }

            query.isBlank() -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = listBottomPadding + 24.dp)
                ) {
                    if (recentQueries.isNotEmpty()) {
                        item(key = "recent_searches") {
                            RecentSearchesSection(
                                recentQueries = recentQueries,
                                onSelectQuery = { selectedText ->
                                    query = selectedText
                                    recordQuery()
                                },
                                onRemoveQuery = { removedText ->
                                    coroutineScope.launch { searchHistoryRepo.removeQuery(removedText) }
                                },
                                onClearAll = {
                                    coroutineScope.launch { searchHistoryRepo.clearHistory() }
                                }
                            )
                            Spacer(Modifier.height(20.dp))
                        }
                    }

                    if (topArtists.isNotEmpty()) {
                        item(key = "top_artists") {
                            SearchSectionHeader(stringResource(AppR.string.search_section_top_artists))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.padding(top = 10.dp, bottom = 24.dp)
                            ) {
                                items(topArtists, key = { it.artist }) { artistGroup ->
                                    SearchArtistChip(
                                        artistGroup = artistGroup,
                                        onClick = {
                                            recordQuery()
                                            onNavigateToArtist(artistGroup.artist)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (popularGenres.isNotEmpty()) {
                        item(key = "explore_genres") {
                            SearchSectionHeader(stringResource(AppR.string.search_section_explore_genres))
                            Spacer(Modifier.height(12.dp))
                            GenreGrid(popularGenres) { genre ->
                                recordQuery()
                                onNavigateToGenre(genre)
                            }
                        }
                    }
                }
            }

            libraryState is LibraryUiState.Loading -> SearchPrompt(
                iconRes = R.drawable.lucide_ic_search,
                title = stringResource(AppR.string.search_loading_title),
                subtitle = stringResource(AppR.string.search_loading_message),
                modifier = Modifier.weight(1f)
            )

            matchedSongs.isEmpty() && matchedArtists.isEmpty() && matchedAlbums.isEmpty() && matchedGenres.isEmpty() &&
                matchedFolders.isEmpty() && lyricHits.isEmpty() -> {
                // Still looking, so it's too early to say there's nothing.
                if (results.query != trimmed) Spacer(Modifier.weight(1f)) else SearchPrompt(
                    iconRes = R.drawable.lucide_ic_search_x,
                    title = stringResource(AppR.string.search_no_matches_title),
                    subtitle = stringResource(AppR.string.search_no_matches_message, query),
                    modifier = Modifier.weight(1f)
                )
            }

            else -> {
                Column(modifier = Modifier.weight(1f)) {
                    SearchCategoryPills(
                        selectedCategory = selectedCategory,
                        onSelectCategory = { selectedCategory = it },
                        modifier = Modifier.padding(bottom = 12.dp)
                    )

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = listBottomPadding + 24.dp)
                    ) {
                        val nothingHere = when (selectedCategory) {
                            SearchCategory.ALL -> false
                            SearchCategory.SONGS -> matchedSongs.isEmpty()
                            SearchCategory.ARTISTS -> matchedArtists.isEmpty()
                            SearchCategory.ALBUMS -> matchedAlbums.isEmpty()
                            SearchCategory.GENRES -> matchedGenres.isEmpty()
                            SearchCategory.FOLDERS -> matchedFolders.isEmpty()
                        }
                        if (nothingHere && results.query == trimmed) item {
                            SearchPrompt(
                                iconRes = R.drawable.lucide_ic_search_x,
                                title = stringResource(AppR.string.search_no_matches_title),
                                subtitle = stringResource(AppR.string.search_no_matches_message, query),
                                modifier = Modifier.fillParentMaxSize()
                            )
                        }
                        when (selectedCategory) {
                            SearchCategory.ALL -> {
                                if (matchedArtists.isNotEmpty()) {
                                    item(key = "section_artists", contentType = "section_artists") {
                                        SearchSectionHeader(stringResource(AppR.string.search_section_artists))
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 24.dp),
                                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                                            modifier = Modifier.padding(top = 8.dp, bottom = 18.dp)
                                        ) {
                                            items(matchedArtists, key = { it.artist }) { artistGroup ->
                                                SearchArtistChip(
                                                    artistGroup = artistGroup,
                                                    onClick = {
                                                        recordQuery()
                                                        onNavigateToArtist(artistGroup.artist)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                if (matchedAlbums.isNotEmpty()) {
                                    item(key = "section_albums", contentType = "section_albums") {
                                        SearchSectionHeader(stringResource(AppR.string.search_section_albums))
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 24.dp),
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                            modifier = Modifier.padding(top = 8.dp, bottom = 18.dp)
                                        ) {
                                            items(matchedAlbums, key = { it.albumId }) { albumGroup ->
                                                SearchAlbumCard(
                                                    albumGroup = albumGroup,
                                                    onClick = {
                                                        recordQuery()
                                                        onNavigateToAlbum(albumGroup.albumId)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                if (matchedSongs.isNotEmpty()) {
                                    item(key = "section_songs_header", contentType = "section_songs_header") {
                                        SearchSectionHeader(stringResource(AppR.string.search_section_songs))
                                        Spacer(Modifier.height(6.dp))
                                    }
                                    items(matchedSongs.take(15), key = { it.id }, contentType = { "song" }) { song ->
                                        SongRow(
                                            song = song,
                                            onMoreClick = { songForOptions = song },
                                            onClick = { playSong(matchedSongs, song) }
                                        )
                                    }
                                }

                                if (lyricHits.isNotEmpty()) {
                                    item(key = "section_lyrics_header", contentType = "section_songs_header") {
                                        Spacer(Modifier.height(12.dp))
                                        SearchSectionHeader(stringResource(AppR.string.search_section_lyrics))
                                        Spacer(Modifier.height(6.dp))
                                    }
                                    items(lyricHits, key = { "lyric_${it.song.id}" }, contentType = { "lyric" }) { hit ->
                                        Column {
                                            SongRow(
                                                song = hit.song,
                                                onMoreClick = { songForOptions = hit.song },
                                                onClick = { playSong(lyricHits.map { it.song }, hit.song) }
                                            )
                                            Text(
                                                text = "“${hit.line}”",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                // Align with SongRow's title.
                                                modifier = Modifier.padding(start = lyricLineIndent, end = 24.dp, bottom = 8.dp)
                                            )
                                        }
                                    }
                                }

                                if (matchedGenres.isNotEmpty()) {
                                    item(key = "section_genres", contentType = "section_genres") {
                                        Spacer(Modifier.height(12.dp))
                                        SearchSectionHeader(stringResource(AppR.string.search_section_genres))
                                        Spacer(Modifier.height(8.dp))
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            matchedGenres.take(4).chunked(2).forEach { rowGenres ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    rowGenres.forEach { genreGroup ->
                                                        Box(modifier = Modifier.weight(1f)) {
                                                            SearchGenreTile(
                                                                genreGroup = genreGroup,
                                                                onClick = {
                                                                    recordQuery()
                                                                    onNavigateToGenre(genreGroup.genre)
                                                                }
                                                            )
                                                        }
                                                    }
                                                    if (rowGenres.size == 1) {
                                                        Spacer(Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (matchedFolders.isNotEmpty()) {
                                    item(key = "section_folders", contentType = "section_folders") {
                                        Spacer(Modifier.height(16.dp))
                                        SearchSectionHeader(stringResource(AppR.string.search_section_folders))
                                        Spacer(Modifier.height(8.dp))
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            matchedFolders.take(4).forEach { folderGroup ->
                                                SearchFolderRow(
                                                    folderGroup = folderGroup,
                                                    onClick = {
                                                        recordQuery()
                                                        onNavigateToFolder(folderGroup.folderPath)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            SearchCategory.SONGS -> {
                                items(matchedSongs, key = { it.id }, contentType = { "song" }) { song ->
                                    SongRow(
                                        song = song,
                                        onMoreClick = { songForOptions = song },
                                        onClick = { playSong(matchedSongs, song) }
                                    )
                                }
                            }

                            SearchCategory.ARTISTS -> {
                                items(matchedArtists, key = { it.artist }) { artistGroup ->
                                    SearchArtistRow(
                                        artistGroup = artistGroup,
                                        onClick = {
                                            recordQuery()
                                            onNavigateToArtist(artistGroup.artist)
                                        }
                                    )
                                }
                            }

                            SearchCategory.ALBUMS -> {
                                item {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                                        verticalArrangement = Arrangement.spacedBy(16.dp)
                                    ) {
                                        matchedAlbums.chunked(2).forEach { rowAlbums ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                                            ) {
                                                rowAlbums.forEach { albumGroup ->
                                                    Box(modifier = Modifier.weight(1f)) {
                                                        SearchAlbumCard(
                                                            albumGroup = albumGroup,
                                                            onClick = {
                                                                recordQuery()
                                                                onNavigateToAlbum(albumGroup.albumId)
                                                            },
                                                            modifier = Modifier.fillMaxWidth()
                                                        )
                                                    }
                                                }
                                                if (rowAlbums.size == 1) {
                                                    Spacer(Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            SearchCategory.GENRES -> {
                                item {
                                    GenreGrid(matchedGenres) { genre ->
                                        recordQuery()
                                        onNavigateToGenre(genre)
                                    }
                                }
                            }

                            SearchCategory.FOLDERS -> {
                                item {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        matchedFolders.forEach { folderGroup ->
                                            SearchFolderRow(
                                                folderGroup = folderGroup,
                                                onClick = {
                                                    recordQuery()
                                                    onNavigateToFolder(folderGroup.folderPath)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPlaylistPicker) {
        PlaylistPickerSheet(
            playlists = playlists,
            onSelect = { playlist ->
                songForOptions?.let { playlistViewModel.addSongs(playlist.id, listOf(it.id)) }
                showPlaylistPicker = false
                songForOptions = null
            },
            onDismiss = {
                showPlaylistPicker = false
                songForOptions = null
            }
        )
    }

    if (!showPlaylistPicker) songForOptions?.let { song ->
        SongOptionsSheet(
            song = song,
            playbackViewModel = playbackViewModel,
            onAddToPlaylist = {
                showPlaylistPicker = true
            },
            onEditTags = {
                val s = song
                songForOptions = null
                songForTagEdit = s
            },
            onDismiss = { songForOptions = null }
        )
    }

    songForTagEdit?.let { song ->
        SongTagEditorSheet(
            songs = listOf(song),
            onDismiss = { songForTagEdit = null },
            onSaved = { updated ->
                updated.forEach {
                    libraryViewModel.updateSongMetadata(it)
                    playbackViewModel.updateSongMetadata(it)
                }
                songForTagEdit = null
            }
        )
    }
}

@Composable
private fun GenreGrid(genres: List<GenreGroup>, onGenreClick: (String) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        genres.chunked(2).forEach { rowGenres ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowGenres.forEach { genreGroup ->
                    Box(modifier = Modifier.weight(1f)) {
                        SearchGenreTile(genreGroup = genreGroup, onClick = { onGenreClick(genreGroup.genre) })
                    }
                }
                if (rowGenres.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun SearchSectionHeader(title: String) {
    Text(
        title.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.Bold
        ),
        color = MaterialTheme.colorScheme.tertiary,
        modifier = Modifier.padding(horizontal = 24.dp)
    )
}

@Composable
private fun SearchArtistChip(artistGroup: ArtistGroup, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(76.dp)
            .tapScale(onClick)
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            ArtistImage(
                artist = artistGroup.artist,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            artistGroup.artist,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SearchArtistRow(artistGroup: ArtistGroup, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tapScale(onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            ArtistImage(
                artist = artistGroup.artist,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artistGroup.artist,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = pluralStringResource(AppR.plurals.library_songs, artistGroup.songs.size, artistGroup.songs.size),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val remoteSource = artistGroup.songs.firstOrNull { it.source != MusicSource.Local }?.source
                if ((remoteSource == MusicSource.Subsonic || remoteSource == MusicSource.Jellyfin) &&
                    artistGroup.songs.all { it.source == remoteSource }
                ) {
                    SourceTag(remoteSource)
                }
            }
        }
        Icon(
            painter = painterResource(R.drawable.lucide_ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SearchPrompt(iconRes: Int, title: String, subtitle: String, modifier: Modifier = Modifier) {
    EmptyState(
        catRes = AppR.drawable.cat_orange_headphones,
        title = title,
        message = subtitle,
        modifier = modifier
    )
}
