package `in`.caffeinelabs.cassettecat

import android.net.Uri
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.albumDisc
import `in`.caffeinelabs.cassettecat.data.library.byAlbumInOrder
import `in`.caffeinelabs.cassettecat.data.library.inAlbumOrder
import `in`.caffeinelabs.cassettecat.data.library.leadingNumber
import `in`.caffeinelabs.cassettecat.data.library.trackAndDisc
import `in`.caffeinelabs.cassettecat.data.streaming.SavedSong
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import `in`.caffeinelabs.cassettecat.ui.screens.library.AlbumGroup
import `in`.caffeinelabs.cassettecat.ui.screens.library.AlbumSortOrder
import `in`.caffeinelabs.cassettecat.ui.screens.library.SongSortOrder
import `in`.caffeinelabs.cassettecat.ui.screens.library.SortDirection
import `in`.caffeinelabs.cassettecat.ui.screens.library.comparator
import `in`.caffeinelabs.cassettecat.ui.screens.library.groupedByAlbum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumOrderTest {
    private fun song(title: String, track: Int? = null, disc: Int? = null, album: String = "a") =
        Song(title, title, "Artist", "Album", album, 1_000L, org.mockito.Mockito.mock(Uri::class.java), MusicSource.Local, trackNumber = track, discNumber = disc)

    @Test
    fun trackNumbersAreReadPlainOrWithTheDiscPackedIn() {
        assertEquals(3 to null, trackAndDisc(3))
        assertEquals(3 to 1, trackAndDisc(1003))
        assertEquals(12 to 2, trackAndDisc(2012))
        assertEquals(3 to 2, trackAndDisc(1003, 2))
        assertEquals(null to 1, trackAndDisc(1000))
        assertEquals(null to null, trackAndDisc(0))
        assertEquals(null to null, trackAndDisc(null))
        assertEquals(2, leadingNumber("2/3"))
        assertEquals(1, leadingNumber(" 1 "))
        assertNull(leadingNumber("0"))
        assertNull(leadingNumber(""))
        assertNull(leadingNumber(null))
    }

    @Test
    fun albumSongsGoByDiscThenTrackWithUnnumberedSongsLastByTitle() {
        val songs = listOf(
            song("Zed"), song("b2", 2, 2), song("a10", 10, 1), song("Apple"),
            song("a2", 2, 1), song("b1", 1, 2), song("noDisc1", 1)
        )
        assertEquals(listOf("noDisc1", "a2", "a10", "b1", "b2", "Apple", "Zed"), songs.inAlbumOrder().map { it.title })
    }

    @Test
    fun aNumberedSongWithNoDiscCountsAsDiscOne() {
        assertEquals(listOf(1, 1, 2, null), listOf(song("a", 1), song("b", 2, 1), song("c", 1, 2), song("d", disc = 2)).map { it.albumDisc })
    }

    @Test
    fun albumGroupsListTheirSongsInTrackOrder() {
        val group = listOf(song("Third", 3), song("First", 1), song("Second", 2)).groupedByAlbum().single()
        assertEquals(listOf("First", "Second", "Third"), group.songs.map { it.title })
    }

    @Test
    fun aVoiceRequestMatchingSeveralAlbumsKeepsEachTogetherInTrackOrder() {
        val songs = listOf(song("x2", 2, album = "x"), song("y1", 1, album = "y"), song("x1", 1, album = "x"), song("y2", 2, album = "y"))
        assertEquals(listOf("x1", "x2", "y1", "y2"), songs.byAlbumInOrder().map { it.title })
    }

    private fun album(name: String, year: Int?, addedMs: Long, durationMs: Long) = AlbumGroup(
        name, name, "Artist",
        listOf(Song(name, name, "Artist", name, name, durationMs, org.mockito.Mockito.mock(Uri::class.java), MusicSource.Local, releaseYear = year, dateAddedMs = addedMs))
    )

    @Test
    fun albumsSortByYearDurationAndDateAddedWithMissingValuesLastBothWays() {
        val albums = listOf(album("B", 2001, 300, 20), album("A", null, 0, 30), album("C", 1999, 100, 10), album("D", 2001, 200, 40))
        fun sorted(order: AlbumSortOrder, direction: SortDirection) = albums.sortedWith(order.comparator(direction)).map { it.album }
        assertEquals(listOf("C", "B", "D", "A"), sorted(AlbumSortOrder.YEAR, SortDirection.ASCENDING))
        assertEquals(listOf("B", "D", "C", "A"), sorted(AlbumSortOrder.YEAR, SortDirection.DESCENDING))
        assertEquals(listOf("C", "D", "B", "A"), sorted(AlbumSortOrder.DATE_ADDED, SortDirection.ASCENDING))
        assertEquals(listOf("B", "D", "C", "A"), sorted(AlbumSortOrder.DATE_ADDED, SortDirection.DESCENDING))
        assertEquals(listOf("C", "B", "A", "D"), sorted(AlbumSortOrder.DURATION, SortDirection.ASCENDING))
        assertEquals(listOf("D", "A", "B", "C"), sorted(AlbumSortOrder.DURATION, SortDirection.DESCENDING))
        assertEquals(listOf("D", "C", "B", "A"), sorted(AlbumSortOrder.ALBUM, SortDirection.DESCENDING))
        val bySongDuration = albums.map { it.songs.single() }.sortedWith(SongSortOrder.DURATION.comparator())
        assertEquals(listOf("C", "B", "A", "D"), bySongDuration.map { it.title })
    }

    @Test
    fun serverSongsSavedBeforeTrackNumbersStillLoad() {
        val old = sharedJson.decodeFromString<SavedSong>("""{"id":"jellyfin:1","title":"T","artist":"A","album":"B","albumId":"b","durationMs":1}""")
        assertNull(old.trackNumber)
        assertNull(old.discNumber)
        assertEquals(0L, old.dateAddedMs)
    }
}
