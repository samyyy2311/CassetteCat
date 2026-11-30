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

class SubsonicApiException(message: String) : Exception(message)

// Subsonic auth tokens and salts are cached per instance according to the API spec.
class SubsonicApiClient(
    serverUrl: String,
    private val username: String,
    private val password: String
) {
    private val baseUrl = serverUrl.trimEnd('/')
    private val salt = UUID.randomUUID().toString().replace("-", "").take(12)
    private val token: String by lazy { md5Hex(password + salt) }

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

    /** The song's lyrics from an OpenSubsonic server such as Navidrome, timed ones first; null when it has none. */
    suspend fun getLyrics(songId: String): String? {
        val all = get("getLyricsBySongId.view") { addQueryParameter("id", songId) }.lyricsList?.structuredLyrics.orEmpty()
        val readable = all.filter { lyrics -> lyrics.line.any { it.value.isNotBlank() } }
        val lyrics = readable.firstOrNull { it.synced } ?: readable.firstOrNull()
            ?: return null
        // A positive offset shows the lyrics sooner than their times say.
        return lyricsText(lyrics.line.map { line -> line.start?.let { maxOf(0L, it - lyrics.offset) } to line.value }, lyrics.synced)
    }

    /** Keeps the queue on the server, so CassetteCat on another device can carry on from it. */
    suspend fun savePlayQueue(songIds: List<String>, currentId: String, positionMs: Long) {
        get("savePlayQueue.view") {
            songIds.forEach { addQueryParameter("id", it) }
            addQueryParameter("current", currentId)
            addQueryParameter("position", positionMs.toString())
        }
    }

    suspend fun getPlayQueue(): SubsonicPlayQueue? = get("getPlayQueue.view").playQueue

    fun streamUrl(songId: String): String =
        urlBuilder("stream.view").addQueryParameter("id", songId).build().toString()

    fun coverArtUrl(coverArtId: String): String =
        urlBuilder("getCoverArt.view").addQueryParameter("id", coverArtId).build().toString()

    private fun urlBuilder(path: String): HttpUrl.Builder =
        "$baseUrl/rest/$path".toHttpUrl().newBuilder()
            .addQueryParameter("u", username)
            .addQueryParameter("t", token)
            .addQueryParameter("s", salt)
            .addQueryParameter("v", API_VERSION)
            .addQueryParameter("c", clientName)
            .addQueryParameter("f", "json")

    private suspend fun get(path: String, configure: HttpUrl.Builder.() -> Unit = {}): SubsonicResponse = withContext(Dispatchers.IO) {
        val url = urlBuilder(path).apply(configure).build()
        val response = sharedHttpClient.newCall(Request.Builder().url(url).build()).await()
        val body = response.use { it.body.string() }
        val result = sharedJson.decodeFromString(SubsonicEnvelope.serializer(), body).response
        if (result.status != "ok") {
            throw SubsonicApiException(result.error?.message ?: "Subsonic request to $path failed")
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
