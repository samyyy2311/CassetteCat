package `in`.caffeinelabs.cassettecat.ui.screens.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.stats.MILESTONE_THRESHOLDS
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.data.stats.MilestoneType
import `in`.caffeinelabs.cassettecat.ui.components.ArtistImage
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The milestones of a record, all time or a period, as the page that lists them shows them. */
internal class MilestonesPageData(
    val title: String,
    val period: String,
    val reached: List<Milestone>,
    val totals: Map<MilestoneType, Long>?
)

/**
 * Every milestone of a record, set out like the record itself: how many there are on the counter, how many of each
 * tier, each kind's ladder as tiles, the next one with its meter, and the artists on a shelf, highest first.
 * Reached ones open their card.
 */
@Composable
internal fun MilestonesPage(page: MilestonesPageData, onShare: (Milestone) -> Unit, onBack: () -> Unit, listBottomPadding: Dp) {
    val locale = LocalLocale.current.platformLocale
    val numbers = NumberFormat.getIntegerInstance(locale)
    val dates = DateTimeFormatter.ofPattern("MMM d, yyyy", locale)
    fun dateOf(milestone: Milestone) = dates.format(Instant.ofEpochMilli(milestone.reachedAtMs).atZone(ZoneId.systemDefault()))
    val overall = page.reached.filter { it.artist == null }
    val artists = page.reached.filter { it.artist != null }.groupBy { it.artist }.values
        .map { it.maxBy { milestone -> milestone.thresholdValue } }
        .sortedWith(compareByDescending<Milestone> { it.thresholdValue }.thenByDescending { it.reachedAtMs })

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, end = 24.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PressDepthIconButton(
                iconRes = R.drawable.lucide_ic_chevron_left,
                contentDescription = stringResource(AppR.string.action_back),
                onClick = onBack
            )
            Text(page.title, style = MaterialTheme.typography.titleMedium)
        }
        LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = listBottomPadding + 24.dp)) {
            item(key = "readout") { MilestonesReadout(page, numbers) }
            for (type in listOf(MilestoneType.MINUTES_PLAYED, MilestoneType.SONGS_PLAYED)) {
                val reachedOfType = overall.filter { it.type == type }.associateBy { it.thresholdValue }
                // With the totals known the whole ladder shows; for a month, only what it reached.
                val rungs = if (page.totals != null) MILESTONE_THRESHOLDS else reachedOfType.keys.sorted()
                if (rungs.isEmpty()) continue
                val total = page.totals?.get(type)
                val next = total?.let { current -> MILESTONE_THRESHOLDS.firstOrNull { it !in reachedOfType && it > current } }
                item(key = "header:$type") {
                    Spacer(Modifier.height(16.dp))
                    SectionHeader(milestoneLabel(type).uppercase(locale))
                    Spacer(Modifier.height(4.dp))
                }
                items(rungs, key = { "rung:$type:$it" }) { threshold ->
                    val milestone = reachedOfType[threshold]
                    RungTile(
                        threshold = threshold,
                        unit = stringResource(if (type == MilestoneType.MINUTES_PLAYED) AppR.string.milestone_unit_minutes else AppR.string.milestone_unit_plays),
                        reachedOn = milestone?.let { stringResource(AppR.string.milestone_reached_on, dateOf(it)) },
                        progress = if (threshold == next && total != null) total.toFloat() / threshold else null,
                        onClick = milestone?.let { { onShare(it) } }
                    )
                }
            }
            if (artists.isNotEmpty()) {
                item(key = "artists") {
                    Spacer(Modifier.height(16.dp))
                    SectionHeader(stringResource(AppR.string.stats_milestones_artists))
                    Spacer(Modifier.height(12.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(artists, key = { _, it -> "artist:${it.artist}" }) { index, milestone ->
                            val tier = milestoneTier(milestone.thresholdValue)
                            RankedCard(
                                rank = index + 1,
                                title = milestone.artist.orEmpty(),
                                subtitle = stringResource(
                                    AppR.string.milestone_tier_on,
                                    stringResource(AppR.string.milestone_artist_plays, numbers.format(milestone.thresholdValue)),
                                    stringResource(tier.nameRes)
                                ),
                                onClick = { onShare(milestone) },
                                art = { modifier -> ArtistImage(artist = milestone.artist.orEmpty(), modifier = modifier) }
                            )
                        }
                    }
                }
            }
        }
    }
}

// The top of the page, as the record's own: its period, how many milestones on the counter, and a tier strip.
@Composable
private fun MilestonesReadout(page: MilestonesPageData, numbers: NumberFormat) {
    val best = page.reached.maxByOrNull { it.thresholdValue * (if (it.artist == null) 10 else 1) }
    val counts = page.reached.groupingBy { milestoneTier(it.thresholdValue) }.eachCount()
    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        Text(
            stringResource(AppR.string.stats_milestones_recorded, page.period),
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.tertiary
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(vertical = 4.dp)) {
            TapeCounter(page.reached.size.toLong(), lit = false, padTo = 2, large = true)
            CounterUnit(stringResource(AppR.string.milestones_reached_unit))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            best?.let {
                stringResource(AppR.string.milestones_highest, it.artist ?: milestoneLabel(it.type), numbers.format(it.thresholdValue))
            } ?: stringResource(AppR.string.milestones_none_yet),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(vertical = 14.dp)
        ) {
            MilestoneTier.entries.forEach { tier ->
                val count = counts[tier] ?: 0
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    MiniRecord(tier, reached = count > 0, diameter = 36.dp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "$count",
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = IbmPlexMonoFontFamily, fontWeight = FontWeight.SemiBold),
                        color = if (count > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        stringResource(tier.nameRes).uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                        color = if (count > 0) tier.color else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

// A step of a ladder as one of the record's tiles: its tier, its number on the counter, and when it was reached, or
// how far along it is when it's next. Steps further off are dimmed.
@Composable
private fun RungTile(threshold: Long, unit: String, reachedOn: String?, progress: Float?, onClick: (() -> Unit)?) {
    val tier = milestoneTier(threshold)
    val reached = reachedOn != null
    val shape = RoundedCornerShape(12.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(horizontal = 24.dp, vertical = 5.dp)
            .fillMaxWidth()
            .alpha(if (reached || progress != null) 1f else 0.5f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (reached) Modifier.border(1.dp, tier.color.copy(alpha = 0.35f), shape) else Modifier)
            .then(if (onClick != null) Modifier.tapScale(onClick) else Modifier)
            .padding(14.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(tier.nameRes).uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                color = if (reached) tier.color else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TapeCounter(threshold, lit = reached, padTo = 0)
                Spacer(Modifier.width(8.dp))
                Text(unit, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Spacer(Modifier.height(8.dp))
            when {
                reachedOn != null -> Text(reachedOn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                progress != null -> {
                    Text(
                        stringResource(AppR.string.milestone_next_at, (progress * 100).toInt()),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    LevelMeter(progress, segments = 16, color = tier.color)
                }
                else -> Text(stringResource(AppR.string.milestone_not_yet), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        MiniRecord(tier, reached = reached, diameter = 56.dp)
    }
}

// A small record like the milestone's card: grooves catching the light, a rim in the tier's colour, and a label in it
// or, for an artist, their photo. Faint until it's reached.
@Composable
private fun MiniRecord(tier: MilestoneTier, reached: Boolean, artist: String? = null, diameter: Dp = 52.dp) {
    // The step's own rail runs behind it, so an unreached record covers it with a solid backing first.
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(diameter).clip(CircleShape).background(MaterialTheme.colorScheme.background)) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.matchParentSize().alpha(if (reached) 1f else 0.35f)) {
        Canvas(Modifier.matchParentSize()) {
            val radius = size.minDimension / 2f
            drawCircle(RecordBlack)
            var groove = radius * 0.46f
            while (groove < radius - 2.dp.toPx()) {
                drawCircle(Color.White.copy(alpha = 0.07f), radius = groove, style = Stroke(0.6.dp.toPx()))
                groove += 2.dp.toPx()
            }
            drawCircle(
                Brush.sweepGradient(
                    0.05f to Color.Transparent, 0.12f to Color.White.copy(alpha = 0.16f), 0.2f to Color.Transparent,
                    0.55f to Color.Transparent, 0.62f to Color.White.copy(alpha = 0.16f), 0.7f to Color.Transparent
                ),
                radius = radius
            )
            drawCircle(tier.color.copy(alpha = 0.85f), radius = radius - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
            if (artist == null) {
                drawCircle(tier.color, radius = radius * 0.38f)
                drawCircle(RecordBlack, radius = 1.5.dp.toPx())
            }
        }
        if (artist != null) {
            ArtistImage(artist = artist, modifier = Modifier.size(diameter * 0.42f).clip(CircleShape).border(1.5.dp, tier.color, CircleShape))
        }
    }
    }
}

private val RecordBlack = Color(0xFF141216)
