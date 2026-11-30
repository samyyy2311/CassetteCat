package `in`.caffeinelabs.cassettecat.ui.screens.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.data.stats.MilestoneType
import `in`.caffeinelabs.cassettecat.data.stats.MonthlyStats
import `in`.caffeinelabs.cassettecat.ui.components.ArtistImage
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.Year
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/** Days in a row with some listening, from [first] to [last]. */
internal data class StreakRun(val first: LocalDate, val last: LocalDate) {
    val days: Int get() = ChronoUnit.DAYS.between(first, last).toInt() + 1
}

/** What a period's single listens show beyond its rankings: the hours they fall in, runs of days, artist milestones. */
internal class PeriodInsights(val hourlyMs: List<Long>, val runs: List<StreakRun>, val artistMilestones: List<Milestone>) {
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
    val days = sortedSetOf<LocalDate>()
    single.forEach { listen ->
        val time = Instant.ofEpochMilli(listen.at).atZone(ZoneId.systemDefault())
        hourly[time.hour] += listen.ms
        days += time.toLocalDate()
    }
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
    return PeriodInsights(hourly.toList(), runs, artistMilestones)
}

internal fun weekStart(locale: Locale, today: LocalDate = LocalDate.now()): LocalDate =
    today.with(TemporalAdjusters.previousOrSame(WeekFields.of(locale).firstDayOfWeek))

internal class NewArtist(val artist: String, val firstListenAt: Long, val plays: Int)

/** What a year adds next to its own record: the artists first heard in it and the year before, to compare with. */
internal class YearExtras(val year: Int, val newArtists: List<NewArtist>, val lastYear: PeriodRecord?)

/**
 * Artists first played in [year], most played first. Artists of songs in months kept only as totals, from before the
 * listening log, count as heard before.
 */
internal fun newArtistsIn(year: Int, listens: List<Listen>, monthlyStats: Map<String, MonthlyStats>, songsById: Map<String, Song>): List<NewArtist> {
    val zone = ZoneId.systemDefault()
    val start = LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
    val end = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
    val heardBefore = HashSet<String>()
    monthlyStats.filterKeys { it < "$year" }.values.forEach { month ->
        month.songPlayCounts.keys.forEach { id -> songsById[id]?.let { heardBefore += it.artist.splitArtists() } }
    }
    listens.filter { it.at < start }.forEach { heardBefore += it.artist.splitArtists() }
    return listens.filter { it.counted && it.at in start until end }
        .flatMap { listen -> listen.artist.splitArtists().map { it to listen.at } }
        .filter { (artist, _) -> artist !in heardBefore }
        .groupBy({ it.first }, { it.second })
        .map { (artist, times) -> NewArtist(artist, times.min(), times.size) }
        .sortedByDescending { it.plays }
}

/**
 * The run of days going now and the longest one, or for a [year], its longest run and how many of its days had music.
 * Nothing shows until there is a listen.
 */
@Composable
internal fun StreakTiles(insights: PeriodInsights, year: Int?) {
    val longest = insights.longestRun ?: return
    val locale = LocalLocale.current.platformLocale
    val dates = DateTimeFormatter.ofPattern("MMM d", locale)
    val longestTile = RecordTileData(
        stringResource(AppR.string.stats_streak_longest).uppercase(locale), "",
        stringResource(AppR.string.stats_date_range, dates.format(longest.first), dates.format(longest.last)),
        R.drawable.lucide_ic_flame,
        counter = longest.days.toLong()
    )
    val otherTile = if (year == null) {
        val current = insights.currentRun()
        RecordTileData(
            stringResource(AppR.string.stats_streak_current).uppercase(locale), "",
            if (current == null) stringResource(AppR.string.stats_streak_start) else stringResource(AppR.string.stats_streak_since, dates.format(current.first)),
            R.drawable.lucide_ic_calendar_check,
            counter = (current?.days ?: 0).toLong()
        )
    } else {
        val today = LocalDate.now()
        val daysSoFar = if (year == today.year) today.dayOfYear else Year.of(year).length()
        RecordTileData(
            stringResource(AppR.string.stats_days_listened).uppercase(locale), "",
            stringResource(AppR.string.stats_days_out_of, daysSoFar),
            R.drawable.lucide_ic_calendar_days,
            counter = insights.daysListened.toLong()
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RecordTile(if (year == null) otherTile else longestTile, Modifier.weight(1f).fillMaxHeight())
        RecordTile(if (year == null) longestTile else otherTile, Modifier.weight(1f).fillMaxHeight())
    }
}

/** Listening time by hour of the day, with the busiest hour named and lit. */
@Composable
internal fun ListeningClock(hourlyMs: List<Long>) {
    val locale = LocalLocale.current.platformLocale
    val hours = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "j"), locale)
    val peak = hourlyMs.indexOf(hourlyMs.max())
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        Text(
            stringResource(AppR.string.stats_listening_peak, hours.format(LocalTime.of(peak, 0))),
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

/** Offered once a year is over, or in its December: the whole year on one card. */
@Composable
internal fun YearCardPrompt(year: Int, onShare: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .tapScale(onShare)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(AppR.string.stats_year_card_title, year), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(AppR.string.stats_year_card_detail),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(painter = painterResource(R.drawable.lucide_ic_share_2), contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
    }
    Spacer(Modifier.height(24.dp))
}

internal fun isYearOver(year: Int, today: LocalDate = LocalDate.now()) = year < today.year || today.month == Month.DECEMBER

/** This year next to the one before: time, plays, top artist and longest run of days. */
@Composable
internal fun YearComparison(year: Int, thisYear: PeriodRecord, lastYear: PeriodRecord) {
    val numbers = NumberFormat.getIntegerInstance(LocalLocale.current.platformLocale)
    fun change(now: Long, before: Long) = if (before <= 0) null else ((now - before) * 100 / before).let { if (it >= 0) "+$it%" else "−${-it}%" }
    val minutes = thisYear.stats.listeningMs / 60_000 to lastYear.stats.listeningMs / 60_000
    val plays = thisYear.stats.songPlayCounts.values.sum().toLong() to lastYear.stats.songPlayCounts.values.sum().toLong()
    val days = (thisYear.insights.longestRun?.days ?: 0) to (lastYear.insights.longestRun?.days ?: 0)
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        CompareRow("", "$year", "${year - 1}", heading = true)
        CompareRow(
            stringResource(AppR.string.milestone_listening_time),
            formatListeningTime(minutes.first), formatListeningTime(minutes.second), change(minutes.first, minutes.second)
        )
        CompareRow(stringResource(AppR.string.stats_plays_label), numbers.format(plays.first), numbers.format(plays.second), change(plays.first, plays.second))
        CompareRow(
            stringResource(AppR.string.stats_top_artist),
            thisYear.computed.topArtists.firstOrNull()?.artist ?: "–",
            lastYear.computed.topArtists.firstOrNull()?.artist ?: "–"
        )
        CompareRow(
            stringResource(AppR.string.stats_streak_longest),
            pluralStringResource(AppR.plurals.stats_days, days.first, days.first),
            pluralStringResource(AppR.plurals.stats_days, days.second, days.second)
        )
    }
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun CompareRow(label: String, current: String, previous: String, change: String? = null, heading: Boolean = false) {
    val valueStyle = if (heading) MaterialTheme.typography.labelMedium.copy(fontFamily = IbmPlexMonoFontFamily) else MaterialTheme.typography.bodyLarge
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.1f).padding(end = 8.dp)
        )
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                current,
                style = valueStyle,
                color = if (heading) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            change?.let {
                Text(it, style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily), color = MaterialTheme.colorScheme.tertiary)
            }
        }
        Text(
            previous,
            style = valueStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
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
