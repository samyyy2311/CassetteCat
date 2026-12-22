package `in`.caffeinelabs.cassettecat

import android.net.Uri
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.inAlbumOrder
import `in`.caffeinelabs.cassettecat.data.library.leadingNumber
import `in`.caffeinelabs.cassettecat.data.library.trackAndDisc
import `in`.caffeinelabs.cassettecat.data.streaming.SavedSong
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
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
    fun albumGroupsListTheirSongsInTrackOrder() {
        val group = listOf(song("Third", 3), song("First", 1), song("Second", 2)).groupedByAlbum().single()
        assertEquals(listOf("First", "Second", "Third"), group.songs.map { it.title })
    }

    @Test
    fun serverSongsSavedBeforeTrackNumbersStillLoad() {
        val old = sharedJson.decodeFromString<SavedSong>("""{"id":"jellyfin:1","title":"T","artist":"A","album":"B","albumId":"b","durationMs":1}""")
        assertNull(old.trackNumber)
        assertNull(old.discNumber)
    }
}
