package `in`.caffeinelabs.cassettecat

import android.net.Uri
import `in`.caffeinelabs.cassettecat.data.device.DevicePlaybackStatus
import `in`.caffeinelabs.cassettecat.data.device.likesRetryAt
import `in`.caffeinelabs.cassettecat.data.device.likesSyncWanted
import `in`.caffeinelabs.cassettecat.data.device.phoneCopiesOf
import `in`.caffeinelabs.cassettecat.data.library.LibraryRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.scrobble.OutboxItem
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleAccount
import `in`.caffeinelabs.cassettecat.data.scrobble.pauseAfterSending
import `in`.caffeinelabs.cassettecat.data.scrobble.servicesFor
import `in`.caffeinelabs.cassettecat.data.streaming.ServerBusyException
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.isSignedInAs
import `in`.caffeinelabs.cassettecat.data.library.serverLikes
import `in`.caffeinelabs.cassettecat.data.playback.ROOM_SONG_PREFIX
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.isStill
import `in`.caffeinelabs.cassettecat.data.streaming.savingLike
import `in`.caffeinelabs.cassettecat.data.streaming.serverBusy
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicApiException
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.subsonicAnswer
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComputerLikesTest {
    private fun song(id: String, title: String, artist: String, source: MusicSource) =
        Song(id, title, artist, "Album", "album", 1_000L, org.mockito.Mockito.mock(Uri::class.java), source)

    @Test
    fun likesFromTheComputerAreSyncedWhenItsRevisionMovesOrARetryIsDue() {
        assertTrue(likesSyncWanted(revision = 4, synced = null, retryDue = false))
        assertTrue(likesSyncWanted(revision = 5, synced = 4, retryDue = false))
        assertFalse(likesSyncWanted(revision = 4, synced = 4, retryDue = false))
        assertTrue(likesSyncWanted(revision = 4, synced = 4, retryDue = true))
    }

    @Test
    fun aLikesSyncThatDidNotFinishIsWantedAgainAtTheNextCheck() {
        val retryAt = likesRetryAt(finished = false, quietServer = false, nowMs = 1_000)!!
        assertEquals(16_000L, retryAt)
        val retryDue = 16_000L >= retryAt
        assertTrue(likesSyncWanted(revision = 4, synced = 4, retryDue = retryDue))
        assertEquals(301_000L, likesRetryAt(finished = true, quietServer = true, nowMs = 1_000))
        assertNull(likesRetryAt(finished = true, quietServer = false, nowMs = 1_000))
    }

    @Test
    fun aRestartedComputerWithTheSameRevisionIsSyncedWhenItsLikesDiffer() {
        assertTrue(likesSyncWanted(revision = 2, synced = 2, retryDue = false, liked = setOf("a"), syncedLiked = setOf("a", "b")))
        assertFalse(likesSyncWanted(revision = 2, synced = 2, retryDue = false, liked = setOf("a"), syncedLiked = setOf("a")))
    }

    @Test
    fun playbackStatusCarriesTheLikesRevisionAndOlderComputersStillRead() {
        val base = """"isPlaying":true,"trackTitle":"T","trackArtist":"A","positionMs":1,"durationMs":2,"volumePercent":50,"shuffleEnabled":false,"repeatMode":0"""
        assertEquals(7, sharedJson.decodeFromString<DevicePlaybackStatus>("{$base,\"likesRevision\":7}").likesRevision)
        assertNull(sharedJson.decodeFromString<DevicePlaybackStatus>("{$base}").likesRevision)
    }

    @Test
    fun songOnTheComputerIsLikedThroughThePhonesCopiesOfIt() {
        val library = listOf(
            song("local:1", "Song", "Artist", MusicSource.Local),
            song("jellyfin:1", "song", "ARTIST", MusicSource.Jellyfin),
            song("local:2", "Other", "Artist", MusicSource.Local)
        )
        assertEquals(listOf("local:1", "jellyfin:1"), phoneCopiesOf("Song", "Artist", library).map { it.id })
        assertEquals(emptyList<Song>(), phoneCopiesOf("Missing", "Artist", library))
    }

    @Test
    fun aServerThatIsDownIsTriedAgainLaterWhileARefusedSongIsNot() {
        listOf(500, 502, 503, 504, 408, 429).forEach { assertTrue("$it", serverBusy(it)) }
        listOf(400, 401, 403, 404, 410).forEach { assertFalse("$it", serverBusy(it)) }
        assertTrue(ServerBusyException(503) is IOException)
    }

    @Test
    fun aFailedReplyFromABusyServerIsTriedAgainUnlessItNamesTheProblem() {
        fun failed(code: Int) = """{"subsonic-response":{"status":"failed","error":{"code":$code,"message":"No"}}}"""
        fun answer(status: Int, body: String) = runCatching { subsonicAnswer("star.view", status, body) }.exceptionOrNull()
        assertTrue(answer(503, failed(0)) is ServerBusyException)
        assertTrue(answer(503, """{"subsonic-response":{"status":"failed"}}""") is ServerBusyException)
        assertTrue(answer(500, failed(70)) is SubsonicApiException)
        assertTrue(answer(200, failed(0)) is SubsonicApiException)
        assertTrue(answer(503, "<html>") is ServerBusyException)
        assertNull(answer(200, """{"subsonic-response":{"status":"ok"}}"""))
    }

    @Test
    fun aSyncsLikesOnlyGoToTheAccountItStartedWith() {
        val ann = StreamingServerConfig(serverUrl = "http://192.168.1.5:8096", username = "ann", connected = true)
        assertTrue(ann.isSignedInAs(ann))
        assertTrue(ann.isSignedInAs(null))
        assertFalse(ann.copy(username = "bo").isSignedInAs(ann))
        assertFalse(ann.copy(serverUrl = "http://192.168.1.6:8096").isSignedInAs(ann))
        assertFalse(StreamingServerConfig().isSignedInAs(ann))
    }

    @Test
    fun aSongThatIsNotFromAServerIsLikedWithoutAnAccount() {
        val servers = StreamingServerRepository(org.mockito.Mockito.mock(android.content.Context::class.java))
        val saved = mutableListOf<String>()
        runBlocking {
            listOf("${ROOM_SONG_PREFIX}title_artist_1000", "computer:1", "local:1").forEach { id -> servers.savingLike(id, true, null) { saved += id } }
        }
        assertEquals(listOf("${ROOM_SONG_PREFIX}title_artist_1000", "computer:1", "local:1"), saved)
    }

    @Test
    fun aLikeWaitingWhileAnotherAccountIsSignedInToIsNotSaved() = runBlocking {
        val ann = StreamingServerConfig(serverUrl = "http://192.168.1.5:4533", username = "ann", connected = true)
        val account = MutableStateFlow(ann)
        val servers = org.mockito.Mockito.mock(StreamingServerRepository::class.java)
        org.mockito.Mockito.`when`(servers.config(StreamingProtocol.SUBSONIC)).thenReturn(account)
        var saved = false

        serverLikes.lock()
        val like = async(start = CoroutineStart.UNDISPATCHED) { runCatching { servers.savingLike("subsonic:1", true, null) { saved = true } } }
        assertTrue(like.isActive)
        account.value = ann.copy(username = "bo")
        serverLikes.unlock()

        assertTrue(like.await().exceptionOrNull() is IOException)
        assertFalse(saved)
    }

    @Test
    fun aServerSongsLikeIsOnlySavedOnceTheServerTookIt() = runBlocking {
        val servers = org.mockito.Mockito.mock(StreamingServerRepository::class.java)
        org.mockito.Mockito.`when`(servers.config(StreamingProtocol.SUBSONIC)).thenReturn(MutableStateFlow(StreamingServerConfig()))
        fun server(takesLikes: Boolean) = object : LibraryRepository {
            override suspend fun getSongs() = emptyList<Song>()
            override suspend fun setFavorite(songId: String, favorite: Boolean, account: StreamingServerConfig?) = takesLikes
        }
        var saved = false
        assertTrue(runCatching { servers.savingLike("subsonic:1", true, server(takesLikes = false)) { saved = true } }.exceptionOrNull() is IOException)
        assertFalse(saved)
        servers.savingLike("subsonic:1", true, server(takesLikes = true)) { saved = true }
        assertTrue(saved)
    }

    @Test
    fun aLikeThatWaitedForASignInIsOnlySavedForTheAccountItWasMadeOn() {
        val ann = StreamingServerConfig(serverUrl = "http://192.168.1.5:8096", username = "ann", connected = true)
        assertTrue(ann.copy(serverId = "learned").isStill(ann))
        assertTrue(StreamingServerConfig().isStill(StreamingServerConfig()))
        assertFalse(ann.copy(username = "bo").isStill(ann))
        assertFalse(ann.isStill(StreamingServerConfig()))
    }

    @Test
    fun lovesGoToEveryServiceButLastFmWhilePlaysStillGoThere() {
        val services = setOf(ScrobbleAccount.LAST_FM.id, ScrobbleAccount.LIBRE_FM.id, "listenbrainz")
        assertEquals(setOf(ScrobbleAccount.LIBRE_FM.id, "listenbrainz"), servicesFor(OutboxItem.Kind.LOVE, services))
        assertEquals(services, servicesFor(OutboxItem.Kind.SCROBBLE, services))
        assertTrue(servicesFor(OutboxItem.Kind.LOVE, setOf(ScrobbleAccount.LAST_FM.id)).isEmpty())
    }

    @Test
    fun likesWithNowhereToGoDoNotHoldUpPlays() {
        val onlyLastFm = setOf(ScrobbleAccount.LAST_FM.id)
        assertEquals(0L, pauseAfterSending(servicesFor(OutboxItem.Kind.LOVE, onlyLastFm)))
        assertEquals(1_000L, pauseAfterSending(servicesFor(OutboxItem.Kind.SCROBBLE, onlyLastFm)))
        assertEquals(1_000L, pauseAfterSending(servicesFor(OutboxItem.Kind.LOVE, onlyLastFm + "listenbrainz")))
    }
}
