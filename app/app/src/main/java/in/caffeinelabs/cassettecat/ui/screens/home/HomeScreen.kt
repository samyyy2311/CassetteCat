package `in`.caffeinelabs.cassettecat.ui.screens.home

import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import kotlin.random.Random
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.PlaylistCoverType
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferences
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.HomeSection
import `in`.caffeinelabs.cassettecat.data.stats.MonthlyStats
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import `in`.caffeinelabs.cassettecat.ui.components.EmptyState
import `in`.caffeinelabs.cassettecat.ui.components.rememberMusicAccessRequest
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.components.TransportButton
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryUiState
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.SongRowSkeleton
import `in`.caffeinelabs.cassettecat.ui.screens.library.rememberSkeletonColor
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import java.util.Calendar
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalLocale
import `in`.caffeinelabs.cassettecat.ui.screens.stats.MIN_REWIND_MS
import `in`.caffeinelabs.cassettecat.ui.screens.stats.RecordPeriod
import `in`.caffeinelabs.cassettecat.ui.screens.stats.RewindShow
import `in`.caffeinelabs.cassettecat.ui.screens.stats.dueRewind
import `in`.caffeinelabs.cassettecat.ui.screens.stats.librarySongFinder
import `in`.caffeinelabs.cassettecat.ui.screens.stats.periodRecord
import `in`.caffeinelabs.cassettecat.ui.screens.stats.rewindPlaylistName
import `in`.caffeinelabs.cassettecat.ui.screens.stats.rewindPlaylistSongIds
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.time.format.TextStyle
import kotlinx.coroutines.launch
import android.text.format.DateFormat
import androidx.compose.runtime.produceState
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val ON_THIS_DAY_MAX_SONGS = 20

/** Library songs played on [today]'s month and day in earlier years, most played first. */
internal fun onThisDay(listens: List<Listen>, library: List<Song>, today: LocalDate, zone: ZoneId): List<Song> {
    val byId = library.associateBy { it.id }
    val byKey = library.associateBy { songMatchKey(it.title, it.artist) }
    val findImported = librarySongFinder(library)
    val plays = LinkedHashMap<Song, Int>()
    for (listen in listens) {
        // Monthly totals carry no day, and a listen that didn't count isn't a play.
        if (listen.plays != null || !listen.counted) continue
        val day = Instant.ofEpochMilli(listen.at).atZone(zone).toLocalDate()
        if (day.year >= today.year || day.monthValue != today.monthValue || day.dayOfMonth != today.dayOfMonth) continue
        val key = songMatchKey(listen.title, listen.artist)
        // A server's song ids don't name the server, so an id from another server is only taken when the names match.
        // An imported play's id is also taken as the importer matched it, by the main artist, but only after a song of
        // exactly its name, as the id may now belong to another server's song.
        val byIdSong = listen.songId?.let(byId::get)
        val song = byIdSong?.takeIf { songMatchKey(it.title, it.artist) == key } ?: byKey[key]
            ?: byIdSong?.takeIf { listen.imported && findImported(listen.title, listen.artist) == it } ?: continue
        plays[song] = (plays[song] ?: 0) + 1
    }
    return plays.entries.sortedByDescending { it.value }.take(ON_THIS_DAY_MAX_SONGS).map { it.key }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    playbackViewModel: PlaybackViewModel,
    libraryViewModel: LibraryViewModel,
    onNavigateToNowPlaying: () -> Unit,
    onNavigateToLibrary: () -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToArtist: (String) -> Unit = {},
    onNavigateToDriveMode: () -> Unit = {},
    onNavigateToScanFolders: (() -> Unit)? = null,
    onSaveRewindPlaylist: (name: String, songIds: List<String>) -> Unit = { _, _ -> },
    openRewind: String? = null,
    onRewindOpened: () -> Unit = {},
    listBottomPadding: Dp = 0.dp
) {
    val playbackState by playbackViewModel.playbackState.collectAsStateWithLifecycle()
    val libraryState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val monthlyStats by playbackViewModel.monthlyStats.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    val scope = rememberCoroutineScope()
    val appPreferencesRepository = remember { AppPreferencesRepository(context) }
    val preferences by appPreferencesRepository.preferences.collectAsStateWithLifecycle(initialValue = AppPreferences())

    val allSongs = (libraryState as? LibraryUiState.Loaded)?.songs.orEmpty()
    val queueElsewhere by playbackViewModel.queueElsewhere.collectAsStateWithLifecycle()
    // Asked each time Home opens or the library changes, as the other device may have moved on since, and the
    // server's songs can arrive after the first list.
    LaunchedEffect(allSongs) {
        if (allSongs.isNotEmpty()) playbackViewModel.checkQueueElsewhere(allSongs)
    }
    val recentlyPlayed = playbackState.history
    val favorites = allSongs.filter { it.isFavorite }
    // The picks are dealt from a saved seed, so they stay put when coming back to this tab; pulling to refresh deals
    // new ones even when the library itself hasn't changed.
    var pickSeed by rememberSaveable { mutableLongStateOf(Random.nextLong()) }
    val shufflePicks = remember(allSongs, pickSeed) {
        val random = Random(pickSeed)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (hour >= 22 || hour < 5) {
            val soft = allSongs.filter { it.isSoftGenre() }.shuffled(random)
            (soft + allSongs.shuffled(random)).distinct().take(8)
        } else {
            allSongs.shuffled(random).take(8)
        }
    }
    val heroSong = remember(allSongs, pickSeed) { allSongs.randomOrNull(Random(pickSeed)) }

    // Picked again when the hour changes, so a morning greeting doesn't last into the evening.
    val hourNow = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greetingRes = remember(pickSeed, hourNow) { getDynamicGreetingRes(Random(pickSeed)) }

    val heavyRotation = remember(allSongs, monthlyStats) {
        val counts = monthlyStats.values
            .flatMap { it.songPlayCounts.entries }
            .groupBy({ it.key }, { it.value })
            .mapValues { it.value.sum() }
        val songsById = allSongs.associateBy { it.id }
        counts.entries
            .filter { it.value > 0 && it.key in songsById }
            .sortedByDescending { it.value }
            .take(10)
            .mapNotNull { songsById[it.key] }
    }

    var playingRewind by remember { mutableStateOf<RecordPeriod?>(null) }
    // Null until read, so a dismissed Rewind doesn't show for a moment first.
    var dismissedRewind by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { dismissedRewind = appPreferencesRepository.homeRewindDismissed().orEmpty() }
    // Moved on at midnight and on resume, so the offer shows and goes on its day.
    var today by remember { mutableStateOf(LocalDate.now()) }
    LifecycleResumeEffect(Unit) {
        today = LocalDate.now()
        onPauseOrDispose {}
    }
    LaunchedEffect(today) {
        delay(Duration.between(LocalDateTime.now(), today.plusDays(1).atStartOfDay()).toMillis().coerceAtLeast(0L))
        today = LocalDate.now()
    }
    val rewind = remember(allSongs, monthlyStats, preferences.listeningStatsEnabled, dismissedRewind, today) {
        val period = dueRewind(today)
        if (period == null || !preferences.listeningStatsEnabled || dismissedRewind == null || dismissedRewind == period.key) return@remember null
        val prefix = if (period is RecordPeriod.InMonth) period.month.toString() else "${period.year}-"
        val record = periodRecord(monthlyStats.filterKeys { it.startsWith(prefix) }.values, emptyList(), allSongs.associateBy { it.id })
        (period to record).takeIf { record.stats.listeningMs >= MIN_REWIND_MS && record.computed.topSongs.any { it.playCount > 0 } }
    }

    LaunchedEffect(openRewind, allSongs.isEmpty()) {
        if (openRewind == null || allSongs.isEmpty()) return@LaunchedEffect
        playingRewind = RecordPeriod.of(openRewind)
        onRewindOpened()
    }

    val recentlyAdded = remember(allSongs) {
        allSongs.sortedByDescending { it.dateAddedMs }.take(10)
    }

    val listens by playbackViewModel.listens.collectAsStateWithLifecycle(initialValue = emptyList())
    val onThisDaySongs by produceState(emptyList<Song>(), listens, allSongs, today) {
        value = withContext(Dispatchers.Default) { onThisDay(listens, allSongs, today, ZoneId.systemDefault()) }
    }
    val onThisDayDate = remember(today, locale) {
        today.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMMM"), locale))
    }

    val recentIds = remember(recentlyPlayed) { recentlyPlayed.map { it.id }.toSet() }
    val forgottenFavorites = remember(favorites, recentIds) {
        favorites.filter { it.id !in recentIds }.take(10)
    }

    fun play(songs: List<Song>, song: Song) {
        val index = songs.indexOfFirst { it.id == song.id }
        if (index == -1) return
        playbackViewModel.play(songs, index, onFirstPlay = onNavigateToNowPlaying)
    }

    fun playAll(songs: List<Song>, shuffle: Boolean) {
        playbackViewModel.play(songs, shuffle = shuffle, onFirstPlay = onNavigateToNowPlaying)
    }

    val isRefreshing by libraryViewModel.isRefreshing.collectAsStateWithLifecycle()

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            pickSeed = Random.nextLong()
            libraryViewModel.refresh()
        },
        modifier = modifier.fillMaxSize()
    ) {
        Crossfade(
            targetState = libraryState is LibraryUiState.Loading && allSongs.isEmpty(),
            animationSpec = tween(220),
            label = "homeStateCrossfade",
            modifier = Modifier.fillMaxSize()
        ) { showSkeleton ->
            if (showSkeleton) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp)
                ) {
                    HomeGreetingHeader(greetingRes = greetingRes, onNavigateToDriveMode = onNavigateToDriveMode)
                    Spacer(Modifier.height(12.dp))
                    HomeSkeletonContent(listBottomPadding = listBottomPadding)
                }
            } else if (allSongs.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp)
                ) {
                    HomeGreetingHeader(greetingRes = greetingRes, onNavigateToDriveMode = onNavigateToDriveMode)
                    Spacer(Modifier.height(12.dp))
                    val askForAccess = rememberMusicAccessRequest(onGranted = libraryViewModel::refresh)
                    EmptyState(
                        catRes = AppR.drawable.cat_black_cassette,
                        title = stringResource(if (askForAccess != null) AppR.string.library_no_access_title else AppR.string.home_empty_title),
                        message = stringResource(if (askForAccess != null) AppR.string.library_no_access_message else AppR.string.home_empty_message),
                        actionLabel = stringResource(if (askForAccess != null) AppR.string.library_allow_access else AppR.string.home_empty_action),
                        actionIconRes = R.drawable.lucide_ic_refresh_cw.takeIf { askForAccess == null },
                        onAction = askForAccess ?: { libraryViewModel.refresh() },
                        secondaryActionLabel = if (onNavigateToScanFolders != null) stringResource(AppR.string.home_empty_secondary_action) else null,
                        onSecondaryAction = onNavigateToScanFolders,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = listBottomPadding + 24.dp)
                ) {
                    item(key = "home_greeting") {
                        HomeGreetingHeader(greetingRes = greetingRes, onNavigateToDriveMode = onNavigateToDriveMode)
                        Spacer(Modifier.height(12.dp))
                    }
                    queueElsewhere?.let { offer ->
                        item(key = "home_queue_elsewhere") {
                            QueueElsewhereCard(
                                offer = offer,
                                onPlay = playbackViewModel::continueQueueElsewhere,
                                onDismiss = playbackViewModel::dismissQueueElsewhere
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                    item {
                        LibrarySnapshot(songs = allSongs, onClick = onNavigateToLibrary)
                        Spacer(Modifier.height(20.dp))
                    }
                rewind?.let { (period, record) ->
                    item(key = "home_rewind") {
                        val name = when (period) {
                            is RecordPeriod.InMonth -> period.month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                            else -> period.year.toString()
                        }
                        val songs = record.computed.topSongs.filter { it.playCount > 0 }.take(10).map { it.song }
                        val minutes = (record.stats.listeningMs / 60_000).toInt()
                        HomeHero(
                            heroSong = record.computed.topAlbums.firstOrNull { it.playCount > 0 }?.artSong ?: songs.first(),
                            title = stringResource(AppR.string.home_rewind_title, name),
                            subtitle = pluralStringResource(AppR.plurals.home_rewind_minutes, minutes, NumberFormat.getIntegerInstance(locale).format(minutes)),
                            iconRes = R.drawable.lucide_ic_play,
                            iconDescription = stringResource(AppR.string.stats_play_rewind, name),
                            onClick = { playingRewind = period },
                            onDismiss = {
                                dismissedRewind = period.key
                                scope.launch { appPreferencesRepository.setHomeRewindDismissed(period.key) }
                            }
                        )
                        Spacer(Modifier.height(16.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(songs, key = { it.id }) { song -> HomeSongCard(song = song, onClick = { play(songs, song) }) }
                        }
                        rewindPlaylistName(period, context.resources, locale)?.let { playlistName ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tapScale { onSaveRewindPlaylist(playlistName, record.rewindPlaylistSongIds()) }
                                    .padding(horizontal = 24.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(painterResource(R.drawable.lucide_ic_list_plus), contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                Spacer(Modifier.width(16.dp))
                                Text(stringResource(AppR.string.stats_save_as_playlist), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                }
                item {
                    HomeHero(
                        heroSong = heroSong,
                        title = stringResource(AppR.string.home_start_somewhere_new),
                        subtitle = pluralStringResource(AppR.plurals.home_shuffle_songs, allSongs.size, allSongs.size),
                        iconRes = R.drawable.lucide_ic_shuffle,
                        iconDescription = stringResource(AppR.string.home_shuffle_library),
                        onClick = { playAll(allSongs, shuffle = true) }
                    )
                    Spacer(Modifier.height(28.dp))
                }
                if (shufflePicks.isNotEmpty()) {
                    item {
                        ShufflePicksHeader()
                        Spacer(Modifier.height(12.dp))
                    }
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(shufflePicks, key = { it.id }) { song ->
                                HomeSongCard(song = song, onClick = { play(shufflePicks, song) })
                            }
                        }
                    }
                    item { Spacer(Modifier.height(32.dp)) }
                }
                preferences.homeSectionOrder.forEach { section ->
                        val songs = when (section) {
                            HomeSection.HEAVY_ROTATION -> heavyRotation.takeIf { preferences.showHomeHeavyRotation }
                            HomeSection.RECENTLY_PLAYED -> recentlyPlayed.takeIf { preferences.showHomeRecentlyPlayed }
                            HomeSection.RECENTLY_ADDED -> recentlyAdded.takeIf { preferences.showHomeRecentlyAdded }
                            HomeSection.ON_THIS_DAY -> onThisDaySongs.takeIf { preferences.showHomeOnThisDay }
                            HomeSection.FORGOTTEN_FAVORITES -> forgottenFavorites.takeIf {
                                preferences.showHomeForgottenFavorites && it.size >= 3
                            }
                        }.orEmpty()
                        if (songs.isNotEmpty()) {
                            item(key = "home_${section.name}") {
                                HomeSongSection(
                                    title = stringResource(when (section) {
                                        HomeSection.HEAVY_ROTATION -> AppR.string.customization_home_heavy_rotation
                                        HomeSection.RECENTLY_PLAYED -> AppR.string.customization_home_recently_played
                                        HomeSection.RECENTLY_ADDED -> AppR.string.customization_home_recently_added
                                        HomeSection.FORGOTTEN_FAVORITES -> AppR.string.customization_home_forgotten_favorites
                                        HomeSection.ON_THIS_DAY -> AppR.string.customization_home_on_this_day
                                    }),
                                    subtitle = when (section) {
                                        HomeSection.HEAVY_ROTATION -> stringResource(AppR.string.home_section_heavy_rotation_desc)
                                        HomeSection.RECENTLY_PLAYED -> stringResource(AppR.string.home_section_recently_played_desc)
                                        HomeSection.ON_THIS_DAY -> stringResource(AppR.string.home_section_on_this_day_desc, onThisDayDate)
                                        HomeSection.RECENTLY_ADDED -> stringResource(AppR.string.home_section_recently_added_desc)
                                        HomeSection.FORGOTTEN_FAVORITES -> stringResource(AppR.string.home_section_forgotten_favorites_desc)
                                    },
                                    songs = songs,
                                    onSongClick = { play(songs, it) },
                                    onPlay = { playAll(songs, shuffle = false) },
                                    onShuffle = { playAll(songs, shuffle = true) }
                                )
                                Spacer(Modifier.height(32.dp))
                            }
                        }
                    }
                    if (favorites.isNotEmpty()) {
                        item(key = "home_favorites") {
                            HomeSongSection(
                                title = stringResource(AppR.string.home_favorites),
                                subtitle = stringResource(AppR.string.home_favorites_desc),
                                songs = favorites,
                                onSongClick = { play(favorites, it) },
                                onPlay = { playAll(favorites, shuffle = false) },
                                onShuffle = { playAll(favorites, shuffle = true) }
                            )
                        }
                    }
                }
            }
        }
    }
    playingRewind?.let { period ->
        key(period) {
            RewindShow(period, remember(allSongs) { allSongs.associateBy { it.id } }, playbackViewModel, onDismiss = { playingRewind = null })
        }
    }
}

@Composable
private fun HomeGreetingHeader(greetingRes: Int, onNavigateToDriveMode: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(greetingRes),
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                stringResource(AppR.string.home_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        PressDepthIconButton(
            iconRes = R.drawable.lucide_ic_car,
            contentDescription = stringResource(AppR.string.home_drive_mode),
            onClick = onNavigateToDriveMode
        )
    }
}

@Composable
private fun HomeSkeletonContent(listBottomPadding: Dp, color: Color = rememberSkeletonColor()) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Box(
            Modifier.padding(horizontal = 24.dp).width(220.dp).height(14.dp)
                .clip(RoundedCornerShape(4.dp)).background(color)
        )
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(190.dp)
                .clip(RoundedCornerShape(20.dp)).background(color)
        )
        Column(modifier = Modifier.padding(horizontal = 24.dp)) {
            Box(Modifier.width(140.dp).height(16.dp).clip(RoundedCornerShape(4.dp)).background(color))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.width(220.dp).height(14.dp).clip(RoundedCornerShape(4.dp)).background(color))
        }
        Column {
            repeat(7) { SongRowSkeleton(color) }
        }
        Spacer(Modifier.height(listBottomPadding))
    }
}

@Composable
private fun LibrarySnapshot(songs: List<Song>, onClick: () -> Unit) {
    val artistCount = remember(songs) { songs.flatMapTo(HashSet()) { it.artist.splitArtists() }.size }
    val albumCount = remember(songs) { songs.mapTo(HashSet()) { it.albumId }.size }
    Text(
        listOf(
            pluralStringResource(AppR.plurals.library_songs, songs.size, songs.size),
            pluralStringResource(AppR.plurals.library_artists, artistCount, artistCount),
            pluralStringResource(AppR.plurals.library_albums, albumCount, albumCount)
        ).joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp).tapScale(onClick)
    )
}

@Composable
private fun HomeHero(
    heroSong: Song?,
    title: String,
    subtitle: String,
    iconRes: Int,
    iconDescription: String,
    onClick: () -> Unit,
    onDismiss: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .height(216.dp)
            .clip(RoundedCornerShape(24.dp))
            .tapScale(onClick)
    ) {
        if (heroSong != null) {
            AlbumArt(song = heroSong, modifier = Modifier.fillMaxSize(), thumbnail = false)
        } else {
            Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh))
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.background.copy(alpha = 0f),
                            MaterialTheme.colorScheme.background.copy(alpha = 0.92f)
                        )
                    )
                )
        )
        Row(
            modifier = Modifier.fillMaxSize().padding(22.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            PressDepthIconButton(iconRes = iconRes, contentDescription = iconDescription, onClick = onClick)
        }
        if (onDismiss != null) {
            PressDepthIconButton(
                iconRes = R.drawable.lucide_ic_x,
                contentDescription = stringResource(AppR.string.action_dismiss),
                onClick = onDismiss,
                tint = MaterialTheme.colorScheme.onSurface,
                // On a ground of its own, as the art behind it can be any colour.
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).background(MaterialTheme.colorScheme.background.copy(alpha = 0.6f), CircleShape)
            )
        }
    }
}

@Composable
private fun HomeSongSection(
    title: String,
    subtitle: String,
    songs: List<Song>,
    onSongClick: (Song) -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TransportButton(
                iconRes = R.drawable.lucide_ic_play,
                size = 38.dp,
                tint = MaterialTheme.colorScheme.tertiary,
                contentDescription = stringResource(AppR.string.library_play),
                accented = true,
                onClick = onPlay
            )
            Spacer(Modifier.width(8.dp))
            TransportButton(
                iconRes = R.drawable.lucide_ic_shuffle,
                size = 38.dp,
                tint = MaterialTheme.colorScheme.onSurface,
                contentDescription = stringResource(AppR.string.now_playing_shuffle),
                onClick = onShuffle
            )
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(songs, key = { it.id }) { song ->
                HomeSongCard(song = song, onClick = { onSongClick(song) })
            }
        }
    }
}

@Composable
private fun HomeSongCard(song: Song, onClick: () -> Unit) {
    Column(modifier = Modifier.width(140.dp).tapScale(onClick)) {
        Box(modifier = Modifier.size(140.dp).clip(RoundedCornerShape(8.dp))) {
            AlbumArt(song = song, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(8.dp))
        Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            song.artist,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ShufflePicksHeader() {
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        Text(stringResource(AppR.string.home_for_right_now), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(AppR.string.home_for_right_now_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private val SOFT_GENRE_KEYWORDS = setOf("ambient", "chill", "lofi", "lo-fi", "jazz", "classical", "acoustic", "folk", "instrumental")

private fun Song.isSoftGenre(): Boolean = genres.any { g -> SOFT_GENRE_KEYWORDS.any { g.lowercase().contains(it) } }

private fun getDynamicGreetingRes(random: Random): Int {
    val calendar = Calendar.getInstance()
    val hour = calendar.get(Calendar.HOUR_OF_DAY)
    val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)
    val isWeekend = dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY

    val options = when (hour) {
        in 5..8 -> listOf(
            AppR.string.greeting_good_morning,
            AppR.string.greeting_early_rise,
            AppR.string.greeting_morning_coffee,
            AppR.string.greeting_start_day
        )
        in 9..11 -> listOf(
            AppR.string.greeting_good_morning,
            AppR.string.greeting_morning_focus,
            AppR.string.greeting_daily_rotation,
            AppR.string.greeting_morning_soundscape,
            if (isWeekend) AppR.string.greeting_weekend_morning else AppR.string.greeting_workday_soundtrack
        )
        in 12..16 -> listOf(
            AppR.string.greeting_good_afternoon,
            AppR.string.greeting_afternoon_session,
            AppR.string.greeting_midday_rhythm,
            AppR.string.greeting_afternoon_groove,
            if (isWeekend) AppR.string.greeting_weekend_afternoon else AppR.string.greeting_afternoon_flow
        )
        in 17..21 -> listOf(
            AppR.string.greeting_good_evening,
            AppR.string.greeting_golden_hour,
            AppR.string.greeting_evening_listening,
            AppR.string.greeting_winding_down,
            if (isWeekend) AppR.string.greeting_saturday_night else AppR.string.greeting_evening_unwind
        )
        in 22..23 -> listOf(
            AppR.string.greeting_late_night_session,
            AppR.string.greeting_midnight_frequencies,
            AppR.string.greeting_night_owl,
            AppR.string.greeting_low_light,
            AppR.string.greeting_late_night_rotation
        )
        else -> listOf(
            AppR.string.greeting_late_night_session,
            AppR.string.greeting_deep_night,
            AppR.string.greeting_midnight_tape,
            AppR.string.greeting_insomnia_session,
            AppR.string.greeting_quiet_hours,
            AppR.string.greeting_after_hours_rotation
        )
    }
    return options.random(random)
}

@Composable
private fun QueueElsewhereCard(offer: PlaybackViewModel.QueueElsewhere, onPlay: () -> Unit, onDismiss: () -> Unit) {
    val song = offer.songs[offer.startIndex]
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(AppR.string.home_continue_from, offer.from),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary
            )
            Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                song.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButton(onClick = onPlay) { Text(stringResource(AppR.string.home_continue_play_here)) }
        PressDepthIconButton(R.drawable.lucide_ic_x, stringResource(AppR.string.action_dismiss), onDismiss)
    }
}
