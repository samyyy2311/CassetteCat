package `in`.caffeinelabs.cassettecat

import android.net.Uri
import `in`.caffeinelabs.cassettecat.data.backup.BackupSong
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.local.movedSongs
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
}
