package `in`.caffeinelabs.cassettecat.data.streaming

import android.content.Context
import android.net.ConnectivityManager
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 0 is the original file; otherwise the server converts to MP3 at that kbps. Downloads keep the original. */
object StreamQuality {
    val choicesKbps = listOf(0, 320, 256, 192, 128)

    @Volatile
    var wifiKbps = 0

    @Volatile
    var mobileKbps = 0

    /** A metered connection counts as mobile. */
    fun currentKbps(context: Context): Int =
        if (context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) mobileKbps else wifiKbps

    fun limit(url: String, kbps: Int): String {
        if (kbps <= 0) return url
        val parsed = url.toHttpUrlOrNull() ?: return url
        val path = parsed.encodedPath
        val limits = when {
            path.endsWith("/rest/stream.view") -> listOf("maxBitRate" to "$kbps", "format" to "mp3")
            // Converts to MP3 at audioBitRate when the file is over the limit.
            path.contains("/Audio/") && path.endsWith("/universal") ->
                listOf("maxStreamingBitrate" to "${kbps * 1000}", "audioBitRate" to "${kbps * 1000}")
            else -> return url
        }
        val builder = parsed.newBuilder()
        limits.forEach { (name, value) -> builder.setQueryParameter(name, value) }
        return builder.build().toString()
    }
}
