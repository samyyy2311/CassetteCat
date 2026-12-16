package `in`.caffeinelabs.cassettecat.ui.screens.library

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.ui.components.PillStyle
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.FullOpenBottomSheet
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.draw.blur
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.AlbumCoverRepository
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.FolderCoverRepository
import `in`.caffeinelabs.cassettecat.data.library.FolderCoverStorage
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.isFromAnotherDevice
import `in`.caffeinelabs.cassettecat.ui.components.color
import `in`.caffeinelabs.cassettecat.ui.components.label
import `in`.caffeinelabs.cassettecat.ui.components.SourceTag
import `in`.caffeinelabs.cassettecat.data.library.ArtistBiography
import `in`.caffeinelabs.cassettecat.data.library.WikipediaInfoLoader
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.settings.ExternalService
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.components.rememberLocalFileCoverBitmap
import `in`.caffeinelabs.cassettecat.ui.components.TransportButton
import `in`.caffeinelabs.cassettecat.ui.components.ArtistImage
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import `in`.caffeinelabs.cassettecat.ui.components.DownloadStatusIcon
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.deleteSongFile
import `in`.caffeinelabs.cassettecat.ui.util.retryDeleteAfterConsent
import `in`.caffeinelabs.cassettecat.ui.util.shareSongs
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import `in`.caffeinelabs.cassettecat.ui.components.chooseArtistPhoto
import `in`.caffeinelabs.cassettecat.ui.components.findArtistPhotoAgain
import `in`.caffeinelabs.cassettecat.ui.components.showNoArtistPhoto
import `in`.caffeinelabs.cassettecat.ui.components.loadSongArtwork
import `in`.caffeinelabs.cassettecat.ui.theme.ArtworkAtmospherePalette
import `in`.caffeinelabs.cassettecat.ui.theme.extractArtworkAtmospherePalette
import kotlinx.coroutines.Dispatchers
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.caffeinelabs.cassettecat.ui.theme.AppShapes
import `in`.caffeinelabs.cassettecat.ui.theme.artScrim

private val taggedSources = setOf(MusicSource.Subsonic, MusicSource.Jellyfin, MusicSource.Radio)

@Composable
fun ArtistDetailScreen(
    artist: String,
    libraryViewModel: LibraryViewModel,
    playbackViewModel: PlaybackViewModel,
    onBack: () -> Unit,
    onNavigateToNowPlaying: () -> Unit,
    onNavigateToAlbum: (String) -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp
) {
    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val sourceFilter by libraryViewModel.sourceFilter.collectAsStateWithLifecycle()
    val isRefreshing by libraryViewModel.isRefreshing.collectAsStateWithLifecycle()
    val allSongs = (uiState as? LibraryUiState.Loaded)?.songs?.filter { artist in it.artist.splitArtists() }.orEmpty()
    val songs = allSongs.filterBySource(sourceFilter).ifEmpty { allSongs }

    ArtistCatalogScreen(
        artist = artist,
        songs = songs,
        playbackViewModel = playbackViewModel,
        onBack = onBack,
        onNavigateToNowPlaying = onNavigateToNowPlaying,
        onNavigateToAlbum = onNavigateToAlbum,
        onRefresh = { libraryViewModel.refresh() },
        isRefreshing = isRefreshing,
        modifier = modifier,
        listBottomPadding = listBottomPadding
    )
}

private data class ArtistAlbum(val cover: Song, val tracks: List<Song>)

@Composable
private fun ArtistCatalogScreen(
    artist: String,
    songs: List<Song>,
    playbackViewModel: PlaybackViewModel,
    onBack: () -> Unit,
    onNavigateToNowPlaying: () -> Unit,
    onNavigateToAlbum: (String) -> Unit,
    onRefresh: () -> Unit,
    isRefreshing: Boolean,
    modifier: Modifier,
    listBottomPadding: Dp
) {
    val context = LocalContext.current
    val wikipediaLoader = remember { WikipediaInfoLoader() }
    var showPhotoSheet by remember { mutableStateOf(false) }
    val photoScope = rememberCoroutineScope()
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) photoScope.launch { chooseArtistPhoto(context, artist, uri) }
    }
    if (showPhotoSheet) {
        ArtistPhotoSheet(
            onChoose = {
                showPhotoSheet = false
                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onFindAgain = {
                showPhotoSheet = false
                photoScope.launch { findArtistPhotoAgain(context, artist) }
            },
            onShowNone = {
                showPhotoSheet = false
                showNoArtistPhoto(context, artist)
            },
            onDismiss = { showPhotoSheet = false }
        )
    }
    val serviceSettings = remember { ServiceSettingsRepository(context) }
    var about by remember(artist) { mutableStateOf<ArtistBiography?>(null) }
    LaunchedEffect(artist) {
        val settings = serviceSettings.settings.first()
        about = wikipediaLoader.fetchArtistBiography(
            artist = artist,
            wikipediaEnabled = settings.isEnabled(ExternalService.WIKIPEDIA),
            audioDbEnabled = settings.isEnabled(ExternalService.AUDIODB)
        )
    }
    val albums = remember(songs) {
        songs.groupBy { it.albumId }
            .map { (_, tracks) -> ArtistAlbum(tracks.first(), tracks) }
            .sortedByDescending { it.cover.releaseYear ?: 0 }
    }
    val appearsOn = remember(albums, artist) {
        albums.filter { it.cover.artist.splitArtists().firstOrNull() != artist }
    }
    val artistReleases = remember(albums, appearsOn) {
        val appearanceIds = appearsOn.map { it.cover.albumId }.toSet()
        albums.filterNot { it.cover.albumId in appearanceIds }
    }
    val singles = remember(artistReleases) {
        artistReleases.filter {
            it.tracks.size <= 3 ||
                it.cover.album.contains("single", ignoreCase = true) ||
                it.cover.album.contains("ep", ignoreCase = true)
        }
    }
    val albumsOnly = remember(artistReleases, singles) {
        val singleIds = singles.map { it.cover.albumId }.toSet()
        artistReleases.filterNot { it.cover.albumId in singleIds }
    }
    val recentTracks = remember(songs) { songs.sortedByDescending { it.dateAddedMs }.take(5) }
    val favoritesRepository = remember { FavoritesRepository(context) }
    val likedArtists by favoritesRepository.likedArtists.collectAsStateWithLifecycle(initialValue = emptySet())
    val scope = rememberCoroutineScope()
    val statsRepository = remember { ListeningStatsRepository(context) }
    val monthlyStats by statsRepository.monthlyStats.collectAsStateWithLifecycle(initialValue = emptyMap())
    val mostPlayed by produceState(emptyList<Pair<Song, Int>>(), songs, monthlyStats) {
        value = withContext(Dispatchers.Default) {
            val plays = mutableMapOf<String, Int>()
            monthlyStats.values.forEach { month -> month.songPlayCounts.forEach { (id, count) -> plays[id] = (plays[id] ?: 0) + count } }
            songs.mapNotNull { song -> plays[song.id]?.takeIf { it > 0 }?.let { song to it } }
                .sortedByDescending { it.second }
                .take(5)
        }
    }
    val allSongsSorted = remember(songs) { songs.sortedBy { it.title.lowercase() } }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val heroHeightPx = with(density) { 430.dp.toPx() }
    val compactHeaderProgress by remember(listState, heroHeightPx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f
            else {
                val heroScroll = listState.firstVisibleItemScrollOffset / heroHeightPx
                ((heroScroll - 0.35f) / 0.65f).coerceIn(0f, 1f)
            }
        }
    }

    fun playAll() {
        playbackViewModel.play(songs, 0, onFirstPlay = onNavigateToNowPlaying)
    }

    fun shuffleAll() {
        playbackViewModel.play(songs, shuffle = true, onFirstPlay = onNavigateToNowPlaying)
    }

    fun play(song: Song) {
        playbackViewModel.play(songs, songs.indexOfFirst { it.id == song.id }.coerceAtLeast(0), onFirstPlay = onNavigateToNowPlaying)
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize()
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = listBottomPadding)) {
            item(key = "hero", contentType = "hero") {
                ArtistCatalogHero(
                    artist = artist,
                    songTitles = songs.map { it.title },
                    songCount = songs.size,
                    albumCount = albums.size,
                    totalDurationMs = songs.sumOf { it.durationMs },
                    collapseProgress = compactHeaderProgress,
                    onBack = onBack,
                    onPlay = ::playAll,
                    onShuffle = ::shuffleAll,
                    onMix = { playbackViewModel.playInstantMix(songs) }.takeIf { songs.any { !it.isFromAnotherDevice } },
                    liked = artist in likedArtists,
                    onToggleLike = { scope.launch { favoritesRepository.setArtistLiked(artist, artist !in likedArtists) } },
                    onEditPhoto = { showPhotoSheet = true }
                )
            }
            if (mostPlayed.isNotEmpty()) {
                item(key = "most-played-title", contentType = "section_title") {
                    ArtistSectionTitle(stringResource(AppR.string.artist_section_most_played))
                }
                itemsIndexed(mostPlayed, key = { _, it -> "played:${it.first.id}" }, contentType = { _, _ -> "song" }) { index, (song, plays) ->
                    QueueSwipeBox(song, playbackViewModel) { ArtistSongRow(song = song, trackIndex = index + 1, plays = plays, onClick = { play(song) }) }
                }
            }
            if (recentTracks.isNotEmpty()) {
                item(key = "recent-title", contentType = "section_title") { ArtistSectionTitle(stringResource(AppR.string.artist_section_recently_added)) }
                itemsIndexed(recentTracks, key = { _, it -> "recent:${it.id}" }, contentType = { _, _ -> "song" }) { index, song ->
                    QueueSwipeBox(song, playbackViewModel) { ArtistSongRow(song = song, trackIndex = index + 1, onClick = { play(song) }) }
                }
            }
            if (albumsOnly.isNotEmpty()) {
                item(key = "albums", contentType = "album_shelf") {
                    ArtistAlbumShelf(
                        title = stringResource(AppR.string.artist_section_albums),
                        albums = albumsOnly,
                        onAlbumClick = { onNavigateToAlbum(it.cover.albumId) }
                    )
                }
            }
            if (singles.isNotEmpty()) {
                item(key = "singles", contentType = "album_shelf") {
                    ArtistAlbumShelf(
                        title = stringResource(AppR.string.artist_section_singles),
                        albums = singles,
                        onAlbumClick = { onNavigateToAlbum(it.cover.albumId) }
                    )
                }
            }
            if (appearsOn.isNotEmpty()) {
                item(key = "appears", contentType = "album_shelf") {
                    ArtistAlbumShelf(
                        title = stringResource(AppR.string.artist_section_appears_on),
                        albums = appearsOn,
                        onAlbumClick = { onNavigateToAlbum(it.cover.albumId) }
                    )
                }
            }
            if (allSongsSorted.isNotEmpty()) {
                item(key = "all-songs-title", contentType = "section_title") { ArtistSectionTitle(stringResource(AppR.string.artist_section_all_songs)) }
                itemsIndexed(allSongsSorted, key = { _, it -> "all:${it.id}" }, contentType = { _, _ -> "song" }) { index, song ->
                    QueueSwipeBox(song, playbackViewModel) { ArtistSongRow(song = song, trackIndex = index + 1, onClick = { play(song) }) }
                }
            }
            about?.let { biography ->
                item(key = "about", contentType = "about") { ArtistAboutSection(biography) }
            }
        }
        if (compactHeaderProgress > 0f) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = compactHeaderProgress))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
                    .graphicsLayer { alpha = compactHeaderProgress },
                verticalAlignment = Alignment.CenterVertically
            ) {
                PressDepthIconButton(R.drawable.lucide_ic_chevron_left, stringResource(AppR.string.action_back), onBack)
                Text(
                    artist,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).graphicsLayer {
                        alpha = ((compactHeaderProgress - 0.62f) / 0.38f).coerceIn(0f, 1f)
                    }
                )
                TransportButton(
                    iconRes = R.drawable.lucide_ic_play,
                    size = 40.dp,
                    tint = MaterialTheme.colorScheme.tertiary,
                    contentDescription = stringResource(AppR.string.library_play),
                    accented = true,
                    onClick = ::playAll
                )
                Spacer(Modifier.width(8.dp))
                TransportButton(
                    iconRes = R.drawable.lucide_ic_shuffle,
                    size = 40.dp,
                    tint = MaterialTheme.colorScheme.onSurface,
                    contentDescription = stringResource(AppR.string.now_playing_shuffle),
                    onClick = ::shuffleAll
                )
            }
        }
    }
}
}

@Composable
private fun ArtistAboutSection(biography: ArtistBiography) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .padding(20.dp)
            .animateContentSize()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(AppR.string.library_about_artist), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_book_open),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    biography.source,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text(
            text = biography.text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 12.dp)
        )
        if (biography.text.length > 160 || biography.text.lines().size > 2) {
            Text(
                text = stringResource(if (expanded) AppR.string.library_show_less else AppR.string.library_read_more),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .clickable { expanded = !expanded }
            )
        }
    }
}

@Composable
private fun ArtistCatalogHero(
    artist: String,
    songTitles: List<String>,
    songCount: Int,
    albumCount: Int,
    totalDurationMs: Long,
    collapseProgress: Float,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onMix: (() -> Unit)?,
    liked: Boolean,
    onToggleLike: () -> Unit,
    onEditPhoto: () -> Unit
) {
    val durationText = collectionDurationText(totalDurationMs)

    val statsText = listOfNotNull(
        pluralStringResource(AppR.plurals.library_songs, songCount, songCount),
        pluralStringResource(AppR.plurals.library_albums, albumCount, albumCount),
        durationText.takeIf { it.isNotBlank() }
    ).joinToString(" · ")
    // The top buttons sit on the same wash as the status bar icons, so they take the same colour.
    val topIconTint = if (MaterialTheme.colorScheme.artScrim == Color.Black) Color.White else MaterialTheme.colorScheme.onSurface

    Box(modifier = Modifier.fillMaxWidth().height(430.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        ArtistImage(artist = artist, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, thumbnail = false, songTitles = songTitles)
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        // Under the status bar, so its icons read: dark on a pale wash on Light, light on black otherwise.
                        MaterialTheme.colorScheme.artScrim.copy(alpha = if (MaterialTheme.colorScheme.artScrim == Color.Black) 0.35f else 0.6f),
                        Color.Transparent,
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.70f),
                        Color.Black.copy(alpha = 0.95f)
                    )
                )
            )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .graphicsLayer { alpha = (1f - ((collapseProgress - 0.18f) / 0.58f)).coerceIn(0f, 1f) }
        ) {
            Text(
                artist,
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = Color.White
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(Color.White.copy(alpha = 0.15f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    statsText,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = Color.White.copy(alpha = 0.9f)
                )
            }
            Spacer(Modifier.height(16.dp))
            CatalogPlaybackActions(onPlay = onPlay, onShuffle = onShuffle, onMix = onMix, liked = liked, onToggleLike = onToggleLike)
        }

        PressDepthIconButton(
            iconRes = R.drawable.lucide_ic_chevron_left,
            contentDescription = stringResource(AppR.string.action_back),
            onClick = onBack,
            tint = topIconTint,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 8.dp, start = 8.dp)
        )
        PressDepthIconButton(
            iconRes = R.drawable.lucide_ic_image,
            contentDescription = stringResource(AppR.string.artist_photo),
            onClick = onEditPhoto,
            tint = topIconTint,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 8.dp, end = 8.dp)
        )
    }
}

/** Fixing an artist's picture by hand: a photo from the phone, another look online, or none at all. */
@Composable
private fun ArtistPhotoSheet(onChoose: () -> Unit, onFindAgain: () -> Unit, onShowNone: () -> Unit, onDismiss: () -> Unit) {
    FullOpenBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            Text(
                stringResource(AppR.string.artist_photo),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AlbumActionRow(R.drawable.lucide_ic_image_plus, stringResource(AppR.string.artist_photo_choose), stringResource(AppR.string.artist_photo_choose_desc), onChoose)
                AlbumActionRow(R.drawable.lucide_ic_rotate_ccw, stringResource(AppR.string.artist_photo_find_again), stringResource(AppR.string.artist_photo_find_again_desc), onFindAgain)
                AlbumActionRow(R.drawable.lucide_ic_image_off, stringResource(AppR.string.artist_photo_none), stringResource(AppR.string.artist_photo_none_desc), onShowNone)
            }
        }
    }
}

@Composable
private fun CatalogPlaybackActions(
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    onMix: (() -> Unit)? = null,
    liked: Boolean = false,
    // Only artists can be liked here; album and folder pages leave the heart out.
    onToggleLike: (() -> Unit)? = null
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TransportButton(
            iconRes = R.drawable.lucide_ic_play,
            size = 56.dp,
            tint = MaterialTheme.colorScheme.tertiary,
            accented = true,
            contentDescription = stringResource(AppR.string.library_play),
            onClick = onPlay
        )
        TransportButton(
            iconRes = R.drawable.lucide_ic_shuffle,
            size = 56.dp,
            tint = MaterialTheme.colorScheme.onSurface,
            contentDescription = stringResource(AppR.string.now_playing_shuffle),
            onClick = onShuffle
        )
        if (onMix != null) {
            TransportButton(
                iconRes = R.drawable.lucide_ic_audio_lines,
                size = 56.dp,
                tint = MaterialTheme.colorScheme.onSurface,
                contentDescription = stringResource(AppR.string.library_instant_mix),
                onClick = onMix
            )
        }
        if (onToggleLike != null) {
            TransportButton(
                iconRes = R.drawable.lucide_ic_heart,
                size = 56.dp,
                tint = if (liked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                contentDescription = stringResource(if (liked) AppR.string.artist_unlike else AppR.string.artist_like),
                onClick = onToggleLike
            )
        }
    }
}

@Composable
private fun ArtistSectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 8.dp))
}

@Composable
private fun ArtistAlbumShelf(title: String, albums: List<ArtistAlbum>, onAlbumClick: (ArtistAlbum) -> Unit) {
    if (albums.isEmpty()) return
    Column(modifier = Modifier.padding(top = 20.dp)) {
        ArtistSectionTitle(title)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 24.dp)
        ) {
            items(albums, key = { it.cover.albumId }) { album ->
                Column(modifier = Modifier.width(170.dp).tapScale { onAlbumClick(album) }) {
                    Box(
                        modifier = Modifier
                            .size(170.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    ) {
                        AlbumArt(song = album.cover, modifier = Modifier.fillMaxSize())
                        album.cover.releaseYear?.let { year ->
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    year.toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily, fontSize = 10.sp),
                                    color = Color.White
                                )
                            }
                        }
                    }
                    Text(
                        album.cover.album,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Text(
                        pluralStringResource(AppR.plurals.library_tracks, album.tracks.size, album.tracks.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun AlbumDetailScreen(
    albumId: String,
    libraryViewModel: LibraryViewModel,
    playbackViewModel: PlaybackViewModel,
    playlistViewModel: PlaylistViewModel,
    onBack: () -> Unit,
    onNavigateToNowPlaying: () -> Unit,
    onNavigateToAlbum: (String) -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp
) {
    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val isRefreshing by libraryViewModel.isRefreshing.collectAsStateWithLifecycle()
    val sourceFilter by libraryViewModel.sourceFilter.collectAsStateWithLifecycle()
    val library = (uiState as? LibraryUiState.Loaded)?.songs.orEmpty()
    val allSongs = library.filter { it.albumId == albumId }
    val songs = allSongs.filterBySource(sourceFilter).ifEmpty { allSongs }
    // Matched by the album's main artist, as an album credited to several names rarely has others under all of them.
    val mainArtist = songs.firstOrNull()?.artist?.splitArtists()?.firstOrNull()
    val moreByArtist = remember(library, albumId, mainArtist) {
        library.filter { song -> mainArtist != null && song.albumId != albumId && mainArtist in song.artist.splitArtists() }
            .groupBy { it.albumId }
            .map { (_, tracks) -> ArtistAlbum(tracks.first(), tracks) }
            .sortedByDescending { it.cover.releaseYear ?: 0 }
    }

    LibraryGroupDetailScreen(
        title = songs.firstOrNull()?.album ?: stringResource(AppR.string.library_sort_album),
        subtitle = songs.firstOrNull()?.artist,
        wikipediaQuery = songs.firstOrNull()?.album,
        wikipediaAlbumArtist = songs.firstOrNull()?.artist,
        artistForHero = null,
        albumHeroSong = songs.firstOrNull(),
        moreByArtist = moreByArtist,
        moreByArtistName = mainArtist,
        onNavigateToAlbum = onNavigateToAlbum,
        playlistViewModel = playlistViewModel,
        metadata = emptyList(),
        songs = songs,
        playbackViewModel = playbackViewModel,
        onBack = onBack,
        onNavigateToNowPlaying = onNavigateToNowPlaying,
        onUpdateSong = { libraryViewModel.updateSongMetadata(it) },
        onRefresh = { libraryViewModel.refresh() },
        isRefreshing = isRefreshing,
        modifier = modifier,
        listBottomPadding = listBottomPadding
    )
}

@Composable
fun GenreDetailScreen(
    genre: String,
    libraryViewModel: LibraryViewModel,
    playlistViewModel: PlaylistViewModel,
    playbackViewModel: PlaybackViewModel,
    onBack: () -> Unit,
    onNavigateToNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp
) {
    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val isRefreshing by libraryViewModel.isRefreshing.collectAsStateWithLifecycle()
    val sourceFilter by libraryViewModel.sourceFilter.collectAsStateWithLifecycle()
    val allSongs = (uiState as? LibraryUiState.Loaded)?.songs?.filter { genre in it.effectiveGenres() }.orEmpty()
    val songs = allSongs.filterBySource(sourceFilter).ifEmpty { allSongs }

    LibraryGroupDetailScreen(
        title = genre,
        playlistViewModel = playlistViewModel,
        subtitle = null,
        wikipediaQuery = null,
        artistForHero = null,
        albumHeroSong = null,
        metadata = emptyList(),
        songs = songs,
        playbackViewModel = playbackViewModel,
        onBack = onBack,
        onNavigateToNowPlaying = onNavigateToNowPlaying,
        onUpdateSong = { libraryViewModel.updateSongMetadata(it) },
        onRefresh = { libraryViewModel.refresh() },
        isRefreshing = isRefreshing,
        modifier = modifier,
        listBottomPadding = listBottomPadding
    )
}

@Composable
fun FolderDetailScreen(
    folderPath: String,
    libraryViewModel: LibraryViewModel,
    playlistViewModel: PlaylistViewModel? = null,
    playbackViewModel: PlaybackViewModel,
    onBack: () -> Unit,
    onNavigateToNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp
) {
    val uiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val isRefreshing by libraryViewModel.isRefreshing.collectAsStateWithLifecycle()
    val songs = (uiState as? LibraryUiState.Loaded)?.songs?.filter {
        it.filePath != null && (
            java.io.File(it.filePath).parentFile?.absolutePath == folderPath ||
            java.io.File(it.filePath).parent == folderPath ||
            java.io.File(it.filePath).parentFile?.name == folderPath
        )
    }.orEmpty()

    val folderName = java.io.File(folderPath).name.ifBlank { folderPath }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val folderCoverRepository = remember { FolderCoverRepository.getInstance(context) }
    val folderCoverStorage = remember { FolderCoverStorage(context) }
    val folderCovers by folderCoverRepository.folderCovers.collectAsStateWithLifecycle(initialValue = emptyMap())
    val customCoverPath = folderCovers[folderPath]
    val coverPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                folderCoverRepository.replaceCover(folderCoverStorage, folderPath, uri)
            }
        }
    }
    var songPendingConsentRetry by remember { mutableStateOf<Song?>(null) }
    val deleteRecoveryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            songPendingConsentRetry?.let { retryDeleteAfterConsent(context, it) }
        }
        songPendingConsentRetry = null
        libraryViewModel.refresh()
    }

    LibraryGroupDetailScreen(
        title = folderName,
        subtitle = pluralStringResource(AppR.plurals.library_songs, songs.size, songs.size),
        wikipediaQuery = null,
        artistForHero = null,
        albumHeroSong = null,
        folderHeroPath = folderPath,
        folderCustomCoverPath = customCoverPath,
        onChangeFolderCover = { coverPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onClearFolderCover = {
            scope.launch {
                folderCoverRepository.clearCover(folderPath)
                customCoverPath?.let { folderCoverStorage.delete(it) }
            }
        },
        playlistViewModel = playlistViewModel,
        metadata = emptyList(),
        songs = songs,
        playbackViewModel = playbackViewModel,
        onBack = onBack,
        onNavigateToNowPlaying = onNavigateToNowPlaying,
        onUpdateSong = { libraryViewModel.updateSongMetadata(it) },
        onRefresh = { libraryViewModel.refresh() },
        isRefreshing = isRefreshing,
        modifier = modifier,
        listBottomPadding = listBottomPadding,
        onDeleteSong = { song ->
            deleteSongFile(context, song, deleteRecoveryLauncher) { pending -> songPendingConsentRetry = pending }
            libraryViewModel.refresh()
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun LibraryGroupDetailScreen(
    title: String,
    subtitle: String?,
    wikipediaQuery: String?,
    artistForHero: String?,
    albumHeroSong: Song?,
    metadata: List<Pair<String, String>>,
    songs: List<Song>,
    playbackViewModel: PlaybackViewModel,
    onBack: () -> Unit,
    onNavigateToNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
    folderHeroPath: String? = null,
    folderCustomCoverPath: String? = null,
    onChangeFolderCover: () -> Unit = {},
    onClearFolderCover: () -> Unit = {},
    wikipediaAlbumArtist: String? = null,
    playlistViewModel: PlaylistViewModel? = null,
    listBottomPadding: Dp = 0.dp,
    onDeleteSong: ((Song) -> Unit)? = null,
    onUpdateSong: ((Song) -> Unit)? = null,
    onRefresh: () -> Unit = {},
    isRefreshing: Boolean = false,
    moreByArtist: List<ArtistAlbum> = emptyList(),
    moreByArtistName: String? = null,
    onNavigateToAlbum: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val downloadRepository = remember { SongDownloadRepository.getInstance(context) }
    val playlists = playlistViewModel?.playlists?.collectAsStateWithLifecycle()?.value.orEmpty()
    val loader = remember { WikipediaInfoLoader() }
    val settingsRepo = remember { ServiceSettingsRepository(context) }
    var about by remember(wikipediaQuery) { mutableStateOf<String?>(null) }
    var showAlbumActions by remember { mutableStateOf(false) }
    var showPlaylistPicker by remember { mutableStateOf(false) }
    var songForOptions by remember { mutableStateOf<Song?>(null) }
    var songForTagEdit by remember { mutableStateOf<Song?>(null) }
    var coverSearchSong by remember { mutableStateOf<Song?>(null) }
    var songPendingDelete by remember { mutableStateOf<Song?>(null) }
    val playbackState by playbackViewModel.playbackState.collectAsStateWithLifecycle()

    var songFilter by remember { mutableStateOf(SongFilter.ALL) }
    var sortOrder by remember { mutableStateOf(SongSortOrder.TITLE) }
    var sortDirection by remember { mutableStateOf(SortDirection.ASCENDING) }
    var showRefineSheet by remember { mutableStateOf(false) }
    val isRefined = folderHeroPath != null && (songFilter != SongFilter.ALL || sortOrder != SongSortOrder.TITLE || sortDirection != SortDirection.ASCENDING)

    val favoritesRepository = remember { FavoritesRepository(context) }
    val favoriteIds by favoritesRepository.favoriteIds.collectAsStateWithLifecycle(initialValue = emptySet())
    val downloads by downloadRepository.downloads.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val albumCoverRepo = remember { AlbumCoverRepository.getInstance(context) }
    val customCovers by albumCoverRepo.albumCovers.collectAsStateWithLifecycle()

    // Sort/filter only apply inside a folder's track list; every other detail screen keeps its natural order.
    val songs = remember(songs, folderHeroPath, songFilter, sortOrder, sortDirection, favoriteIds, downloads) {
        if (folderHeroPath == null) songs
        else {
            val filtered = when (songFilter) {
                SongFilter.ALL -> songs
                SongFilter.FAVORITES -> songs.filter { it.isFavorite || it.id in favoriteIds }
                SongFilter.DOWNLOADED -> songs.filter {
                    it.source == MusicSource.Local || downloads[it.id]?.state == androidx.media3.exoplayer.offline.Download.STATE_COMPLETED
                }
                SongFilter.RECENTLY_ADDED -> songs.sortedByDescending { it.dateAddedMs }
            }
            if (songFilter == SongFilter.RECENTLY_ADDED) filtered
            else {
                val comparator = sortOrder.comparator().let { if (sortDirection == SortDirection.DESCENDING) it.reversed() else it }
                filtered.sortedWith(comparator)
            }
        }
    }
    val downloadableSongs = remember(songs) { songs.filter { it.source != MusicSource.Local } }

    LaunchedEffect(wikipediaQuery) {
        val settings = settingsRepo.settings.first()
        about = wikipediaQuery
            ?.takeIf { settings.isEnabled(ExternalService.WIKIPEDIA) }
            ?.let { query ->
                if (wikipediaAlbumArtist != null) loader.fetchAlbumSummary(query, wikipediaAlbumArtist)
                else loader.fetchSummary(query)
            }
    }

    var atmospherePalette by remember(albumHeroSong?.id) { mutableStateOf<ArtworkAtmospherePalette?>(null) }
    LaunchedEffect(albumHeroSong?.id) {
        val hero = albumHeroSong ?: return@LaunchedEffect
        val bitmap = withContext(Dispatchers.IO) { loadSongArtwork(context, hero, thumbnail = true) }
        if (bitmap != null) {
            atmospherePalette = withContext(Dispatchers.Default) { extractArtworkAtmospherePalette(bitmap) }
        }
    }
    val atmosphereColor = if (albumHeroSong != null) (atmospherePalette?.darkBase ?: MaterialTheme.colorScheme.surface) else MaterialTheme.colorScheme.surface

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize().background(atmosphereColor)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
        val playAll = {
            playbackViewModel.play(songs, 0, onFirstPlay = onNavigateToNowPlaying)
        }
        val shuffleAll = {
            playbackViewModel.play(songs, shuffle = true, onFirstPlay = onNavigateToNowPlaying)
        }
        val mix = { playbackViewModel.playInstantMix(songs) }.takeIf { songs.any { !it.isFromAnotherDevice } }
        val playNext = {
            if (songs.isNotEmpty()) {
                if (playbackViewModel.playbackState.value.currentSong == null) playAll()
                else playbackViewModel.addToUpNext(songs)
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = listBottomPadding)
        ) {
            item(key = "header", contentType = "header") {
                if (artistForHero != null) {
                    ArtistDetailHeader(
                        artist = artistForHero,
                        songTitles = songs.map { it.title },
                        songCount = songs.size,
                        albumCount = songs.map { it.albumId }.distinct().size,
                        canDownload = downloadableSongs.isNotEmpty(),
                        onBack = onBack,
                        onPlayAll = playAll,
                        onShuffleAll = shuffleAll,
                        onDownloadAll = { downloadableSongs.forEach(downloadRepository::download) }
                    )
                } else if (folderHeroPath != null) {
                    FolderDetailHeader(
                        folderName = title,
                        folderPath = folderHeroPath,
                        songCount = songs.size,
                        sampleSong = songs.firstOrNull(),
                        customCoverPath = folderCustomCoverPath,
                        canDownload = downloadableSongs.isNotEmpty(),
                        onBack = onBack,
                        onPlayAll = playAll,
                        onShuffleAll = shuffleAll,
                        onMix = mix,
                        onDownloadAll = { downloadableSongs.forEach(downloadRepository::download) },
                        onChangeCover = onChangeFolderCover,
                        onClearCover = onClearFolderCover
                    )
                } else if (albumHeroSong != null) {
                    AlbumDetailHeader(
                        song = albumHeroSong,
                        songCount = songs.size,
                        totalDurationMs = songs.sumOf { it.durationMs },
                        canDownload = downloadableSongs.isNotEmpty(),
                        atmosphereColor = atmosphereColor,
                        onBack = onBack,
                        onPlayAll = playAll,
                        onShuffleAll = shuffleAll,
                        onMix = mix,
                        onDownloadAll = { downloadableSongs.forEach(downloadRepository::download) },
                        onMore = { showAlbumActions = true },
                        onChangeCover = { coverSearchSong = albumHeroSong }
                    )
                } else {
                    GroupDetailHeader(
                        title = title,
                        subtitle = subtitle,
                        songCount = songs.size,
                        canDownload = downloadableSongs.isNotEmpty(),
                        onBack = onBack,
                        onDownloadAll = { downloadableSongs.forEach(downloadRepository::download) }
                    )
                }
            }
            if (albumHeroSong != null) {
                about?.let { aboutText -> item(contentType = "about") { WikipediaAboutBlock(aboutText) } }
            }
            if (songs.isNotEmpty() || isRefined) {
                item(contentType = "songs_header") {
                    SongSectionHeader(
                        title = stringResource(if (albumHeroSong == null && artistForHero != null) AppR.string.artist_section_popular else AppR.string.album_section_tracks),
                        songs = songs,
                        onPlayAll = if (albumHeroSong == null && artistForHero == null && folderHeroPath == null) playAll else null,
                        onShuffleAll = if (albumHeroSong == null && artistForHero == null && folderHeroPath == null) shuffleAll else null,
                        onRefine = if (folderHeroPath != null) { { showRefineSheet = true } } else null,
                        isRefined = isRefined
                    )
                }
            }
            itemsIndexed(songs, key = { _, song -> song.id }, contentType = { _, _ -> "song" }) { index, song ->
                val onSongClick = {
                    playbackViewModel.play(songs, songs.indexOfFirst { it.id == song.id }, onFirstPlay = onNavigateToNowPlaying)
                }
                QueueSwipeBox(song, playbackViewModel) {
                    SongRow(
                        song = song,
                        onMoreClick = { songForOptions = song },
                        trackNumber = if (albumHeroSong != null) index + 1 else null,
                        albumArtist = albumHeroSong?.artist,
                        onClick = onSongClick
                    )
                }
            }
            if (metadata.isNotEmpty()) {
                item(contentType = "metadata") { MusicMetadataBlock(metadata) }
            }
            if (albumHeroSong == null) {
                about?.let { aboutText -> item(contentType = "about") { WikipediaAboutBlock(aboutText) } }
            }
            if (moreByArtist.isNotEmpty() && moreByArtistName != null) {
                item(contentType = "album_shelf") {
                    ArtistAlbumShelf(
                        title = stringResource(AppR.string.album_more_by, moreByArtistName),
                        albums = moreByArtist,
                        onAlbumClick = { onNavigateToAlbum(it.cover.albumId) }
                    )
                }
            }
        }
        if (showAlbumActions) {
            val hasAlbumCustomCover = albumHeroSong?.let {
                albumCoverRepo.getCoverPath(it.album, it.artist, it.albumId) != null
            } ?: false
            AlbumActionsSheet(
                onPlayNext = { playNext(); showAlbumActions = false },
                onAddToPlaylist = { showAlbumActions = false; showPlaylistPicker = true },
                onDownload = { downloadableSongs.forEach(downloadRepository::download); showAlbumActions = false },
                onShare = { shareSongs(context, songs); showAlbumActions = false },
                onSearchCoverOnline = if (albumHeroSong != null) {
                    { showAlbumActions = false; coverSearchSong = albumHeroSong }
                } else null,
                onRemoveCustomCover = if (hasAlbumCustomCover) {
                    {
                        showAlbumActions = false
                        val hero = albumHeroSong
                        coroutineScope.launch {
                            resetAlbumCover(context, hero)
                        }
                    }
                } else null,
                onDismiss = { showAlbumActions = false }
            )
        }
        if (showPlaylistPicker) {
            PlaylistPickerSheet(
                playlists = playlists,
                onSelect = { playlist ->
                    val idsToAdd = if (songForOptions != null) listOf(songForOptions!!.id) else songs.map { it.id }
                    playlistViewModel?.addSongs(playlist.id, idsToAdd)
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
            val hasSongCustomCover = albumCoverRepo.getCoverPath(song.album, song.artist, song.albumId) != null

            SongOptionsSheet(
                song = song,
                playbackViewModel = playbackViewModel,
                onAddToPlaylist = {
                    showPlaylistPicker = true
                },
                onSearchCoverOnline = {
                    val targetSong = song
                    songForOptions = null
                    coverSearchSong = targetSong
                },
                onRemoveCustomCover = if (hasSongCustomCover) {
                    {
                        val targetSong = song
                        songForOptions = null
                        coroutineScope.launch {
                            resetAlbumCover(context, targetSong)
                        }
                    }
                } else null,
                onDelete = if (onDeleteSong != null && song.source == MusicSource.Local) {
                    { songPendingDelete = song; songForOptions = null }
                } else null,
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
                        onUpdateSong?.invoke(it)
                        playbackViewModel.updateSongMetadata(it)
                    }
                    songForTagEdit = null
                }
            )
        }
        if (folderHeroPath != null && showRefineSheet) {
            LibraryRefineSheet(
                filter = songFilter,
                onFilterSelect = { songFilter = it },
                sortOptions = SongSortOrder.entries,
                selectedSort = sortOrder,
                sortDirection = sortDirection,
                onSortSelect = { order ->
                    if (order == sortOrder) sortDirection = sortDirection.flipped() else {
                        sortOrder = order
                        sortDirection = SortDirection.ASCENDING
                    }
                },
                onDismiss = { showRefineSheet = false }
            )
        }
        coverSearchSong?.let { targetSong ->
            OnlineAlbumCoverSearchSheet(
                initialAlbum = targetSong.album,
                initialArtist = targetSong.artist,
                albumId = targetSong.albumId,
                onDismiss = { coverSearchSong = null }
            )
        }
        songPendingDelete?.let { song ->
            AppDialog(
                title = stringResource(AppR.string.library_delete_song_title, song.title),
                message = stringResource(AppR.string.library_delete_song_message),
                onDismiss = { songPendingDelete = null },
                dismissLabel = stringResource(AppR.string.action_cancel),
                confirmLabel = stringResource(AppR.string.action_delete),
                confirmStyle = PillStyle.DESTRUCTIVE,
                onConfirm = {
                    onDeleteSong?.invoke(song)
                    songPendingDelete = null
                }
            )
        }
    }
}
}

@Composable
private fun ArtistDetailHeader(
    artist: String,
    songTitles: List<String>,
    songCount: Int,
    albumCount: Int,
    canDownload: Boolean,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onDownloadAll: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(360.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            ArtistImage(
                artist = artist,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                thumbnail = false,
                songTitles = songTitles
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.55f to Color.Transparent,
                            1f to MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                        )
                    )
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 16.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PressDepthIconButton(R.drawable.lucide_ic_chevron_left, stringResource(AppR.string.action_back), onBack)
                Spacer(Modifier.weight(1f))
                if (canDownload) {
                    PressDepthIconButton(
                        iconRes = R.drawable.lucide_ic_download,
                        contentDescription = stringResource(AppR.string.library_action_download_all_songs),
                        onClick = onDownloadAll
                    )
                }
            }
            Text(
                artist,
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 24.dp, vertical = 18.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val songsPart = pluralStringResource(AppR.plurals.library_songs, songCount, songCount)
            val albumsPart = pluralStringResource(AppR.plurals.library_albums, albumCount, albumCount)
            Text(
                "$songsPart · $albumsPart",
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TransportButton(
                iconRes = R.drawable.lucide_ic_play,
                size = 48.dp,
                tint = MaterialTheme.colorScheme.tertiary,
                contentDescription = stringResource(AppR.string.library_play),
                accented = true,
                onClick = onPlayAll,
                modifier = Modifier.padding(end = 10.dp)
            )
            TransportButton(
                iconRes = R.drawable.lucide_ic_shuffle,
                size = 48.dp,
                tint = MaterialTheme.colorScheme.onSurface,
                contentDescription = stringResource(AppR.string.now_playing_shuffle),
                onClick = onShuffleAll
            )
        }
    }
}

@Composable
private fun ArtistSongRow(
    song: Song,
    trackIndex: Int,
    plays: Int? = null,
    onClick: () -> Unit
) {
    val durationText = remember(song.durationMs) {
        if (song.durationMs > 0) {
            val totalSeconds = song.durationMs / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            "%d:%02d".format(minutes, seconds)
        } else ""
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tapScale(onClick)
            .padding(start = 24.dp, end = 20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "%02d".format(trackIndex),
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.width(28.dp)
            )
            Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))) {
                AlbumArt(song = song, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull(song.album.takeIf { it.isNotEmpty() && it != song.title }, song.releaseYear?.toString()).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (song.source in taggedSources) {
                    SourceTag(song.source, Modifier.padding(top = 2.dp))
                }
            }
            val trailing = plays?.let { pluralStringResource(AppR.plurals.stats_plays, it, it) } ?: durationText
            if (trailing.isNotEmpty()) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            DownloadStatusIcon(song = song, modifier = Modifier.padding(start = 8.dp))
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            modifier = Modifier.padding(start = 90.dp)
        )
    }
}

@Composable
private fun AlbumDetailHeader(
    song: Song,
    songCount: Int,
    totalDurationMs: Long = 0L,
    canDownload: Boolean,
    atmosphereColor: Color = MaterialTheme.colorScheme.surface,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onMix: (() -> Unit)?,
    onDownloadAll: () -> Unit,
    onMore: () -> Unit,
    onChangeCover: (() -> Unit)? = null
) {
    val durationText = collectionDurationText(totalDurationMs)

    val genres = song.genres.take(1).joinToString("")
    val releaseDetails = listOfNotNull(
        genres.takeIf { it.isNotBlank() },
        song.releaseYear?.toString(),
        pluralStringResource(AppR.plurals.library_tracks, songCount, songCount),
        durationText.takeIf { it.isNotBlank() }
    ).joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PressDepthIconButton(
                iconRes = R.drawable.lucide_ic_chevron_left,
                contentDescription = stringResource(AppR.string.action_back),
                onClick = onBack,
                tint = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.weight(1f))
            if (canDownload) {
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_download,
                    contentDescription = stringResource(AppR.string.desc_download_album),
                    onClick = onDownloadAll,
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            PressDepthIconButton(
                iconRes = R.drawable.lucide_ic_ellipsis_vertical,
                contentDescription = stringResource(AppR.string.desc_album_actions),
                onClick = onMore,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        CollectionHero(
            title = song.album,
            subtitle = song.artist,
            details = releaseDetails,
            onPlay = onPlayAll,
            onShuffle = onShuffleAll,
            onMix = onMix,
            tag = {
                if (song.source in taggedSources) {
                    val sourceColor = song.source.color()
                    Text(
                        text = song.source.label(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily, fontSize = 10.sp),
                        color = sourceColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(sourceColor.copy(alpha = 0.14f))
                            .border(1.dp, sourceColor.copy(alpha = 0.3f), RoundedCornerShape(100.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        ) {
            AlbumArt(
                song = song,
                modifier = Modifier.fillMaxSize(),
                thumbnail = false
            )
            if (onChangeCover != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f))
                        .tapScale(onChangeCover),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_image),
                        contentDescription = stringResource(AppR.string.desc_search_cover_online),
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * The top of a collection's page under its bar: the cover, the name, a line of details, and play and shuffle when
 * there's something to play.
 */
@Composable
internal fun CollectionHero(
    title: String,
    subtitle: String?,
    details: String,
    onPlay: (() -> Unit)?,
    onShuffle: () -> Unit,
    onMix: (() -> Unit)? = null,
    tag: @Composable () -> Unit = {},
    cover: @Composable BoxScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .padding(top = 8.dp, bottom = 16.dp)
                .size(240.dp)
                .shadow(
                    elevation = 16.dp,
                    shape = AppShapes.hero,
                    ambientColor = Color.Black.copy(alpha = 0.5f),
                    spotColor = Color.Black.copy(alpha = 0.7f)
                )
                .clip(AppShapes.hero)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            cover()
        }

        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tag()
            if (details.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .clip(AppShapes.pill)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), AppShapes.pill)
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        details,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (onPlay != null) {
            Spacer(Modifier.height(14.dp))
            CatalogPlaybackActions(onPlay = onPlay, onShuffle = onShuffle, onMix = onMix)
        }
    }
}

@Composable
private fun AlbumActionsSheet(
    onPlayNext: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onSearchCoverOnline: (() -> Unit)? = null,
    onRemoveCustomCover: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    FullOpenBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            Text(
                stringResource(AppR.string.album_options_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AlbumActionRow(R.drawable.lucide_ic_play, stringResource(AppR.string.library_play_next), stringResource(AppR.string.library_album_play_next_desc), onPlayNext)
                AlbumActionRow(R.drawable.lucide_ic_list_music, stringResource(AppR.string.library_add_to_playlist), stringResource(AppR.string.library_album_add_to_playlist_desc), onAddToPlaylist)
                AlbumActionRow(R.drawable.lucide_ic_download, stringResource(AppR.string.library_action_download_album), stringResource(AppR.string.library_action_download_album_desc), onDownload)
                AlbumActionRow(R.drawable.lucide_ic_share_2, stringResource(AppR.string.library_share_album), stringResource(AppR.string.library_share_album_desc), onShare)
                if (onSearchCoverOnline != null) {
                    AlbumActionRow(R.drawable.lucide_ic_image, stringResource(AppR.string.library_search_cover), stringResource(AppR.string.library_search_cover_description), onSearchCoverOnline)
                }
                if (onRemoveCustomCover != null) {
                    AlbumActionRow(R.drawable.lucide_ic_rotate_ccw, stringResource(AppR.string.library_reset_cover), stringResource(AppR.string.library_reset_cover_description), onRemoveCustomCover)
                }
            }
        }
    }
}

@Composable
private fun AlbumActionRow(
    iconRes: Int,
    label: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .tapScale(onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(
            painter = painterResource(R.drawable.lucide_ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun FolderDetailHeader(
    folderName: String,
    folderPath: String,
    songCount: Int,
    sampleSong: Song?,
    canDownload: Boolean,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onMix: (() -> Unit)?,
    onDownloadAll: () -> Unit,
    customCoverPath: String? = null,
    onChangeCover: () -> Unit = {},
    onClearCover: () -> Unit = {}
) {
    val customCover = rememberLocalFileCoverBitmap(customCoverPath)
    val displayPath = folderPath
        .replace("/storage/emulated/0", "~")
        .replace("/storage/emulated/legacy", "~")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PressDepthIconButton(R.drawable.lucide_ic_chevron_left, stringResource(AppR.string.action_back), onBack)
            Spacer(Modifier.weight(1f))
            if (canDownload) {
                PressDepthIconButton(R.drawable.lucide_ic_download, stringResource(AppR.string.library_action_download_folder), onDownloadAll)
            }
        }

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .size(200.dp)
                .shadow(16.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            val hasArt = customCover != null || sampleSong != null
            if (customCover != null) {
                Image(
                    bitmap = customCover.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else if (sampleSong != null) {
                AlbumArt(song = sampleSong, modifier = Modifier.fillMaxSize())
            }
            if (hasArt) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.45f to Color.Black.copy(alpha = 0.45f),
                                1f to Color.Black.copy(alpha = 0.85f)
                            )
                        )
                )
            }
            if (customCover == null) {
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_folder),
                    contentDescription = null,
                    tint = if (hasArt) Color.White.copy(alpha = 0.95f) else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(56.dp)
                )
            }
            Row(
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (customCoverPath != null) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_trash_2),
                        contentDescription = stringResource(AppR.string.desc_remove_folder_cover),
                        tint = Color.White,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.5f))
                            .padding(3.dp)
                            .tapScale(onClearCover)
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_image_plus),
                    contentDescription = stringResource(AppR.string.desc_change_folder_cover),
                    tint = Color.White,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(3.dp)
                        .tapScale(onChangeCover)
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Text(
            text = folderName,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        )

        Text(
            text = displayPath,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp).padding(top = 4.dp)
        )

        Text(
            text = pluralStringResource(AppR.plurals.library_tracks, songCount, songCount),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.tertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp).padding(top = 4.dp)
        )

        CatalogPlaybackActions(
            onPlay = onPlayAll,
            onShuffle = onShuffleAll,
            onMix = onMix,
            modifier = Modifier.padding(top = 20.dp)
        )
    }
}

@Composable
private fun GroupDetailHeader(
    title: String,
    subtitle: String?,
    songCount: Int,
    canDownload: Boolean,
    onBack: () -> Unit,
    onPlayAll: () -> Unit = {},
    onShuffleAll: () -> Unit = {},
    onDownloadAll: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 24.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PressDepthIconButton(R.drawable.lucide_ic_chevron_left, stringResource(AppR.string.action_back), onBack)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                pluralStringResource(AppR.plurals.library_songs, songCount, songCount),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (canDownload) {
            PressDepthIconButton(R.drawable.lucide_ic_download, stringResource(AppR.string.library_action_download_all_songs), onDownloadAll)
        }
    }
}

@Composable
private fun SongSectionHeader(
    title: String,
    songs: List<Song> = emptyList(),
    onPlayAll: (() -> Unit)? = null,
    onShuffleAll: (() -> Unit)? = null,
    onRefine: (() -> Unit)? = null,
    isRefined: Boolean = false
) {
    val totalMs = remember(songs) { songs.sumOf { it.durationMs } }
    val totalDurationText = if (songs.isEmpty()) "" else listOfNotNull(
        pluralStringResource(AppR.plurals.library_tracks, songs.size, songs.size),
        collectionDurationText(totalMs).takeIf { it.isNotEmpty() }
    ).joinToString(" • ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            if (totalDurationText.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    totalDurationText,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (onPlayAll != null && onShuffleAll != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TransportButton(
                    iconRes = R.drawable.lucide_ic_play,
                    size = 42.dp,
                    tint = MaterialTheme.colorScheme.tertiary,
                    contentDescription = stringResource(AppR.string.library_play),
                    accented = true,
                    onClick = onPlayAll
                )
                TransportButton(
                    iconRes = R.drawable.lucide_ic_shuffle,
                    size = 42.dp,
                    tint = MaterialTheme.colorScheme.onSurface,
                    contentDescription = stringResource(AppR.string.now_playing_shuffle),
                    onClick = onShuffleAll
                )
            }
        } else if (onRefine != null) {
            PressDepthIconButton(
                iconRes = R.drawable.lucide_ic_sliders_horizontal,
                contentDescription = stringResource(AppR.string.desc_refine_tracks),
                tint = if (isRefined) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onRefine
            )
        }
    }
}

@Composable
private fun MusicMetadataBlock(metadata: List<Pair<String, String>>) {
    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
        Text(
            stringResource(AppR.string.library_section_details),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        metadata.forEach { (label, value) ->
            Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(value, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun WikipediaAboutBlock(aboutText: String) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp)
            .animateContentSize()
    ) {
        Text(
            stringResource(AppR.string.library_section_about),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            aboutText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp)
        )
        if (aboutText.length > 160 || aboutText.lines().size > 2) {
            Text(
                text = if (expanded) stringResource(AppR.string.library_show_less) else stringResource(AppR.string.library_read_more),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable { expanded = !expanded }
            )
        }
        Row(
            modifier = Modifier.padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_book_open),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(AppR.string.library_wikipedia_source), style = MaterialTheme.typography.labelMedium)
                Text(
                    stringResource(AppR.string.library_wikipedia_license),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }
}
