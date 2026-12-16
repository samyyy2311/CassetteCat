@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.data.download

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// SimpleCache must only be opened once per process for a directory.
@UnstableApi
object DownloadCache {
    @Volatile private var cache: SimpleCache? = null
    private var database: StandaloneDatabaseProvider? = null

    fun database(context: Context): StandaloneDatabaseProvider = synchronized(this) {
        database ?: StandaloneDatabaseProvider(context).also { database = it }
    }

    fun get(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: run {
            // The download rules keep within the space limit themselves, and never remove a song downloaded by hand.
            SimpleCache(
                File(context.filesDir, "song_downloads"),
                NoOpCacheEvictor(),
                database(context)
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
