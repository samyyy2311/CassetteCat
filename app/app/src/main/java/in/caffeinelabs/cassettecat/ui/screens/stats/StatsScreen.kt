package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import `in`.caffeinelabs.cassettecat.ui.navigation.AppBackHandler
import androidx.compose.runtime.produceState
import `in`.caffeinelabs.cassettecat.data.stats.MonthlyStats
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.library.Playlist
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.data.stats.MilestoneType
import `in`.caffeinelabs.cassettecat.data.stats.milestonesReached
import `in`.caffeinelabs.cassettecat.data.stats.monthKey
import `in`.caffeinelabs.cassettecat.data.stats.monthlyStatsOf
import `in`.caffeinelabs.cassettecat.data.stats.statsSongId
import `in`.caffeinelabs.cassettecat.ui.components.EmptyState
import `in`.caffeinelabs.cassettecat.ui.components.LoadingBar
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryUiState
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.PlaylistViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.UnderlineTabs
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SongStat(val song: Song, val playCount: Int, val listeningMs: Long)

internal data class ArtistStat(val artist: String, val playCount: Int, val listeningMs: Long)

internal data class AlbumStat(
    val albumId: String,
    val album: String,
    val playCount: Int,
    val listeningMs: Long,
    val artSong: Song
)

internal data class GenreStat(val genre: String, val playCount: Int, val listeningMs: Long)

internal data class MonthComputed(
    val topArtists: List<ArtistStat>,
    val topAlbums: List<AlbumStat>,
    val topSongs: List<SongStat>,
    val topGenres: List<GenreStat> = emptyList(),
    val recentListens: List<Listen> = emptyList()
)

internal class KeptRecords : ViewModel() {
    var monthlyStats: Map<String, MonthlyStats>? = null
    var listens: List<Listen>? = null
    var allTime: PeriodRecord? = null
    var rewind: Pair<String, PeriodRecord>? = null
    var milestones: List<Milestone>? = null
    var yearMilestones: Pair<Int?, List<Milestone>>? = null
    var thisWeek: Pair<LocalDate, List<SongStat>>? = null
}

@Composable
fun StatsScreen(
    libraryViewModel: LibraryViewModel,
    playlistViewModel: PlaylistViewModel,
    playbackViewModel: PlaybackViewModel,
    // Null when it's open as a tab of its own, which has nothing to go back to.
    onBack: (() -> Unit)?,
    onNavigateToNowPlaying: () -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToAlbum: (String) -> Unit,
    onNavigateToPlaylist: (String) -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { ListeningStatsRepository(context) }
    val desktop = remember { DesktopRemoteRepository.getInstance(context) }
    val desktopState by desktop.state.collectAsStateWithLifecycle()
    var syncing by remember { mutableStateOf(false) }
    // Null until read, so the page isn't shown as empty while it loads. What was read last is kept while the page is
    // in the back stack, so coming back to it shows it at once, where it was left.
    val kept: KeptRecords = viewModel()
    val loadedMonthlyStats by repository.monthlyStats.collectAsStateWithLifecycle(initialValue = kept.monthlyStats)
    val loadedMilestones by repository.milestones.collectAsStateWithLifecycle(initialValue = kept.milestones)
    val loadedListens by repository.listens.collectAsStateWithLifecycle(initialValue = kept.listens)
    val earlierMonthly by repository.earlierMonthlyStats.collectAsStateWithLifecycle(initialValue = emptyMap())
    SideEffect {
        kept.monthlyStats = loadedMonthlyStats
        kept.listens = loadedListens
        kept.milestones = loadedMilestones
    }
    val milestones = loadedMilestones.orEmpty()
    val monthlyStats = loadedMonthlyStats.orEmpty()
    val listens = loadedListens.orEmpty()
    val libraryState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val allSongsById = remember(libraryState) {
        (libraryState as? LibraryUiState.Loaded)?.songs?.associateBy { it.id }.orEmpty()
    }
    val historyImporter = rememberHistoryImporter(allSongsById.values)

    var showShareSheet by remember { mutableStateOf(false) }
    var milestoneToShare by remember { mutableStateOf<Milestone?>(null) }
    // Whether it came from Rewind is kept with it, as the tab can change during a swipe before the tap is handled.
    var listToShare by remember { mutableStateOf<Pair<StatsList, Boolean>?>(null) }
    var recordFromRewind by remember { mutableStateOf(false) }
    var milestonesPage by remember { mutableStateOf<MilestonesPageData?>(null) }
    val playlistTitleTemplate = stringResource(AppR.string.stats_playlist_title)
    val locale = LocalLocale.current.platformLocale

    val availableMonths = remember(monthlyStats) {
        monthlyStats.keys.mapNotNull { runCatching { YearMonth.parse(it) }.getOrNull() }.sortedDescending()
    }
    val availableYears = remember(availableMonths) { availableMonths.map { it.year }.distinct() }

    // Rewind looks at one year, or one month of it; the other tabs cover the whole record, as on the computer.
    var selectedYear by rememberSaveable { mutableStateOf<Int?>(null) }
    var selectedMonth by rememberSaveable { mutableStateOf<String?>(null) }
    val year = selectedYear?.takeIf { it in availableYears } ?: availableYears.firstOrNull()
    val monthsInYear = remember(availableMonths, year) { availableMonths.filter { it.year == year } }
    val rewindMonth = selectedMonth?.let { key -> monthsInYear.find { it.toString() == key } }

    // Ranking every listen takes a while on a long record, so it's worked out off the main thread.
    val allTimeRecord by produceState(kept.allTime, loadedMonthlyStats, loadedListens, allSongsById) {
        if (loadedMonthlyStats == null || loadedListens == null) return@produceState
        value = withContext(Dispatchers.Default) { periodRecord(monthlyStats.values, listens, allSongsById) }
            .also { kept.allTime = it }
    }
    val rewindPrefix = rewindMonth?.toString() ?: "$year-"
    val rewindRecord by produceState(kept.rewind, loadedMonthlyStats, loadedListens, allSongsById, rewindPrefix) {
        if (loadedMonthlyStats == null || loadedListens == null) return@produceState
        value = withContext(Dispatchers.Default) {
            rewindPrefix to periodRecord(
                monthlyStats.filterKeys { it.startsWith(rewindPrefix) }.values,
                listens.filter { it.monthKey.startsWith(rewindPrefix) },
                allSongsById
            )
        }.also { kept.rewind = it }
    }
    val allTime = allTimeRecord
    // Only the figures for the period picked, so while a new one is worked out, the last one's can't be shared or
    // saved under its name.
    val rewind = rewindRecord?.takeIf { it.first == rewindPrefix }?.second
    // Each year counts again from zero, so Rewind has milestones of its own.
    val loadedYearMilestones by produceState(kept.yearMilestones, loadedListens, earlierMonthly, year) {
        value = withContext(Dispatchers.Default) {
            year to milestonesReached(listens.filter { it.monthKey.startsWith("$year-") }, earlierMonthly.filterKeys { it.startsWith("$year-") })
        }
            .also { kept.yearMilestones = it }
    }
    val yearMilestones = loadedYearMilestones?.takeIf { it.first == year }?.second.orEmpty()
    val allTimeMilestones = milestones + allTime?.insights?.artistMilestones.orEmpty()
    val monthMilestones = remember(allTimeMilestones, rewindMonth) {
        rewindMonth?.let { month -> allTimeMilestones.filter { isSameMonth(it.reachedAtMs, month) } }.orEmpty()
    }
    val firstListenAt = remember(loadedListens) { listens.minOfOrNull { it.at } }
    // The week is kept with its songs, so its card is dated by the same week even across midnight.
    val loadedThisWeek by produceState(kept.thisWeek, loadedListens, allSongsById) {
        val weekOf = weekStart(locale)
        val start = weekOf.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        value = withContext(Dispatchers.Default) {
            val week = listens.filter { it.at >= start }
            weekOf to periodRecord(monthlyStatsOf(week, emptyMap()).values, week, allSongsById).computed.topSongs.take(5)
        }.also { kept.thisWeek = it }
    }
    val thisWeek = loadedThisWeek?.second.orEmpty()
    val yearExtras by produceState<YearExtras?>(null, loadedMonthlyStats, loadedListens, allSongsById, year) {
        if (loadedMonthlyStats == null || loadedListens == null || year == null) return@produceState
        value = withContext(Dispatchers.Default) {
            val previous = "${year - 1}-"
            val previousMonths = monthlyStats.filterKeys { it.startsWith(previous) }
            YearExtras(
                year = year,
                newArtists = newArtistsIn(year, listens, monthlyStats, allSongsById),
                lastYear = if (previousMonths.isEmpty()) null else {
                    periodRecord(previousMonths.values, listens.filter { it.monthKey.startsWith(previous) }, allSongsById)
                }
            )
        }
    }
    val busiestMonth = if (rewindMonth == null) {
        monthlyStats.filterKeys { it.startsWith("$year-") }.maxByOrNull { it.value.listeningMs }?.key
            ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
    } else null

    val pagerState = rememberPagerState { StatsTab.entries.size }
    val currentTab = StatsTab.entries[pagerState.currentPage]
    fun showTab(tab: StatsTab) {
        scope.launch { pagerState.animateScrollToPage(tab.ordinal) }
    }
    val tabLabels = StatsTab.entries.associateWith { stringResource(it.labelRes) }
    // Back steps out of a month picked in Rewind, then back to the Overview, before leaving the page. A month left picked
    // while the Overview shows isn't in view, so it doesn't hold Back there.
    AppBackHandler(enabled = currentTab != StatsTab.OVERVIEW) {
        if (selectedMonth != null && currentTab == StatsTab.REWIND) selectedMonth = null else showTab(StatsTab.OVERVIEW)
    }
    // Added after the page's own, so it closes the milestones first.
    AppBackHandler(enabled = milestonesPage != null) { milestonesPage = null }

    fun playSongs(songs: List<Song>, index: Int) {
        playbackViewModel.play(songs, index, onFirstPlay = onNavigateToNowPlaying)
    }
    fun playStat(songs: List<SongStat>, stat: SongStat) = playSongs(songs.map { it.song }, songs.indexOf(stat))
    fun playListen(listen: Listen) {
        allSongsById[listen.songId]?.let { playSongs(listOf(it), 0) }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, end = 24.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_chevron_left,
                    contentDescription = stringResource(AppR.string.action_back),
                    onClick = onBack
                )
            } else {
                Spacer(Modifier.width(16.dp))
            }
            Text(stringResource(AppR.string.stats_listening_record), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (desktopState.address != null) {
                val computer = desktopState.name ?: stringResource(AppR.string.desktop_remote_your_computer)
                val synced = stringResource(AppR.string.stats_synced, computer)
                val notReached = stringResource(AppR.string.stats_sync_failed, computer)
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_refresh_cw,
                    contentDescription = stringResource(AppR.string.stats_sync_desc, computer),
                    onClick = {
                        if (!syncing) {
                            syncing = true
                            scope.launch {
                                val reached = desktop.syncWithDesktop()
                                syncing = false
                                Toast.makeText(context, if (reached) synced else notReached, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }
            if (libraryState !is LibraryUiState.Loading) {
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_folder_input,
                    contentDescription = stringResource(AppR.string.stats_import),
                    onClick = historyImporter.start
                )
            }
            // Rewind shares its year or month; every other tab, the whole record.
            val shared = if (currentTab == StatsTab.REWIND) rewind else allTime
            if (year != null && shared != null && shared.stats.listeningMs > 0) {
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_share_2,
                    contentDescription = stringResource(AppR.string.action_share),
                    onClick = {
                        when (currentTab) {
                            StatsTab.TRACKS -> listToShare = StatsList.SONGS to false
                            StatsTab.ARTISTS -> listToShare = StatsList.ARTISTS to false
                            StatsTab.ALBUMS -> listToShare = StatsList.ALBUMS to false
                            else -> {
                                recordFromRewind = currentTab == StatsTab.REWIND
                                showShareSheet = true
                            }
                        }
                    }
                )
            }
        }

        if (historyImporter.importing) LoadingBar()
        if (libraryState is LibraryUiState.Loading || allTime == null || rewindRecord == null ||
            loadedMilestones == null || loadedYearMilestones == null || loadedThisWeek == null
        ) {
            // While the library loads, the app's own bar is already showing.
            if (libraryState !is LibraryUiState.Loading && !historyImporter.importing) LoadingBar()
            RecordLoading(Modifier.weight(1f))
        } else if (year == null) {
            EmptyState(
                catRes = AppR.drawable.cat_orange_headphones,
                title = stringResource(AppR.string.stats_empty_title),
                message = stringResource(AppR.string.stats_empty_message),
                modifier = Modifier.weight(1f),
                actionLabel = stringResource(AppR.string.stats_import).takeIf { libraryState !is LibraryUiState.Loading },
                onAction = historyImporter.start,
                actionIconRes = R.drawable.lucide_ic_folder_input,
                actionLoading = historyImporter.importing
            )
        } else {
            UnderlineTabs(
                modes = StatsTab.entries,
                selected = currentTab,
                label = { tabLabels.getValue(it) },
                onSelect = ::showTab
            )
            Spacer(Modifier.height(8.dp))

            val rewindTitle = stringResource(AppR.string.stats_rewind_title, year)
            val milestonesTitle = stringResource(AppR.string.stats_milestones_title)
            val allTimePeriod = stringResource(AppR.string.stats_all_time).uppercase(locale)
            val rewindPeriod = rewindMonth?.let { "${it.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale).uppercase(locale)} $year" }
                ?: year.toString()
            // The record fades in where the loading counter was, rather than replacing it at once.
            val appear = remember { Animatable(0f) }
            LaunchedEffect(Unit) { appear.animateTo(1f, tween(260)) }
            // Each time the record comes back into view, from another screen, the background or another of its tabs,
            // its counters and charts play again.
            // Each visit gets its number as the page is composed, so arriving doesn't change it a frame later; returning
            // from the background or settling on another tab moves it on.
            var lastEntry by rememberSaveable { mutableIntStateOf(0) }
            var entry by remember { mutableIntStateOf(lastEntry + 1) }
            SideEffect { lastEntry = entry }
            var paused by remember { mutableStateOf(false) }
            LifecycleResumeEffect(Unit) {
                if (paused) entry++
                paused = false
                onPauseOrDispose { paused = true }
            }
            var shownPage by remember { mutableIntStateOf(pagerState.settledPage) }
            LaunchedEffect(pagerState.settledPage) {
                if (pagerState.settledPage != shownPage) {
                    shownPage = pagerState.settledPage
                    entry++
                }
            }
            CompositionLocalProvider(LocalRecordEntry provides entry) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).graphicsLayer { alpha = appear.value },
                    beyondViewportPageCount = 1
                ) { page ->
                    when (StatsTab.entries[page]) {
                        StatsTab.OVERVIEW -> LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = listBottomPadding + 24.dp)) {
                            item {
                                ListeningRecordReadout(
                                    month = null,
                                    year = null,
                                    isRewind = false,
                                    listeningMinutes = allTime.stats.listeningMs / 60_000,
                                    totalPlays = allTime.stats.songPlayCounts.values.sum(),
                                    uniqueSongs = allTime.stats.songPlayCounts.size,
                                    exploredSongs = allTime.computed.topSongs.size,
                                    librarySize = allSongsById.size,
                                    busiestMonth = null,
                                    firstListenAt = firstListenAt,
                                    streak = streakTile(allTime.insights, year = null)
                                )
                                Spacer(Modifier.height(16.dp))
                                MonthlyListeningChart(
                                    year = availableYears.first(),
                                    monthlyStats = monthlyStats,
                                    selected = null,
                                    onSelect = { month ->
                                        selectedYear = month.year
                                        selectedMonth = month.toString()
                                        showTab(StatsTab.REWIND)
                                    },
                                    onShare = { listToShare = StatsList.MONTHS to false }
                                )
                                Spacer(Modifier.height(32.dp))
                            }
                            if (thisWeek.isNotEmpty()) {
                                item { SectionHeader(stringResource(AppR.string.stats_this_week)) { listToShare = StatsList.WEEK to false } }
                                itemsIndexed(thisWeek, key = { _, stat -> "week:${stat.song.id}" }) { index, stat ->
                                    StatSongRow(rank = index + 1, song = stat.song, count = stat.playCount, onClick = { playStat(thisWeek, stat) })
                                }
                                item { Spacer(Modifier.height(24.dp)) }
                            }
                            val allTimeTotals = mapOf(
                                MilestoneType.MINUTES_PLAYED to allTime.stats.listeningMs / 60_000,
                                MilestoneType.SONGS_PLAYED to allTime.stats.songPlayCounts.values.sum().toLong()
                            )
                            statsSections(
                                computed = allTime.computed.summary(),
                                totalPlays = allTime.stats.songPlayCounts.values.sum(),
                                milestones = allTimeMilestones,
                                milestoneTotals = allTimeTotals,
                                onNavigateToArtist = onNavigateToArtist,
                                onNavigateToAlbum = onNavigateToAlbum,
                                onPlayTrack = { playStat(allTime.computed.topSongs, it) },
                                onViewAllMostPlayed = { showTab(StatsTab.TRACKS) },
                                onOpenMilestones = { milestonesPage = MilestonesPageData(milestonesTitle, allTimePeriod, allTimeMilestones, allTimeTotals) },
                                onShareList = { listToShare = it to false },
                                onSavePlaylist = null,
                                hourlyMs = allTime.insights.hourlyMs
                            )
                        }
                        StatsTab.TRACKS -> TopTracksTab(allTime.computed.topSongs, { playStat(allTime.computed.topSongs, it) }, listBottomPadding)
                        StatsTab.ARTISTS -> TopArtistsTab(allTime.computed.topArtists, onNavigateToArtist, listBottomPadding)
                        StatsTab.ALBUMS -> TopAlbumsTab(allTime.computed.topAlbums, onNavigateToAlbum, listBottomPadding)
                        StatsTab.HISTORY -> HistoryTab(allTime.computed.recentListens, ::playListen, listBottomPadding)
                        StatsTab.REWIND -> LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = listBottomPadding + 24.dp)) {
                            item {
                                if (availableYears.size > 1) {
                                    YearSelector(
                                        years = availableYears,
                                        selected = year,
                                        onSelect = { selectedYear = it; selectedMonth = null }
                                    )
                                    Spacer(Modifier.height(16.dp))
                                }
                                if (monthsInYear.size > 1) {
                                    MonthTabs(
                                        months = monthsInYear,
                                        selected = rewindMonth,
                                        isRewindSelected = rewindMonth == null,
                                        onSelectMonth = { selectedMonth = it.toString() },
                                        onSelectRewind = { selectedMonth = null }
                                    )
                                    Spacer(Modifier.height(16.dp))
                                }
                            }
                            if (rewind == null) {
                                item { RecordLoading() }
                            } else {
                                item {
                                    ListeningRecordReadout(
                                        month = rewindMonth,
                                        year = year,
                                        isRewind = rewindMonth == null,
                                        listeningMinutes = rewind.stats.listeningMs / 60_000,
                                        totalPlays = rewind.stats.songPlayCounts.values.sum(),
                                        uniqueSongs = rewind.stats.songPlayCounts.size,
                                        exploredSongs = rewind.computed.topSongs.size,
                                        librarySize = allSongsById.size,
                                        busiestMonth = busiestMonth,
                                        firstListenAt = rewind.computed.recentListens.lastOrNull()?.at,
                                        streak = if (rewindMonth == null) streakTile(rewind.insights, year) else null
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    MonthlyListeningChart(
                                        year = year,
                                        monthlyStats = monthlyStats,
                                        selected = rewindMonth,
                                        onSelect = { selectedMonth = if (it == rewindMonth) null else it.toString() },
                                        onShare = { listToShare = StatsList.MONTHS to true }
                                    )
                                    Spacer(Modifier.height(32.dp))
                                }
                                if (rewindMonth == null) {
                                    if (isYearOver(year)) {
                                        item {
                                            YearCardPrompt(year) {
                                                recordFromRewind = true
                                                showShareSheet = true
                                            }
                                        }
                                    }
                                    val extras = yearExtras?.takeIf { it.year == year }
                                    extras?.lastYear?.takeIf { it.stats.listeningMs > 0 }?.let { lastYear ->
                                        item {
                                            SectionHeader(stringResource(AppR.string.stats_compared_with, year - 1))
                                            YearComparison(year, rewind, lastYear) {
                                                selectedYear = year - 1
                                                selectedMonth = null
                                            }
                                        }
                                    }
                                    if (!extras?.newArtists.isNullOrEmpty()) {
                                        item {
                                            SectionHeader(stringResource(AppR.string.stats_new_this_year))
                                            NewThisYear(extras.newArtists, onNavigateToArtist)
                                        }
                                    }
                                }
                                val rewindMilestones = if (rewindMonth == null) yearMilestones + rewind.insights.artistMilestones else monthMilestones
                                val rewindTotals = if (rewindMonth == null) {
                                    mapOf(
                                        MilestoneType.MINUTES_PLAYED to rewind.stats.listeningMs / 60_000,
                                        MilestoneType.SONGS_PLAYED to rewind.stats.songPlayCounts.values.sum().toLong()
                                    )
                                } else {
                                    null
                                }
                                statsSections(
                                    computed = rewind.computed.summary(),
                                    totalPlays = rewind.stats.songPlayCounts.values.sum(),
                                    milestones = rewindMilestones,
                                    milestoneTotals = rewindTotals,
                                    onNavigateToArtist = onNavigateToArtist,
                                    onNavigateToAlbum = onNavigateToAlbum,
                                    onPlayTrack = { playStat(rewind.computed.topSongs, it) },
                                    onViewAllMostPlayed = null,
                                    onOpenMilestones = {
                                        milestonesPage = MilestonesPageData(milestonesTitle, rewindPeriod, rewindMilestones, rewindTotals)
                                    },
                                    onShareList = { listToShare = it to true },
                                    onSavePlaylist = {
                                        val period = rewindMonth?.month?.getDisplayName(TextStyle.FULL, locale)
                                        val name = if (period != null) {
                                            String.format(locale, playlistTitleTemplate, period, year)
                                        } else {
                                            rewindTitle
                                        }
                                        val songIds = rewind.computed.topSongs.take(25).map { it.song.id }
                                        playlistViewModel.create(name) { playlist: Playlist ->
                                            playlistViewModel.addSongs(playlist.id, songIds)
                                            onNavigateToPlaylist(playlist.id)
                                        }
                                    },
                                    hourlyMs = rewind.insights.hourlyMs
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val sharedRecord = if (recordFromRewind) rewind else allTime
    if (showShareSheet && year != null && sharedRecord != null) {
        val sharingRewind = recordFromRewind
        val monthName = rewindMonth?.month?.getDisplayName(TextStyle.SHORT_STANDALONE, locale)
        ListeningRecordShareSheet(
            sheetTitle = stringResource(if (sharingRewind) AppR.string.stats_share_rewind else AppR.string.stats_share_record),
            headerTitle = stringResource(if (sharingRewind) AppR.string.poster_rewind else AppR.string.stats_listening_record),
            heroTitle = when {
                !sharingRewind -> stringResource(AppR.string.stats_all_time)
                monthName != null -> "$monthName $year"
                else -> year.toString()
            },
            listeningMinutes = sharedRecord.stats.listeningMs / 60_000,
            totalPlays = sharedRecord.stats.songPlayCounts.values.sum(),
            uniqueSongs = sharedRecord.stats.songPlayCounts.size,
            topArtists = sharedRecord.computed.topArtists.take(10),
            topSongs = sharedRecord.computed.topSongs.take(25),
            topAlbums = sharedRecord.computed.topAlbums.take(10),
            onDismiss = { showShareSheet = false }
        )
    }
    AnimatedVisibility(
        visible = milestonesPage != null,
        enter = slideInHorizontally { it / 3 } + fadeIn(),
        exit = slideOutHorizontally { it / 3 } + fadeOut(),
        modifier = modifier.fillMaxSize()
    ) {
        // Kept while it slides away, after the page has been closed.
        val page = remember { milestonesPage }
        (milestonesPage ?: page)?.let { MilestonesPage(it, onShare = { milestone -> milestoneToShare = milestone }, onBack = { milestonesPage = null }, listBottomPadding = listBottomPadding) }
    }
    milestoneToShare?.let { milestone ->
        MilestoneShareSheet(
            milestone,
            headerTitle = if (currentTab == StatsTab.REWIND && rewindMonth == null && year != null) {
                stringResource(AppR.string.stats_rewind_title, year)
            } else {
                stringResource(AppR.string.poster_milestone)
            },
            onDismiss = { milestoneToShare = null }
        )
    }
    val (list, listFromRewind) = listToShare ?: (null to false)
    val listRecord = if (listFromRewind) rewind else allTime
    if (list != null && year != null && listRecord != null) {
        val sharingRewind = listFromRewind
        val monthName = rewindMonth?.month?.getDisplayName(TextStyle.SHORT_STANDALONE, locale)
        val period = when {
            !sharingRewind -> stringResource(AppR.string.stats_all_time)
            monthName != null -> "$monthName $year"
            else -> year.toString()
        }
        // Overview's chart shows the latest year; Rewind's, the year picked there.
        val chartYear = if (sharingRewind) year else availableYears.first()
        val plays = { count: Int -> context.resources.getQuantityString(AppR.plurals.stats_plays, count, count) }
        val items = when (list) {
            StatsList.ARTISTS -> listRecord.computed.topArtists.take(10).mapIndexed { index, artist ->
                ListShareItem("${index + 1}", artist.artist, plays(artist.playCount), artist = artist.artist)
            }
            StatsList.SONGS -> listRecord.computed.topSongs.take(10).mapIndexed { index, stat ->
                ListShareItem("${index + 1}", stat.song.title, stat.song.artist, song = stat.song)
            }
            StatsList.ALBUMS -> listRecord.computed.topAlbums.take(10).mapIndexed { index, album ->
                ListShareItem("${index + 1}", album.album, album.artSong.artist, song = album.artSong)
            }
            // The year's months, each with the song played most in it.
            StatsList.WEEK -> thisWeek.mapIndexed { index, stat ->
                ListShareItem("${index + 1}", stat.song.title, stat.song.artist, song = stat.song)
            }
            StatsList.MONTHS -> {
                val listensByMonth = listens.groupBy { it.monthKey }
                Month.entries.map { YearMonth.of(chartYear, it) }.mapNotNull { month ->
                    val label = month.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale)
                    // Ranked from the month's full counts, kept totals and dated plays together, as the chart is.
                    val top = monthlyStats[month.toString()]?.songPlayCounts?.filterValues { it > 0 }?.maxByOrNull { it.value }?.key
                        ?: return@mapNotNull null
                    val song = allSongsById[top]
                    val listen = if (song == null) listensByMonth[month.toString()]?.firstOrNull { it.statsSongId == top } else null
                    val title = song?.title ?: listen?.title ?: return@mapNotNull null
                    val artist = song?.artist ?: listen?.artist.orEmpty()
                    ListShareItem(label, title, artist, song = song)
                }
            }
        }
        ListShareSheet(
            headerTitle = stringResource(if (sharingRewind) AppR.string.poster_rewind else AppR.string.stats_listening_record),
            title = stringResource(
                when (list) {
                    StatsList.ARTISTS -> AppR.string.poster_top_artists
                    StatsList.SONGS -> AppR.string.poster_top_songs
                    StatsList.ALBUMS -> AppR.string.poster_top_albums
                    StatsList.MONTHS -> AppR.string.poster_top_songs_by_month
                    StatsList.WEEK -> AppR.string.poster_this_week
                }
            ),
            period = when (list) {
                StatsList.MONTHS -> chartYear.toString()
                StatsList.WEEK -> stringResource(
                    AppR.string.stats_week_of,
                    DateTimeFormatter.ofPattern("MMM d", locale).format(loadedThisWeek?.first ?: weekStart(locale))
                )
                else -> period
            },
            items = items,
            roundPictures = list == StatsList.ARTISTS,
            onDismiss = { listToShare = null }
        )
    }
}
