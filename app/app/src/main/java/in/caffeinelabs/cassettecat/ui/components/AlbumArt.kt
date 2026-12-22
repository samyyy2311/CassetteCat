package `in`.caffeinelabs.cassettecat.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.caffeinelabs.cassettecat.ui.util.LocalEffectsLevel
import `in`.caffeinelabs.cassettecat.data.settings.EffectsLevel
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.AlbumArtLoader
import `in`.caffeinelabs.cassettecat.data.library.AlbumCoverRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.settings.ExternalService
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.RemoteAlbumArtLoader
import `in`.caffeinelabs.cassettecat.data.streaming.decodeSampledBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val THUMBNAIL_LOAD_DEBOUNCE_MS = 120L

@Suppress("StaticFieldLeak")
private object AlbumArtLoaders {
    @Volatile private var local: AlbumArtLoader? = null
    @Volatile private var settingsRepo: ServiceSettingsRepository? = null
    val remote = RemoteAlbumArtLoader()

    fun local(context: Context): AlbumArtLoader =
        local ?: synchronized(this) {
            local ?: AlbumArtLoader(context.applicationContext).also { local = it }
        }

    fun settingsRepository(context: Context): ServiceSettingsRepository =
        settingsRepo ?: synchronized(this) {
            settingsRepo ?: ServiceSettingsRepository(context.applicationContext).also { settingsRepo = it }
        }
}

fun invalidateAlbumArtCache(context: Context) {
    AlbumArtLoaders.local(context).clearCache()
    AlbumArtLoaders.remote.clearCache()
}

fun trimAlbumArtCaches(context: Context, level: Int) {
    AlbumArtLoaders.local(context).trimCaches(level)
    AlbumArtLoaders.remote.trimCaches(level)
}

suspend fun prefetchAlbumArt(context: Context, song: Song?, thumbnail: Boolean = false) {
    song ?: return
    val settings = AlbumArtLoaders.settingsRepository(context).settings.first()
    val isOffline = settings.offlineBlackoutMode
    val coverArtArchiveEnabled = settings.isEnabled(ExternalService.COVER_ART_ARCHIVE)
    when (song.source) {
        MusicSource.Local -> AlbumArtLoaders.local(context).load(song, coverArtArchiveEnabled, thumbnail)
        MusicSource.Subsonic, MusicSource.Jellyfin, MusicSource.Radio, MusicSource.Desktop, MusicSource.Computer -> if (!isOffline) song.artUri?.let { AlbumArtLoaders.remote.load(it, thumbnail) }
        MusicSource.ListeningRoomHost -> Unit
    }
}

suspend fun loadSongArtwork(context: Context, song: Song, thumbnail: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
    val customPath = AlbumCoverRepository.getInstance(context).getCoverPath(song.album, song.artist, song.albumId)
    if (customPath != null) {
        val file = java.io.File(customPath)
        if (file.exists()) {
            val maxDim = if (thumbnail) 300 else 1440
            val customBitmap = decodeSampledBitmap(file, maxDimension = maxDim)
            if (customBitmap != null) return@withContext customBitmap
        }
    }
    val settings = AlbumArtLoaders.settingsRepository(context).settings.first()
    val isOffline = settings.offlineBlackoutMode
    val coverArtArchiveEnabled = settings.isEnabled(ExternalService.COVER_ART_ARCHIVE)
    when (song.source) {
        MusicSource.Local -> AlbumArtLoaders.local(context).load(song, coverArtArchiveEnabled, thumbnail)
        MusicSource.Subsonic, MusicSource.Jellyfin, MusicSource.Radio, MusicSource.Desktop, MusicSource.Computer -> if (!isOffline) song.artUri?.let { AlbumArtLoaders.remote.load(it, thumbnail) } else null
        MusicSource.ListeningRoomHost -> null
    }
}

@Composable
fun AlbumArt(
    song: Song,
    modifier: Modifier = Modifier,
    thumbnail: Boolean = true,
    debounce: Boolean = false,
    noCover: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    val albumCoverRepo = remember { AlbumCoverRepository.getInstance(context) }
    val albumCovers by albumCoverRepo.albumCovers.collectAsStateWithLifecycle()
    val customCoverPath = remember(song.album, song.artist, song.albumId, albumCovers) {
        albumCoverRepo.getCoverPath(song.album, song.artist, song.albumId)
    }

    var bitmap by remember(song.id, thumbnail, customCoverPath) {
        mutableStateOf(
            if (customCoverPath != null) {
                AlbumArtLoaders.local(context).peek(song, thumbnail)
            } else {
                when (song.source) {
                    MusicSource.Local -> AlbumArtLoaders.local(context).peek(song, thumbnail)
                    MusicSource.Subsonic, MusicSource.Jellyfin, MusicSource.Radio, MusicSource.Desktop, MusicSource.Computer -> song.artUri?.let { AlbumArtLoaders.remote.peek(it, thumbnail) }
                    MusicSource.ListeningRoomHost -> null
                }
            }
        )
    }
    // A plain tile while loading, so the vinyl only shows for songs without art.
    var loading by remember(song.id, thumbnail, customCoverPath) { mutableStateOf(bitmap == null) }
    // Kept up while the next loads, so a song change never blanks it.
    var lastShown by remember { mutableStateOf<Bitmap?>(null) }
    bitmap?.let { shownNow -> SideEffect { lastShown = shownNow } }
    LaunchedEffect(song.id, thumbnail, customCoverPath) {
        if (customCoverPath != null) {
            val file = java.io.File(customCoverPath)
            if (file.exists()) {
                val maxDim = if (thumbnail) 300 else 1440
                val decoded = withContext(Dispatchers.IO) { decodeSampledBitmap(file, maxDimension = maxDim) }
                if (decoded != null) {
                    bitmap = decoded
                    return@LaunchedEffect
                }
            }
        }
        if (bitmap == null) {
            if (debounce) delay(THUMBNAIL_LOAD_DEBOUNCE_MS)
            val settings = AlbumArtLoaders.settingsRepository(context).settings.first()
            val isOffline = settings.offlineBlackoutMode
            val coverArtArchiveEnabled = settings.isEnabled(ExternalService.COVER_ART_ARCHIVE)
            bitmap = when (song.source) {
                MusicSource.Local -> AlbumArtLoaders.local(context).load(song, coverArtArchiveEnabled, thumbnail)
                MusicSource.Subsonic, MusicSource.Jellyfin, MusicSource.Radio, MusicSource.Desktop, MusicSource.Computer -> if (!isOffline) song.artUri?.let { AlbumArtLoaders.remote.load(it, thumbnail) } else null
                MusicSource.ListeningRoomHost -> null
            }
        }
        loading = false
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Crossfade(targetState = bitmap to loading, animationSpec = tween(100), label = "albumArtCrossfade") { (current, isLoading) ->
            if (isLoading && current == null) {
                val previous = lastShown
                if (previous != null) {
                    Image(
                        bitmap = previous.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh))
                }
            } else if (current != null) {
                val imageAspectRatio = if (current.height > 0) current.width.toFloat() / current.height.toFloat() else 1f
                val isNonSquare = imageAspectRatio < 0.94f || imageAspectRatio > 1.06f
                if (isNonSquare) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Image(
                            bitmap = current.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize().then(if (LocalEffectsLevel.current == EffectsLevel.FULL) Modifier.blur(18.dp) else Modifier),
                            contentScale = ContentScale.Crop
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.25f))
                        )
                        Image(
                            bitmap = current.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    }
                } else {
                    Image(
                        bitmap = current.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            } else {
                if (noCover != null) {
                    noCover()
                } else if (song.source == MusicSource.Radio) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.lucide_ic_radio),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                } else {
                    Image(
                        painter = painterResource(AppR.drawable.empty_state_vinyl),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        }
    }
}
