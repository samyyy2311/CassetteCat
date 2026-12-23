package `in`.caffeinelabs.cassettecat

import android.net.Uri
import `in`.caffeinelabs.cassettecat.data.backup.BackupSong
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.local.movedSongs
import `in`.caffeinelabs.cassettecat.data.library.local.withUnfinished
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito

class MovedSongsTest {
    private fun song(id: String, title: String, album: String = "Album", durationMs: Long = 200_000L) = Song(
        id = id, title = title, artist = "Artist", album = album, albumId = album,
        durationMs = durationMs, contentUri = Mockito.mock(Uri::class.java), source = MusicSource.Local
    )

    private val known = listOf(BackupSong("local:1", "Song", "Artist", "Album", 200_000L))

    @Test
    fun aMovedSongIsFoundUnderItsNewId() {
        val library = listOf(song("local:8", "Song", album = "Other folder"), song("local:9", "Song"), song("local:2", "Else"))
        assertEquals(mapOf("local:1" to "local:9"), movedSongs(known, library))
    }

    @Test
    fun aSongStillThereOrTrulyGoneIsLeftAlone() {
        assertEquals(emptyMap<String, String>(), movedSongs(known, listOf(song("local:1", "Song"), song("local:9", "Song"))))
        assertEquals(emptyMap<String, String>(), movedSongs(known, listOf(song("local:9", "Song", durationMs = 260_000L))))
    }

    @Test
    fun aMissingSongDoesNotTakeOverOneAlreadyKnown() {
        val both = known + BackupSong("local:2", "Song", "Artist", "Live", 200_000L)
        assertEquals(emptyMap<String, String>(), movedSongs(both, listOf(song("local:2", "Song", album = "Live"))))
    }

    @Test
    fun twoMissingSongsDoNotBothBecomeTheSameOne() {
        val both = known + BackupSong("local:2", "Song", "Artist", "Live", 200_000L)
        assertEquals(mapOf("local:2" to "local:9"), movedSongs(both, listOf(song("local:9", "Song", album = "Live"))))
        assertEquals(emptyMap<String, String>(), movedSongs(both, listOf(song("local:9", "Song", album = "Other"))))
    }

    @Test
    fun aSongMovedAgainAfterAnUnfinishedMoveIsFollowedFromBothIds() {
        val again = withUnfinished(mapOf("a" to "c"), mapOf("a" to "b"))
        assertEquals(mapOf("a" to "c", "b" to "c"), again)
        assertEquals(mapOf("a" to "d", "b" to "d", "c" to "d"), withUnfinished(mapOf("a" to "d"), again))
        assertEquals(mapOf("a" to "b"), withUnfinished(mapOf("a" to "b"), mapOf("a" to "b")))
    }
}
