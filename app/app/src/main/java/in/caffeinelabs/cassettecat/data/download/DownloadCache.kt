@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.data.download

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// SimpleCache must only be opened once per process for a directory.
@UnstableApi
object DownloadCache {
    @Volatile private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: run {
            val maxBytes = runBlocking { DownloadSettingsRepository(context).maxCacheBytes.first() }
            SimpleCache(
                File(context.filesDir, "song_downloads"),
                LeastRecentlyUsedCacheEvictor(maxBytes),
                StandaloneDatabaseProvider(context)
            ).also { cache = it }
        }
    }
}

// Server stream URLs rotate auth salts; key on the item ID so cached audio persists across sessions.
@UnstableApi
val StreamCacheKeyFactory = CacheKeyFactory { dataSpec -> streamCacheKey(dataSpec.uri.toString()) }

// Only a server's own stream URL is keyed by its song: a computer's stream or a station's URL can carry an id
// that names something else, and sharing a key would play one in place of the other.
internal fun streamCacheKey(url: String): String {
    val parsed = url.toHttpUrlOrNull() ?: return url
    val path = parsed.encodedPath
    val segments = parsed.pathSegments
    return when {
        path.endsWith("/rest/stream.view") -> parsed.queryParameter("id")?.let { "subsonic:$it" }
        path.contains("/Audio/") && path.endsWith("/universal") -> segments.getOrNull(segments.indexOf("Audio") + 1)?.let { "jellyfin:$it" }
        else -> null
    } ?: url
}
