package `in`.caffeinelabs.cassettecat

import android.net.Uri
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.scrobble.ListenBrainzAnswer
import `in`.caffeinelabs.cassettecat.data.scrobble.PlaylistSave
import `in`.caffeinelabs.cassettecat.data.scrobble.lookupBody
import `in`.caffeinelabs.cassettecat.data.scrobble.playlistBody
import `in`.caffeinelabs.cassettecat.data.scrobble.playlistRequestBody
import `in`.caffeinelabs.cassettecat.data.scrobble.saveToListenBrainz
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito

class ListenBrainzPlaylistTest {
    private val uri = Mockito.mock(Uri::class.java)
    private fun song(title: String, album: String = "Album", source: MusicSource = MusicSource.Local) = Song(
        id = title, title = title, artist = "Artist", album = album, albumId = album,
        durationMs = 1_000L, contentUri = uri, source = source
    )
    private fun songs(count: Int) = List(count) { song("$it") }

    /** Finds every song by its title except those in [missing]; [fail] can answer a request instead. */
    private inner class Server(val missing: Set<String> = emptySet(), val fail: (Int, String) -> ListenBrainzAnswer? = { _, _ -> null }) {
        val paths = mutableListOf<String>()
        val lookups = mutableListOf<Int>()
        val adds = mutableListOf<List<String>>()
        val pauses = mutableListOf<Long>()

        fun save(songs: List<Song>) = runBlocking { saveToListenBrainz("Mix", songs, pause = { pauses += it }, post = ::answer) }

        private fun answer(path: String, body: String): ListenBrainzAnswer {
            paths += path
            fail(paths.size, path)?.let { return it }
            val json = Json.parseToJsonElement(body).jsonObject
            if (path == "metadata/lookup/") {
                val titles = json.getValue("recordings").jsonArray.map { it.jsonObject.getValue("recording_name").jsonPrimitive.content }
                lookups += titles.size
                // Out of order on purpose; a missed song comes back without an id.
                return ListenBrainzAnswer(200, titles.withIndex().reversed().joinToString(",", "[", "]") { (index, title) ->
                    if (title in missing) """{"index":$index,"recording_name_arg":"$title"}""" else """{"index":$index,"recording_mbid":"$title"}"""
                })
            }
            adds += json.getValue("playlist").jsonObject.getValue("track").jsonArray.map {
                it.jsonObject.getValue("identifier").jsonArray.single().jsonPrimitive.content.substringAfterLast('/')
            }
            return ListenBrainzAnswer(200, """{"status":"ok","playlist_mbid":"new"}""")
        }
    }

    @Test
    fun aLongPlaylistIsLookedUpAndSavedInPartsInOrder() {
        val server = Server()
        assertEquals(PlaylistSave.Saved(230, 230), server.save(songs(230)))
        assertEquals(listOf(50, 50, 50, 50, 30), server.lookups)
        assertEquals(listOf("playlist/create", "playlist/new/item/add", "playlist/new/item/add"), server.paths.drop(5))
        assertEquals(listOf(100, 100, 30), server.adds.map { it.size })
        assertEquals(List(230) { "$it" }, server.adds.flatten())
        assertEquals(List(7) { 1_000L }, server.pauses)
    }

    @Test
    fun theRequestsMatchWhatListenBrainzAsksFor() {
        assertEquals(
            """{"recordings":[{"recording_name":"One","artist_name":"Artist","release_name":"Album"},{"recording_name":"Two","artist_name":"Artist"}]}""",
            lookupBody(listOf(song("One"), song("Two", album = "")))
        )
        assertFalse("release_name" in lookupBody(listOf(song("One", album = "a".repeat(250)))))
        assertEquals(
            """{"playlist":{"title":"Mix","extension":{"https://musicbrainz.org/doc/jspf#playlist":{"public":false}},""" +
                """"track":[{"identifier":["https://musicbrainz.org/recording/a"]}]}}""",
            playlistBody("Mix", listOf("a"))
        )
    }

    @Test
    fun songsThatArentFoundAreLeftOutAndRadioIsSkipped() {
        val server = Server(missing = setOf("1"))
        val list = songs(3) + song("Station", source = MusicSource.Radio) + song("") + song("x".repeat(250))
        assertEquals(PlaylistSave.Saved(2, 5), server.save(list))
        assertEquals(listOf(3), server.lookups)
        assertEquals(listOf(listOf("0", "2")), server.adds)
    }

    @Test
    fun nothingIsCreatedWhenNoSongIsFoundOrTheLookupFails() {
        val none = Server(missing = setOf("0", "1"))
        assertEquals(PlaylistSave.NoneFound, none.save(songs(2)))
        val refused = Server { _, _ -> ListenBrainzAnswer(401) }
        assertEquals(PlaylistSave.SignInRefused, refused.save(songs(2)))
        val offline = Server { request, _ -> if (request == 2) throw IOException() else null }
        assertEquals(PlaylistSave.Unreachable, offline.save(songs(60)))
        val garbled = Server { _, _ -> ListenBrainzAnswer(200, "<html>") }
        assertEquals(PlaylistSave.Failed, garbled.save(songs(2)))
        assertTrue(listOf(none, refused, offline, garbled).all { server -> server.paths.none { it.startsWith("playlist") } })
        assertEquals(PlaylistSave.NoneFound, Server().save(listOf(song("Station", source = MusicSource.Radio))))
    }

    @Test
    fun anErrorPartwaySaysHowMuchWasSaved() {
        fun failingOn(path: String, answer: () -> ListenBrainzAnswer) = Server { _, asked -> if (asked == path) answer() else null }.save(songs(150))
        assertEquals(PlaylistSave.Partial(100, 150), failingOn("playlist/new/item/add") { ListenBrainzAnswer(500) })
        assertEquals(PlaylistSave.Partial(100, 150), failingOn("playlist/new/item/add") { throw IOException() })
        assertEquals(PlaylistSave.Unknown, failingOn("playlist/create") { throw IOException() })
        assertEquals(PlaylistSave.Unknown, failingOn("playlist/create") { ListenBrainzAnswer(502) })
        assertEquals(PlaylistSave.Failed, failingOn("playlist/create") { ListenBrainzAnswer(400) })
    }

    @Test
    fun aBusyServerIsGivenTheTimeItAsksFor() {
        val server = Server { request, _ -> if (request == 1) ListenBrainzAnswer(429, resetInSec = 7) else null }
        assertEquals(PlaylistSave.Saved(1, 1), server.save(songs(1)))
        assertEquals(listOf(7_000L, 1_000L, 1_000L), server.pauses)
        val busy = Server { _, _ -> ListenBrainzAnswer(429) }
        assertEquals(PlaylistSave.Failed, busy.save(songs(1)))
        assertEquals(4, busy.paths.size)
    }

    @Test
    fun onlyALookupMayBeSentAgainAfterADroppedConnection() {
        val json = """{"name":"Mix"}"""
        mapOf("metadata/lookup/" to false, "playlist/create" to true, "playlist/new/item/add" to true).forEach { (path, once) ->
            val body = playlistRequestBody(path, json)
            assertEquals(path, once, body.isOneShot())
            assertEquals(json, Buffer().also(body::writeTo).readUtf8())
        }
    }
}
