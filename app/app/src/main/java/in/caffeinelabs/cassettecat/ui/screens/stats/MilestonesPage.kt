package `in`.caffeinelabs.cassettecat.ui.screens.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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
internal class MilestonesPageData(val title: String, val reached: List<Milestone>, val totals: Map<MilestoneType, Long>?)

/**
 * Every milestone of a record: how close the next ones are, each kind's whole ladder with the rungs reached dated and
 * the rest still ahead, and each artist at the most they've reached, highest first. Reached ones open their card.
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
    val railOff = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)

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
            if (page.reached.isNotEmpty()) {
                item(key = "summary") { MilestonesSummary(page.reached, numbers) }
            }
            for (type in listOf(MilestoneType.MINUTES_PLAYED, MilestoneType.SONGS_PLAYED)) {
                val reachedOfType = overall.filter { it.type == type }.associateBy { it.thresholdValue }
                // With the totals known the whole ladder shows; for a month, only what it reached.
                val rungs = if (page.totals != null) MILESTONE_THRESHOLDS else reachedOfType.keys.sorted()
                if (rungs.isEmpty()) continue
                val total = page.totals?.get(type)
                val next = total?.let { current -> MILESTONE_THRESHOLDS.firstOrNull { it !in reachedOfType && it > current } }
                // The rail between two steps lights up in the upper one's colour once it's reached.
                fun rail(index: Int) = rungs.getOrNull(index)?.let { if (it in reachedOfType) milestoneTier(it).color.copy(alpha = 0.7f) else railOff }
                item(key = "header:$type") {
                    Spacer(Modifier.height(16.dp))
                    SectionHeader(milestoneLabel(type).uppercase(locale))
                }
                itemsIndexed(rungs, key = { _, threshold -> "rung:$type:$threshold" }) { index, threshold ->
                    val milestone = reachedOfType[threshold]
                    val tier = milestoneTier(threshold)
                    MilestoneRow(
                        badge = { MiniRecord(tier, reached = milestone != null) },
                        title = stringResource(
                            if (type == MilestoneType.MINUTES_PLAYED) AppR.string.milestone_amount_minutes else AppR.string.milestone_artist_plays,
                            numbers.format(threshold)
                        ),
                        detail = when {
                            milestone != null -> stringResource(AppR.string.milestone_tier_on, stringResource(tier.nameRes), dateOf(milestone))
                            threshold == next && total != null ->
                                stringResource(AppR.string.milestone_next_at, (total * 100 / threshold).toInt())
                            else -> stringResource(tier.nameRes)
                        },
                        reached = milestone != null,
                        progress = if (threshold == next && total != null) total.toFloat() / threshold else null,
                        progressColor = tier.color,
                        railAbove = if (index > 0) rail(index) else null,
                        railBelow = rail(index + 1),
                        onClick = milestone?.let { { onShare(it) } }
                    )
                }
            }
            if (artists.isNotEmpty()) {
                item(key = "header:artists") {
                    Spacer(Modifier.height(16.dp))
                    SectionHeader(stringResource(AppR.string.stats_milestones_artists))
                }
                items(artists, key = { "artist:${it.artist}" }) { milestone ->
                    val tier = milestoneTier(milestone.thresholdValue)
                    MilestoneRow(
                        badge = { MiniRecord(tier, reached = true, artist = milestone.artist.orEmpty()) },
                        title = milestone.artist.orEmpty(),
                        detail = stringResource(
                            AppR.string.milestone_artist_detail,
                            numbers.format(milestone.thresholdValue),
                            stringResource(tier.nameRes),
                            dateOf(milestone)
                        ),
                        reached = true,
                        onClick = { onShare(milestone) }
                    )
                }
            }
        }
    }
}

// The record of the highest tier held, how many milestones there are, and how many of each tier.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MilestonesSummary(reached: List<Milestone>, numbers: NumberFormat) {
    val best = reached.maxBy { it.thresholdValue * (if (it.artist == null) 10 else 1) }
    val bestTier = reached.maxOf { milestoneTier(it.thresholdValue) }
    val counts = reached.groupingBy { milestoneTier(it.thresholdValue) }.eachCount().toSortedMap(compareByDescending { it })
    Column(
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, bestTier.color.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MiniRecord(bestTier, reached = true, diameter = 88.dp)
            Spacer(Modifier.width(20.dp))
            Column {
                Text(
                    pluralStringResource(AppR.plurals.milestones_count, reached.size, reached.size),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(
                        AppR.string.milestones_highest,
                        best.artist ?: milestoneLabel(best.type),
                        numbers.format(best.thresholdValue)
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            counts.forEach { (tier, count) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(tier.color))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(AppR.string.milestones_tier_count, count, stringResource(tier.nameRes)),
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = IbmPlexMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun MilestoneRow(
    badge: @Composable () -> Unit,
    title: String,
    detail: String,
    reached: Boolean,
    onClick: (() -> Unit)?,
    progress: Float? = null,
    progressColor: Color = Color.Unspecified,
    railAbove: Color? = null,
    railBelow: Color? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.tapScale(onClick) else Modifier)
            // A ladder's steps hang on one rail through the middle of their records.
            .drawBehind {
                val x = 24.dp.toPx() + BADGE_SIZE.toPx() / 2f
                val width = 2.dp.toPx()
                railAbove?.let { drawLine(it, Offset(x, 0f), Offset(x, size.height / 2f), width) }
                railBelow?.let { drawLine(it, Offset(x, size.height / 2f), Offset(x, size.height), width) }
            }
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        badge()
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (reached) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            progress?.let {
                Spacer(Modifier.height(8.dp))
                LevelMeter(it, segments = 16, color = progressColor)
            }
        }
        if (onClick != null) {
            Spacer(Modifier.width(12.dp))
            Icon(
                painter = painterResource(R.drawable.lucide_ic_share_2),
                contentDescription = stringResource(AppR.string.stats_share_milestone),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private val BADGE_SIZE = 52.dp

// A small record like the milestone's card: grooves catching the light, a rim in the tier's colour, and a label in it
// or, for an artist, their photo. Faint until it's reached.
@Composable
private fun MiniRecord(tier: MilestoneTier, reached: Boolean, artist: String? = null, diameter: Dp = BADGE_SIZE) {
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
