package `in`.caffeinelabs.cassettecat.ui.screens.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R as LucideR
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.MonthlyStats
import `in`.caffeinelabs.cassettecat.data.stats.monthKey
import `in`.caffeinelabs.cassettecat.data.stats.statsSongId
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import `in`.caffeinelabs.cassettecat.ui.components.ArtistImage
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

internal enum class StatsTab(val labelRes: Int) {
    OVERVIEW(AppR.string.stats_tab_overview),
    TRACKS(AppR.string.stats_tab_tracks),
    ARTISTS(AppR.string.stats_tab_artists),
    ALBUMS(AppR.string.stats_tab_albums),
    REWIND(AppR.string.stats_tab_rewind)
}

internal data class PeriodRecord(val stats: MonthlyStats, val computed: MonthComputed, val insights: PeriodInsights)

/** Days.from and Days.to are inclusive. */
internal sealed interface RecordPeriod {
    data object AllTime : RecordPeriod
    data class Year(override val year: Int) : RecordPeriod
    data class InMonth(val month: YearMonth) : RecordPeriod
    data class Days(val from: LocalDate, val to: LocalDate) : RecordPeriod

    val year: Int?
        get() = (this as? InMonth)?.month?.year

    /** Text, so it survives recreation. */
    val key: String
        get() = when (this) {
            AllTime -> "all"
            is Year -> year.toString()
            is InMonth -> month.toString()
            is Days -> "$from/$to"
        }

    companion object {
        fun of(key: String): RecordPeriod = runCatching {
            when {
                '/' in key -> Days(LocalDate.parse(key.substringBefore('/')), LocalDate.parse(key.substringAfter('/')))
                '-' in key -> InMonth(YearMonth.parse(key))
                else -> key.toIntOrNull()?.let(::Year) ?: AllTime
            }
        }.getOrDefault(AllTime)
    }
}

/** Ties keep play order; by plays, unplayed time is left out. */
internal fun <T> List<T>.rankedBy(byMinutes: Boolean, plays: (T) -> Int, listeningMs: (T) -> Long): List<T> =
    if (byMinutes) sortedByDescending(listeningMs) else filter { plays(it) > 0 }

/** Library songs count by id, others by their listens; ranked like the computer. */
internal fun periodRecord(months: Collection<MonthlyStats>, listens: List<Listen>, songsById: Map<String, Song>): PeriodRecord {
    val counts = mutableMapOf<String, Int>()
    val listeningMs = mutableMapOf<String, Long>()
    for (month in months) {
        month.songPlayCounts.forEach { (id, count) -> counts[id] = (counts[id] ?: 0) + count }
        month.songListeningMs.forEach { (id, ms) -> listeningMs[id] = (listeningMs[id] ?: 0L) + ms }
    }
    val stats = MonthlyStats(counts, months.sumOf { it.listeningMs }, listeningMs)

    // A rescan changes ids, so a missing id falls back to the song of the same name.
    val songsByKey = HashMap<String, Song>()
    songsById.values.forEach { songsByKey.putIfAbsent(songMatchKey(it.title, it.artist), it) }
    val songPlays = HashMap(counts)
    val songMs = HashMap(listeningMs)
    val listensOutsideLibrary = listens.filter { listen ->
        val id = listen.statsSongId
        if (id in songsById) return@filter false
        val song = songsByKey[songMatchKey(listen.title, listen.artist)] ?: return@filter true
        if (listen.counted) {
            songPlays.merge(id, -1, Int::plus)
            songPlays.merge(song.id, 1, Int::plus)
        }
        songMs.merge(id, -listen.ms, Long::plus)
        songMs.merge(song.id, listen.ms, Long::plus)
        false
    }

    // Time without a counted play still ranks by minutes.
    val playedSongs = (songPlays.keys + songMs.keys).mapNotNull { id ->
        songsById[id]?.let { SongStat(it, songPlays[id] ?: 0, songMs[id] ?: 0L) }
    }

    val topArtists = (playedSongs.flatMap { stat ->
        stat.song.artist.splitArtists().map { ArtistStat(it, stat.playCount, stat.listeningMs) }
    } + listensOutsideLibrary.flatMap { listen -> listen.artist.splitArtists().map { ArtistStat(it, if (listen.counted) 1 else 0, listen.ms) } })
        .groupBy { it.artist }
        .map { (artist, entries) -> ArtistStat(artist, entries.sumOf { it.playCount }, entries.sumOf { it.listeningMs }) }
        .filter { it.playCount > 0 || it.listeningMs > 0 }
        .sortedWith(compareByDescending<ArtistStat> { it.playCount }.thenByDescending { it.listeningMs })

    val topAlbums = playedSongs.groupBy { it.song.albumId }
        .map { (albumId, entries) ->
            AlbumStat(
                albumId = albumId,
                album = entries.first().song.album,
                playCount = entries.sumOf { it.playCount },
                listeningMs = entries.sumOf { it.listeningMs },
                artSong = entries.first().song
            )
        }
        .sortedWith(compareByDescending<AlbumStat> { it.playCount }.thenByDescending { it.listeningMs })

    val topSongs = playedSongs.sortedWith(compareByDescending<SongStat> { it.playCount }.thenByDescending { it.listeningMs })

    val topGenres = (playedSongs.mapNotNull { stat -> stat.song.genres.firstOrNull()?.let { GenreStat(it, stat.playCount, stat.listeningMs) } } +
        listensOutsideLibrary.filter { it.genre.isNotBlank() }.map { GenreStat(it.genre, if (it.counted) 1 else 0, it.ms) })
        .groupBy { genreKey(it.genre) }
        .map { (_, entries) ->
            val name = entries.groupBy { it.genre.trim() }.maxBy { (_, same) -> same.sumOf { it.playCount } }.key
            GenreStat(name, entries.sumOf { it.playCount }, entries.sumOf { it.listeningMs })
        }
        .filter { it.playCount > 0 || it.listeningMs > 0 }
        .sortedWith(compareByDescending<GenreStat> { it.playCount }.thenByDescending { it.listeningMs })

    val history = listens.filter { it.counted }.sortedByDescending { it.at }
    return PeriodRecord(stats, MonthComputed(topArtists, topAlbums, topSongs, topGenres, history), periodInsights(listens))
}

// Services name the same genre differently.
private val GENRE_FAMILIES = mapOf(
    "hiphop" to "hiphoprap", "rap" to "hiphoprap", "raphiphop" to "hiphoprap",
    "rb" to "rbsoul", "rnb" to "rbsoul", "randb" to "rbsoul", "rnbsoul" to "rbsoul"
)

internal fun genreKey(genre: String): String =
    genre.lowercase().filter { it.isLetterOrDigit() }.let { GENRE_FAMILIES[it] ?: it }

// Overview ranks by plays, so unplayed time isn't listed.
internal fun MonthComputed.summary() = copy(
    topSongs = topSongs.filter { it.playCount > 0 },
    topArtists = topArtists.filter { it.playCount > 0 }.take(10),
    topAlbums = topAlbums.filter { it.playCount > 0 }.take(10),
    topGenres = topGenres.filter { it.playCount > 0 }.take(5)
)

private const val CHART_SEGMENTS = 12
private const val GROWTH_STAGGER = 0.6f
private const val TOP_LIST_SIZE = 100

@Composable
internal fun MonthlyListeningChart(
    year: Int,
    monthlyStats: Map<String, MonthlyStats>,
    selected: YearMonth?,
    onSelect: ((YearMonth) -> Unit)?,
    onShare: () -> Unit
) {
    val locale = LocalLocale.current.platformLocale
    val months = Month.entries.map { YearMonth.of(year, it) }
    val listening = months.map { monthlyStats[it.toString()]?.listeningMs ?: 0L }
    // With no month picked, the busiest stands out.
    val busiest = if (selected == null && listening.any { it > 0 }) listening.indexOf(listening.max()) else -1

    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(AppR.string.stats_listening_by_month, year),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            PressDepthIconButton(
                iconRes = LucideR.drawable.lucide_ic_share_2,
                contentDescription = stringResource(AppR.string.stats_share_months),
                onClick = onShare
            )
        }
        Spacer(Modifier.height(4.dp))
        BoxWithConstraints {
            val spacing = 6.dp
            val style = MaterialTheme.typography.labelSmall
            val names = months.map { it.month.getDisplayName(TextStyle.SHORT, locale) }
            val room = with(LocalDensity.current) { ((maxWidth - spacing * (months.size - 1)) / months.size).toPx() }
            val measurer = rememberTextMeasurer()
            // Large text leaves room for initials only.
            val shownNames = if (names.all { measurer.measure(it, style, maxLines = 1).size.width <= room }) names
            else months.map { it.month.getDisplayName(TextStyle.NARROW_STANDALONE, locale) }
            LevelBars(
                values = listening,
                modifier = Modifier.fillMaxWidth().height(120.dp),
                spacing = spacing,
                litColor = { index ->
                    when {
                        months[index] == selected -> MaterialTheme.colorScheme.tertiary
                        index == busiest -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.75f)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    }
                },
                onTap = onSelect?.let { select -> { index: Int -> select(months[index]) } },
                label = { index ->
                    val fullName = months[index].month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                    Text(
                        shownNames[index],
                        modifier = Modifier.semantics { contentDescription = fullName },
                        style = style,
                        color = if (months[index] == selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            )
        }
    }
}

/** An empty column can't be tapped. */
@Composable
internal fun LevelBars(
    values: List<Long>,
    modifier: Modifier,
    spacing: Dp,
    litColor: @Composable (Int) -> Color,
    onTap: ((Int) -> Unit)? = null,
    label: (@Composable (Int) -> Unit)? = null
) {
    val most = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val colors = values.indices.map { litColor(it) }
    val entry = LocalRecordEntry.current
    var grownFor by rememberSaveable { mutableIntStateOf(-1) }
    val growth = remember { Animatable(if (grownFor == entry) 1f else 0f) }
    LaunchedEffect(entry) {
        if (grownFor != entry) {
            growth.snapTo(0f)
            growth.animateTo(1f, tween(900, easing = LinearEasing))
            grownFor = entry
        }
    }
    val unlit = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { index, value ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(if (onTap != null && value > 0) Modifier.tapScale { onTap(index) } else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                // Drawn rather than composed, as a chart holds hundreds of segments.
                Canvas(Modifier.fillMaxWidth().weight(1f)) {
                    val start = index.toFloat() / values.size * GROWTH_STAGGER
                    val rise = FastOutSlowInEasing.transform(((growth.value * (1 + GROWTH_STAGGER) - start)).coerceIn(0f, 1f))
                    val litSegments = if (value > 0) (value.toFloat() / most * CHART_SEGMENTS * rise).toInt().coerceAtLeast(1) else 0
                    val gap = 3.dp.toPx()
                    val segment = (size.height - gap * (CHART_SEGMENTS - 1)) / CHART_SEGMENTS
                    val corner = CornerRadius(2.dp.toPx())
                    repeat(CHART_SEGMENTS) { row ->
                        drawRoundRect(
                            color = if (CHART_SEGMENTS - row <= litSegments) colors[index] else unlit,
                            topLeft = Offset(0f, row * (segment + gap)),
                            size = Size(size.width, segment),
                            cornerRadius = corner
                        )
                    }
                }
                label?.let {
                    Spacer(Modifier.height(6.dp))
                    it(index)
                }
            }
        }
    }
}

@Composable
internal fun StatRankRow(
    rank: Int,
    title: String,
    detail: String,
    playCount: Int,
    onClick: () -> Unit,
    art: @Composable (Modifier) -> Unit,
    artShape: RoundedCornerShape = RoundedCornerShape(6.dp),
    // Shown instead of plays when ranked by time.
    listeningMs: Long? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().tapScale(onClick).padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            rank.toString().padStart(2, '0'),
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = IbmPlexMonoFontFamily),
            color = if (rank <= 3) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(32.dp)
        )
        Box(modifier = Modifier.size(48.dp).clip(artShape)) { art(Modifier.fillMaxSize()) }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            listeningMs?.let { formatRecordedMinutes(it).orEmpty() } ?: pluralStringResource(AppR.plurals.stats_plays, playCount, playCount),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun TopTracksTab(
    songs: List<SongStat>,
    onPlay: (SongStat) -> Unit,
    byMinutes: Boolean,
    header: @Composable () -> Unit,
    listBottomPadding: Dp
) {
    LazyColumn(contentPadding = PaddingValues(bottom = listBottomPadding + 24.dp)) {
        item(key = "header") { header() }
        itemsIndexed(songs.take(TOP_LIST_SIZE), key = { _, stat -> stat.song.id }) { index, stat ->
            StatRankRow(
                rank = index + 1,
                title = stat.song.title,
                detail = stat.song.artist,
                playCount = stat.playCount,
                onClick = { onPlay(stat) },
                art = { modifier -> AlbumArt(song = stat.song, modifier = modifier) },
                listeningMs = stat.listeningMs.takeIf { byMinutes }
            )
        }
    }
}

@Composable
internal fun TopArtistsTab(
    artists: List<ArtistStat>,
    onOpen: (String) -> Unit,
    byMinutes: Boolean,
    header: @Composable () -> Unit,
    listBottomPadding: Dp
) {
    LazyColumn(contentPadding = PaddingValues(bottom = listBottomPadding + 24.dp)) {
        item(key = "header") { header() }
        itemsIndexed(artists.take(TOP_LIST_SIZE), key = { _, stat -> "artist:${stat.artist}" }) { index, stat ->
            StatRankRow(
                rank = index + 1,
                title = stat.artist,
                detail = "",
                playCount = stat.playCount,
                onClick = { onOpen(stat.artist) },
                art = { modifier -> ArtistImage(artist = stat.artist, modifier = modifier) },
                artShape = RoundedCornerShape(24.dp),
                listeningMs = stat.listeningMs.takeIf { byMinutes }
            )
        }
    }
}

@Composable
internal fun TopAlbumsTab(
    albums: List<AlbumStat>,
    onOpen: (String) -> Unit,
    byMinutes: Boolean,
    header: @Composable () -> Unit,
    listBottomPadding: Dp
) {
    LazyColumn(contentPadding = PaddingValues(bottom = listBottomPadding + 24.dp)) {
        item(key = "header") { header() }
        itemsIndexed(albums.take(TOP_LIST_SIZE), key = { _, stat -> "album:${stat.albumId}" }) { index, stat ->
            StatRankRow(
                rank = index + 1,
                title = stat.album,
                detail = stat.artSong.artist,
                playCount = stat.playCount,
                onClick = { onOpen(stat.albumId) },
                art = { modifier -> AlbumArt(song = stat.artSong, modifier = modifier) },
                listeningMs = stat.listeningMs.takeIf { byMinutes }
            )
        }
    }
}

@Composable
internal fun HistoryTab(listens: List<Listen>, onPlay: (Listen) -> (() -> Unit)?, listBottomPadding: Dp) {
    val locale = LocalLocale.current.platformLocale
    val time = DateTimeFormatter.ofPattern("HH:mm", locale)
    val day = DateTimeFormatter.ofPattern("EEE, MMM d", locale)
    val today = LocalDate.now()
    val todayLabel = stringResource(AppR.string.stats_today)
    val yesterdayLabel = stringResource(AppR.string.stats_yesterday)
    LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = listBottomPadding + 24.dp)) {
        var lastDay: LocalDate? = null
        listens.forEachIndexed { index, listen ->
            val at = Instant.ofEpochMilli(listen.at).atZone(ZoneId.systemDefault())
            val date = at.toLocalDate()
            if (date != lastDay) {
                lastDay = date
                val label = when (date) {
                    today -> todayLabel
                    today.minusDays(1) -> yesterdayLabel
                    else -> day.format(date) + if (date.year != today.year) " ${date.year}" else ""
                }
                item(key = "day:$date") { SectionHeader(label) }
            }
            item(key = "listen:$index:${listen.at}") {
                StatTextRow(title = listen.title, detail = listen.artist, trailing = time.format(at), onClick = onPlay(listen))
            }
        }
    }
}
