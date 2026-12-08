package `in`.caffeinelabs.cassettecat.ui.screens.stats

import android.content.res.Resources
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.data.stats.MilestoneType
import `in`.caffeinelabs.cassettecat.data.stats.MonthlyStats
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists

/** Builds the share cards from the record, with the same words the Listening Record uses for the same things. */
internal class RecordCards(private val resources: Resources, private val locale: Locale) {
    private val numbers = NumberFormat.getIntegerInstance(locale)

    /** The period as the card's heading: all time, a year, a month, or [days] picked. */
    fun label(period: RecordPeriod, days: String?): String = when (period) {
        RecordPeriod.AllTime -> resources.getString(AppR.string.stats_all_time)
        is RecordPeriod.Year -> resources.getString(AppR.string.share_card_year_label, period.year % 100)
        is RecordPeriod.InMonth -> resources.getString(
            AppR.string.share_card_month_label,
            period.month.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale),
            period.month.year % 100
        )
        is RecordPeriod.Days -> days.orEmpty()
    }

    /**
     * The record as a story, one idea a card: the minutes, the top artist, song and album each on their own, a few
     * highlights, the busiest month for a year or the whole record, the hour listened most, the top genres, and
     * everything at once to share last. [newArtists] are those first heard in the period, where it's known.
     */
    fun overview(
        label: String,
        record: PeriodRecord,
        chartYear: Int?,
        monthlyStats: Map<String, MonthlyStats>,
        songsById: Map<String, Song>,
        newArtists: List<NewArtist>? = null,
        period: RecordPeriod
    ): List<RecordCard> {
        val computed = record.computed
        val insights = record.insights
        val totalMs = record.stats.listeningMs.coerceAtLeast(1L)
        // A small share keeps a decimal, so a song played now and then doesn't read as none at all.
        fun percentOf(ms: Long): String {
            val percent = ms * 100.0 / totalMs
            val digits = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = if (percent < 10) 1 else 0 }
            return resources.getString(AppR.string.share_card_percent, digits.format(percent))
        }
        // Minutes, plays and share of the whole, as a spotlight's three figures.
        fun figures(ms: Long, plays: Int) = listOf(
            Fact(resources.getString(AppR.string.share_card_stat_minutes), numbers.format(ms / 60_000), null),
            Fact(resources.getString(AppR.string.share_card_stat_plays), numbers.format(plays), null),
            Fact(resources.getString(AppR.string.share_card_stat_share), percentOf(ms), null)
        )
        // Each leads by plays, like the "of" counts beside them, so time heard without a counted play never leads.
        val topArtist = computed.topArtists.firstOrNull { it.playCount > 0 }
        val topSong = computed.topSongs.firstOrNull { it.playCount > 0 }
        val topAlbum = computed.topAlbums.firstOrNull { it.playCount > 0 }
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
            preferred.firstOrNull { used.add(it.id) }
                ?: preferred.firstOrNull()
                ?: computed.topSongs.map { it.song }.firstOrNull { used.add(it.id) }
                ?: topSong?.song

        val span = when (period) {
            is RecordPeriod.Year -> period.year.toString()
            is RecordPeriod.InMonth -> period.month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
            else -> null
        }
        val cards = mutableListOf<RecordCard>()
        cards += RecordCard(
            label = label,
            art = emptyList(),
            body = CardBody.Total(
                CardCounter(
                    minutes,
                    span?.let { resources.getString(AppR.string.share_card_minutes_in, it) } ?: resources.getString(AppR.string.share_card_unit_minutes),
                    if (period == RecordPeriod.AllTime) sinceLine(minutes, monthlyStats, insights) else minutesLine(minutes)
                ),
                eyebrow = resources.getString(AppR.string.share_card_listened_for),
                covers = computed.topAlbums.filter { it.playCount > 0 }.take(8).map { CardArt(song = it.artSong) },
                faces = computed.topArtists.filter { it.playCount > 0 }.take(8).map { artistArt(it.artist, computed.topSongs) }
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
                    details = listOf(resources.getString(AppR.string.share_card_first_of_artists, numbers.format(computed.topArtists.count { it.playCount > 0 }))),
                    stats = figures(artist.listeningMs, artist.playCount)
                ),
                song = nextSong(computed.topSongs.map { it.song }.filter { it.isBy(artist.artist) })
            )
        }
        topSong?.let { song ->
            cards += RecordCard(
                label = label,
                // The top song in front of the next four, one cover an album.
                art = computed.topSongs.map { it.song }.distinctBy { it.album to it.artist }.take(5).map { CardArt(song = it) },
                body = CardBody.Spotlight(
                    resources.getString(AppR.string.share_card_top_song),
                    song.song.title,
                    details = listOf(song.song.artist, resources.getString(AppR.string.share_card_first_of_songs, numbers.format(computed.topSongs.count { it.playCount > 0 }))),
                    stats = figures(song.listeningMs, song.playCount),
                    next = computed.topSongs.filter { it.playCount > 0 }.drop(1).take(4).map { CardRow(it.song.title, it.song.artist, null) },
                    covers = CoverLayout.FAN
                ),
                song = song.song
            )
        }
        topAlbum?.let { album ->
            cards += RecordCard(
                label = label,
                art = computed.topAlbums.take(6).map { CardArt(song = it.artSong) },
                body = CardBody.Spotlight(
                    resources.getString(AppR.string.share_card_top_album),
                    album.album,
                    details = listOf(album.artSong.artist, resources.getString(AppR.string.share_card_first_of_albums, numbers.format(computed.topAlbums.count { it.playCount > 0 }))),
                    stats = figures(album.listeningMs, album.playCount),
                    next = computed.topAlbums.filter { it.playCount > 0 }.drop(1).take(4).map { CardRow(it.album, it.artSong.artist, null) },
                    covers = CoverLayout.MOSAIC
                ),
                song = nextSong(computed.topSongs.map { it.song }.filter { it.albumId == album.albumId } + album.artSong)
            )
        }
        val day = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd"), locale)
        val facts = listOfNotNull(
            insights.busiestDay?.let { (date, ms) ->
                Fact(
                    resources.getString(AppR.string.share_card_busiest_day),
                    day.format(date),
                    minutesText(ms),
                    insights.busiestDaySong?.let(songsById::get)?.let { CardArt(song = it) }
                )
            },
            insights.longestRun?.takeIf { it.days > 1 }?.let { run ->
                Fact(
                    resources.getString(AppR.string.share_card_longest_streak),
                    resources.getQuantityString(AppR.plurals.stats_days, run.days, run.days),
                    "${day.format(run.first)} – ${day.format(run.last)}",
                    insights.longestRunSong?.let(songsById::get)?.let { CardArt(song = it) }
                )
            },
            newArtists?.takeIf { it.isNotEmpty() }?.let {
                Fact(resources.getString(AppR.string.share_card_new_artists), numbers.format(it.size), null, artistArt(it.first().artist, computed.topSongs))
            } ?: Fact(
                resources.getString(AppR.string.share_card_artists),
                numbers.format(computed.topArtists.count { it.playCount > 0 }),
                null,
                faces = computed.topArtists.filter { it.playCount > 0 }.take(4).map { artistArt(it.artist, computed.topSongs) }
            ),
            computed.topGenres.firstOrNull()?.let { genre ->
                Fact(
                    genre.genre,
                    percentOf(genre.listeningMs),
                    resources.getString(AppR.string.share_card_stat_share),
                    // Its top song other than the year's, which has a card of its own.
                    computed.topSongs.firstOrNull { it.song.genres.firstOrNull() == genre.genre && it.song.id != topSong?.song?.id }?.let { CardArt(song = it.song) }
                )
            }
        ).take(4)
        cards += RecordCard(
            label = label,
            art = emptyList(),
            body = CardBody.Facts(resources.getString(AppR.string.share_card_highlights), facts),
            song = nextSong()
        )
        if (months.isNotEmpty()) {
            cards += RecordCard(
                label = label,
                art = emptyList(),
                body = CardBody.Meters(
                    // The month leads; with none busier than another, the minutes do.
                    counter = busiest?.let {
                        CardCounter(
                            monthMinutes[it.monthValue - 1] / 60_000,
                            // The whole record's card shows its latest year, so the year is named.
                            resources.getString(AppR.string.share_card_busiest_unit, it.year),
                            resources.getString(AppR.string.share_card_month_minutes, minutesText(monthMinutes[it.monthValue - 1])),
                            headline = it.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                        )
                    } ?: CardCounter(minutes, resources.getString(AppR.string.share_card_unit_minutes), null),
                    values = monthMinutes,
                    labels = months.map { it.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale) },
                    peak = busiest?.let { minutesText(monthMinutes[it.monthValue - 1]) },
                    repeatLabel = busiest?.let { resources.getString(AppR.string.share_card_on_repeat, it.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)) },
                    repeat = busiestSong?.let { CardRow(it.title, it.artist, null, CardArt(song = it)) }
                ),
                song = busiestSong?.also { used += it.id } ?: nextSong()
            )
        }
        val hours = DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "j"), locale)
        cards += RecordCard(
            label = label,
            art = emptyList(),
            body = CardBody.Meters(
                // The hour leads; with no single listens to place in the day, the days listened do.
                counter = peak?.let { CardCounter(0, resources.getString(AppR.string.share_card_hour_unit), null, headline = it) }
                    ?: CardCounter(insights.daysListened.toLong(), resources.getString(AppR.string.share_card_unit_days), null),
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
                        // Ranked by the minutes each shows.
                        computed.topGenres.take(10).sortedByDescending { it.listeningMs }
                            .map { CardRow(it.genre, null, minutesText(it.listeningMs)) },
                        shown = 10
                    )
                ),
                song = nextSong()
            )
        }
        cards += RecordCard(
            label = label,
            art = computed.topAlbums.take(5).map { CardArt(song = it.artSong) },
            body = CardBody.Summary(
                counter = CardCounter(minutes, resources.getString(AppR.string.share_card_unit_minutes), null),
                a = RowSection(resources.getString(AppR.string.poster_top_artists), computed.topArtists.filter { it.playCount > 0 }.take(5).map { CardRow(it.artist, null, null) }, 5),
                b = RowSection(resources.getString(AppR.string.poster_top_songs), computed.topSongs.filter { it.playCount > 0 }.take(5).map { CardRow(it.song.title, null, null) }, 5),
                facts = listOfNotNull(
                    computed.topGenres.firstOrNull()?.let { Fact(resources.getString(AppR.string.share_card_top_genre), it.genre, null) },
                    peak?.let { Fact(resources.getString(AppR.string.share_card_peak_hour), it, null) },
                    Fact(resources.getString(AppR.string.share_card_days_label), numbers.format(insights.daysListened), null)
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
                val artists = record.computed.topArtists.rankedBy(byMinutes, { it.playCount }) { it.listeningMs }.take(10)
                rows = artists.map { CardRow(it.artist, null, count(it.playCount, it.listeningMs, byMinutes), artistArt(it.artist, record.computed.topSongs)) }
                lead = artists.firstOrNull()?.let { artistArt(it.artist, record.computed.topSongs) }
                song = artists.firstOrNull()?.let { top -> record.computed.topSongs.firstOrNull { it.song.isBy(top.artist) }?.song }
            }
            StatsList.ALBUMS -> {
                val albums = record.computed.topAlbums.rankedBy(byMinutes, { it.playCount }) { it.listeningMs }.take(10)
                rows = albums.map { CardRow(it.album, it.artSong.artist, count(it.playCount, it.listeningMs, byMinutes), CardArt(song = it.artSong)) }
                lead = albums.firstOrNull()?.let { CardArt(song = it.artSong) }
                song = albums.firstOrNull()?.artSong
            }
            else -> {
                val songs = record.computed.topSongs.rankedBy(byMinutes, { it.playCount }) { it.listeningMs }.take(10)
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
            // Twelve rows need the whole card, so the covers are in the rows rather than across the top.
            art = emptyList(),
            body = CardBody.Rows(
                CardCounter(minutes.sum() / 60_000, resources.getString(AppR.string.share_card_unit_minutes), null),
                // In the year's order, so not numbered as a ranking.
                RowSection(resources.getString(AppR.string.poster_top_songs_by_month), rows, shown = 12, ranked = false)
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
    // What the minutes come to, in a measure that suits how many there are: albums of 45 minutes, films of two hours,
    // ten-hour flights, days, forty-hour weeks, weeks, months of 30 days, and past that a share of the year.
    private fun minutesLine(minutes: Long): String? {
        fun line(res: Int, each: Long) = (minutes / each).toInt().let { resources.getQuantityString(res, it, numbers.format(it)) }
        // Each measure starts once there's at least one whole of it.
        return when {
            minutes < 45 -> null
            minutes < 400 -> line(AppR.plurals.share_card_line_albums, 45)
            minutes < 1_000 -> line(AppR.plurals.share_card_line_films, 120)
            minutes < 3_000 -> line(AppR.plurals.share_card_line_flights, 600)
            minutes < 5_000 -> line(AppR.plurals.share_card_line_days, 1_440)
            minutes < 10_080 -> line(AppR.plurals.share_card_line_work_weeks, 2_400)
            minutes < 50_000 -> line(AppR.plurals.share_card_line_weeks, 10_080)
            minutes < 100_000 -> line(AppR.plurals.share_card_line_months, 43_200)
            else -> resources.getString(AppR.string.share_card_line_year, numbers.format(minutes * 100 / 525_600))
        }
    }

    private fun sinceLine(minutes: Long, monthlyStats: Map<String, MonthlyStats>, insights: PeriodInsights): String {
        val today = LocalDate.now()
        val firstMonth = monthlyStats.keys.minOrNull()?.let { runCatching { YearMonth.parse(it).atDay(1) }.getOrNull() }
        val first = listOfNotNull(firstMonth, insights.runs.firstOrNull()?.first).minOrNull() ?: today
        // At least a day, in case a listen is dated ahead of the phone's clock.
        val perDay = minutes / (ChronoUnit.DAYS.between(first, today) + 1).coerceAtLeast(1)
        val since = "${first.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)} ${first.year}"
        return if (perDay >= 60) {
            val hours = ((perDay + 30) / 60).toInt()
            resources.getQuantityString(AppR.plurals.share_card_line_since_hours, hours, numbers.format(hours), since)
        } else {
            resources.getQuantityString(AppR.plurals.share_card_line_since_minutes, perDay.toInt(), numbers.format(perDay), since)
        }
    }

    private fun artistArt(artist: String, songs: List<SongStat>) = CardArt(artist = artist, song = songs.firstOrNull { it.song.isBy(artist) }?.song)

    private fun monthName(month: Month) = month.getDisplayName(TextStyle.SHORT_STANDALONE, locale).uppercase(locale)

    private fun playsText(plays: Int) = resources.getQuantityString(AppR.plurals.share_card_plays, plays, numbers.format(plays))

    private fun minutesText(ms: Long): String {
        if (ms in 1 until 60_000) return resources.getString(AppR.string.stats_under_a_minute)
        val minutes = ms / 60_000
        return resources.getQuantityString(AppR.plurals.share_card_minutes, minutes.toInt(), numbers.format(minutes))
    }

    private fun count(plays: Int, ms: Long, byMinutes: Boolean) = if (byMinutes) minutesText(ms) else playsText(plays)
}

/** Whether [artist] is one of the song's credited artists, as a whole name rather than part of one. */
internal fun Song.isBy(artist: String): Boolean = this.artist.splitArtists().any { it.equals(artist, ignoreCase = true) }
