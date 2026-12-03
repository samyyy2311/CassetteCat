package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.content.res.Resources
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.data.stats.MilestoneType
import `in`.caffeinelabs.cassettecat.data.stats.MonthlyStats
import java.text.NumberFormat
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Builds the share cards from the record, with the same words the Listening Record uses for the same things. */
internal class RecordCards(private val resources: Resources, private val locale: Locale) {
    private val numbers = NumberFormat.getIntegerInstance(locale)

    /** The period's label, as the record heads it: all time, a year's Rewind, a month, or [days] picked. */
    fun header(period: RecordPeriod, days: String?): String = when (period) {
        RecordPeriod.AllTime -> resources.getString(AppR.string.stats_recorded_all_time)
        is RecordPeriod.Year -> resources.getString(AppR.string.stats_recorded_rewind, period.year)
        is RecordPeriod.InMonth -> resources.getString(AppR.string.stats_recorded_month, monthName(period.month.month), period.month.year)
        is RecordPeriod.Days -> resources.getString(AppR.string.stats_recorded_days, days.orEmpty().uppercase(locale))
    }

    /**
     * The record's own pair: Overview, with the time and the top artists and songs, and Rhythm, with the days and when
     * the listening fell, by month for a year or the whole record and by hour for a month or days.
     */
    fun overview(
        header: String,
        record: PeriodRecord,
        chartYear: Int?,
        monthlyStats: Map<String, MonthlyStats>,
        songsById: Map<String, Song>
    ): List<RecordCard> {
        val plays = record.stats.songPlayCounts.values.sum()
        val overview = RecordCard(
            header = header,
            counter = record.stats.listeningMs / 60_000,
            unit = resources.getString(AppR.string.stats_unit_minutes),
            caption = resources.getString(AppR.string.stats_time_total),
            footer = playsFooter(plays),
            body = CardBody.Rows(
                listOf(
                    RowSection(title(AppR.string.poster_top_artists), record.computed.topArtists.take(10).map { CardRow(it.artist, null, null, artist = it.artist) }, 3, 3, round = true),
                    RowSection(title(AppR.string.poster_top_songs), record.computed.topSongs.take(10).map { CardRow(it.song.title, it.song.artist, null, song = it.song) }, 3, 3)
                )
            ),
            song = record.computed.topSongs.firstOrNull()?.song
        )
        val insights = record.insights
        val peak = peakHourText(insights.hourlyMs, locale)?.let { resources.getString(AppR.string.stats_listening_peak, it) }
        val longest = insights.longestRun?.days ?: 0
        val rhythm = if (chartYear != null) {
            val months = Month.entries.map { YearMonth.of(chartYear, it) }
            val minutes = months.map { monthlyStats[it.toString()]?.listeningMs ?: 0L }
            val busiest = months.getOrNull(minutes.indexOf(minutes.max()))?.takeIf { minutes.max() > 0 }
            RecordCard(
                header = header,
                counter = insights.daysListened.toLong(),
                unit = resources.getString(AppR.string.share_card_unit_days),
                caption = resources.getQuantityString(AppR.plurals.share_card_longest_run, longest, longest),
                footer = busiest?.let { resources.getString(AppR.string.stats_busiest_in, monthName(it.month)) } ?: playsFooter(plays),
                body = CardBody.Meters(title(AppR.string.stats_listening_by_month, chartYear), minutes, months.map { monthName(it.month) }, peak),
                song = busiest?.let { month ->
                    monthlyStats[month.toString()]?.songPlayCounts?.maxByOrNull { it.value }?.key?.let(songsById::get)
                } ?: overview.song
            )
        } else {
            val hours = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "j"), locale)
            RecordCard(
                header = header,
                counter = insights.daysListened.toLong(),
                unit = resources.getString(AppR.string.share_card_unit_days),
                caption = resources.getQuantityString(AppR.plurals.share_card_longest_run, longest, longest),
                footer = playsFooter(plays),
                body = CardBody.Meters(
                    resources.getString(AppR.string.stats_listening_clock),
                    insights.hourlyMs,
                    (0..23).map { hours.format(LocalTime.of(it, 0)).uppercase(locale) },
                    peak
                ),
                song = overview.song
            )
        }
        return listOf(overview, rhythm)
    }

    /** One of the top lists, ranked as its tab ranks it. */
    fun list(header: String, record: PeriodRecord, list: StatsList, byMinutes: Boolean): RecordCard {
        val rows: List<CardRow>
        val firstSong: Song?
        when (list) {
            StatsList.ARTISTS -> {
                val artists = record.computed.topArtists.rankedBy(byMinutes) { it.listeningMs }.take(10)
                rows = artists.map { CardRow(it.artist, null, count(it.playCount, it.listeningMs, byMinutes), artist = it.artist) }
                firstSong = artists.firstOrNull()?.let { top -> record.computed.topSongs.firstOrNull { top.artist in it.song.artist }?.song }
            }
            StatsList.ALBUMS -> {
                val albums = record.computed.topAlbums.rankedBy(byMinutes) { it.listeningMs }.take(10)
                rows = albums.map { CardRow(it.album, it.artSong.artist, count(it.playCount, it.listeningMs, byMinutes), song = it.artSong) }
                firstSong = albums.firstOrNull()?.artSong
            }
            else -> {
                val songs = record.computed.topSongs.rankedBy(byMinutes) { it.listeningMs }.take(10)
                rows = songs.map { CardRow(it.song.title, it.song.artist, count(it.playCount, it.listeningMs, byMinutes), song = it.song) }
                firstSong = songs.firstOrNull()?.song
            }
        }
        val titleRes = when (list) {
            StatsList.ARTISTS -> AppR.string.poster_top_artists
            StatsList.ALBUMS -> AppR.string.poster_top_albums
            else -> AppR.string.poster_top_songs
        }
        val plays = record.stats.songPlayCounts.values.sum()
        return RecordCard(
            header = header,
            counter = if (byMinutes) record.stats.listeningMs / 60_000 else plays.toLong(),
            unit = resources.getString(if (byMinutes) AppR.string.stats_unit_minutes else AppR.string.share_card_unit_plays),
            caption = resources.getString(titleRes),
            footer = playsFooter(plays),
            body = CardBody.Rows(listOf(RowSection(title(titleRes), rows, shown = 7, shownSquare = 5, round = list == StatsList.ARTISTS))),
            song = firstSong
        )
    }

    /** A year's months, each with the song played most in it. */
    fun months(header: String, year: Int, monthlyStats: Map<String, MonthlyStats>, titleOf: (String) -> Pair<String, String>?, songsById: Map<String, Song>): RecordCard {
        val months = Month.entries.map { YearMonth.of(year, it) }
        val minutes = months.map { monthlyStats[it.toString()]?.listeningMs ?: 0L }
        val rows = months.mapNotNull { month ->
            val top = monthlyStats[month.toString()]?.songPlayCounts?.filterValues { it > 0 }?.maxByOrNull { it.value }?.key ?: return@mapNotNull null
            val (title, artist) = titleOf(top) ?: return@mapNotNull null
            CardRow(title, artist, monthName(month.month), song = songsById[top])
        }
        val busiest = months.getOrNull(minutes.indexOf(minutes.max()))?.takeIf { minutes.max() > 0 }
        return RecordCard(
            header = header,
            counter = minutes.sum() / 60_000,
            unit = resources.getString(AppR.string.stats_unit_minutes),
            caption = resources.getString(AppR.string.poster_top_songs_by_month),
            footer = busiest?.let { resources.getString(AppR.string.stats_busiest_in, monthName(it.month)) }.orEmpty(),
            body = CardBody.Rows(listOf(RowSection(title(AppR.string.poster_top_songs_by_month), rows, shown = 12, shownSquare = 6))),
            song = rows.firstOrNull { it.song != null }?.song
        )
    }

    /** This week's songs so far. */
    fun week(header: String, songs: List<SongStat>, weekOf: String): RecordCard = RecordCard(
        header = header,
        counter = songs.sumOf { it.playCount }.toLong(),
        unit = resources.getString(AppR.string.share_card_unit_plays),
        caption = resources.getString(AppR.string.poster_this_week),
        footer = weekOf.uppercase(locale),
        body = CardBody.Rows(
            listOf(RowSection(title(AppR.string.poster_this_week), songs.map { CardRow(it.song.title, it.song.artist, count(it.playCount, it.listeningMs, false), song = it.song) }, 5, 5))
        ),
        song = songs.firstOrNull()?.song
    )

    /** A milestone reached, with what it was and when. */
    fun milestone(header: String, milestone: Milestone, label: String, reachedOn: String, song: Song?): RecordCard = RecordCard(
        header = header,
        counter = milestone.thresholdValue,
        unit = resources.getString(if (milestone.type == MilestoneType.MINUTES_PLAYED) AppR.string.stats_unit_minutes else AppR.string.share_card_unit_plays),
        caption = label,
        footer = resources.getString(AppR.string.poster_milestone).uppercase(locale),
        body = CardBody.Progress(1f, reachedOn),
        song = song
    )

    private fun title(res: Int, vararg args: Any) = resources.getString(res, *args).uppercase(locale)

    private fun monthName(month: Month) = month.getDisplayName(TextStyle.SHORT_STANDALONE, locale).uppercase(locale)

    private fun playsFooter(plays: Int) = resources.getString(AppR.string.share_card_plays_footer, numbers.format(plays))

    private fun count(plays: Int, ms: Long, byMinutes: Boolean) =
        if (byMinutes) resources.getString(AppR.string.stats_minutes, ms / 60_000)
        else resources.getQuantityString(AppR.plurals.stats_plays, plays, plays)
}
