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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import `in`.caffeinelabs.cassettecat.data.stats.milestoneThresholds
import androidx.compose.ui.draw.alpha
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
internal fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
    )
}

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
    firstListenAt: Long?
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
        Text(
            formatListeningTime(listeningMinutes),
            style = MaterialTheme.typography.displayMedium.copy(fontFamily = IbmPlexMonoFontFamily)
        )
        Text(
            description,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(18.dp))
        val numbers = NumberFormat.getIntegerInstance(locale)
        // Only songs in the library count as explored, so it never passes the whole library.
        val explored = if (librarySize > 0) exploredSongs * 100 / librarySize else 0
        val replayDepth = if (uniqueSongs > 0) totalPlays.toFloat() / uniqueSongs else 0f
        val lastTile = busiestMonth?.let {
            RecordTileData(
                stringResource(AppR.string.stats_busiest), it.month.getDisplayName(TextStyle.SHORT, locale).uppercase(locale),
                null, R.drawable.lucide_ic_trending_up
            )
        } ?: firstListenAt?.let {
            RecordTileData(
                stringResource(AppR.string.stats_since),
                DateTimeFormatter.ofPattern("MMM d", locale).format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())).uppercase(locale),
                null, R.drawable.lucide_ic_calendar
            )
        }
        val tiles = listOfNotNull(
            RecordTileData(stringResource(AppR.string.poster_plays), numbers.format(totalPlays), null, R.drawable.lucide_ic_play),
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
            lastTile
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
    val progress: Float? = null
)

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
        Spacer(Modifier.height(6.dp))
        Text(tile.value, style = MaterialTheme.typography.titleLarge.copy(fontFamily = IbmPlexMonoFontFamily))
        tile.progress?.let { progress ->
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(MaterialTheme.colorScheme.tertiary))
            }
            Spacer(Modifier.height(6.dp))
        }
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

private const val DIAL_TICKS = 30

private class MilestoneBadge(val type: MilestoneType, val threshold: Long, val reachedAt: Long?, val progress: Float)

/**
 * Milestones as a grid of rings: reached ones, newest first, with their date; then the next of each kind, its ring
 * filling as you get closer; then the rest, dimmed. Without [totals], as for a single month, only the ones reached show.
 */
@Composable
private fun MilestoneGrid(reached: List<Milestone>, totals: Map<MilestoneType, Long>?) {
    val locale = LocalLocale.current.platformLocale
    val badges = MilestoneType.entries.flatMap { type ->
        val reachedAt = reached.filter { it.type == type }.associate { it.thresholdValue to it.reachedAtMs }
        val total = totals?.get(type)
        milestoneThresholds(type).mapNotNull { threshold ->
            val at = reachedAt[threshold]
            when {
                at != null -> MilestoneBadge(type, threshold, at, 1f)
                total == null -> null
                else -> MilestoneBadge(type, threshold, null, (total.toFloat() / threshold).coerceIn(0f, 1f))
            }
        }
    }.sortedWith(
        compareByDescending<MilestoneBadge> { it.reachedAt != null || it.progress >= 1f }
            .thenByDescending { it.reachedAt ?: 0L }
            .thenByDescending { it.progress }
    )
    if (badges.isEmpty()) return
    val numbers = NumberFormat.getIntegerInstance(locale)
    val dates = DateTimeFormatter.ofPattern("MMM d", locale)
    val ring = MaterialTheme.colorScheme.tertiary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        badges.chunked(3).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth()) {
                row.forEach { badge ->
                    val passed = badge.progress >= 1f
                    // Only the closest milestone not yet reached shows how far along it is.
                    val isNext = !passed && badges.none { it.type == badge.type && it.progress < 1f && it.threshold < badge.threshold }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f).alpha(if (passed || isNext) 1f else 0.4f).padding(bottom = 20.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(92.dp)) {
                            val fill = if (passed) 1f else if (isNext) badge.progress else 0f
                            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                                val ringWidth = 5.dp.toPx()
                                val radius = size.minDimension / 2 - ringWidth / 2
                                drawCircle(track, radius = radius, style = androidx.compose.ui.graphics.drawscope.Stroke(ringWidth))
                                if (fill > 0f) {
                                    drawArc(
                                        ring, startAngle = -90f, sweepAngle = 360f * fill, useCenter = false,
                                        topLeft = androidx.compose.ui.geometry.Offset(ringWidth / 2, ringWidth / 2),
                                        size = androidx.compose.ui.geometry.Size(size.width - ringWidth, size.height - ringWidth),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(ringWidth, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                    )
                                }
                                // Counter ticks inside the ring, lit as far as it's filled.
                                val outer = radius - ringWidth - 3.dp.toPx()
                                val inner = outer - 5.dp.toPx()
                                repeat(DIAL_TICKS) { tick ->
                                    val angle = Math.toRadians(tick * 360.0 / DIAL_TICKS - 90)
                                    val dx = kotlin.math.cos(angle).toFloat()
                                    val dy = kotlin.math.sin(angle).toFloat()
                                    drawLine(
                                        if (tick < DIAL_TICKS * fill) ring else track,
                                        start = center + androidx.compose.ui.geometry.Offset(dx * inner, dy * inner),
                                        end = center + androidx.compose.ui.geometry.Offset(dx * outer, dy * outer),
                                        strokeWidth = 2.dp.toPx(),
                                        cap = androidx.compose.ui.graphics.StrokeCap.Round
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    numbers.format(badge.threshold),
                                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                                    color = if (passed) ring else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                                Icon(
                                    painter = painterResource(
                                        if (badge.type == MilestoneType.MINUTES_PLAYED) R.drawable.lucide_ic_clock_3 else R.drawable.lucide_ic_disc_3
                                    ),
                                    contentDescription = null,
                                    tint = if (passed) ring else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp).size(12.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            when {
                                badge.reachedAt != null -> dates.format(Instant.ofEpochMilli(badge.reachedAt).atZone(ZoneId.systemDefault()))
                                isNext -> stringResource(AppR.string.milestone_progress, (badge.progress * 100).toInt())
                                passed -> ""
                                else -> stringResource(AppR.string.milestone_locked)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Text(
                            stringResource(
                                if (badge.type == MilestoneType.MINUTES_PLAYED) AppR.string.milestone_listening_time else AppR.string.milestone_tracks_completed
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            maxLines = 2
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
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
    onSavePlaylist: (() -> Unit)?
) {
    if (computed.topArtists.isNotEmpty()) {
        item {
            SectionHeader(stringResource(AppR.string.stats_most_played_artists))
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
            SectionHeader(stringResource(AppR.string.stats_most_played_tracks))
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tapScale(onViewAllMostPlayed)
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(AppR.string.stats_view_all_most_played),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_chevron_right),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                }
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
            SectionHeader(stringResource(AppR.string.stats_most_played_albums))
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

    if (milestoneTotals != null || milestones.isNotEmpty()) {
        item {
            SectionHeader(stringResource(AppR.string.stats_milestones))
            Spacer(Modifier.height(12.dp))
            MilestoneGrid(milestones, milestoneTotals)
        }
    }
}
