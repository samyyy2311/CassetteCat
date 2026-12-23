package `in`.caffeinelabs.cassettecat.data.scrobble

import android.util.Log
import java.io.IOException
import `in`.caffeinelabs.cassettecat.BuildConfig
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.streaming.sharedHttpClient
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink

private const val API_BASE = "https://api.listenbrainz.org/1"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

@Serializable
private data class ValidateTokenResponse(
    val valid: Boolean = false,
    @SerialName("user_name") val userName: String? = null
)

@Serializable
private data class ErrorResponse(val error: String = "")

@Serializable
private data class TrackMetadata(
    @SerialName("artist_name") val artistName: String,
    @SerialName("track_name") val trackName: String,
    @SerialName("release_name") val releaseName: String? = null,
    @SerialName("additional_info") val additionalInfo: AdditionalInfo
)

@Serializable
private data class AdditionalInfo(
    @SerialName("submission_client") val submissionClient: String,
    @SerialName("submission_client_version") val submissionClientVersion: String
)

@Serializable
private data class ListenPayload(
    @SerialName("listened_at") val listenedAt: Long? = null,
    @SerialName("track_metadata") val trackMetadata: TrackMetadata
)

@Serializable
private data class LookupResponse(@SerialName("recording_mbid") val recordingMbid: String? = null)

@Serializable
private data class RecordingFeedback(@SerialName("recording_mbid") val recordingMbid: String, val score: Int)

@Serializable
private data class SubmitListenRequest(
    @SerialName("listen_type") val listenType: String,
    val payload: List<ListenPayload>
)

internal const val LOOKUP_PATH = "metadata/lookup/"

/** Only a lookup may be sent again after a dropped connection, as others could make a playlist or add its songs twice. */
internal fun playlistRequestBody(path: String, json: String): RequestBody {
    val body = json.toRequestBody(JSON_MEDIA_TYPE)
    if (path == LOOKUP_PATH) return body
    return object : RequestBody() {
        override fun contentType() = body.contentType()
        override fun contentLength() = body.contentLength()
        override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
        override fun isOneShot() = true
    }
}

class ListenBrainzClient {

    /** Null when refused; throws when there's no answer. */
    suspend fun validateToken(token: String): String? = withContext(Dispatchers.IO) {
        // A token outside printable ASCII can't go in a header.
        if (token.isBlank() || token.any { it !in '!'..'~' }) return@withContext null
        val request = Request.Builder()
            .url("$API_BASE/validate-token")
            .header("Authorization", "Token $token")
            .get()
            .build()

        sharedHttpClient.newCall(request).execute().use { response ->
            if (isRefusal(response.code) || response.code == 401) return@withContext null
            if (!response.isSuccessful) throw IOException("${response.code} from ListenBrainz")
            val parsed = try {
                sharedJson.decodeFromString<ValidateTokenResponse>(response.body.string())
            } catch (e: SerializationException) {
                throw IOException(e)
            }
            if (parsed.valid) parsed.userName else null
        }
    }

    suspend fun submitNowPlaying(token: String, song: Song): String? = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext null
        submit(token, song, listenType = "playing_now", listenedAt = null)?.problem
    }

    suspend fun submitListen(token: String, song: Song, listenedAtUnixSec: Long): SubmitAnswer? = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext null
        submit(token, song, listenType = "single", listenedAt = listenedAtUnixSec)
    }

    // A 4xx other than a bad token, timeout or rate limit won't change on retry.
    private fun isRefusal(code: Int) = code in 400..499 && code != 401 && code != 408 && code != 429

    suspend fun sendFeedback(token: String, song: Song, loved: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext false
        runCatching {
            // Without the album a song still matches a differently named edition.
            fun lookUp(album: String?): String? {
                val url = "$API_BASE/metadata/lookup/".toHttpUrl().newBuilder()
                    .addQueryParameter("artist_name", song.artist)
                    .addQueryParameter("recording_name", song.title)
                    .apply { if (album != null) addQueryParameter("release_name", album) }
                    .build()
                val request = Request.Builder().url(url).header("Authorization", "Token ${token.trim()}").get().build()
                return sharedHttpClient.newCall(request).execute().use { response ->
                    // A permanent refusal counts as no match, so it isn't asked again for weeks.
                    if (isRefusal(response.code)) {
                        Log.w("ListenBrainz", "Lookup refused: ${response.code}")
                        return null
                    }
                    if (!response.isSuccessful) throw IOException("Lookup failed: ${response.code}")
                    sharedJson.decodeFromString<LookupResponse>(response.body.string()).recordingMbid
                }
            }
            val mbid = song.album.takeIf { it.isNotBlank() }?.let(::lookUp) ?: lookUp(null) ?: return@runCatching true
            val body = sharedJson.encodeToString(RecordingFeedback(mbid, if (loved) 1 else 0))
            val feedback = Request.Builder()
                .url("$API_BASE/feedback/recording-feedback")
                .header("Authorization", "Token ${token.trim()}")
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            sharedHttpClient.newCall(feedback).execute().use {
                if (isRefusal(it.code)) Log.w("ListenBrainz", "Feedback refused: ${it.code}")
                it.isSuccessful || isRefusal(it.code)
            }
        }.onFailure { Log.w("ListenBrainz", "Couldn't send feedback", it) }.getOrDefault(false)
    }

    suspend fun lovedSongs(userName: String): Set<String>? = withContext(Dispatchers.IO) {
        if (userName.isBlank()) return@withContext null
        runCatching {
            val keys = mutableSetOf<String>()
            var offset = 0
            do {
                val url = "$API_BASE/feedback/user/".toHttpUrl().newBuilder()
                    .addPathSegment(userName)
                    .addPathSegment("get-feedback")
                    .addQueryParameter("score", "1")
                    .addQueryParameter("count", FEEDBACK_PAGE.toString())
                    .addQueryParameter("offset", offset.toString())
                    .addQueryParameter("metadata", "true")
                    .build()
                val body = sharedHttpClient.newCall(Request.Builder().url(url).get().build()).execute().use {
                    if (!it.isSuccessful) return@runCatching null
                    it.body.string()
                }
                val (songs, total) = feedbackPage(body)
                keys += songs
                offset += FEEDBACK_PAGE
            } while (offset < total)
            keys
        }.onFailure { Log.w("ListenBrainz", "Couldn't read the loved recordings", it) }.getOrNull()
    }

    internal suspend fun post(token: String, path: String, body: String): ListenBrainzAnswer = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$API_BASE/$path")
            .header("Authorization", "Token ${token.trim()}")
            .post(playlistRequestBody(path, body))
            .build()
        sharedHttpClient.newCall(request).execute().use {
            if (!it.isSuccessful) Log.w("ListenBrainz", "Playlist request refused: ${it.code}")
            ListenBrainzAnswer(it.code, it.body.string(), it.header("X-RateLimit-Reset-In")?.toLongOrNull())
        }
    }

    /** [problem] is empty on success; [retry] is set for a refused token. */
    class SubmitAnswer(val problem: String, val retry: Boolean)

    private fun submit(token: String, song: Song, listenType: String, listenedAt: Long?): SubmitAnswer? = runCatching {
        val requestBody = SubmitListenRequest(
            listenType = listenType,
            payload = listOf(
                ListenPayload(
                    listenedAt = listenedAt,
                    trackMetadata = TrackMetadata(
                        artistName = song.artist,
                        trackName = song.title,
                        releaseName = song.album.ifBlank { null },
                        additionalInfo = AdditionalInfo("CassetteCat Android", BuildConfig.VERSION_NAME)
                    )
                )
            )
        )
        val request = Request.Builder()
            .url("$API_BASE/submit-listens")
            .header("Authorization", "Token ${token.trim()}")
            .post(sharedJson.encodeToString(requestBody).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        sharedHttpClient.newCall(request).execute().use { response ->
            if (response.isSuccessful) return@use SubmitAnswer("", retry = false)
            val reason = runCatching { sharedJson.decodeFromString<ErrorResponse>(response.body.string()).error }
                .getOrDefault("")
            Log.w("ListenBrainz", "Refused $listenType: ${response.code} $reason")
            if (response.code == 429 || response.code >= 500) return@use null
            reason.substringBefore(". ").takeIf { it.isNotBlank() }
                ?.let { SubmitAnswer(if (it.endsWith(".")) it else "$it.", retry = response.code == 401) }
        }
    }.onFailure { Log.w("ListenBrainz", "Couldn't submit $listenType", it) }.getOrNull()

    companion object {
        private const val FEEDBACK_PAGE = 1000

        internal fun feedbackPage(body: String): Pair<Set<String>, Int> {
            val page = sharedJson.parseToJsonElement(body).jsonObject
            val songs = page["feedback"]?.jsonArray.orEmpty().mapNotNullTo(mutableSetOf()) { item ->
                val track = item.jsonObject["track_metadata"] as? JsonObject ?: return@mapNotNullTo null
                val title = track["track_name"]?.jsonPrimitive?.content ?: return@mapNotNullTo null
                val artist = track["artist_name"]?.jsonPrimitive?.content ?: return@mapNotNullTo null
                songMatchKey(title, artist)
            }
            return songs to (page["total_count"]?.jsonPrimitive?.int ?: 0)
        }
    }
}
