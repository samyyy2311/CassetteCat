package `in`.caffeinelabs.cassettecat.data.scrobble

import android.content.Context
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

// ListenBrainz's own limits; a request over one is refused whole.
private const val MAX_LOOKUPS_PER_POST = 50
private const val MAX_RECORDINGS_PER_ADD = 100
private const val MAX_LOOKUP_LENGTH = 250

private const val BUSY_RETRIES = 3
private const val LONGEST_BUSY_WAIT_SEC = 60L

sealed interface PlaylistSave {
    data class Saved(val songs: Int, val total: Int) : PlaylistSave
    /** The playlist is there without all its songs. */
    data class Partial(val songs: Int, val total: Int) : PlaylistSave
    data object NoneFound : PlaylistSave
    data object SignInRefused : PlaylistSave
    data object Unreachable : PlaylistSave
    data object Failed : PlaylistSave
    /** Asked for, but the answer never came, so it may be there. */
    data object Unknown : PlaylistSave
}

internal class ListenBrainzAnswer(val code: Int, val body: String = "", val resetInSec: Long? = null) {
    val isSuccessful get() = code in 200..299
}

@Serializable
private data class LookupMatch(val index: Int, @SerialName("recording_mbid") val recordingMbid: String? = null)

@Serializable
private data class CreatedPlaylist(@SerialName("playlist_mbid") val playlistMbid: String)

private fun Song.canBeLookedUp() = title.isNotBlank() && artist.isNotBlank() && title.length + artist.length <= MAX_LOOKUP_LENGTH

internal fun lookupBody(songs: List<Song>): String = buildJsonObject {
    putJsonArray("recordings") {
        songs.forEach { song ->
            addJsonObject {
                put("recording_name", song.title)
                put("artist_name", song.artist)
                val fits = song.title.length + song.artist.length + song.album.length <= MAX_LOOKUP_LENGTH
                if (song.album.isNotBlank() && fits) put("release_name", song.album)
            }
        }
    }
}.toString()

/** With a [name] it makes a new private playlist; without one it only lists songs to add. */
internal fun playlistBody(name: String?, recordingMbids: List<String>): String = buildJsonObject {
    putJsonObject("playlist") {
        if (name != null) {
            put("title", name)
            putJsonObject("extension") {
                putJsonObject("https://musicbrainz.org/doc/jspf#playlist") { put("public", false) }
            }
        }
        putJsonArray("track") {
            recordingMbids.forEach { mbid ->
                addJsonObject { putJsonArray("identifier") { add("https://musicbrainz.org/recording/$mbid") } }
            }
        }
    }
}.toString()

internal suspend fun saveToListenBrainz(
    name: String,
    songs: List<Song>,
    pause: suspend (Long) -> Unit = { delay(it) },
    post: suspend (path: String, body: String) -> ListenBrainzAnswer
): PlaylistSave {
    var asked = false
    suspend fun ask(path: String, body: String): ListenBrainzAnswer {
        repeat(BUSY_RETRIES) {
            if (asked) pause(SEND_INTERVAL_MS)
            asked = true
            val answer = post(path, body)
            if (answer.code != 429) return answer
            pause((answer.resetInSec ?: 1L).coerceIn(1L, LONGEST_BUSY_WAIT_SEC) * 1000L)
        }
        return post(path, body)
    }

    val wanted = songs.filter { it.source != MusicSource.Radio }
    val found = mutableListOf<String>()
    try {
        wanted.filter { it.canBeLookedUp() }.chunked(MAX_LOOKUPS_PER_POST).forEach { batch ->
            val answer = ask("metadata/lookup/", lookupBody(batch))
            if (!answer.isSuccessful) return if (answer.code == 401) PlaylistSave.SignInRefused else PlaylistSave.Failed
            val matches = sharedJson.decodeFromString<List<LookupMatch>>(answer.body).associate { it.index to it.recordingMbid }
            batch.indices.mapNotNullTo(found) { matches[it] }
        }
    } catch (_: IOException) {
        return PlaylistSave.Unreachable
    } catch (_: SerializationException) {
        return PlaylistSave.Failed
    }
    if (found.isEmpty()) return PlaylistSave.NoneFound

    val parts = found.chunked(MAX_RECORDINGS_PER_ADD)
    val created = try {
        ask("playlist/create", playlistBody(name, parts.first()))
    } catch (_: IOException) {
        return PlaylistSave.Unknown
    }
    if (!created.isSuccessful) {
        return when {
            created.code == 401 -> PlaylistSave.SignInRefused
            created.code >= 500 -> PlaylistSave.Unknown
            else -> PlaylistSave.Failed
        }
    }
    var saved = parts.first().size
    if (parts.size > 1) {
        try {
            val mbid = sharedJson.decodeFromString<CreatedPlaylist>(created.body).playlistMbid
            parts.drop(1).forEach { part ->
                if (!ask("playlist/$mbid/item/add", playlistBody(null, part)).isSuccessful) return PlaylistSave.Partial(saved, wanted.size)
                saved += part.size
            }
        } catch (_: IOException) {
            return PlaylistSave.Partial(saved, wanted.size)
        } catch (_: SerializationException) {
            return PlaylistSave.Partial(saved, wanted.size)
        }
    }
    return PlaylistSave.Saved(saved, wanted.size)
}

object ListenBrainzPlaylists {
    // Outlives the screen, so leaving it doesn't stop a save halfway.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val oneAtATime = Mutex()
    private val _saving = MutableStateFlow(emptySet<String>())
    val saving: StateFlow<Set<String>> = _saving.asStateFlow()

    /** False if this playlist is already being saved. Main thread only. */
    fun save(context: Context, playlistId: String, name: String, songs: List<Song>, onResult: (PlaylistSave) -> Unit): Boolean {
        if (playlistId in _saving.value) return false
        _saving.update { it + playlistId }
        val appContext = context.applicationContext
        scope.launch {
            val result = try {
                oneAtATime.withLock { save(appContext, name, songs) }
            } finally {
                _saving.update { it - playlistId }
            }
            withContext(Dispatchers.Main) { onResult(result) }
        }
        return true
    }

    private suspend fun save(context: Context, name: String, songs: List<Song>): PlaylistSave {
        if (ServiceSettingsRepository(context).settings.first().offlineBlackoutMode) return PlaylistSave.Unreachable
        val account = ScrobbleSettingsRepository(context).settings.first().listenBrainz
        if (!account.canSavePlaylists) return PlaylistSave.SignInRefused
        val client = ListenBrainzClient()
        return saveToListenBrainz(name, songs) { path, body -> client.post(account.userToken, path, body) }
    }
}
