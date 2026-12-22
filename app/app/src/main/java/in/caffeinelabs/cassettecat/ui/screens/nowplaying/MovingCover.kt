package `in`.caffeinelabs.cassettecat.ui.screens.nowplaying

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.view.Surface
import android.view.TextureView
import android.widget.ImageView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.settings.EffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.LocalEffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.rememberSystemAnimationsOff
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Two servers can use the same album id, so a server album's name is part of its key. */
internal val Song.movingCoverKey: String
    get() = if (source == MusicSource.Subsonic || source == MusicSource.Jellyfin) "$albumId\n${album.trim().lowercase()}" else albumId

/** Covers saved before the name was part of the key go to the first album shown with that id. */
internal fun Map<String, String>.withCoverMovedTo(song: Song): Map<String, String> {
    val old = this[song.albumId] ?: return this
    val key = song.movingCoverKey
    return if (key == song.albumId || key in this) this else this - song.albumId + (key to old)
}

/** Moving covers the listener picked, by [movingCoverKey]. The app keeps read access to each file it was given. */
internal object MovingCovers {
    private var covers: MutableStateFlow<Map<String, String>>? = null

    private fun prefs(context: Context) = context.getSharedPreferences("moving_covers", Context.MODE_PRIVATE)

    @Synchronized
    fun all(context: Context): StateFlow<Map<String, String>> = covers ?: MutableStateFlow(
        prefs(context).all.mapNotNull { (album, uri) -> (uri as? String)?.let { album to it } }.toMap()
    ).also { covers = it }

    @Synchronized
    fun moveOldKey(context: Context, song: Song) {
        val flow = all(context) as MutableStateFlow
        val moved = flow.value.withCoverMovedTo(song)
        if (moved === flow.value) return
        prefs(context).edit { remove(song.albumId).putString(song.movingCoverKey, moved[song.movingCoverKey]) }
        flow.value = moved
    }

    fun set(context: Context, key: String, uri: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        remove(context, key)
        prefs(context).edit { putString(key, uri.toString()) }
        (all(context) as MutableStateFlow).value += key to uri.toString()
    }

    fun remove(context: Context, key: String) {
        val flow = all(context) as MutableStateFlow
        val old = flow.value[key] ?: return
        prefs(context).edit { remove(key) }
        flow.value -= key
        if (old !in flow.value.values) {
            runCatching { context.contentResolver.releasePersistableUriPermission(old.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
    }
}

/** Drawn over the cover; moves only while [playing], and stays still under battery saver or reduced motion. */
@Composable
internal fun MovingCover(song: Song, playing: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val covers by remember { MovingCovers.all(context) }.collectAsStateWithLifecycle()
    LaunchedEffect(song.movingCoverKey) { MovingCovers.moveOldKey(context, song) }
    val uri = covers[song.movingCoverKey]?.toUri() ?: return
    val powerManager = remember { context.getSystemService(PowerManager::class.java) }
    var powerSaving by remember { mutableStateOf(powerManager.isPowerSaveMode) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { powerSaving = powerManager.isPowerSaveMode }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val still = LocalEffectsLevel.current == EffectsLevel.LITE || rememberSystemAnimationsOff() || powerSaving
    val moving = playing && !still
    val video = remember(uri) { context.contentResolver.getType(uri)?.startsWith("video/") == true }
    if (video) VideoCover(uri, moving, modifier) else AnimatedCover(uri, moving, modifier)
}

@Composable
private fun AnimatedCover(uri: Uri, moving: Boolean, modifier: Modifier) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
    val context = LocalContext.current
    var drawable by remember(uri) { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(uri) {
        drawable = withContext(Dispatchers.IO) {
            runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.contentResolver, uri)) }.getOrNull()
                ?.also { (it as? AnimatedImageDrawable)?.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE }
        }
    }
    val loaded = drawable ?: return
    AndroidView(
        factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
        update = { view ->
            if (view.drawable !== loaded) view.setImageDrawable(loaded)
            (loaded as? AnimatedImageDrawable)?.let { if (moving) it.start() else it.stop() }
        },
        modifier = modifier
    )
}

@Composable
private fun VideoCover(uri: Uri, moving: Boolean, modifier: Modifier) {
    val player = remember(uri) { MediaPlayer() }
    var prepared by remember(uri) { mutableStateOf(false) }
    val shouldMove by rememberUpdatedState(moving)
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = { context ->
            TextureView(context).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        runCatching {
                            player.setDataSource(context, uri)
                            player.setSurface(Surface(texture))
                            player.isLooping = true
                            player.setVolume(0f, 0f)
                            player.setOnVideoSizeChangedListener { _, videoWidth, videoHeight -> cropToFill(this@apply, videoWidth, videoHeight) }
                            player.setOnPreparedListener {
                                prepared = true
                                if (shouldMove) it.start() else it.seekTo(0)
                            }
                            player.prepareAsync()
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture) = true
                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            }
        },
        update = {
            if (prepared) {
                if (moving && !player.isPlaying) player.start() else if (!moving && player.isPlaying) player.pause()
            }
        },
        modifier = modifier
    )
}

// A TextureView stretches the video to fit, so it's scaled back up to fill the square like the cover.
private fun cropToFill(view: TextureView, videoWidth: Int, videoHeight: Int) {
    if (videoWidth == 0 || videoHeight == 0 || view.width == 0 || view.height == 0) return
    val scale = maxOf(view.width.toFloat() / videoWidth, view.height.toFloat() / videoHeight)
    view.setTransform(Matrix().apply {
        setScale(videoWidth * scale / view.width, videoHeight * scale / view.height, view.width / 2f, view.height / 2f)
    })
}
