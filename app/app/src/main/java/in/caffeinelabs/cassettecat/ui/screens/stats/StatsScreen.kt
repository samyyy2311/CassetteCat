package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.widget.Toast
import `in`.caffeinelabs.cassettecat.data.stats.FriendYear
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import `in`.caffeinelabs.cassettecat.ui.components.PageHeader
import androidx.compose.foundation.background
import android.text.format.DateUtils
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
import androidx.compose.ui.platform.LocalResources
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
import `in`.caffeinelabs.cassettecat.ui.components.PillButton
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryUiState
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.PlaylistViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.UnderlineTabs
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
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
    var rewind: Pair<RecordPeriod, PeriodRecord>? = null
    var milestones: List<Milestone>? = null
    var yearMilestones: Pair<Int?, List<Milestone>>? = null
    var thisWeek: Pair<LocalDate, List<SongStat>>? = null
}

// Kept while the app is open, so the comparison survives leaving Stats.
private object OpenedFriendYear {
    var year by mutableStateOf<FriendYear?>(null)
}

private data class ListToShare(val list: StatsList, val rewind: RecordPeriod? = null, val byMinutes: Boolean = false)

/** Days picked count only single listens; monthly totals have no days. */
internal fun recordFor(
    period: RecordPeriod,
    monthlyStats: Map<String, MonthlyStats>,
    listens: List<Listen>,
    songsById: Map<String, Song>
): PeriodRecord = when (period) {
    RecordPeriod.AllTime -> periodRecord(monthlyStats.values, listens, songsById)
    is RecordPeriod.Days -> {
        val zone = ZoneId.systemDefault()
        val days = period.from..period.to
        val onDays = listens.filter { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() in days }
        periodRecord(monthlyStatsOf(onDays, emptyMap()).values, onDays, songsById)
    }
    else -> {
        val prefix = if (period is RecordPeriod.InMonth) period.month.toString() else "${period.year}-"
        periodRecord(monthlyStats.filterKeys { it.startsWith(prefix) }.values, listens.filter { it.monthKey.startsWith(prefix) }, songsById)
    }
}

@Composable
private fun periodTitle(period: RecordPeriod): String {
    val locale = LocalLocale.current.platformLocale
    return when (period) {
        RecordPeriod.AllTime -> stringResource(AppR.string.stats_all_time)
        is RecordPeriod.Year -> period.year.toString()
        is RecordPeriod.InMonth -> "${period.month.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale)} ${period.month.year}"
        is RecordPeriod.Days -> daysLabel(period)
    }
}

@Composable
fun StatsScreen(
    libraryViewModel: LibraryViewModel,
    playlistViewModel: PlaylistViewModel,
    playbackViewModel: PlaybackViewModel,
    // Null when open as its own tab.
    onBack: (() -> Unit)?,
    onNavigateToNowPlaying: () -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToAlbum: (String) -> Unit,
    onNavigateToPlaylist: (String) -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp,
    // Opened once, as soon as the record is read.
    openRewindOf: String? = null,
    onRewindOpened: () -> Unit = {}
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val repository = remember { ListeningStatsRepository(context) }
    val desktop = remember { DesktopRemoteRepository.getInstance(context) }
    val desktopState by desktop.state.collectAsStateWithLifecycle()
    var syncing by remember { mutableStateOf(false) }
    // Null until read, so the page isn't shown empty; kept in the back stack.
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
    var playingShow by remember { mutableStateOf(false) }
    // Kept with it, as the tab can change mid-swipe before the tap is handled.
    var recordFromRewind by remember { mutableStateOf(false) }
    var milestoneToShare by remember { mutableStateOf<Milestone?>(null) }
    var listToShare by remember { mutableStateOf<ListToShare?>(null) }
    var milestonesPage by remember { mutableStateOf<MilestonesPageData?>(null) }
    var historyOpen by remember { mutableStateOf(false) }
    var recentOpen by rememberSaveable { mutableStateOf(false) }
    var pickingDays by remember { mutableStateOf(false) }
    val locale = LocalLocale.current.platformLocale

    val availableMonths = remember(monthlyStats) {
        monthlyStats.keys.mapNotNull { runCatching { YearMonth.parse(it) }.getOrNull() }.sortedDescending()
    }
    val availableYears = remember(availableMonths) { availableMonths.map { it.year }.distinct() }

    // Rewind looks at a period; other tabs cover the whole record, as on the computer.
    var rewindKey by rememberSaveable { mutableStateOf("") }
    var rankByMinutes by rememberSaveable { mutableStateOf(false) }
    // Falls back to the latest year when the picked one is gone.
    val rewindPeriod: RecordPeriod? = availableYears.firstOrNull()?.let { latest ->
        RecordPeriod.of(rewindKey).takeIf { it != RecordPeriod.AllTime && (it.year == null || it.year in availableYears) }
            ?: RecordPeriod.Year(latest)
    }
    fun showRewind(next: RecordPeriod) {
        rewindKey = next.key
    }
    var friendYear by OpenedFriendYear::year

    // Ranking takes a while on a long record.
    val allTimeRecord by produceState(kept.allTime, loadedMonthlyStats, loadedListens, allSongsById) {
        if (loadedMonthlyStats == null || loadedListens == null) return@produceState
        value = withContext(Dispatchers.Default) { periodRecord(monthlyStats.values, listens, allSongsById) }
            .also { kept.allTime = it }
    }
    val allTime = allTimeRecord
    val loadedRewind by produceState(kept.rewind, loadedMonthlyStats, loadedListens, allSongsById, rewindPeriod) {
        if (rewindPeriod == null || loadedMonthlyStats == null || loadedListens == null) return@produceState
        value = withContext(Dispatchers.Default) { rewindPeriod to recordFor(rewindPeriod, monthlyStats, listens, allSongsById) }
            .also { kept.rewind = it }
    }
    // Keeps showing the last period whole while the next is worked out; only sharing waits.
    val ready = loadedRewind?.takeIf { it.first == rewindPeriod }
    var lastShown by remember { mutableStateOf(ready) }
    SideEffect { if (ready != null) lastShown = ready }
    val shown = ready ?: lastShown
    val shownPeriod = shown?.first
    val year = shownPeriod?.year
    val shownMonth = (shownPeriod as? RecordPeriod.InMonth)?.month
    val showName = when (shownPeriod) {
        is RecordPeriod.Year -> shownPeriod.year.toString()
        is RecordPeriod.InMonth -> shownPeriod.month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
        else -> null
    }

    // Each year counts from zero.
    val loadedYearMilestones by produceState(kept.yearMilestones, loadedListens, earlierMonthly, year) {
        if (year == null) return@produceState
        value = withContext(Dispatchers.Default) {
            year to milestonesReached(listens.filter { it.monthKey.startsWith("$year-") }, earlierMonthly.filterKeys { it.startsWith("$year-") })
        }
            .also { kept.yearMilestones = it }
    }
    val yearMilestones = loadedYearMilestones?.takeIf { it.first == year }?.second.orEmpty()
    val allTimeMilestones = milestones + allTime?.insights?.artistMilestones.orEmpty()
    val monthMilestones = remember(allTimeMilestones, shownMonth) {
        shownMonth?.let { month -> allTimeMilestones.filter { isSameMonth(it.reachedAtMs, month) } }.orEmpty()
    }
    val firstListenAt = remember(loadedListens) { listens.minOfOrNull { it.at } }
    // Kept with its songs, so the card's week holds across midnight.
    val loadedThisWeek by produceState(kept.thisWeek, loadedListens, allSongsById) {
        val weekOf = weekStart(locale)
        val start = weekOf.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        value = withContext(Dispatchers.Default) {
            val week = listens.filter { it.at >= start }
            weekOf to periodRecord(monthlyStatsOf(week, emptyMap()).values, week, allSongsById).computed.topSongs.filter { it.playCount > 0 }.take(5)
        }.also { kept.thisWeek = it }
    }
    val thisWeek = loadedThisWeek?.second.orEmpty()
    val rewindExtras by produceState<RewindExtras?>(null, loadedMonthlyStats, loadedListens, allSongsById, shownPeriod) {
        if (loadedMonthlyStats == null || loadedListens == null) return@produceState
        val months = shownPeriod?.monthSpan() ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val previous = "${months.first.year - 1}-"
            val previousMonths = if (shownPeriod is RecordPeriod.Year) monthlyStats.filterKeys { it.startsWith(previous) } else emptyMap()
            RewindExtras(
                period = shownPeriod,
                newArtists = newArtistsIn(months.first, months.second, listens, monthlyStats, allSongsById),
                lastYear = if (previousMonths.isEmpty()) null else {
                    periodRecord(previousMonths.values, listens.filter { it.monthKey.startsWith(previous) }, allSongsById)
                }
            )
        }
    }
    val busiestMonth = if (shownPeriod is RecordPeriod.Year) {
        monthlyStats.filterKeys { it.startsWith("$year-") }.maxByOrNull { it.value.listeningMs }?.key
            ?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
    } else null

    val pagerState = rememberPagerState { StatsTab.entries.size }
    val currentTab = StatsTab.entries[pagerState.currentPage]
    fun showTab(tab: StatsTab) {
        scope.launch { pagerState.animateScrollToPage(tab.ordinal) }
    }
    val tabLabels = StatsTab.entries.associateWith { stringResource(it.labelRes) }
    // Steps out of a picked month, then to Overview, before leaving.
    AppBackHandler(enabled = currentTab != StatsTab.OVERVIEW) {
        if (currentTab == StatsTab.REWIND && rewindPeriod is RecordPeriod.InMonth) {
            showRewind(RecordPeriod.Year(rewindPeriod.month.year))
        } else {
            showTab(StatsTab.OVERVIEW)
        }
    }
    LaunchedEffect(openRewindOf, availableYears) {
        val period = openRewindOf?.let(RecordPeriod::of)?.takeIf { it.year in availableYears } ?: return@LaunchedEffect
        showRewind(period)
        pagerState.scrollToPage(StatsTab.REWIND.ordinal)
        recordFromRewind = true
        playingShow = true
        onRewindOpened()
    }
    // Added after the page's own, so they close first.
    AppBackHandler(enabled = milestonesPage != null) { milestonesPage = null }
    AppBackHandler(enabled = historyOpen) { historyOpen = false }

    fun playSongs(songs: List<Song>, index: Int) {
        playbackViewModel.play(songs, index, onFirstPlay = onNavigateToNowPlaying)
    }
    fun playStat(songs: List<SongStat>, stat: SongStat) = playSongs(songs.map { it.song }, songs.indexOf(stat))
    // Only library songs can be played.
    fun playListen(listen: Listen): (() -> Unit)? = allSongsById[listen.songId]?.let { song -> { playSongs(listOf(song), 0) } }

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
            // Shows the period on screen while the next loads; the sheet waits for it.
            val shared = if (currentTab == StatsTab.REWIND) shown?.second else allTime
            if (shared != null && shared.stats.listeningMs > 0) {
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_share_2,
                    contentDescription = stringResource(AppR.string.action_share),
                    onClick = {
                        when (currentTab) {
                            StatsTab.TRACKS -> listToShare = ListToShare(StatsList.SONGS, byMinutes = rankByMinutes)
                            StatsTab.ARTISTS -> listToShare = ListToShare(StatsList.ARTISTS, byMinutes = rankByMinutes)
                            StatsTab.ALBUMS -> listToShare = ListToShare(StatsList.ALBUMS, byMinutes = rankByMinutes)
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
        if (libraryState is LibraryUiState.Loading || allTime == null || loadedMilestones == null || loadedThisWeek == null) {
            // While the library loads, the app's own bar shows.
            if (libraryState !is LibraryUiState.Loading && !historyImporter.importing) LoadingBar()
            RecordLoading(Modifier.weight(1f))
        } else if (rewindPeriod == null) {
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

            val milestonesTitle = stringResource(AppR.string.stats_milestones_title)
            val allTimePeriod = stringResource(AppR.string.stats_all_time).uppercase(locale)
            val shownTitle = shownPeriod?.let { periodTitle(it) }.orEmpty()
            // Fades in where the loading counter was.
            val appear = remember { Animatable(0f) }
            LaunchedEffect(Unit) { appear.animateTo(1f, tween(260)) }
            // Numbered as composed, so arriving doesn't change it a frame later.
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
                                    listeningMs = allTime.stats.listeningMs,
                                    totalPlays = allTime.stats.songPlayCounts.values.sum(),
                                    uniqueSongs = allTime.stats.songPlayCounts.size,
                                    exploredSongs = allTime.computed.topSongs.count { it.playCount > 0 },
                                    librarySize = allSongsById.size,
                                    busiestMonth = null,
                                    firstListenAt = firstListenAt,
                                    streak = streakTile(allTime.insights, year = null),
                                    action = {
                                        if (allTime.stats.listeningMs >= MIN_REWIND_MS) {
                                            PillButton(
                                                text = stringResource(AppR.string.stats_all_time_rewind),
                                                onClick = {
                                                    recordFromRewind = false
                                                    playingShow = true
                                                },
                                                iconRes = R.drawable.lucide_ic_play
                                            )
                                        }
                                    }
                                )
                                Spacer(Modifier.height(16.dp))
                                MonthlyListeningChart(
                                    year = availableYears.first(),
                                    monthlyStats = monthlyStats,
                                    selected = null,
                                    onSelect = { month ->
                                        showRewind(RecordPeriod.InMonth(month))
                                        showTab(StatsTab.REWIND)
                                    },
                                    onShare = { listToShare = ListToShare(StatsList.MONTHS) }
                                )
                                Spacer(Modifier.height(32.dp))
                            }
                            if (thisWeek.isNotEmpty()) {
                                item { SectionHeader(stringResource(AppR.string.stats_this_week)) { listToShare = ListToShare(StatsList.WEEK) } }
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
                                onViewAllMostPlayed = {
                                    rankByMinutes = false
                                    showTab(StatsTab.TRACKS)
                                },
                                onOpenMilestones = { milestonesPage = MilestonesPageData(milestonesTitle, allTimePeriod, allTimeMilestones, allTimeTotals) },
                                onShareList = { listToShare = ListToShare(it) },
                                onSavePlaylist = null,
                                hourlyMs = allTime.insights.hourlyMs
                            )
                            // Last and folded, as it's the raw log.
                            val recent = allTime.computed.recentListens.take(5)
                            if (recent.isNotEmpty()) {
                                item(key = "recent") {
                                    RecentlyPlayedHeader(open = recentOpen) { recentOpen = !recentOpen }
                                }
                                if (recentOpen) {
                                    itemsIndexed(recent, key = { index, listen -> "recent:$index:${listen.at}" }) { _, listen ->
                                        StatTextRow(
                                            title = listen.title,
                                            detail = listen.artist,
                                            trailing = DateUtils.getRelativeTimeSpanString(listen.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                                            onClick = playListen(listen)
                                        )
                                    }
                                    item(key = "recent:all") {
                                        Text(
                                            stringResource(AppR.string.stats_see_all_history),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.padding(horizontal = 24.dp).tapScale { historyOpen = true }.padding(vertical = 12.dp)
                                        )
                                    }
                                }
                            }
                        }
                        StatsTab.TRACKS -> {
                            val songs = remember(allTime, rankByMinutes) { allTime.computed.topSongs.rankedBy(rankByMinutes, { it.playCount }) { it.listeningMs } }
                            TopTracksTab(songs, { playStat(songs, it) }, rankByMinutes, { RankSwitch(rankByMinutes) { rankByMinutes = it } }, listBottomPadding)
                        }
                        StatsTab.ARTISTS -> {
                            val artists = remember(allTime, rankByMinutes) { allTime.computed.topArtists.rankedBy(rankByMinutes, { it.playCount }) { it.listeningMs } }
                            TopArtistsTab(artists, onNavigateToArtist, rankByMinutes, { RankSwitch(rankByMinutes) { rankByMinutes = it } }, listBottomPadding)
                        }
                        StatsTab.ALBUMS -> {
                            val albums = remember(allTime, rankByMinutes) { allTime.computed.topAlbums.rankedBy(rankByMinutes, { it.playCount }) { it.listeningMs } }
                            TopAlbumsTab(albums, onNavigateToAlbum, rankByMinutes, { RankSwitch(rankByMinutes) { rankByMinutes = it } }, listBottomPadding)
                        }
                        StatsTab.REWIND -> LazyColumn(contentPadding = PaddingValues(bottom = listBottomPadding + 24.dp)) {
                            item {
                                // The choices follow the tap at once; the record follows once worked out.
                                RewindYears(
                                    years = availableYears,
                                    period = rewindPeriod,
                                    daysLabel = (rewindPeriod as? RecordPeriod.Days)?.let { daysLabel(it) },
                                    onSelect = ::showRewind,
                                    play = {
                                        if (showName != null && shown != null && shown.second.stats.listeningMs >= MIN_REWIND_MS) {
                                            val playLabel = stringResource(AppR.string.stats_play_rewind, showName)
                                            PillButton(
                                                text = rewindTitle(shown.first) ?: showName,
                                                onClick = {
                                                    recordFromRewind = true
                                                    playingShow = true
                                                },
                                                iconRes = R.drawable.lucide_ic_play,
                                                modifier = Modifier.padding(end = 12.dp).semantics { contentDescription = playLabel }
                                            )
                                        }
                                    }
                                )
                                // Days picked keep the months of the year they end in.
                                val pickedYear = rewindPeriod.year ?: (rewindPeriod as RecordPeriod.Days).to.year
                                Spacer(Modifier.height(4.dp))
                                MonthRow(
                                    year = pickedYear,
                                    months = remember(availableMonths, pickedYear) { availableMonths.filter { it.year == pickedYear }.sorted() },
                                    selected = (rewindPeriod as? RecordPeriod.InMonth)?.month,
                                    daysPicked = rewindPeriod is RecordPeriod.Days,
                                    onSelect = ::showRewind,
                                    onPickDays = { pickingDays = true }
                                )
                                Spacer(Modifier.height(16.dp))
                            }
                            if (shown == null || shownPeriod == null) {
                                item { RecordLoading() }
                            } else {
                                val record = shown.second
                                item {
                                    ListeningRecordReadout(
                                        month = shownMonth,
                                        year = year,
                                        isRewind = shownPeriod is RecordPeriod.Year,
                                        listeningMs = record.stats.listeningMs,
                                        totalPlays = record.stats.songPlayCounts.values.sum(),
                                        uniqueSongs = record.stats.songPlayCounts.size,
                                        exploredSongs = record.computed.topSongs.count { it.playCount > 0 },
                                        librarySize = allSongsById.size,
                                        busiestMonth = busiestMonth,
                                        firstListenAt = record.computed.recentListens.lastOrNull()?.at,
                                        streak = if (showName != null) streakTile(record.insights, year) else null,
                                        daysLabel = (shownPeriod as? RecordPeriod.Days)?.let { daysLabel(it) }
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    // Days can cross years, so they have no year chart.
                                    if (year != null) {
                                        MonthlyListeningChart(
                                            year = year,
                                            monthlyStats = monthlyStats,
                                            selected = shownMonth,
                                            onSelect = { month ->
                                                showRewind(if (month == shownMonth) RecordPeriod.Year(month.year) else RecordPeriod.InMonth(month))
                                            },
                                            // Only once the picked year is on screen, so another year never goes out under its name.
                                            onShare = { ready?.first?.takeIf { it == shownPeriod }?.let { listToShare = ListToShare(StatsList.MONTHS, rewind = it) } }
                                        )
                                        Spacer(Modifier.height(32.dp))
                                    }
                                }
                                val extras = rewindExtras?.takeIf { it.period == shownPeriod }
                                if (year != null) {
                                    extras?.lastYear?.takeIf { it.stats.listeningMs > 0 }?.let { lastYear ->
                                        item {
                                            SectionHeader(stringResource(AppR.string.stats_compared_with, year - 1))
                                            YearComparison(year, record, lastYear) { showRewind(RecordPeriod.Year(year - 1)) }
                                        }
                                    }
                                    if (shownPeriod is RecordPeriod.Year && (record.stats.listeningMs > 0 || record.stats.songPlayCounts.isNotEmpty())) {
                                        item {
                                            CompareWithFriend(record.yearNumbers(year), availableYears, friendYear, canSave = ready?.first == shownPeriod) { opened ->
                                                friendYear = opened
                                                showRewind(RecordPeriod.Year(opened.year))
                                            }
                                        }
                                    }
                                }
                                if (!extras?.newArtists.isNullOrEmpty()) {
                                    item {
                                        SectionHeader(stringResource(if (shownMonth != null) AppR.string.stats_new_this_month else AppR.string.stats_new_this_year))
                                        NewThisYear(extras.newArtists, onNavigateToArtist)
                                    }
                                }
                                val rewindMilestones = when (shownPeriod) {
                                    is RecordPeriod.Year -> yearMilestones + record.insights.artistMilestones
                                    is RecordPeriod.InMonth -> monthMilestones
                                    else -> emptyList()
                                }
                                val rewindTotals = if (shownPeriod is RecordPeriod.Year) {
                                    mapOf(
                                        MilestoneType.MINUTES_PLAYED to record.stats.listeningMs / 60_000,
                                        MilestoneType.SONGS_PLAYED to record.stats.songPlayCounts.values.sum().toLong()
                                    )
                                } else {
                                    null
                                }
                                val playlistName = rewindPlaylistName(shownPeriod, resources, locale)
                                statsSections(
                                    computed = record.computed.summary(),
                                    totalPlays = record.stats.songPlayCounts.values.sum(),
                                    milestones = rewindMilestones,
                                    milestoneTotals = rewindTotals,
                                    onNavigateToArtist = onNavigateToArtist,
                                    onNavigateToAlbum = onNavigateToAlbum,
                                    onPlayTrack = { playStat(record.computed.topSongs, it) },
                                    onViewAllMostPlayed = null,
                                    onOpenMilestones = {
                                        milestonesPage = MilestonesPageData(milestonesTitle, shownTitle.uppercase(locale), rewindMilestones, rewindTotals)
                                    },
                                    onShareList = { list -> ready?.first?.takeIf { it == shownPeriod }?.let { listToShare = ListToShare(list, rewind = it) } },
                                    onSavePlaylist = playlistName?.let { name ->
                                        {
                                            // Waits for the period picked, so the last one's songs aren't saved under its name.
                                            if (ready?.first == shownPeriod) {
                                                val songIds = record.rewindPlaylistSongIds()
                                                playlistViewModel.create(name) { playlist: Playlist ->
                                                    playlistViewModel.addSongs(playlist.id, songIds)
                                                    onNavigateToPlaylist(playlist.id)
                                                }
                                            }
                                        }
                                    },
                                    hourlyMs = record.insights.hourlyMs
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickingDays) {
        val zone = ZoneId.systemDefault()
        PickDaysDialog(
            first = firstListenAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: LocalDate.now(),
            current = rewindPeriod as? RecordPeriod.Days,
            around = rewindPeriod?.year?.let { minOf(LocalDate.of(it, 12, 1), LocalDate.now()) } ?: LocalDate.now(),
            onPick = { days ->
                pickingDays = false
                showRewind(days)
            },
            onDismiss = { pickingDays = false }
        )
    }

    val cards = remember(resources, locale) { RecordCards(resources, locale) }
    // So the last period's figures never go out under this one's name.
    val sharedRewind = ready
    val sharedWhole = if (recordFromRewind) sharedRewind else allTime?.let { RecordPeriod.AllTime to it }
    // Plays only if the loading period qualifies.
    val unplayable = playingShow && recordFromRewind && sharedWhole != null &&
        (sharedWhole.first !is RecordPeriod.Year && sharedWhole.first !is RecordPeriod.InMonth || sharedWhole.second.stats.listeningMs < MIN_REWIND_MS)
    LaunchedEffect(unplayable) { if (unplayable) playingShow = false }
    if ((showShareSheet || playingShow && !unplayable) && sharedWhole != null) {
        val (sharedPeriod, sharedRecord) = sharedWhole
        val header = cards.label(sharedPeriod, (sharedPeriod as? RecordPeriod.Days)?.let { daysLabel(it) })
        // A month or days have no months to show.
        val chartYear = when (sharedPeriod) {
            RecordPeriod.AllTime -> availableYears.firstOrNull()
            is RecordPeriod.Year -> sharedPeriod.year
            else -> null
        }
        // Can arrive after the sheet opens.
        val newArtists = rewindExtras?.takeIf { it.period == sharedPeriod }?.newArtists
        RecordCardSheet(
            title = rewindTitle(sharedPeriod) ?: stringResource(if (recordFromRewind) AppR.string.stats_share_rewind else AppR.string.stats_share_record),
            cardsFor = { cards.overview(header, sharedRecord, chartYear, monthlyStats, allSongsById, newArtists, sharedPeriod) },
            cardsKey = newArtists,
            rankable = false,
            initialByMinutes = false,
            playback = playbackViewModel,
            onDismiss = {
                showShareSheet = false
                playingShow = false
            },
            show = playingShow && !unplayable,
            wall = sharedRecord.computed.topAlbums.take(24).map { CardArt(song = it.artSong) },
            showTitle = rewindIntro(sharedPeriod) ?: header
        )
    }
    AnimatedVisibility(
        visible = milestonesPage != null,
        enter = slideInHorizontally { it / 3 } + fadeIn(),
        exit = slideOutHorizontally { it / 3 } + fadeOut(),
        modifier = modifier.fillMaxSize()
    ) {
        // Kept while it slides away.
        val page = remember { milestonesPage }
        (milestonesPage ?: page)?.let { MilestonesPage(it, onShare = { milestone -> milestoneToShare = milestone }, onBack = { milestonesPage = null }, listBottomPadding = listBottomPadding) }
    }
    AnimatedVisibility(
        visible = historyOpen && allTime != null,
        enter = slideInHorizontally { it / 3 } + fadeIn(),
        exit = slideOutHorizontally { it / 3 } + fadeOut(),
        modifier = modifier.fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            PageHeader(stringResource(AppR.string.stats_tab_history), onBack = { historyOpen = false })
            HistoryTab(allTime?.computed?.recentListens.orEmpty(), ::playListen, listBottomPadding)
        }
    }
    milestoneToShare?.let { milestone ->
        val label = milestone.artist ?: milestoneLabel(milestone.type)
        val reachedOn = stringResource(
            AppR.string.milestone_reached_on,
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
                .format(Instant.ofEpochMilli(milestone.reachedAtMs).atZone(ZoneId.systemDefault()))
        )
        val header = cards.label(
            if (currentTab == StatsTab.REWIND && shownPeriod is RecordPeriod.Year) shownPeriod else RecordPeriod.AllTime,
            null
        )
        val song = milestone.artist?.let { artist -> allTime?.computed?.topSongs?.firstOrNull { it.song.isBy(artist) }?.song }
        RecordCardSheet(
            title = stringResource(if (milestone.artist != null) AppR.string.stats_share_artist_milestone else AppR.string.stats_share_milestone),
            cardsFor = { listOf(cards.milestone(header, milestone, label, reachedOn, song)) },
            rankable = false,
            initialByMinutes = false,
            playback = playbackViewModel,
            onDismiss = { milestoneToShare = null }
        )
    }
    // Picking another period closes it.
    LaunchedEffect(rewindPeriod) { if (listToShare?.rewind.let { it != null && it != rewindPeriod }) listToShare = null }
    val sharing = listToShare
    val listSource = if (sharing?.rewind != null) sharedRewind?.takeIf { it.first == sharing.rewind } else allTime?.let { RecordPeriod.AllTime to it }
    if (sharing != null && listSource != null) {
        val (list, _, byMinutes) = sharing
        val (sharedPeriod, listRecord) = listSource
        val header = cards.label(sharedPeriod, (sharedPeriod as? RecordPeriod.Days)?.let { daysLabel(it) })
        val chartYear = sharedPeriod.year ?: availableYears.first()
        val weekOf = stringResource(
            AppR.string.stats_week_of,
            DateTimeFormatter.ofPattern("MMM d", locale).format(loadedThisWeek?.first ?: weekStart(locale))
        )
        RecordCardSheet(
            title = stringResource(
                when (list) {
                    StatsList.ARTISTS -> AppR.string.poster_top_artists
                    StatsList.SONGS -> AppR.string.poster_top_songs
                    StatsList.ALBUMS -> AppR.string.poster_top_albums
                    StatsList.MONTHS -> AppR.string.poster_top_songs_by_month
                    StatsList.WEEK -> AppR.string.poster_this_week
                }
            ),
            cardsFor = { minutes ->
                listOf(
                    when (list) {
                        StatsList.WEEK -> cards.week(weekOf, thisWeek)
                        // A song not in the library is named from a listen of it.
                        StatsList.MONTHS -> cards.months(
                            cards.label(RecordPeriod.Year(chartYear), null),
                            chartYear,
                            monthlyStats,
                            { id -> allSongsById[id]?.let { it.title to it.artist } ?: listens.firstOrNull { it.statsSongId == id }?.let { it.title to it.artist } },
                            allSongsById
                        )
                        else -> cards.list(header, listRecord, list, minutes)
                    }
                )
            },
            rankable = list == StatsList.SONGS || list == StatsList.ARTISTS || list == StatsList.ALBUMS,
            initialByMinutes = byMinutes,
            playback = playbackViewModel,
            onDismiss = { listToShare = null }
        )
    }
}
