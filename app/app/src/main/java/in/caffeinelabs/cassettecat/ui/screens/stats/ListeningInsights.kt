package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.TextButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.stats.FriendYear
import `in`.caffeinelabs.cassettecat.data.stats.friendYearFromJson
import `in`.caffeinelabs.cassettecat.data.stats.toJson
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.data.stats.MilestoneType
import `in`.caffeinelabs.cassettecat.data.stats.MonthlyStats
import `in`.caffeinelabs.cassettecat.ui.components.ArtistImage
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import java.io.File
import java.io.IOException
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import android.content.res.Resources
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/** Days in a row with some listening, from [first] to [last]. */
internal data class StreakRun(val first: LocalDate, val last: LocalDate) {
    val days: Int get() = ChronoUnit.DAYS.between(first, last).toInt() + 1
}

/** What a period's single listens show beyond its rankings: the hours they fall in, runs of days, artist milestones. */
internal class PeriodInsights(
    val hourlyMs: List<Long>,
    val runs: List<StreakRun>,
    val artistMilestones: List<Milestone>,
    val busiestDay: Pair<LocalDate, Long>? = null,
    /** The song played longest on [busiestDay], and over the longest run of days. */
    val busiestDaySong: String? = null,
    val longestRunSong: String? = null
) {
    val longestRun: StreakRun? get() = runs.maxByOrNull { it.days }
    val daysListened: Int get() = runs.sumOf { it.days }

    /** The run still going: one reaching today, or yesterday while today has no listening yet. */
    fun currentRun(today: LocalDate = LocalDate.now()): StreakRun? = runs.lastOrNull()?.takeIf { it.last >= today.minusDays(1) }
}

private val ARTIST_MILESTONES = setOf(100L, 250L, 500L, 1_000L, 2_500L, 5_000L)

internal fun periodInsights(listens: List<Listen>): PeriodInsights {
    // A month's total sent on from the computer has no time of its own, so it's left out.
    val single = listens.filter { it.plays == null }.sortedBy { it.at }
    val hourly = LongArray(24)
    val dailyMs = sortedMapOf<LocalDate, Long>()
    single.forEach { listen ->
        val time = Instant.ofEpochMilli(listen.at).atZone(ZoneId.systemDefault())
        hourly[time.hour] += listen.ms
        dailyMs.merge(time.toLocalDate(), listen.ms, Long::plus)
    }
    val days = dailyMs.keys
    val runs = mutableListOf<StreakRun>()
    for (day in days) {
        val last = runs.lastOrNull()
        if (last != null && last.last.plusDays(1) == day) runs[runs.lastIndex] = last.copy(last = day) else runs += StreakRun(day, day)
    }
    val artistPlays = HashMap<String, Long>()
    val artistMilestones = buildList {
        single.filter { it.counted }.forEach { listen ->
            listen.artist.splitArtists().forEach { artist ->
                val plays = (artistPlays[artist] ?: 0L) + 1
                artistPlays[artist] = plays
                if (plays in ARTIST_MILESTONES) add(Milestone(MilestoneType.SONGS_PLAYED, plays, listen.at, artist))
            }
        }
    }
    val busiestDay = dailyMs.maxByOrNull { it.value }?.toPair()
    fun topSongBetween(from: LocalDate, to: LocalDate): String? = single
        .filter { it.songId != null && Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDate() in from..to }
        .groupBy { it.songId }
        .maxByOrNull { (_, listens) -> listens.sumOf { it.ms } }?.key
    val longest = runs.maxByOrNull { it.days }
    return PeriodInsights(
        hourly.toList(),
        runs,
        artistMilestones,
        busiestDay,
        busiestDay?.let { topSongBetween(it.first, it.first) },
        longest?.let { topSongBetween(it.first, it.last) }
    )
}

internal fun weekStart(locale: Locale, today: LocalDate = LocalDate.now()): LocalDate =
    today.with(TemporalAdjusters.previousOrSame(WeekFields.of(locale).firstDayOfWeek))

// Below an hour there are too few songs for a Rewind's cards to say much.
internal const val MIN_REWIND_MS = 60 * 60_000L

/**
 * The Rewind offered on [today]: the year just gone from New Year's Eve to the end of January, otherwise the month just
 * gone from the 2nd to the 15th, so its last day's listening is in.
 */
internal fun dueRewind(today: LocalDate): RecordPeriod? = when {
    today.monthValue == 12 && today.dayOfMonth == 31 -> RecordPeriod.Year(today.year)
    today.monthValue == 1 -> RecordPeriod.Year(today.year - 1)
    today.dayOfMonth in 2..15 -> RecordPeriod.InMonth(YearMonth.from(today).minusMonths(1))
    else -> null
}

internal fun rewindPlaylistName(period: RecordPeriod, resources: Resources, locale: Locale): String? = when (period) {
    is RecordPeriod.Year -> resources.getString(AppR.string.stats_rewind_title, period.year)
    is RecordPeriod.InMonth -> resources.getString(
        AppR.string.stats_playlist_title,
        period.month.month.getDisplayName(TextStyle.FULL, locale),
        period.month.year
    )
    else -> null
}

internal fun RecordPeriod.monthSpan(): Pair<YearMonth, YearMonth>? = when (this) {
    is RecordPeriod.Year -> YearMonth.of(year, 1) to YearMonth.of(year + 1, 1)
    is RecordPeriod.InMonth -> month to month.plusMonths(1)
    else -> null
}

@Composable
internal fun rewindTitle(period: RecordPeriod): String? {
    val locale = LocalLocale.current.platformLocale
    return when (period) {
        is RecordPeriod.Year -> stringResource(AppR.string.rewind_short_title, period.year % 100)
        is RecordPeriod.InMonth -> stringResource(
            AppR.string.rewind_month_short_title,
            period.month.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale),
            period.month.year % 100
        )
        else -> null
    }
}

@Composable
internal fun rewindIntro(period: RecordPeriod): String? {
    val locale = LocalLocale.current.platformLocale
    return when (period) {
        is RecordPeriod.Year -> stringResource(AppR.string.rewind_intro_title, period.year.toString())
        is RecordPeriod.InMonth -> stringResource(AppR.string.rewind_intro_title, period.month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale))
        RecordPeriod.AllTime -> stringResource(AppR.string.rewind_intro_all_time)
        else -> null
    }
}

@Composable
internal fun RewindShow(period: RecordPeriod, songsById: Map<String, Song>, playback: PlaybackViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    val repository = remember { ListeningStatsRepository(context) }
    val monthlyStats by repository.monthlyStats.collectAsStateWithLifecycle(initialValue = null)
    val listens by repository.listens.collectAsStateWithLifecycle(initialValue = null)
    val loaded by produceState<Pair<PeriodRecord, List<NewArtist>>?>(null, monthlyStats, listens, songsById) {
        val stats = monthlyStats ?: return@produceState
        val all = listens ?: return@produceState
        val months = period.monthSpan() ?: return@produceState
        value = withContext(Dispatchers.Default) {
            recordFor(period, stats, all, songsById) to newArtistsIn(months.first, months.second, all, stats, songsById)
        }
    }
    val (record, newArtists) = loaded ?: return
    val cards = remember(resources, locale) { RecordCards(resources, locale) }
    val label = cards.label(period, null)
    RecordCardSheet(
        title = rewindTitle(period) ?: label,
        cardsFor = { cards.overview(label, record, (period as? RecordPeriod.Year)?.year, monthlyStats.orEmpty(), songsById, newArtists, period) },
        cardsKey = record to newArtists,
        rankable = false,
        initialByMinutes = false,
        playback = playback,
        onDismiss = onDismiss,
        show = true,
        wall = record.computed.topAlbums.take(24).map { CardArt(song = it.artSong) },
        showTitle = rewindIntro(period) ?: label
    )
}

internal fun PeriodRecord.rewindPlaylistSongIds(): List<String> = computed.topSongs.filter { it.playCount > 0 }.take(25).map { it.song.id }

internal class NewArtist(val artist: String, val firstListenAt: Long, val plays: Int)

/**
 * What a year or a month of Rewind adds next to its own record: the artists first heard in it, and for a year the one
 * before, to compare with.
 */
internal class RewindExtras(val period: RecordPeriod, val newArtists: List<NewArtist>, val lastYear: PeriodRecord?)

/**
 * Artists first played in the months [from] up to [until], most played first. Artists of songs in months kept only as
 * totals, from before the listening log, count as heard before.
 */
internal fun newArtistsIn(
    from: YearMonth,
    until: YearMonth,
    listens: List<Listen>,
    monthlyStats: Map<String, MonthlyStats>,
    songsById: Map<String, Song>
): List<NewArtist> {
    val zone = ZoneId.systemDefault()
    val start = from.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val end = until.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val heardBefore = HashSet<String>()
    monthlyStats.filterKeys { it < from.toString() }.values.forEach { month ->
        month.songPlayCounts.keys.forEach { id -> songsById[id]?.let { heardBefore += it.artist.splitArtists() } }
    }
    // A skip isn't hearing an artist; a month's kept total is, as it only counts plays.
    listens.filter { it.counted && it.at < start }.forEach { heardBefore += it.artist.splitArtists() }
    return listens.filter { it.counted && it.plays == null && it.at in start until end }
        .flatMap { listen -> listen.artist.splitArtists().map { it to listen.at } }
        .filter { (artist, _) -> artist !in heardBefore }
        .groupBy({ it.first }, { it.second })
        .map { (artist, times) -> NewArtist(artist, times.min(), times.size) }
        .sortedByDescending { it.plays }
}

/**
 * The record's streak tile: the run of days going now with the longest beside it, or for a [year], its longest run and
 * how many of its days had music. None until there is a listen.
 */
@Composable
internal fun streakTile(insights: PeriodInsights, year: Int?): RecordTileData? {
    val longest = insights.longestRun ?: return null
    val locale = LocalLocale.current.platformLocale
    return if (year == null) {
        val current = insights.currentRun()?.days ?: 0
        RecordTileData(
            stringResource(AppR.string.stats_streak_current).uppercase(locale), "",
            pluralStringResource(AppR.plurals.stats_streak_longest_detail, longest.days, longest.days),
            R.drawable.lucide_ic_flame,
            counter = current.toLong()
        )
    } else {
        RecordTileData(
            stringResource(AppR.string.stats_streak_longest).uppercase(locale), "",
            pluralStringResource(AppR.plurals.stats_days_listened_detail, insights.daysListened, insights.daysListened),
            R.drawable.lucide_ic_flame,
            counter = longest.days.toLong()
        )
    }
}

/** Listening time by hour of the day, with the busiest hour named and lit. */
/** The hour listened in most, as the locale writes an hour, or null with no listening at all. */
internal fun peakHourText(hourlyMs: List<Long>, locale: java.util.Locale): String? {
    if (hourlyMs.none { it > 0 }) return null
    val hours = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "j"), locale)
    return hours.format(LocalTime.of(hourlyMs.indexOf(hourlyMs.max()), 0))
}

@Composable
internal fun ListeningClock(hourlyMs: List<Long>) {
    val locale = LocalLocale.current.platformLocale
    val hours = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "j"), locale)
    val peak = hourlyMs.indexOf(hourlyMs.max())
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        Text(
            stringResource(AppR.string.stats_listening_peak, peakHourText(hourlyMs, locale).orEmpty()),
            style = MaterialTheme.typography.bodyLarge
        )
        Spacer(Modifier.height(12.dp))
        LevelBars(
            values = hourlyMs,
            modifier = Modifier.fillMaxWidth().height(96.dp),
            spacing = 3.dp,
            litColor = { if (it == peak) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f) }
        )
        Spacer(Modifier.height(6.dp))
        Row {
            listOf(0, 6, 12, 18).forEach { hour ->
                Text(
                    hours.format(LocalTime.of(hour, 0)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** Offered once on New Year's Eve, when the app opens: the year's Rewind, ready to play through. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RewindReadySheet(year: Int, onOpen: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)
        ) {
            Image(painter = painterResource(AppR.drawable.cat_black_cassette), contentDescription = null, modifier = Modifier.size(112.dp))
            Spacer(Modifier.height(16.dp))
            Text(stringResource(AppR.string.rewind_ready_title, year), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(AppR.string.rewind_ready_detail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = hapticClick(onOpen), modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(AppR.string.rewind_ready_open))
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(AppR.string.action_later))
            }
        }
    }
}

/** This year beside the one before, as meters for time, plays and the longest run of days, and each year's top artist. */
@Composable
internal fun YearComparison(year: Int, thisYear: PeriodRecord, lastYear: PeriodRecord, onOpenLastYear: () -> Unit) {
    ComparisonMeters(thisYear.yearNumbers(year), lastYear.yearNumbers(year - 1), "$year", "${year - 1}")
    Spacer(Modifier.height(8.dp))
    ViewAllRow(stringResource(AppR.string.stats_view_year, year - 1), onClick = onOpenLastYear)
    Spacer(Modifier.height(16.dp))
}

internal fun PeriodRecord.yearNumbers(year: Int) = FriendYear(
    year = year,
    listenedMs = stats.listeningMs,
    plays = stats.songPlayCounts.values.sum().toLong(),
    longestStreak = (insights.longestRun?.days ?: 0).toLong(),
    topArtists = computed.topArtists.take(5).map { it.artist }
)

/** Two years side by side, the first in the accent: this year and last, or this person's and a friend's. */
@Composable
internal fun ComparisonMeters(mine: FriendYear, theirs: FriendYear, myLabel: String, theirLabel: String) {
    val numbers = NumberFormat.getIntegerInstance(LocalLocale.current.platformLocale)
    val minutes = mine.listenedMs / 60_000 to theirs.listenedMs / 60_000
    val plays = mine.plays to theirs.plays
    val days = mine.longestStreak to theirs.longestStreak
    val labels = myLabel to theirLabel
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        CompareMeters(stringResource(AppR.string.milestone_listening_time), labels, minutes, formatListeningTime(minutes.first), formatListeningTime(minutes.second))
        CompareMeters(stringResource(AppR.string.stats_plays_label), labels, plays, numbers.format(plays.first), numbers.format(plays.second))
        CompareMeters(
            stringResource(AppR.string.stats_streak_longest), labels, days,
            pluralStringResource(AppR.plurals.stats_days, days.first.toInt(), days.first.toInt()),
            pluralStringResource(AppR.plurals.stats_days, days.second.toInt(), days.second.toInt())
        )
        Spacer(Modifier.height(12.dp))
        Text(stringResource(AppR.string.stats_top_artist), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TopArtistOf(myLabel, mine.topArtists.firstOrNull(), current = true, modifier = Modifier.weight(1f))
            TopArtistOf(theirLabel, theirs.topArtists.firstOrNull(), current = false, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Saves this year to send to a friend, and opens theirs to show beside it. Their year is kept only while the app is
 * open: it's someone else's listening, so it never goes into this person's record.
 */
@Composable
internal fun CompareWithFriend(mine: FriendYear, yearsWithListening: List<Int>, friend: FriendYear?, canSave: Boolean, onOpen: (FriendYear) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    // Cleared on another year, so a note pointing to a year doesn't stay once it's shown.
    var message by remember(mine.year) { mutableStateOf<String?>(null) }
    var latestOpen by remember { mutableIntStateOf(0) }
    val openYear = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val request = ++latestOpen
        scope.launch {
            val opened = withContext(Dispatchers.IO) { readSmallText(context, uri)?.let(::friendYearFromJson) }
            // A file picked earlier that took longer to read doesn't replace the one picked last.
            if (request != latestOpen) return@launch
            message = when {
                opened == null -> resources.getString(AppR.string.stats_friend_file_invalid)
                opened.year !in yearsWithListening -> resources.getString(AppR.string.stats_friend_year_no_listening, opened.year)
                // Kept, but shown only beside that year, so the person is told where to find it.
                opened.year != mine.year -> resources.getString(AppR.string.stats_friend_other_year, opened.year)
                else -> null
            }
            if (opened != null && opened.year in yearsWithListening) onOpen(opened)
        }
    }
    if (friend != null && friend.year == mine.year) {
        SectionHeader(stringResource(AppR.string.stats_you_and_a_friend))
        Text(
            stringResource(AppR.string.stats_your_year_beside_theirs, mine.year),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        ComparisonMeters(mine, friend, stringResource(AppR.string.stats_you), stringResource(AppR.string.stats_friend))
        Spacer(Modifier.height(16.dp))
    }
    SectionHeader(stringResource(AppR.string.stats_compare_with_friend))
    // Waits for the year picked, so another year is never saved under its name.
    ViewAllRow(stringResource(AppR.string.stats_save_my_year), enabled = canSave) {
        scope.launch {
            message = try {
                shareYear(context, mine)
                null
            } catch (_: IOException) {
                resources.getString(AppR.string.stats_save_year_failed)
            }
        }
    }
    ViewAllRow(stringResource(AppR.string.stats_open_friend_year)) {
        openYear.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
    }
    message?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp)
        )
    }
    Spacer(Modifier.height(24.dp))
}

private suspend fun shareYear(context: Context, year: FriendYear) {
    val file = withContext(Dispatchers.IO) {
        File(context.cacheDir, "cassettecat-year-${year.year}.json").apply { writeText(year.toJson()) }
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/json"
        putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(AppR.string.stats_save_my_year)))
}

// A year file is a few hundred bytes, so a file far bigger than that is the wrong one and isn't read in full.
private fun readSmallText(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { input ->
        // One byte past the limit, to tell a file that ends there from one that goes on.
        val bytes = ByteArray(64 * 1024 + 1)
        var read = 0
        while (read < bytes.size) {
            val count = input.read(bytes, read, bytes.size - read)
            if (count < 0) break
            read += count
        }
        if (read == bytes.size) null else String(bytes, 0, read, Charsets.UTF_8)
    }
}.getOrNull()

@Composable
private fun CompareMeters(label: String, labels: Pair<String, String>, values: Pair<Long, Long>, current: String, previous: String) {
    val (now, before) = values
    val most = maxOf(now, before, 1L).toFloat()
    // In doubles, as a friend's file can hold totals big enough to overflow when multiplied.
    val change = if (before > 0) ((now - before).toDouble() * 100 / before).toLong() else null
    Column(modifier = Modifier.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            change?.let {
                Text(
                    if (it >= 0) "+$it%" else "\u2212${-it}%",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = if (it >= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        MeterLine(labels.first, now / most, current, current = true)
        Spacer(Modifier.height(6.dp))
        MeterLine(labels.second, before / most, previous, current = false)
    }
}

@Composable
private fun MeterLine(label: String, progress: Float, value: String, current: Boolean) {
    val color = if (current) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
            color = color,
            maxLines = 1,
            modifier = Modifier.width(56.dp)
        )
        Box(modifier = Modifier.weight(1f)) {
            LevelMeter(progress, segments = 16, color = if (current) color else color.copy(alpha = 0.6f))
        }
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
            color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.End,
            modifier = Modifier.width(96.dp)
        )
    }
}

@Composable
private fun TopArtistOf(label: String, artist: String?, current: Boolean, modifier: Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(10.dp)
    ) {
        if (artist != null) ArtistImage(artist = artist, modifier = Modifier.size(40.dp).clip(CircleShape))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                color = if (current) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(artist ?: "\u2013", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The artists first heard this year, most played first, with the day each was first played. */
@Composable
internal fun NewThisYear(artists: List<NewArtist>, onOpen: (String) -> Unit) {
    val dates = DateTimeFormatter.ofPattern("MMM d", LocalLocale.current.platformLocale)
    Text(
        pluralStringResource(AppR.plurals.stats_new_artists_count, artists.size, artists.size),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp)
    )
    Spacer(Modifier.height(4.dp))
    artists.take(5).forEachIndexed { index, artist ->
        StatRankRow(
            rank = index + 1,
            title = artist.artist,
            detail = stringResource(
                AppR.string.stats_first_played,
                dates.format(Instant.ofEpochMilli(artist.firstListenAt).atZone(ZoneId.systemDefault()))
            ),
            playCount = artist.plays,
            onClick = { onOpen(artist.artist) },
            art = { ArtistImage(artist = artist.artist, modifier = it) },
            artShape = CircleShape
        )
    }
    Spacer(Modifier.height(24.dp))
}
