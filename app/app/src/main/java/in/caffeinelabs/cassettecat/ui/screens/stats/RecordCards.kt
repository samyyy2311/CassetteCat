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

    /** The period on the card's label tab: all time, a year's Rewind, a month, or [days] picked. */
    fun label(period: RecordPeriod, days: String?): String = when (period) {
        RecordPeriod.AllTime -> resources.getString(AppR.string.stats_all_time).uppercase(locale)
        is RecordPeriod.Year -> resources.getString(AppR.string.share_card_rewind_label, period.year)
        is RecordPeriod.InMonth -> "${monthName(period.month.month)} ${period.month.year}"
        is RecordPeriod.Days -> days.orEmpty().uppercase(locale)
    }

    /**
     * The record's own set: Overview with its two sides, Top moments, and Rhythm, by month for a year or the whole
     * record and by hour for a month or days.
     */
    fun overview(
        label: String,
        record: PeriodRecord,
        chartYear: Int?,
        monthlyStats: Map<String, MonthlyStats>,
        songsById: Map<String, Song>
    ): List<RecordCard> {
        val computed = record.computed
        val plays = record.stats.songPlayCounts.values.sum()
        val topArtist = computed.topArtists.firstOrNull()
        val topSong = computed.topSongs.firstOrNull()
        val topAlbum = computed.topAlbums.firstOrNull()
        val minutes = record.stats.listeningMs / 60_000
        val overview = RecordCard(
            label = label,
            footer = playsFooter(plays),
            art = listOfNotNull(topArtist?.let { CardArt(artist = it.artist) } ?: topSong?.let { CardArt(song = it.song) }),
            body = CardBody.Sides(
                counter = CardCounter(minutes, unitMinutes(), resources.getString(AppR.string.stats_time_total)),
                a = RowSection(side(AppR.string.share_card_side_a), computed.topArtists.take(10).map { CardRow(it.artist, null, null, CardArt(artist = it.artist)) }, 5),
                b = RowSection(side(AppR.string.share_card_side_b), computed.topSongs.take(10).map { CardRow(it.song.title, it.song.artist, null, CardArt(song = it.song)) }, 5),
                extraLabel = resources.getString(AppR.string.share_card_top_genre),
                extraValue = computed.topGenres.firstOrNull()?.genre
            ),
            song = topSong?.song
        )

        val months = chartYear?.let { year -> Month.entries.map { YearMonth.of(year, it) } }.orEmpty()
        val monthMinutes = months.map { monthlyStats[it.toString()]?.listeningMs ?: 0L }
        val busiest = monthMinutes.indices.maxByOrNull { monthMinutes[it] }?.takeIf { monthMinutes[it] > 0 }?.let { months[it] }
        val busiestSong = busiest?.let { month -> monthlyStats[month.toString()]?.songPlayCounts?.maxByOrNull { it.value }?.key?.let(songsById::get) }

        val moments = RecordCard(
            label = label,
            footer = resources.getString(AppR.string.share_card_top_moments).uppercase(locale),
            art = listOfNotNull(
                topArtist?.let { CardArt(artist = it.artist) },
                topSong?.let { CardArt(song = it.song) },
                topAlbum?.let { CardArt(song = it.artSong) },
                (busiestSong ?: computed.topSongs.getOrNull(1)?.song)?.let { CardArt(song = it) }
            ),
            body = CardBody.Facts(
                listOfNotNull(
                    topArtist?.let { Fact(resources.getString(AppR.string.share_card_top_artist), it.artist, minutesText(it.listeningMs)) },
                    topSong?.let { Fact(resources.getString(AppR.string.share_card_top_song), it.song.title, playsText(it.playCount)) },
                    topAlbum?.let { Fact(resources.getString(AppR.string.share_card_top_album), it.album, minutesText(it.listeningMs)) },
                    busiest?.let {
                        Fact(
                            resources.getString(AppR.string.share_card_busiest_month),
                            it.month.getDisplayName(TextStyle.FULL_STANDALONE, locale),
                            minutesText(monthMinutes[it.monthValue - 1])
                        )
                    }
                )
            ),
            song = topAlbum?.artSong ?: topSong?.song
        )

        val insights = record.insights
        val longest = insights.longestRun?.days ?: 0
        val peak = peakHourText(insights.hourlyMs, locale)
        val caption = listOfNotNull(
            resources.getQuantityString(AppR.plurals.share_card_longest_run, longest, longest),
            peak?.let { resources.getString(AppR.string.stats_listening_peak, it).replaceFirstChar { c -> c.lowercase(locale) } }
        ).joinToString(" · ")
        val counter = CardCounter(insights.daysListened.toLong(), resources.getString(AppR.string.share_card_unit_days), caption)
        val rhythm = if (months.isNotEmpty()) {
            RecordCard(
                label = label,
                footer = busiest?.let { resources.getString(AppR.string.stats_busiest_in, monthName(it.month)) } ?: playsFooter(plays),
                art = emptyList(),
                body = CardBody.Meters(
                    counter = counter,
                    values = monthMinutes,
                    labels = months.map { monthName(it.month) },
                    repeatLabel = busiest?.let { resources.getString(AppR.string.share_card_on_repeat, monthName(it.month)) },
                    repeat = busiestSong?.let { CardRow(it.title, it.artist, null, CardArt(song = it)) }
                ),
                song = busiestSong ?: topSong?.song
            )
        } else {
            val hours = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "j"), locale)
            RecordCard(
                label = label,
                footer = playsFooter(plays),
                art = emptyList(),
                body = CardBody.Meters(
                    counter = counter,
                    values = insights.hourlyMs,
                    labels = (0..23).map { hours.format(LocalTime.of(it, 0)).uppercase(locale) },
                    repeatLabel = topSong?.let { resources.getString(AppR.string.share_card_most_played) },
                    repeat = topSong?.let { CardRow(it.song.title, it.song.artist, null, CardArt(song = it.song)) }
                ),
                song = topSong?.song
            )
        }
        return listOf(overview, moments, rhythm)
    }

    /** One of the top lists, ranked as its tab ranks it. */
    fun list(label: String, record: PeriodRecord, list: StatsList, byMinutes: Boolean): RecordCard {
        val rows: List<CardRow>
        val lead: CardArt?
        val song: Song?
        when (list) {
            StatsList.ARTISTS -> {
                val artists = record.computed.topArtists.rankedBy(byMinutes) { it.listeningMs }.take(10)
                rows = artists.map { CardRow(it.artist, null, count(it.playCount, it.listeningMs, byMinutes), CardArt(artist = it.artist)) }
                lead = artists.firstOrNull()?.let { CardArt(artist = it.artist) }
                song = artists.firstOrNull()?.let { top -> record.computed.topSongs.firstOrNull { top.artist in it.song.artist }?.song }
            }
            StatsList.ALBUMS -> {
                val albums = record.computed.topAlbums.rankedBy(byMinutes) { it.listeningMs }.take(10)
                rows = albums.map { CardRow(it.album, it.artSong.artist, count(it.playCount, it.listeningMs, byMinutes), CardArt(song = it.artSong)) }
                lead = albums.firstOrNull()?.let { CardArt(song = it.artSong) }
                song = albums.firstOrNull()?.artSong
            }
            else -> {
                val songs = record.computed.topSongs.rankedBy(byMinutes) { it.listeningMs }.take(10)
                rows = songs.map { CardRow(it.song.title, it.song.artist, count(it.playCount, it.listeningMs, byMinutes), CardArt(song = it.song)) }
                lead = songs.firstOrNull()?.let { CardArt(song = it.song) }
                song = songs.firstOrNull()?.song
            }
        }
        val titleRes = when (list) {
            StatsList.ARTISTS -> AppR.string.poster_top_artists
            StatsList.ALBUMS -> AppR.string.poster_top_albums
            else -> AppR.string.poster_top_songs
        }
        val plays = record.stats.songPlayCounts.values.sum()
        return RecordCard(
            label = label,
            footer = playsFooter(plays),
            art = listOfNotNull(lead),
            body = CardBody.Rows(
                CardCounter(
                    if (byMinutes) record.stats.listeningMs / 60_000 else plays.toLong(),
                    if (byMinutes) unitMinutes() else resources.getString(AppR.string.share_card_unit_plays),
                    null
                ),
                RowSection(side(titleRes), rows, shown = 5, round = list == StatsList.ARTISTS)
            ),
            song = song
        )
    }

    /** A year's months, each with the song played most in it. */
    fun months(label: String, year: Int, monthlyStats: Map<String, MonthlyStats>, titleOf: (String) -> Pair<String, String>?, songsById: Map<String, Song>): RecordCard {
        val months = Month.entries.map { YearMonth.of(year, it) }
        val minutes = months.map { monthlyStats[it.toString()]?.listeningMs ?: 0L }
        val rows = months.mapNotNull { month ->
            val top = monthlyStats[month.toString()]?.songPlayCounts?.filterValues { it > 0 }?.maxByOrNull { it.value }?.key ?: return@mapNotNull null
            val (title, artist) = titleOf(top) ?: return@mapNotNull null
            CardRow(title, artist, monthName(month.month), songsById[top]?.let { CardArt(song = it) })
        }
        val busiest = months.getOrNull(minutes.indexOf(minutes.max()))?.takeIf { minutes.max() > 0 }
        return RecordCard(
            label = label,
            footer = busiest?.let { resources.getString(AppR.string.stats_busiest_in, monthName(it.month)) }.orEmpty(),
            art = rows.mapNotNull { it.art }.take(4).takeIf { it.size == 4 } ?: listOfNotNull(rows.firstNotNullOfOrNull { it.art }),
            body = CardBody.Rows(
                CardCounter(minutes.sum() / 60_000, unitMinutes(), null),
                RowSection(side(AppR.string.poster_top_songs_by_month), rows, shown = 12)
            ),
            song = rows.firstNotNullOfOrNull { it.art?.song }
        )
    }

    /** This week's songs so far. */
    fun week(label: String, songs: List<SongStat>): RecordCard = RecordCard(
        label = label,
        footer = resources.getString(AppR.string.poster_this_week).uppercase(locale),
        art = listOfNotNull(songs.firstOrNull()?.let { CardArt(song = it.song) }),
        body = CardBody.Rows(
            CardCounter(songs.sumOf { it.playCount }.toLong(), resources.getString(AppR.string.share_card_unit_plays), null),
            RowSection(side(AppR.string.poster_this_week), songs.map { CardRow(it.song.title, it.song.artist, playsText(it.playCount), CardArt(song = it.song)) }, 5)
        ),
        song = songs.firstOrNull()?.song
    )

    /** A milestone reached, with what it was and when; an artist's shows their photo. */
    fun milestone(label: String, milestone: Milestone, what: String, reachedOn: String, song: Song?): RecordCard = RecordCard(
        label = label,
        footer = resources.getString(AppR.string.poster_milestone).uppercase(locale),
        art = listOfNotNull(milestone.artist?.let { CardArt(artist = it) } ?: song?.let { CardArt(song = it) }),
        body = CardBody.Progress(
            CardCounter(
                milestone.thresholdValue,
                if (milestone.type == MilestoneType.MINUTES_PLAYED) unitMinutes() else resources.getString(AppR.string.share_card_unit_plays),
                what
            ),
            1f,
            reachedOn
        ),
        song = song
    )

    private fun side(res: Int) = resources.getString(res).uppercase(locale)

    private fun unitMinutes() = resources.getString(AppR.string.stats_unit_minutes)

    private fun monthName(month: Month) = month.getDisplayName(TextStyle.SHORT_STANDALONE, locale).uppercase(locale)

    private fun playsFooter(plays: Int) = resources.getString(AppR.string.share_card_plays_footer, numbers.format(plays))

    private fun playsText(plays: Int) = resources.getQuantityString(AppR.plurals.stats_plays, plays, plays)

    private fun minutesText(ms: Long) = resources.getString(AppR.string.stats_minutes, ms / 60_000)

    private fun count(plays: Int, ms: Long, byMinutes: Boolean) = if (byMinutes) minutesText(ms) else playsText(plays)
}
