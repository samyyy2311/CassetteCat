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

    /** The period as the card's heading: all time, a year, a month, or [days] picked. */
    fun label(period: RecordPeriod, days: String?): String = when (period) {
        RecordPeriod.AllTime -> resources.getString(AppR.string.stats_all_time)
        is RecordPeriod.Year -> resources.getString(AppR.string.share_card_year_label, period.year)
        is RecordPeriod.InMonth -> "${period.month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)} ${period.month.year}"
        is RecordPeriod.Days -> days.orEmpty()
    }

    /**
     * The record as a story, one idea a card: the totals with both top lists, the top artist, song and album each on
     * their own, a few highlights, the months for a year or the whole record, the hours of the day, the top genres, and
     * everything at once to share last.
     */
    fun overview(
        label: String,
        record: PeriodRecord,
        chartYear: Int?,
        monthlyStats: Map<String, MonthlyStats>,
        songsById: Map<String, Song>
    ): List<RecordCard> {
        val computed = record.computed
        val insights = record.insights
        val plays = record.stats.songPlayCounts.values.sum()
        val totalMs = record.stats.listeningMs.coerceAtLeast(1L)
        fun shareOf(ms: Long) = resources.getString(AppR.string.share_card_share, (ms * 100 / totalMs).toInt())
        val topArtist = computed.topArtists.firstOrNull()
        val topSong = computed.topSongs.firstOrNull()
        val topAlbum = computed.topAlbums.firstOrNull()
        val minutes = record.stats.listeningMs / 60_000

        val months = chartYear?.let { year -> Month.entries.map { YearMonth.of(year, it) } }.orEmpty()
        val monthMinutes = months.map { monthlyStats[it.toString()]?.listeningMs ?: 0L }
        val busiest = monthMinutes.indices.maxByOrNull { monthMinutes[it] }?.takeIf { monthMinutes[it] > 0 }?.let { months[it] }
        val busiestSong = busiest?.let { month -> monthlyStats[month.toString()]?.songPlayCounts?.maxByOrNull { it.value }?.key?.let(songsById::get) }
        val peak = peakHourText(insights.hourlyMs, locale)
        // A different top song on each card, in rank order; the top song's own card keeps the first, and the artist's and
        // album's play their own.
        val used = mutableSetOf<String>()
        topSong?.let { used += it.song.id }
        fun nextSong(preferred: List<Song> = emptyList()): Song? =
            (preferred + computed.topSongs.map { it.song }).firstOrNull { used.add(it.id) } ?: topSong?.song

        val cards = mutableListOf<RecordCard>()
        cards += RecordCard(
            label = label,
            art = listOfNotNull(topArtist?.let { artistArt(it.artist, computed.topSongs) } ?: topSong?.let { CardArt(song = it.song) }),
            body = CardBody.Sides(
                counter = CardCounter(
                    minutes,
                    resources.getString(AppR.string.share_card_unit_minutes),
                    (minutes / 1440).toInt().takeIf { it > 0 }?.let { resources.getQuantityString(AppR.plurals.share_card_days_of_music, it, numbers.format(it)) }
                ),
                a = RowSection(resources.getString(AppR.string.poster_top_artists), computed.topArtists.take(10).map { CardRow(it.artist, null, null, artistArt(it.artist, computed.topSongs)) }, 5),
                b = RowSection(resources.getString(AppR.string.poster_top_songs), computed.topSongs.take(10).map { CardRow(it.song.title, it.song.artist, null, CardArt(song = it.song)) }, 5)
            ),
            song = nextSong()
        )
        topArtist?.let { artist ->
            cards += RecordCard(
                label = label,
                art = listOf(artistArt(artist.artist, computed.topSongs)),
                body = CardBody.Spotlight(
                    resources.getString(AppR.string.share_card_top_artist),
                    artist.artist,
                    listOf(
                        "${minutesText(artist.listeningMs)} · ${playsText(artist.playCount)}",
                        shareOf(artist.listeningMs),
                        resources.getString(AppR.string.share_card_first_of_artists, numbers.format(computed.topArtists.size))
                    )
                ),
                song = nextSong(computed.topSongs.map { it.song }.filter { artist.artist in it.artist })
            )
        }
        topSong?.let { song ->
            cards += RecordCard(
                label = label,
                art = listOf(CardArt(song = song.song)),
                body = CardBody.Spotlight(
                    resources.getString(AppR.string.share_card_top_song),
                    song.song.title,
                    listOf(
                        song.song.artist,
                        playsText(song.playCount),
                        resources.getString(AppR.string.share_card_first_of_songs, numbers.format(computed.topSongs.size))
                    )
                ),
                song = song.song
            )
        }
        topAlbum?.let { album ->
            cards += RecordCard(
                label = label,
                art = listOf(CardArt(song = album.artSong)),
                body = CardBody.Spotlight(
                    resources.getString(AppR.string.share_card_top_album),
                    album.album,
                    listOf(
                        album.artSong.artist,
                        "${minutesText(album.listeningMs)} · ${shareOf(album.listeningMs)}",
                        resources.getString(AppR.string.share_card_first_of_albums, numbers.format(computed.topAlbums.size))
                    )
                ),
                song = nextSong(computed.topSongs.map { it.song }.filter { it.album == album.album } + album.artSong)
            )
        }
        val facts = listOfNotNull(
            computed.topGenres.firstOrNull()?.let { Fact(resources.getString(AppR.string.share_card_top_genre), it.genre, shareOf(it.listeningMs)) },
            busiest?.let {
                Fact(resources.getString(AppR.string.share_card_busiest_month), it.month.getDisplayName(TextStyle.FULL_STANDALONE, locale), minutesText(monthMinutes[it.monthValue - 1]))
            },
            peak?.let { Fact(resources.getString(AppR.string.share_card_peak_hour), it, null) },
            Fact(resources.getString(AppR.string.share_card_artists), numbers.format(computed.topArtists.size), null),
        ).take(4)
        cards += RecordCard(
            label = label,
            art = computed.topAlbums.take(4).map { CardArt(song = it.artSong) }.takeIf { it.size == 4 } ?: listOfNotNull(topSong?.let { CardArt(song = it.song) }),
            body = CardBody.Facts(facts),
            song = nextSong()
        )
        if (months.isNotEmpty()) {
            cards += RecordCard(
                label = label,
                art = emptyList(),
                body = CardBody.Meters(
                    counter = CardCounter(
                        minutes,
                        resources.getString(AppR.string.share_card_unit_minutes),
                        busiest?.let { resources.getString(AppR.string.share_card_most_in, it.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)) }
                    ),
                    values = monthMinutes,
                    labels = months.map { monthName(it.month) },
                    peak = busiest?.let { minutesText(monthMinutes[it.monthValue - 1]) },
                    repeatLabel = busiest?.let { resources.getString(AppR.string.share_card_on_repeat, it.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)) },
                    repeat = busiestSong?.let { CardRow(it.title, it.artist, null, CardArt(song = it)) }
                ),
                song = busiestSong?.also { used += it.id } ?: nextSong()
            )
        }
        val longest = insights.longestRun?.days ?: 0
        val hours = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "j"), locale)
        cards += RecordCard(
            label = label,
            art = emptyList(),
            body = CardBody.Meters(
                counter = CardCounter(
                    insights.daysListened.toLong(),
                    resources.getString(AppR.string.share_card_unit_days),
                    listOfNotNull(
                        resources.getQuantityString(AppR.plurals.share_card_longest_run, longest, longest),
                        peak?.let { resources.getString(AppR.string.stats_listening_peak, it) }
                    ).joinToString(" · ")
                ),
                values = insights.hourlyMs,
                labels = (0..23).map { hours.format(LocalTime.of(it, 0)).uppercase(locale) },
                peak = peak,
                repeatLabel = null,
                repeat = null
            ),
            song = nextSong()
        )
        if (computed.topGenres.size >= 3) {
            cards += RecordCard(
                label = label,
                art = emptyList(),
                body = CardBody.Names(
                    RowSection(
                        resources.getString(AppR.string.share_card_top_genres),
                        computed.topGenres.take(10).map { CardRow(it.genre, null, minutesText(it.listeningMs)) },
                        shown = 10
                    )
                ),
                song = nextSong()
            )
        }
        cards += RecordCard(
            label = label,
            art = computed.topArtists.take(6).map { artistArt(it.artist, computed.topSongs) },
            body = CardBody.Summary(
                counter = CardCounter(minutes, resources.getString(AppR.string.share_card_unit_minutes), null),
                a = RowSection(resources.getString(AppR.string.poster_top_artists), computed.topArtists.take(10).map { CardRow(it.artist, null, null, artistArt(it.artist, computed.topSongs)) }, 5, round = true),
                b = RowSection(resources.getString(AppR.string.poster_top_songs), computed.topSongs.take(10).map { CardRow(it.song.title, it.song.artist, null, CardArt(song = it.song)) }, 5),
                facts = listOfNotNull(
                    Fact(resources.getString(AppR.string.share_card_days_label), numbers.format(insights.daysListened), null),
                    computed.topGenres.firstOrNull()?.let { Fact(resources.getString(AppR.string.share_card_top_genre), it.genre, null) },
                    peak?.let { Fact(resources.getString(AppR.string.share_card_peak_hour), it, null) },
                    Fact(resources.getString(AppR.string.share_card_plays_label), numbers.format(plays), null)
                )
            ),
            song = topSong?.song
        )
        // Each card of the set in its own colour, in turn.
        return cards.mapIndexed { index, card -> card.copy(tone = index) }
    }

    /** One of the top lists, ranked as its tab ranks it. */
    fun list(label: String, record: PeriodRecord, list: StatsList, byMinutes: Boolean): RecordCard {
        val rows: List<CardRow>
        val lead: CardArt?
        val song: Song?
        when (list) {
            StatsList.ARTISTS -> {
                val artists = record.computed.topArtists.rankedBy(byMinutes) { it.listeningMs }.take(10)
                rows = artists.map { CardRow(it.artist, null, count(it.playCount, it.listeningMs, byMinutes), artistArt(it.artist, record.computed.topSongs)) }
                lead = artists.firstOrNull()?.let { artistArt(it.artist, record.computed.topSongs) }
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
            art = listOfNotNull(lead),
            body = CardBody.Rows(
                CardCounter(
                    if (byMinutes) record.stats.listeningMs / 60_000 else plays.toLong(),
                    resources.getString(if (byMinutes) AppR.string.share_card_unit_minutes else AppR.string.share_card_unit_plays),
                    null
                ),
                RowSection(resources.getString(titleRes), rows, shown = 5, round = list == StatsList.ARTISTS)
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
            art = rows.mapNotNull { it.art }.take(4).takeIf { it.size == 4 } ?: listOfNotNull(rows.firstNotNullOfOrNull { it.art }),
            body = CardBody.Rows(
                CardCounter(minutes.sum() / 60_000, resources.getString(AppR.string.share_card_unit_minutes), null),
                RowSection(resources.getString(AppR.string.poster_top_songs_by_month), rows, shown = 12)
            ),
            song = rows.firstNotNullOfOrNull { it.art?.song }
        )
    }

    /** This week's songs so far. */
    fun week(label: String, songs: List<SongStat>): RecordCard = RecordCard(
        label = label,
        art = listOfNotNull(songs.firstOrNull()?.let { CardArt(song = it.song) }),
        body = CardBody.Rows(
            CardCounter(songs.sumOf { it.playCount }.toLong(), resources.getString(AppR.string.share_card_unit_plays), null),
            RowSection(resources.getString(AppR.string.poster_this_week), songs.map { CardRow(it.song.title, it.song.artist, playsText(it.playCount), CardArt(song = it.song)) }, 5)
        ),
        song = songs.firstOrNull()?.song
    )

    /** A milestone reached, with what it was and when; an artist's shows their photo. */
    fun milestone(label: String, milestone: Milestone, what: String, reachedOn: String, song: Song?): RecordCard = RecordCard(
        label = label,
        art = listOfNotNull(milestone.artist?.let { CardArt(artist = it, song = song) } ?: song?.let { CardArt(song = it) }),
        body = CardBody.Progress(
            CardCounter(
                milestone.thresholdValue,
                resources.getString(if (milestone.type == MilestoneType.MINUTES_PLAYED) AppR.string.share_card_unit_minutes else AppR.string.share_card_unit_plays),
                what
            ),
            1f,
            reachedOn
        ),
        song = song
    )

    // An artist's photo, with their most played song to show its cover where there's no photo.
    private fun artistArt(artist: String, songs: List<SongStat>) = CardArt(artist = artist, song = songs.firstOrNull { artist in it.song.artist }?.song)

    private fun monthName(month: Month) = month.getDisplayName(TextStyle.SHORT_STANDALONE, locale).uppercase(locale)

    private fun playsText(plays: Int) = resources.getQuantityString(AppR.plurals.share_card_plays, plays, numbers.format(plays))

    private fun minutesText(ms: Long): String {
        val minutes = ms / 60_000
        return resources.getQuantityString(AppR.plurals.share_card_minutes, minutes.toInt(), numbers.format(minutes))
    }

    private fun count(plays: Int, ms: Long, byMinutes: Boolean) = if (byMinutes) minutesText(ms) else playsText(plays)
}
