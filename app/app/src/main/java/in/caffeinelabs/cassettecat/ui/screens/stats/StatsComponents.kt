package `in`.caffeinelabs.cassettecat.ui.screens.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.data.stats.MilestoneType
import `in`.caffeinelabs.cassettecat.data.stats.MILESTONE_THRESHOLDS
import java.text.NumberFormat
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import `in`.caffeinelabs.cassettecat.ui.theme.SpaceGroteskFontFamily
import androidx.compose.ui.platform.LocalLocale
import java.time.Instant
import java.time.ZoneId
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

internal fun formatListeningTime(minutes: Long): String = when {
    minutes >= 60 -> "%02dH %02dM".format(Locale.US, minutes / 60, minutes % 60)
    else -> "%02d MIN".format(Locale.US, minutes)
}

@Composable
internal fun formatRecordedMinutes(listeningMs: Long): String? = when {
    listeningMs < 1_000L -> null
    listeningMs < 60_000L -> stringResource(AppR.string.stats_under_a_minute)
    else -> stringResource(AppR.string.stats_minutes, listeningMs / 60_000)
}

internal fun isSameMonth(epochMs: Long, month: YearMonth): Boolean =
    YearMonth.from(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())) == month

@Composable
internal fun SectionHeader(title: String, onShare: (() -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp)
        )
        if (onShare != null) {
            PressDepthIconButton(
                iconRes = R.drawable.lucide_ic_share_2,
                contentDescription = stringResource(AppR.string.action_share),
                onClick = onShare
            )
        }
    }
}

/** The lists of the record that can be shared one by one. */
internal enum class StatsList { ARTISTS, SONGS, ALBUMS, MONTHS, WEEK }

@Composable
internal fun YearSelector(years: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        Text(
            "YEAR",
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(years) { year ->
                val isSelected = year == selected
                Text(
                    year.toString(),
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .then(
                            if (isSelected) Modifier.border(1.dp, MaterialTheme.colorScheme.tertiary, RoundedCornerShape(6.dp))
                            else Modifier
                        )
                        .tapScale { onSelect(year) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
internal fun MonthTabs(
    months: List<YearMonth>,
    selected: YearMonth?,
    isRewindSelected: Boolean,
    onSelectMonth: (YearMonth) -> Unit,
    onSelectRewind: () -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (months.size > 1) {
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.tapScale(onSelectRewind)
                ) {
                    Text(
                        "REWIND",
                        style = if (isRewindSelected) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                        color = if (isRewindSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(24.dp)
                            .height(2.dp)
                            .background(
                                if (isRewindSelected) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.outlineVariant
                            )
                    )
                }
            }
        }
        items(months.sorted()) { month ->
            val isSelected = !isRewindSelected && month == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.tapScale { onSelectMonth(month) }
            ) {
                Text(
                    month.month.getDisplayName(TextStyle.SHORT, Locale.US).uppercase(Locale.US),
                    style = if (isSelected) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .width(20.dp)
                        .height(2.dp)
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.outlineVariant
                        )
                )
            }
        }
    }
}

@Composable
internal fun ListeningRecordReadout(
    month: YearMonth?,
    year: Int?,
    isRewind: Boolean,
    listeningMinutes: Long,
    totalPlays: Int,
    uniqueSongs: Int,
    exploredSongs: Int,
    librarySize: Int,
    busiestMonth: YearMonth?,
    firstListenAt: Long?,
    streak: RecordTileData?
) {
    val locale = LocalLocale.current.platformLocale
    // No year is the whole record, as on the computer's Overview.
    val subtitle = when {
        year == null -> stringResource(AppR.string.stats_recorded_all_time)
        isRewind -> stringResource(AppR.string.stats_recorded_rewind, year)
        else -> stringResource(
            AppR.string.stats_recorded_month,
            month?.month?.getDisplayName(TextStyle.SHORT, locale)?.uppercase(locale) ?: "",
            year
        )
    }
    val description = when {
        listeningMinutes == 0L -> stringResource(AppR.string.stats_time_none)
        year == null -> stringResource(AppR.string.stats_time_total)
        isRewind -> stringResource(AppR.string.stats_time_year, year)
        else -> stringResource(AppR.string.stats_time_month)
    }

    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        Text(
            subtitle,
            style = MaterialTheme.typography.labelLarge.copy(
                fontFamily = IbmPlexMonoFontFamily,
                lineHeight = 24.sp
            ),
            color = MaterialTheme.colorScheme.tertiary
        )
        Spacer(Modifier.height(10.dp))
        val spoken = formatListeningTime(listeningMinutes)
        var inMinutes by rememberSaveable { mutableStateOf(false) }
        val switchLabel = stringResource(if (inMinutes) AppR.string.stats_show_hours else AppR.string.stats_show_minutes)
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .padding(vertical = 4.dp)
                .tapScale { inMinutes = !inMinutes }
                .clearAndSetSemantics {
                    contentDescription = spoken
                    onClick(switchLabel) { inMinutes = !inMinutes; true }
                }
        ) {
            if (inMinutes) {
                TapeCounter(listeningMinutes, lit = false, padTo = 2, large = true)
                CounterUnit("MIN")
            } else {
                TapeCounter(listeningMinutes / 60, lit = false, padTo = 2, large = true)
                CounterUnit("H")
                TapeCounter(listeningMinutes % 60, lit = false, padTo = 2, large = true)
                CounterUnit("M")
            }
        }
        Spacer(Modifier.height(6.dp))
        val dates = DateTimeFormatter.ofPattern("MMM d", locale)
        val marker = busiestMonth?.let {
            stringResource(AppR.string.stats_busiest_in, it.month.getDisplayName(TextStyle.SHORT, locale).uppercase(locale))
        } ?: firstListenAt?.let {
            stringResource(AppR.string.stats_since_date, dates.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())).uppercase(locale))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                description,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            marker?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        val numbers = NumberFormat.getIntegerInstance(locale)
        // Only songs in the library count as explored, so it never passes the whole library.
        val explored = if (librarySize > 0) exploredSongs * 100 / librarySize else 0
        val replayDepth = if (uniqueSongs > 0) totalPlays.toFloat() / uniqueSongs else 0f
        val tiles = listOfNotNull(
            RecordTileData(
                stringResource(AppR.string.poster_plays), numbers.format(totalPlays),
                pluralStringResource(AppR.plurals.library_songs, uniqueSongs, uniqueSongs), R.drawable.lucide_ic_play,
                counter = totalPlays.toLong()
            ),
            RecordTileData(
                stringResource(AppR.string.stats_library_explored),
                "$explored%",
                pluralStringResource(AppR.plurals.stats_library_explored_detail, librarySize, numbers.format(exploredSongs), numbers.format(librarySize)),
                R.drawable.lucide_ic_compass,
                progress = explored / 100f
            ),
            RecordTileData(
                stringResource(AppR.string.stats_replay_depth),
                String.format(locale, "%.1f", replayDepth),
                stringResource(AppR.string.stats_replay_depth_detail),
                R.drawable.lucide_ic_repeat
            ),
            streak
        )
        tiles.chunked(2).forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 12.dp)
            ) {
                row.forEach { RecordTile(it, Modifier.weight(1f).fillMaxHeight()) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

internal class RecordTileData(
    val label: String,
    val value: String,
    val detail: String?,
    val iconRes: Int,
    val progress: Float? = null,
    val counter: Long? = null
)

@Composable
private fun CounterUnit(unit: String) {
    Text(
        unit,
        style = MaterialTheme.typography.titleMedium.copy(fontFamily = IbmPlexMonoFontFamily),
        color = MaterialTheme.colorScheme.tertiary,
        modifier = Modifier.padding(start = 6.dp, end = 10.dp, bottom = 4.dp)
    )
}

@Composable
internal fun RecordTile(tile: RecordTileData, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                tile.label,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                painter = painterResource(tile.iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        if (tile.counter != null) {
            TapeCounter(tile.counter, lit = false, padTo = 4)
        } else {
            Text(tile.value, style = MaterialTheme.typography.titleLarge.copy(fontFamily = IbmPlexMonoFontFamily))
        }
        tile.progress?.let { progress ->
            Spacer(Modifier.height(8.dp))
            LevelMeter(progress, segments = 10)
        }
        Spacer(Modifier.height(6.dp))
        tile.detail?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun RankedCard(
    rank: Int,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    art: @Composable (Modifier) -> Unit,
    width: Dp = 150.dp
) {
    Column(modifier = Modifier.width(width).tapScale(onClick)) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))) {
            art(Modifier.fillMaxSize())
            Text(
                "$rank",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = SpaceGroteskFontFamily,
                    shadow = androidx.compose.ui.graphics.Shadow(
                        color = Color.Black.copy(alpha = 0.75f),
                        offset = androidx.compose.ui.geometry.Offset(2f, 2f),
                        blurRadius = 8f
                    )
                ),
                color = Color.White,
                modifier = Modifier.padding(start = 10.dp, top = 6.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        subtitle?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun StatSongRow(rank: Int, song: Song, count: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().tapScale(onClick).padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "$rank",
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(28.dp)
        )
        Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp))) {
            AlbumArt(song = song, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            pluralStringResource(AppR.plurals.stats_plays, count, count),
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun StatTextRow(title: String, detail: String?, trailing: String?, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.tapScale(onClick) else Modifier)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            detail?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.let {
            Spacer(Modifier.width(12.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private const val COUNTER_DIGITS = 5
private const val METER_SEGMENTS = 20

// A number as a cassette deck's tape counter: a window per digit, with the leading zeros dimmed.
@Composable
internal fun TapeCounter(value: Long, lit: Boolean, padTo: Int = COUNTER_DIGITS, large: Boolean = false) {
    val digits = value.toString().padStart(padTo, '0')
    val firstSignificant = digits.indexOfFirst { it != '0' }.takeIf { it >= 0 } ?: (digits.length - 1)
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        digits.forEachIndexed { index, digit ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(width = if (large) 38.dp else 20.dp, height = if (large) 54.dp else 28.dp)
                    .clip(RoundedCornerShape(if (large) 6.dp else 4.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                // The seam between the counter's drums, behind the digit.
                Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.surfaceContainerLow))
                Text(
                    "$digit",
                    style = (if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleMedium)
                        .copy(fontFamily = IbmPlexMonoFontFamily, fontWeight = FontWeight.SemiBold),
                    color = when {
                        index < firstSignificant -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        lit -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }
    }
}

@Composable
private fun milestoneLabel(type: MilestoneType) = stringResource(
    if (type == MilestoneType.MINUTES_PLAYED) AppR.string.milestone_listening_time else AppR.string.milestone_tracks_completed
)

private fun milestoneIcon(type: MilestoneType) =
    if (type == MilestoneType.MINUTES_PLAYED) R.drawable.lucide_ic_clock_3 else R.drawable.lucide_ic_disc_3

// How far along the next milestone of each kind is, a row each in one card.
@Composable
private fun NextMilestones(next: List<Triple<MilestoneType, Long, Long>>) {
    if (next.isEmpty()) return
    val numbers = NumberFormat.getIntegerInstance(LocalLocale.current.platformLocale)
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
    ) {
        next.forEach { (type, current, threshold) ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(milestoneIcon(type)),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(milestoneLabel(type), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(
                        stringResource(AppR.string.milestone_progress_of, numbers.format(current), numbers.format(threshold)),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(10.dp))
                LevelMeter(current.toFloat() / threshold, segments = METER_SEGMENTS, color = milestoneColor(type))
            }
        }
    }
}

// Listening time reads in the accent colour and plays in white, everywhere milestones show.
@Composable
private fun milestoneColor(type: MilestoneType) =
    if (type == MilestoneType.MINUTES_PLAYED) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface

@Composable
internal fun LevelMeter(progress: Float, segments: Int, color: Color = MaterialTheme.colorScheme.tertiary) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        val lit = (progress.coerceIn(0f, 1f) * segments).toInt()
        repeat(segments) { segment ->
            Box(
                Modifier
                    .weight(1f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (segment < lit) color else MaterialTheme.colorScheme.surfaceContainerHighest)
            )
        }
    }
}

/**
 * The next milestone of each kind and how close it is, when [totals] are known, then the ones reached and each artist's
 * best, newest first. For a single month there are no totals, so only the ones reached that month show.
 */
@Composable
private fun MilestoneSection(reached: List<Milestone>, totals: Map<MilestoneType, Long>?, onShare: (Milestone) -> Unit) {
    val locale = LocalLocale.current.platformLocale
    totals?.map { (type, total) ->
        val passed = reached.filter { it.type == type && it.artist == null }.map { it.thresholdValue }.toSet()
        MILESTONE_THRESHOLDS.firstOrNull { it !in passed && it > total }?.let { Triple(type, total, it) }
    }?.filterNotNull()?.let { NextMilestones(it) }

    val dates = DateTimeFormatter.ofPattern("MMM d, yyyy", locale)
    val numbers = NumberFormat.getIntegerInstance(locale)
    val overall = reached.filter { it.artist == null }.sortedByDescending { it.reachedAtMs }
    if (overall.isNotEmpty()) {
        MilestoneShelfLabel(stringResource(AppR.string.stats_milestones_reached))
        LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(overall, key = { "milestone:${it.type}:${it.thresholdValue}" }) { milestone ->
                val minutes = milestone.type == MilestoneType.MINUTES_PLAYED
                Column(
                    modifier = Modifier
                        .width(156.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .tapScale { onShare(milestone) }
                        .padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(milestoneIcon(milestone.type)),
                            contentDescription = null,
                            tint = milestoneColor(milestone.type),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            milestoneLabel(milestone.type),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    TapeCounter(milestone.thresholdValue, lit = minutes)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(if (minutes) AppR.string.milestone_unit_minutes else AppR.string.milestone_unit_plays),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        dates.format(Instant.ofEpochMilli(milestone.reachedAtMs).atZone(ZoneId.systemDefault())),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // Each artist once, at the most they've reached, newest first.
    val artists = reached.filter { it.artist != null }.groupBy { it.artist }.values
        .map { it.maxBy { milestone -> milestone.thresholdValue } }
        .sortedByDescending { it.reachedAtMs }
    if (artists.isNotEmpty()) {
        MilestoneShelfLabel(stringResource(AppR.string.stats_milestones_artists))
        LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(artists, key = { "artist-milestone:${it.artist}" }) { milestone ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(96.dp).tapScale { onShare(milestone) }
                ) {
                    `in`.caffeinelabs.cassettecat.ui.components.ArtistImage(
                        artist = milestone.artist.orEmpty(),
                        modifier = Modifier.size(88.dp).clip(CircleShape)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(milestone.artist.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(AppR.string.milestone_artist_plays, numbers.format(milestone.thresholdValue)),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun MilestoneShelfLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium.copy(fontFamily = IbmPlexMonoFontFamily),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp)
    )
}

/** A row in the accent colour that leads on, such as to every milestone or to a whole list. */
@Composable
internal fun ViewAllRow(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tapScale(onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.weight(1f))
        Icon(painter = painterResource(R.drawable.lucide_ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
    }
}

// A genre with a bar for its share of every play in the period.
@Composable
private fun GenreShareRow(genre: String, plays: Int, totalPlays: Int) {
    val share = if (totalPlays > 0) plays.toFloat() / totalPlays else 0f
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(genre, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(
                "${(share * 100).toInt()}%",
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        ) {
            Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).height(6.dp).background(MaterialTheme.colorScheme.tertiary))
        }
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.statsSections(
    computed: MonthComputed,
    totalPlays: Int,
    milestones: List<Milestone>,
    milestoneTotals: Map<MilestoneType, Long>?,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToAlbum: (String) -> Unit,
    onPlayTrack: (SongStat) -> Unit,
    onViewAllMostPlayed: (() -> Unit)?,
    onSavePlaylist: (() -> Unit)?,
    onShareMilestone: (Milestone) -> Unit,
    onShareList: (StatsList) -> Unit,
    hourlyMs: List<Long>
) {
    if (computed.topArtists.isNotEmpty()) {
        item {
            SectionHeader(stringResource(AppR.string.stats_most_played_artists)) { onShareList(StatsList.ARTISTS) }
            Spacer(Modifier.height(12.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(computed.topArtists) { index, artist ->
                    RankedCard(
                        rank = index + 1,
                        title = artist.artist,
                        subtitle = formatRecordedMinutes(artist.listeningMs),
                        onClick = { onNavigateToArtist(artist.artist) },
                        art = { artModifier -> `in`.caffeinelabs.cassettecat.ui.components.ArtistImage(artist = artist.artist, modifier = artModifier) }
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (computed.topSongs.isNotEmpty()) {
        item {
            SectionHeader(stringResource(AppR.string.stats_most_played_tracks)) { onShareList(StatsList.SONGS) }
        }
        itemsIndexed(computed.topSongs.take(5), key = { _, stat -> stat.song.id }) { index, stat ->
            StatSongRow(
                rank = index + 1,
                song = stat.song,
                count = stat.playCount,
                onClick = { onPlayTrack(stat) }
            )
        }
        item {
            if (computed.topSongs.size > 5 && onViewAllMostPlayed != null) {
                ViewAllRow(stringResource(AppR.string.stats_view_all_most_played), onViewAllMostPlayed)
            }
            Spacer(Modifier.height(8.dp))
            if (onSavePlaylist != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tapScale(onSavePlaylist)
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_list_plus),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(Modifier.width(16.dp))
                    Text(
                        stringResource(AppR.string.stats_save_as_playlist),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (computed.topAlbums.isNotEmpty()) {
        item {
            SectionHeader(stringResource(AppR.string.stats_most_played_albums)) { onShareList(StatsList.ALBUMS) }
            Spacer(Modifier.height(12.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(computed.topAlbums.take(5)) { index, album ->
                    RankedCard(
                        rank = index + 1,
                        title = album.album,
                        subtitle = formatRecordedMinutes(album.listeningMs),
                        onClick = { onNavigateToAlbum(album.albumId) },
                        art = { artModifier -> AlbumArt(song = album.artSong, modifier = artModifier) }
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (computed.topGenres.isNotEmpty()) {
        item { SectionHeader(stringResource(AppR.string.stats_top_genres)) }
        items(computed.topGenres, key = { "genre:${it.genre}" }) { genre ->
            GenreShareRow(genre.genre, genre.playCount, totalPlays)
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (hourlyMs.any { it > 0 }) {
        item {
            SectionHeader(stringResource(AppR.string.stats_listening_clock))
            Spacer(Modifier.height(8.dp))
            ListeningClock(hourlyMs)
            Spacer(Modifier.height(32.dp))
        }
    }

    if (milestoneTotals != null || milestones.isNotEmpty()) {
        item {
            SectionHeader(stringResource(AppR.string.stats_milestones))
            Spacer(Modifier.height(12.dp))
            MilestoneSection(milestones, milestoneTotals, onShareMilestone)
        }
    }
}
