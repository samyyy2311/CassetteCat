package `in`.caffeinelabs.cassettecat.data.streaming.subsonic

import android.content.Context
import `in`.caffeinelabs.cassettecat.data.streaming.ServerBusyException
import `in`.caffeinelabs.cassettecat.data.streaming.await
import `in`.caffeinelabs.cassettecat.data.streaming.serverBusy
import `in`.caffeinelabs.cassettecat.data.streaming.sharedHttpClient
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import `in`.caffeinelabs.cassettecat.data.playback.lyricsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

class SubsonicApiException(message: String, val code: Int? = null) : Exception(message)

sealed interface SubsonicSignIn {
    data class Password(val username: String, val password: String) : SubsonicSignIn
    /** OpenSubsonic apiKeyAuthentication; sent without a username. */
    data class AppKey(val key: String) : SubsonicSignIn
}

class SubsonicApiClient(serverUrl: String, private val signIn: SubsonicSignIn) {
    private val baseUrl = serverUrl.trimEnd('/')
    private val salt = UUID.randomUUID().toString().replace("-", "").take(12)
    private val token: String by lazy { md5Hex((signIn as SubsonicSignIn.Password).password + salt) }

    /** The name of the server software, which only OpenSubsonic servers give. */
    suspend fun ping(): String? = get("ping.view").type?.ifEmpty { null }

    /** Every album, without its songs. */
    suspend fun getAllAlbums(): List<SubsonicAlbum> {
        val albums = mutableListOf<SubsonicAlbum>()
        var offset = 0
        while (true) {
            val page = retryingDropouts {
                get("getAlbumList2.view") {
                    addQueryParameter("type", "alphabeticalByName")
                    addQueryParameter("size", PAGE_SIZE.toString())
                    addQueryParameter("offset", offset.toString())
                }
            }.albumList2?.album.orEmpty()
            albums += page
            if (page.size < PAGE_SIZE) break
            offset += PAGE_SIZE
        }
        return albums
    }

    /** A page of all songs on the server. OpenSubsonic servers answer an empty search with everything. */
    suspend fun getSongs(offset: Int): List<SubsonicSong> =
        get("search3.view") {
            addQueryParameter("query", "")
            addQueryParameter("artistCount", "0")
            addQueryParameter("albumCount", "0")
            addQueryParameter("songCount", PAGE_SIZE.toString())
            addQueryParameter("songOffset", offset.toString())
        }.searchResult3?.song.orEmpty()

    suspend fun getAlbum(albumId: String): SubsonicAlbum =
        get("getAlbum.view") { addQueryParameter("id", albumId) }.album
            ?: throw SubsonicApiException("Album $albumId missing from getAlbum response")

    suspend fun star(songId: String) {
        get("star.view") { addQueryParameter("id", songId) }
    }

    suspend fun unstar(songId: String) {
        get("unstar.view") { addQueryParameter("id", songId) }
    }

    suspend fun getLyrics(songId: String): String? {
        val all = get("getLyricsBySongId.view") { addQueryParameter("id", songId) }.lyricsList?.structuredLyrics.orEmpty()
        val readable = all.filter { lyrics -> lyrics.line.any { it.value.isNotBlank() } }
        val lyrics = readable.firstOrNull { it.synced } ?: readable.firstOrNull()
            ?: return null
        // A positive offset shows lyrics sooner.
        return lyricsText(lyrics.line.map { line -> line.start?.let { maxOf(0L, it - lyrics.offset) } to line.value }, lyrics.synced)
    }

    suspend fun savePlayQueue(songIds: List<String>, currentId: String, positionMs: Long) {
        get("savePlayQueue.view") {
            songIds.forEach { addQueryParameter("id", it) }
            addQueryParameter("current", currentId)
            addQueryParameter("position", positionMs.toString())
        }
    }

    suspend fun getPlayQueue(): SubsonicPlayQueue? = get("getPlayQueue.view").playQueue

    // The deadline covers reading the reply too.
    suspend fun getSonicSimilarTracks(songId: String, count: Int): List<SubsonicSonicMatch> =
        get("getSonicSimilarTracks.view", timeoutMs = SOUNDS_ALIKE_TIMEOUT_MS) {
            addQueryParameter("id", songId)
            addQueryParameter("count", count.toString())
        }.sonicMatch

    suspend fun extensionNames(): Set<String> = get("getOpenSubsonicExtensions.view").openSubsonicExtensions.mapTo(HashSet()) { it.name }

    suspend fun keyOwner(): String = get("tokenInfo.view").tokenInfo?.username.orEmpty()

    fun streamUrl(songId: String): String = withId(streamBase, songId)

    fun coverArtUrl(coverArtId: String): String = withId(coverArtBase, coverArtId)

    // Built once, as a large library needs a link for every song.
    private val streamBase by lazy { urlBuilder("stream.view").build().toString() }
    private val coverArtBase by lazy { urlBuilder("getCoverArt.view").build().toString() }

    private fun withId(base: String, id: String) = "$base&id=${URLEncoder.encode(id, "UTF-8")}"

    internal fun urlBuilder(path: String): HttpUrl.Builder =
        "$baseUrl/rest/$path".toHttpUrl().newBuilder().apply {
            when (signIn) {
                is SubsonicSignIn.Password -> addQueryParameter("u", signIn.username)
                    .addQueryParameter("t", token)
                    .addQueryParameter("s", salt)
                is SubsonicSignIn.AppKey -> addQueryParameter("apiKey", signIn.key)
            }
        }
            .addQueryParameter("v", API_VERSION)
            .addQueryParameter("c", clientName)
            .addQueryParameter("f", "json")

    private suspend fun get(
        path: String,
        timeoutMs: Long = 0,
        configure: HttpUrl.Builder.() -> Unit = {}
    ): SubsonicResponse = withContext(Dispatchers.IO) {
        val url = urlBuilder(path).apply(configure).build()
        val call = sharedHttpClient.newCall(Request.Builder().url(url).build())
        if (timeoutMs > 0) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        val response = call.await()
        val body = response.use { it.body.string() }
        subsonicAnswer(path, response.code, body)
    }

    private fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val API_VERSION = "1.16.1"
        private val modelName = "CassetteCat Android (${android.os.Build.MODEL})"

        // Saved queues record this as their owner, with a per-install mark so two same-model phones differ.
        @Volatile
        var clientName = modelName
            private set

        fun nameThisInstall(context: Context) {
            val file = File(context.filesDir, "install_mark")
            val mark = file.takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
                ?: UUID.randomUUID().toString().take(4).also { file.writeText(it) }
            clientName = "CassetteCat Android (${android.os.Build.MODEL} \u00B7 $mark)"
        }

        fun isThisInstall(name: String?) = name == clientName || name == modelName
        internal const val PAGE_SIZE = 500
    }
}

private const val SOUNDS_ALIKE_TIMEOUT_MS = 2_000L

// A proxy's error page isn't the server's answer, though some servers send errors with an error status.
internal fun subsonicAnswer(path: String, status: Int, body: String): SubsonicResponse {
    val result = runCatching { sharedJson.decodeFromString(SubsonicEnvelope.serializer(), body).response }.getOrElse {
        throw if (status in 200..299) it
        else if (serverBusy(status)) ServerBusyException(status)
        else SubsonicApiException("Subsonic request to $path failed ($status)", null)
    }
    if (result.status != "ok") {
        // A code above 0 names what was wrong with the request, so trying it again wouldn't help.
        if (serverBusy(status) && (result.error?.code ?: 0) == 0) throw ServerBusyException(status)
        throw SubsonicApiException(result.error?.message ?: "Subsonic request to $path failed", result.error?.code)
    }
    return result
}
