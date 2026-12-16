package `in`.caffeinelabs.cassettecat.data.streaming.subsonic

import android.content.Context
import `in`.caffeinelabs.cassettecat.data.streaming.await
import `in`.caffeinelabs.cassettecat.data.streaming.sharedHttpClient
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import `in`.caffeinelabs.cassettecat.data.playback.lyricsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

class SubsonicApiException(message: String, val code: Int? = null) : Exception(message)

sealed interface SubsonicSignIn {
    data class Password(val username: String, val password: String) : SubsonicSignIn
    /** A key made for this app in the server's settings (OpenSubsonic apiKeyAuthentication), sent without a username. */
    data class AppKey(val key: String) : SubsonicSignIn
}

class SubsonicApiClient(serverUrl: String, private val signIn: SubsonicSignIn) {
    private val baseUrl = serverUrl.trimEnd('/')
    private val salt = UUID.randomUUID().toString().replace("-", "").take(12)
    private val token: String by lazy { md5Hex((signIn as SubsonicSignIn.Password).password + salt) }

    suspend fun ping() {
        get("ping.view")
    }

    suspend fun getAllAlbumIds(): List<String> {
        val ids = mutableListOf<String>()
        var offset = 0
        while (true) {
            val page = get("getAlbumList2.view") {
                addQueryParameter("type", "alphabeticalByName")
                addQueryParameter("size", PAGE_SIZE.toString())
                addQueryParameter("offset", offset.toString())
            }.albumList2?.album.orEmpty()
            ids += page.map { it.id }
            if (page.size < PAGE_SIZE) break
            offset += PAGE_SIZE
        }
        return ids
    }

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
        // A positive offset shows the lyrics sooner than their times say.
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

    // A slow server only leaves its picks out of the mix; the deadline covers reading the reply too.
    suspend fun getSonicSimilarTracks(songId: String, count: Int): List<SubsonicSonicMatch> =
        get("getSonicSimilarTracks.view", timeoutMs = SOUNDS_ALIKE_TIMEOUT_MS) {
            addQueryParameter("id", songId)
            addQueryParameter("count", count.toString())
        }.sonicMatch

    suspend fun extensionNames(): Set<String> = get("getOpenSubsonicExtensions.view").openSubsonicExtensions.mapTo(HashSet()) { it.name }

    /** The account an app key belongs to. */
    suspend fun keyOwner(): String = get("tokenInfo.view").tokenInfo?.username.orEmpty()

    fun streamUrl(songId: String): String =
        urlBuilder("stream.view").addQueryParameter("id", songId).build().toString()

    fun coverArtUrl(coverArtId: String): String =
        urlBuilder("getCoverArt.view").addQueryParameter("id", coverArtId).build().toString()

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
        // A proxy's error page isn't the server's answer, though some servers send their own error with an error status.
        val result = runCatching { sharedJson.decodeFromString(SubsonicEnvelope.serializer(), body).response }.getOrElse {
            throw if (response.isSuccessful) it else SubsonicApiException("Subsonic request to $path failed (${response.code})", null)
        }
        if (result.status != "ok") {
            throw SubsonicApiException(result.error?.message ?: "Subsonic request to $path failed", result.error?.code)
        }
        result
    }

    private fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val API_VERSION = "1.16.1"
        private val modelName = "CassetteCat Android (${android.os.Build.MODEL})"

        // The server records this as who saved a queue, so it names the phone, with a mark of its own so two phones of
        // the same model aren't taken for each other.
        @Volatile
        var clientName = modelName
            private set

        /** Gives this install its mark, made once and kept, before anything is sent. */
        fun nameThisInstall(context: Context) {
            val file = File(context.filesDir, "install_mark")
            val mark = file.takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
                ?: UUID.randomUUID().toString().take(4).also { file.writeText(it) }
            clientName = "CassetteCat Android (${android.os.Build.MODEL} \u00B7 $mark)"
        }

        /** Whether [name] saved a queue from this install, including before installs had their own mark. */
        fun isThisInstall(name: String?) = name == clientName || name == modelName
        private const val PAGE_SIZE = 500
    }
}

private const val SOUNDS_ALIKE_TIMEOUT_MS = 2_000L
