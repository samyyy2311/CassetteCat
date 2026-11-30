package `in`.caffeinelabs.cassettecat.ui.components

import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.data.library.ArtistImageLoader
import `in`.caffeinelabs.cassettecat.data.settings.ExternalService
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

// Shared LRU cache across composable callers.
@Suppress("StaticFieldLeak")
private object ArtistImageLoaderHolder {
    @Volatile var loaded: ArtistImageLoader? = null

    fun loader(context: Context): ArtistImageLoader =
        loaded ?: synchronized(this) {
            loaded ?: ArtistImageLoader(
                File(context.applicationContext.cacheDir, "artist_images"),
                // Chosen photos are the user's own, so they live where the system doesn't clear them.
                File(context.applicationContext.filesDir, "artist_photos")
            ).also { loaded = it }
        }
    @Volatile private var settingsRepo: ServiceSettingsRepository? = null

    fun settingsRepository(context: Context): ServiceSettingsRepository =
        settingsRepo ?: synchronized(this) {
            settingsRepo ?: ServiceSettingsRepository(context.applicationContext).also { settingsRepo = it }
        }
}

/** An artist's picture, kept on the phone or found by the picture services that are switched on. */
internal suspend fun loadArtistPicture(
    context: Context,
    artist: String,
    thumbnail: Boolean = true,
    songTitles: List<String> = emptyList()
): Bitmap? {
    val settings = ArtistImageLoaderHolder.settingsRepository(context).settings.first()
    return ArtistImageLoaderHolder.loader(context).load(
        artist,
        settings.isEnabled(ExternalService.DEEZER),
        settings.isEnabled(ExternalService.AUDIODB),
        thumbnail,
        songTitles
    )
}

/** Uses a photo picked on the phone for [artist], everywhere their picture shows. */
internal suspend fun chooseArtistPhoto(context: Context, artist: String, photo: Uri) = withContext(Dispatchers.IO) {
    context.contentResolver.openInputStream(photo)?.use { ArtistImageLoaderHolder.loader(context).choose(artist, it.readBytes()) }
}

internal fun showNoArtistPhoto(context: Context, artist: String) = ArtistImageLoaderHolder.loader(context).showNone(artist)

internal suspend fun findArtistPhotoAgain(context: Context, artist: String) = withContext(Dispatchers.IO) {
    ArtistImageLoaderHolder.loader(context).findAgain(artist)
}

fun trimArtistImageCaches(level: Int) {
    ArtistImageLoaderHolder.loaded?.trimCaches(level)
}

@Composable
fun ArtistImage(
    artist: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    thumbnail: Boolean = true,
    // Songs by the artist, which tell apart artists sharing the name.
    songTitles: List<String> = emptyList()
) {
    val context = LocalContext.current
    val loader = remember { ArtistImageLoaderHolder.loader(context) }
    val changes by loader.changes.collectAsState()
    var bitmap by remember(artist, thumbnail, changes) { mutableStateOf(loader.peek(artist, thumbnail)) }
    LaunchedEffect(artist, thumbnail, songTitles, changes) {
        // With the artist's songs at hand, a picture already shown may be a guess still to check against them.
        if (bitmap == null || songTitles.isNotEmpty()) bitmap = loadArtistPicture(context, artist, thumbnail, songTitles)
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val current = bitmap
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_user),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary
            )
        }
    }
}
