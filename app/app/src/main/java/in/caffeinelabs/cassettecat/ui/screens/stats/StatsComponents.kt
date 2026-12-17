package `in`.caffeinelabs.cassettecat.ui.screens.stats

import androidx.compose.ui.semantics.Role
import `in`.caffeinelabs.cassettecat.ui.util.tapScaleChoice
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import kotlin.math.sin
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.stats.MILESTONE_THRESHOLDS
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.data.stats.MilestoneType
import `in`.caffeinelabs.cassettecat.data.settings.EffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.LocalEffectsLevel
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ShareSheet
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.theme.MilestoneSilver
import `in`.caffeinelabs.cassettecat.ui.theme.MilestonePlatinum
import `in`.caffeinelabs.cassettecat.ui.theme.MilestoneGold
import `in`.caffeinelabs.cassettecat.ui.theme.MilestoneDiamond
import `in`.caffeinelabs.cassettecat.ui.theme.MilestoneBronze
import `in`.caffeinelabs.cassettecat.ui.theme.SpaceGroteskFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import android.text.format.DateUtils
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import java.time.temporal.WeekFields
import java.text.NumberFormat
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.time.format.FormatStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected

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

/** A section header that folds the section under it away, with the chevron turning to show which way. */
@Composable
internal fun RecentlyPlayedHeader(open: Boolean, onToggle: () -> Unit) {
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(200), label = "recentChevron")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().tapScale(onToggle).heightIn(min = 48.dp).padding(horizontal = 24.dp)
    ) {
        Text(
            stringResource(AppR.string.stats_recently_played),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp)
        )
        Icon(
            painter = painterResource(R.drawable.lucide_ic_chevron_down),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = turn }
        )
    }
}

/** The lists of the record that can be shared one by one. */
internal enum class StatsList { ARTISTS, SONGS, ALBUMS, MONTHS, WEEK }

@Composable
private fun SelectorChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.titleSmall.copy(fontFamily = IbmPlexMonoFontFamily),
        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(6.dp))
            .then(if (selected) Modifier.border(1.dp, MaterialTheme.colorScheme.tertiary, RoundedCornerShape(6.dp)) else Modifier)
            .tapScale(onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

/**
 * Rewind's year, stepped through with arrows over [years] (newest first). With days picked, their dates show in the
 * year's place and either arrow goes back to the latest year. [play] ends the row.
 */
@Composable
internal fun RewindYears(
    years: List<Int>,
    period: RecordPeriod,
    daysLabel: String?,
    onSelect: (RecordPeriod) -> Unit,
    play: @Composable () -> Unit = {}
) {
    val index = years.indexOf(period.year)
    val older = if (index >= 0) years.getOrNull(index + 1) else years.first()
    val newer = if (index >= 0) years.getOrNull(index - 1) else years.first()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PressDepthIconButton(
            iconRes = R.drawable.lucide_ic_chevron_left,
            contentDescription = older?.let { stringResource(AppR.string.stats_rewind_year_desc, it) },
            tint = if (older != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
            onClick = { older?.let { onSelect(RecordPeriod.Year(it)) } },
            enabled = older != null
        )
        Text(
            if (period is RecordPeriod.Days && daysLabel != null) daysLabel else period.year?.toString().orEmpty(),
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = IbmPlexMonoFontFamily),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            // Shrinks before the arrows and the play button do, with large text on a narrow screen.
            modifier = Modifier.weight(1f, fill = false).widthIn(min = 72.dp)
        )
        PressDepthIconButton(
            iconRes = R.drawable.lucide_ic_chevron_right,
            contentDescription = newer?.let { stringResource(AppR.string.stats_rewind_year_desc, it) },
            tint = if (newer != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
            onClick = { newer?.let { onSelect(RecordPeriod.Year(it)) } },
            enabled = newer != null
        )
        Spacer(Modifier.weight(1f))
        play()
    }
}

/**
 * A year's months that have listens, after the year itself and before dates to pick, for moving between them; underlined
 * like the page's tabs.
 */
@Composable
internal fun MonthRow(
    year: Int,
    months: List<YearMonth>,
    selected: YearMonth?,
    daysPicked: Boolean,
    onSelect: (RecordPeriod) -> Unit,
    onPickDays: () -> Unit
) {
    val locale = LocalLocale.current.platformLocale
    LazyRow(
        contentPadding = PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        item { MonthTab(year.toString(), selected == null && !daysPicked) { onSelect(RecordPeriod.Year(year)) } }
        items(months) { month ->
            MonthTab(month.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale), month == selected) { onSelect(RecordPeriod.InMonth(month)) }
        }
        item {
            MonthTab(stringResource(AppR.string.stats_period_dates), daysPicked, iconRes = R.drawable.lucide_ic_calendar_days, onClick = onPickDays)
        }
    }
}

@Composable
private fun MonthTab(label: String, selected: Boolean, iconRes: Int? = null, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.tapScaleChoice(selected, Role.Tab, onClick = onClick).heightIn(min = 48.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (iconRes != null) {
                Icon(painterResource(iconRes), contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = MaterialTheme.typography.bodyMedium, color = color)
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .width(16.dp)
                .height(2.dp)
                .background(if (selected) MaterialTheme.colorScheme.tertiary else Color.Transparent)
        )
    }
}

/** A choice of a few options as a row of chips, as the record's switches all are. */
@Composable
internal fun ChoiceChips(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { index, label -> SelectorChip(label, index == selected) { onSelect(index) } }
    }
}

/** Ranks the top lists by plays or by listening time, which suits long tracks better. */
@Composable
internal fun RankSwitch(
    byMinutes: Boolean,
    modifier: Modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 4.dp),
    onChange: (Boolean) -> Unit
) {
    ChoiceChips(
        labels = listOf(stringResource(AppR.string.stats_rank_plays), stringResource(AppR.string.stats_rank_minutes)),
        selected = if (byMinutes) 1 else 0,
        onSelect = { onChange(it == 1) },
        modifier = modifier
    )
}

/** The days a period covers, as the locale writes a date range, with the year only when it isn't this one. */
@Composable
internal fun daysLabel(days: RecordPeriod.Days): String {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    return DateUtils.formatDateRange(
        context,
        days.from.atStartOfDay(zone).toInstant().toEpochMilli(),
        // Midday, as a range ending at midnight would read as ending the day before.
        days.to.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
    )
}

/**
 * Picks the days a period covers, from the first day in the record to today: a month at a time, stepped by month or by
 * year, tapping the first day and then the last. It opens on the days picked before, or on [around].
 */
@Composable
internal fun PickDaysDialog(
    first: LocalDate,
    current: RecordPeriod.Days?,
    around: LocalDate,
    onPick: (RecordPeriod.Days) -> Unit,
    onDismiss: () -> Unit
) {
    val today = LocalDate.now()
    // A first listen dated after today, as when the clock was put back, leaves only today to pick.
    val allowed = minOf(first, today)..today
    val firstMonth = YearMonth.from(allowed.start)
    val lastMonth = YearMonth.from(today)
    var shown by remember { mutableStateOf(YearMonth.from(current?.from ?: around).coerceIn(firstMonth, lastMonth)) }
    // A saved range keeps only its days still allowed.
    var from by remember { mutableStateOf(current?.from?.coerceIn(allowed)?.takeIf { current.to >= allowed.start }) }
    var to by remember { mutableStateOf(current?.to?.coerceIn(allowed)?.takeIf { from != null }) }
    val picked = from?.let { RecordPeriod.Days(it, to ?: it) }
    val locale = LocalLocale.current.platformLocale
    AppDialog(
        title = stringResource(AppR.string.stats_period_pick_days),
        message = picked?.let { daysLabel(it) } ?: stringResource(AppR.string.stats_pick_days_hint),
        onDismiss = onDismiss,
        dismissLabel = stringResource(AppR.string.action_cancel),
        confirmLabel = stringResource(AppR.string.action_ok),
        confirmEnabled = picked != null,
        onConfirm = { picked?.let(onPick) }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            CalendarStepper(
                label = shown.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale),
                backLabel = stringResource(AppR.string.stats_calendar_previous_month),
                onLabel = stringResource(AppR.string.stats_calendar_next_month),
                canGoBack = shown > firstMonth,
                canGoOn = shown < lastMonth,
                onBack = { shown = shown.minusMonths(1) },
                onOn = { shown = shown.plusMonths(1) }
            )
            Spacer(Modifier.weight(1f))
            CalendarStepper(
                label = shown.year.toString(),
                backLabel = stringResource(AppR.string.stats_calendar_previous_year),
                onLabel = stringResource(AppR.string.stats_calendar_next_year),
                canGoBack = shown.year > firstMonth.year,
                canGoOn = shown.year < lastMonth.year,
                onBack = { shown = shown.minusYears(1).coerceIn(firstMonth, lastMonth) },
                onOn = { shown = shown.plusYears(1).coerceIn(firstMonth, lastMonth) }
            )
        }
        Spacer(Modifier.height(8.dp))
        MonthGrid(shown, from, to, allowed, locale) { date ->
            val start = from
            when {
                start == null || to != null -> {
                    from = date
                    to = null
                }
                date < start -> from = date
                else -> to = date
            }
        }
    }
}

@Composable
private fun CalendarStepper(
    label: String,
    backLabel: String,
    onLabel: String,
    canGoBack: Boolean,
    canGoOn: Boolean,
    onBack: () -> Unit,
    onOn: () -> Unit
) {
    val active = MaterialTheme.colorScheme.onSurfaceVariant
    val faint = active.copy(alpha = 0.25f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        PressDepthIconButton(
            iconRes = R.drawable.lucide_ic_chevron_left,
            contentDescription = backLabel,
            tint = if (canGoBack) active else faint,
            boxSize = 36.dp,
            iconSize = 18.dp,
            onClick = { if (canGoBack) onBack() },
            enabled = canGoBack
        )
        Text(
            label,
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = IbmPlexMonoFontFamily),
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 48.dp)
        )
        PressDepthIconButton(
            iconRes = R.drawable.lucide_ic_chevron_right,
            contentDescription = onLabel,
            tint = if (canGoOn) active else faint,
            boxSize = 36.dp,
            iconSize = 18.dp,
            onClick = { if (canGoOn) onOn() },
            enabled = canGoOn
        )
    }
}

/** [month]'s days in weeks, the days from [from] to [to] shaded between their circled ends, and days outside [allowed] faded. */
@Composable
private fun MonthGrid(
    month: YearMonth,
    from: LocalDate?,
    to: LocalDate?,
    allowed: ClosedRange<LocalDate>,
    locale: Locale,
    onTap: (LocalDate) -> Unit
) {
    val accent = MaterialTheme.colorScheme.tertiary
    val band = accent.copy(alpha = 0.18f)
    val firstDay = WeekFields.of(locale).firstDayOfWeek
    val offset = (month.atDay(1).dayOfWeek.value - firstDay.value + 7) % 7
    val length = month.lengthOfMonth()
    val today = LocalDate.now()
    val spoken = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
    Row(modifier = Modifier.fillMaxWidth()) {
        repeat(7) { column ->
            Text(
                firstDay.plus(column.toLong()).getDisplayName(TextStyle.NARROW_STANDALONE, locale),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).padding(vertical = 6.dp)
            )
        }
    }
    repeat((offset + length + 6) / 7) { week ->
        Row(modifier = Modifier.fillMaxWidth()) {
            repeat(7) { column ->
                val day = week * 7 + column - offset + 1
                val date = month.atDay(day.coerceIn(1, length))
                val enabled = day in 1..length && date in allowed
                // The whole cell is the day's target, its full column wide and 48dp tall, not only the circle.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .then(if (enabled) Modifier.tapScale { onTap(date) } else Modifier)
                        .then(if (day in 1..length) Modifier.semantics { contentDescription = spoken.format(date) } else Modifier)
                ) {
                    if (day in 1..length) {
                        val end = to ?: from
                        val isEnd = date == from || date == end
                        // The band runs between the ends, reaching only inward from each.
                        if (from != null && end != null && from != end && date in from..end) {
                            Box(
                                Modifier
                                    .fillMaxHeight(0.8f)
                                    .fillMaxWidth(if (isEnd) 0.5f else 1f)
                                    .align(if (date == from) Alignment.CenterEnd else if (date == end) Alignment.CenterStart else Alignment.Center)
                                    .background(band)
                            )
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .then(
                                    when {
                                        isEnd -> Modifier.background(accent)
                                        date == today -> Modifier.border(1.dp, accent, CircleShape)
                                        else -> Modifier
                                    }
                                )
                        ) {
                            Text(
                                day.toString(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = when {
                                    isEnd -> MaterialTheme.colorScheme.onTertiary
                                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ListeningRecordReadout(
    month: YearMonth?,
    year: Int?,
    isRewind: Boolean,
    listeningMs: Long,
    totalPlays: Int,
    uniqueSongs: Int,
    exploredSongs: Int,
    librarySize: Int,
    busiestMonth: YearMonth?,
    firstListenAt: Long?,
    streak: RecordTileData?,
    // Set for days picked, which are labelled by their dates rather than a year or month.
    daysLabel: String? = null,
    action: @Composable () -> Unit = {}
) {
    val locale = LocalLocale.current.platformLocale
    // No year is the whole record, as on the computer's Overview.
    val subtitle = when {
        daysLabel != null -> stringResource(AppR.string.stats_recorded_days, daysLabel.uppercase(locale))
        year == null -> stringResource(AppR.string.stats_recorded_all_time)
        isRewind -> stringResource(AppR.string.stats_recorded_rewind, year)
        else -> stringResource(
            AppR.string.stats_recorded_month,
            month?.month?.getDisplayName(TextStyle.SHORT, locale)?.uppercase(locale) ?: "",
            year
        )
    }
    val listeningMinutes = listeningMs / 60_000
    val description = when {
        listeningMs == 0L -> stringResource(AppR.string.stats_time_none)
        listeningMinutes == 0L -> stringResource(AppR.string.stats_time_under_minute)
        year == null -> stringResource(AppR.string.stats_time_total)
        isRewind -> stringResource(AppR.string.stats_time_year, year)
        else -> stringResource(AppR.string.stats_time_month)
    }

    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = IbmPlexMonoFontFamily,
                    lineHeight = 24.sp
                ),
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.weight(1f)
            )
            action()
        }
        Spacer(Modifier.height(10.dp))
        var inMinutes by rememberSaveable { mutableStateOf(true) }
        val spoken = if (inMinutes) {
            pluralStringResource(AppR.plurals.stats_minutes_spoken, listeningMinutes.toInt(), listeningMinutes.toInt())
        } else {
            formatListeningTime(listeningMinutes)
        }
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
                CounterUnit(stringResource(AppR.string.stats_unit_minutes))
            } else {
                TapeCounter(listeningMinutes / 60, lit = false, padTo = 2, large = true)
                CounterUnit(stringResource(AppR.string.stats_unit_hours_short))
                TapeCounter(listeningMinutes % 60, lit = false, padTo = 2, large = true)
                CounterUnit(stringResource(AppR.string.stats_unit_minutes_short))
            }
        }
        Spacer(Modifier.height(6.dp))
        val marker = busiestMonth?.let {
            stringResource(AppR.string.stats_busiest_in, it.month.getDisplayName(TextStyle.SHORT, locale).uppercase(locale))
        } ?: firstListenAt?.let {
            val start = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
            val pattern = if (start.year == java.time.Year.now().value) "MMM d" else "MMM d, yyyy"
            stringResource(AppR.string.stats_since_date, DateTimeFormatter.ofPattern(pattern, locale).format(start).uppercase(locale))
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
internal fun CounterUnit(unit: String) {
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
            .clip(MaterialTheme.shapes.medium)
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
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium)) {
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
    val length = maxOf(padTo, value.toString().length)
    if (!large) {
        // Small counters sit in lists, where counting again each time they scroll into view would cost frames.
        TapeWindows(value.toString().padStart(length, '0'), lit, large = false)
        return
    }
    if (LocalEffectsLevel.current == EffectsLevel.LITE) {
        TapeWindows(value.toString().padStart(length, '0'), lit, large = true)
        return
    }
    // A counter heading a page counts up from zero each time the page comes into view, and on to each new value
    // after; scrolling it away and back doesn't count it again.
    val entry = LocalRecordEntry.current
    var played by rememberSaveable { mutableIntStateOf(-1) }
    val shown = remember { Animatable(if (played == entry) value.toFloat() else 0f) }
    LaunchedEffect(value, entry) {
        if (played != entry) shown.snapTo(0f)
        // Quick at first and settling slowly onto the value, as a counter does when the tape stops.
        shown.animateTo(value.toFloat(), tween(1200, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)))
        played = entry
    }
    TapeWindows(shown.value.toLong().toString().padStart(length, '0'), lit, large = true)
}

// The counter as one window with the same raised face as the app's round buttons: its digit wheels side by side with a
// hairline between them, a seam across behind the digits, and leading zeros dimmed.
@Composable
private fun TapeWindows(digits: String, lit: Boolean, large: Boolean) {
    val firstSignificant = digits.indexOfFirst { it != '0' }.takeIf { it >= 0 } ?: (digits.length - 1)
    val shape = RoundedCornerShape(if (large) 8.dp else 5.dp)
    val face = Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainerLowest))
    val divider = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(if (large) 54.dp else 28.dp)
            .shadow(if (large) 3.dp else 1.dp, shape)
            .clip(shape)
            .background(face)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    ) {
        Box(Modifier.matchParentSize().wrapContentHeight().height(1.dp).background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            digits.forEachIndexed { index, digit ->
                if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(divider))
                Box(contentAlignment = Alignment.Center, modifier = Modifier.width(if (large) 34.dp else 18.dp).fillMaxHeight()) {
                    DigitText(digit, index < firstSignificant, lit, large)
                }
            }
        }
    }
}

/** Counts each time the record comes into view, so its counters and charts play again, as a game's menus do. */
internal val LocalRecordEntry = compositionLocalOf { 0 }

/** While the record is worked out: the counter spinning through digits and a row of meters rising and falling. */
@Composable
internal fun RecordLoading(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "recordLoading")
    // Winding on like an odometer: the last digit turns fastest and each one before it ten times slower.
    val wound = transition.animateFloat(
        initialValue = 0f,
        targetValue = 100_000f,
        animationSpec = infiniteRepeatable(tween(100_000 * 1000 / 18, easing = LinearEasing)),
        label = "counter"
    )
    val digits by remember { derivedStateOf { wound.value.toLong().toString().padStart(5, '0') } }
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)),
        label = "meters"
    )
    val lit = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    val peak = MaterialTheme.colorScheme.tertiary
    val unlit = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)
    Column(modifier = modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
        Text(
            stringResource(AppR.string.stats_working_out),
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.tertiary
        )
        Spacer(Modifier.height(14.dp))
        TapeWindows(digits, lit = false, large = true)
        Spacer(Modifier.height(36.dp))
        // Drawn from the phase alone, so the meters move without the page being composed again.
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val columns = 12
            val gap = 6.dp.toPx()
            val segmentGap = 3.dp.toPx()
            val width = (size.width - gap * (columns - 1)) / columns
            val segment = (size.height - segmentGap * (CHART_SEGMENTS_LOADING - 1)) / CHART_SEGMENTS_LOADING
            val corner = CornerRadius(2.dp.toPx())
            repeat(columns) { column ->
                // Two waves at different speeds, so the meters don't move in lockstep.
                val level = 0.48f + 0.3f * sin(phase.value + column * 0.55f) + 0.12f * sin(2 * phase.value - column * 0.9f)
                val litSegments = (level * CHART_SEGMENTS_LOADING).toInt()
                repeat(CHART_SEGMENTS_LOADING) { row ->
                    val on = CHART_SEGMENTS_LOADING - row <= litSegments
                    drawRoundRect(
                        color = when {
                            !on -> unlit
                            row == CHART_SEGMENTS_LOADING - litSegments && litSegments > CHART_SEGMENTS_LOADING * 0.8f -> peak
                            else -> lit
                        },
                        topLeft = Offset(column * (width + gap), row * (segment + segmentGap)),
                        size = Size(width, segment),
                        cornerRadius = corner
                    )
                }
            }
        }
    }
}

private const val CHART_SEGMENTS_LOADING = 12

@Composable
private fun DigitText(digit: Char, leadingZero: Boolean, lit: Boolean, large: Boolean) {
    Text(
        "$digit",
        style = (if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleMedium)
            .copy(fontFamily = IbmPlexMonoFontFamily, fontWeight = FontWeight.SemiBold),
        color = when {
            leadingZero -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            lit -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.onSurface
        }
    )
}

@Composable
internal fun milestoneLabel(type: MilestoneType) = stringResource(
    if (type == MilestoneType.MINUTES_PLAYED) AppR.string.milestone_listening_time else AppR.string.milestone_tracks_completed
)

private fun milestoneIcon(type: MilestoneType) =
    if (type == MilestoneType.MINUTES_PLAYED) R.drawable.lucide_ic_clock_3 else R.drawable.lucide_ic_disc_3

// How far along the next milestone of each kind is, a row each in one card.
@Composable
internal fun NextMilestones(next: List<Triple<MilestoneType, Long, Long>>) {
    if (next.isEmpty()) return
    val numbers = NumberFormat.getIntegerInstance(LocalLocale.current.platformLocale)
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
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
    val unlit = MaterialTheme.colorScheme.surfaceContainerHighest
    val lit = (progress.coerceIn(0f, 1f) * segments).toInt()
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val gap = 3.dp.toPx()
        val width = (size.width - gap * (segments - 1)) / segments
        val corner = CornerRadius(2.dp.toPx())
        repeat(segments) { segment ->
            drawRoundRect(
                color = if (segment < lit) color else unlit,
                topLeft = Offset(segment * (width + gap), 0f),
                size = Size(width, size.height),
                cornerRadius = corner
            )
        }
    }
}

/** The next milestone of each kind, with the total so far, for the kinds whose [totals] are known. */
internal fun nextMilestones(reached: List<Milestone>, totals: Map<MilestoneType, Long>): List<Triple<MilestoneType, Long, Long>> =
    totals.mapNotNull { (type, total) ->
        val passed = reached.filter { it.type == type && it.artist == null }.map { it.thresholdValue }.toSet()
        MILESTONE_THRESHOLDS.firstOrNull { it !in passed && it > total }?.let { Triple(type, total, it) }
    }

/**
 * How close the next milestones are, when [totals] are known, and a way into the page that lists every one. For a
 * single month there are no totals, so only the way in shows.
 */
@Composable
private fun MilestoneSection(reached: List<Milestone>, totals: Map<MilestoneType, Long>?, onOpen: () -> Unit) {
    totals?.let { NextMilestones(nextMilestones(reached, it)) }
    if (reached.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        ViewAllRow(pluralStringResource(AppR.plurals.stats_milestones_view_all, reached.size, reached.size), onClick = onOpen)
    }
    Spacer(Modifier.height(24.dp))
}

/** How a milestone ranks by size, as records are awarded, on its card and on the milestones page. */
internal enum class MilestoneTier(val nameRes: Int, val color: Color) {
    BRONZE(AppR.string.milestone_tier_bronze, MilestoneBronze),
    SILVER(AppR.string.milestone_tier_silver, MilestoneSilver),
    GOLD(AppR.string.milestone_tier_gold, MilestoneGold),
    PLATINUM(AppR.string.milestone_tier_platinum, MilestonePlatinum),
    DIAMOND(AppR.string.milestone_tier_diamond, MilestoneDiamond)
}

internal fun milestoneTier(threshold: Long): MilestoneTier = when {
    threshold <= 250 -> MilestoneTier.BRONZE
    threshold <= 1_000 -> MilestoneTier.SILVER
    threshold <= 5_000 -> MilestoneTier.GOLD
    threshold <= 25_000 -> MilestoneTier.PLATINUM
    else -> MilestoneTier.DIAMOND
}

/** A row in the accent colour that leads on, such as to every milestone or to a whole list. */
@Composable
internal fun ViewAllRow(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .then(if (enabled) Modifier.tapScale(onClick) else Modifier)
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
    onOpenMilestones: () -> Unit,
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
                ViewAllRow(stringResource(AppR.string.stats_view_all_most_played), onClick = onViewAllMostPlayed)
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
            MilestoneSection(milestones, milestoneTotals, onOpenMilestones)
        }
    }
}
