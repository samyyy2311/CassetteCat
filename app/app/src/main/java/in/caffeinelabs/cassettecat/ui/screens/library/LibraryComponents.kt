package `in`.caffeinelabs.cassettecat.ui.screens.library

import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import `in`.caffeinelabs.cassettecat.data.settings.EffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.LocalEffectsLevel
import `in`.caffeinelabs.cassettecat.ui.util.rememberSystemAnimationsOff
import `in`.caffeinelabs.cassettecat.ui.util.tapScaleChoice
import `in`.caffeinelabs.cassettecat.ui.components.PillStyle
import `in`.caffeinelabs.cassettecat.ui.components.PillButton
import `in`.caffeinelabs.cassettecat.ui.theme.AppShapes
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.AlbumCoverRepository
import `in`.caffeinelabs.cassettecat.data.library.AlbumCoverStorage
import `in`.caffeinelabs.cassettecat.ui.components.invalidateAlbumArtCache
import android.content.Context
import android.widget.Toast
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import androidx.compose.ui.platform.LocalConfiguration
import kotlin.math.abs
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.ui.components.SourceTag
import `in`.caffeinelabs.cassettecat.data.library.Playlist
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songsIn
import `in`.caffeinelabs.cassettecat.data.settings.TrackRowDensity
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import `in`.caffeinelabs.cassettecat.ui.components.ArtistImage
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.LocalPlayingSong
import `in`.caffeinelabs.cassettecat.ui.util.LocalAppPreferences
import `in`.caffeinelabs.cassettecat.ui.components.DownloadStatusIcon
import `in`.caffeinelabs.cassettecat.ui.components.PlaylistCoverArt
import `in`.caffeinelabs.cassettecat.ui.components.rememberLocalFileCoverBitmap
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.components.TransportButton
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import `in`.caffeinelabs.cassettecat.ui.util.tapScaleSelectable
import androidx.compose.ui.draw.alpha
import `in`.caffeinelabs.cassettecat.ui.components.isSongUnavailable
import `in`.caffeinelabs.cassettecat.data.listeningroom.ListeningRoomRole

internal suspend fun resetAlbumCover(context: Context, song: Song) {
    val repository = AlbumCoverRepository.getInstance(context)
    val path = repository.getCoverPath(song.album, song.artist, song.albumId)
    repository.clearCover(song.album, song.artist, song.albumId)
    if (path != null) AlbumCoverStorage(context).delete(path)
    invalidateAlbumArtCache(context)
}

@Composable
internal fun SongCollectionHeader(
    title: String,
    songs: List<Song>,
    downloadDescription: String,
    onBack: () -> Unit,
    onPlay: (shuffle: Boolean) -> Unit
) {
    val context = LocalContext.current
    val downloadRepository = remember { SongDownloadRepository.getInstance(context) }
    val downloadableSongs = remember(songs) { songs.filter { it.source != MusicSource.Local } }
    val totalDurationMs = remember(songs) { songs.sumOf { it.durationMs } }
    val subtitle = listOfNotNull(
        pluralStringResource(AppR.plurals.library_songs, songs.size, songs.size),
        collectionDurationText(totalDurationMs).takeIf { it.isNotBlank() }
    ).joinToString(" · ")

    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 24.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PressDepthIconButton(R.drawable.lucide_ic_chevron_left, stringResource(AppR.string.action_back), onBack)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (downloadableSongs.isNotEmpty()) {
            PressDepthIconButton(
                iconRes = R.drawable.lucide_ic_download,
                contentDescription = downloadDescription,
                onClick = { downloadableSongs.forEach(downloadRepository::download) }
            )
            Spacer(Modifier.width(4.dp))
        }
        TransportButton(
            iconRes = R.drawable.lucide_ic_play,
            size = 42.dp,
            tint = MaterialTheme.colorScheme.tertiary,
            contentDescription = stringResource(AppR.string.library_play),
            accented = true,
            onClick = { onPlay(false) }
        )
        Spacer(Modifier.width(8.dp))
        TransportButton(
            iconRes = R.drawable.lucide_ic_shuffle,
            size = 42.dp,
            tint = MaterialTheme.colorScheme.onSurface,
            contentDescription = stringResource(AppR.string.now_playing_shuffle),
            onClick = { onPlay(true) }
        )
    }
}

@Composable
internal fun collectionDurationText(durationMs: Long): String {
    if (durationMs <= 0) return ""
    val totalMinutes = durationMs / 60_000
    val hours = (totalMinutes / 60).toInt()
    val minutes = (totalMinutes % 60).toInt()
    return if (hours > 0) {
        stringResource(AppR.string.smart_playlist_duration_hours_minutes, hours, minutes)
    } else {
        stringResource(AppR.string.smart_playlist_duration_minutes, minutes)
    }
}

@Composable
fun rememberSkeletonColor(): Color {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )
    return MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha)
}

@Composable
fun SongRowSkeleton(color: Color = rememberSkeletonColor()) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(color))
        Spacer(Modifier.width(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(160.dp).height(14.dp).clip(RoundedCornerShape(4.dp)).background(color))
            Box(Modifier.width(100.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(color))
        }
    }
}

@Composable
internal fun GridCardSkeleton(color: Color = rememberSkeletonColor()) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(color))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.width(120.dp).height(14.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Spacer(Modifier.height(6.dp))
        Box(Modifier.width(70.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(color))
    }
}

private val BarRhythms = listOf(420, 560, 480)
private val RestingBars = listOf(0.6f, 1f, 0.75f)

@Composable
private fun PlayingBars(playing: Boolean, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.tertiary
    val moving = playing && LocalEffectsLevel.current == EffectsLevel.FULL && !rememberSystemAnimationsOff()
    val levels = if (moving) {
        val transition = rememberInfiniteTransition(label = "playingBars")
        BarRhythms.map { duration ->
            transition.animateFloat(0.3f, 1f, infiniteRepeatable(tween(duration), RepeatMode.Reverse), label = "bar")
        }
    } else null
    Canvas(modifier) {
        val bar = size.width / 5
        BarRhythms.indices.forEach { index ->
            val level = levels?.get(index)?.value ?: if (playing) RestingBars[index] else 0.3f
            val height = size.height * 0.8f * level
            drawRoundRect(
                color = color,
                topLeft = Offset(index * 2 * bar, size.height * 0.9f - height),
                size = Size(bar, height),
                cornerRadius = CornerRadius(bar / 2)
            )
        }
    }
}

@Composable
internal fun RowScope.SongListRowContent(
    song: Song,
    onMoreClick: (() -> Unit)? = null,
    trackNumber: Int? = null,
    albumArtist: String? = null
) {
    val preferences = LocalAppPreferences.current
    val playing = LocalPlayingSong.current
    val isCurrentSong = playing.id == song.id
    val isPlaying = isCurrentSong && playing.isPlaying
    val isCompact = preferences.trackRowDensity == TrackRowDensity.COMPACT
    val artSize = if (isCompact) 42.dp else 48.dp

    val audioFormat = remember(song.filePath, song.source) {
        val ext = song.filePath?.substringAfterLast('.', "")?.uppercase().orEmpty()
        when (ext) {
            "FLAC", "WAV", "ALAC", "MP3" -> ext
            "M4A", "AAC" -> "AAC"
            "OGG", "OPUS" -> "OPUS"
            else -> if (song.source != MusicSource.Local) "STREAM" else null
        }
    }

    val durationText = remember(song.durationMs) {
        if (song.durationMs > 0) {
            val totalSeconds = song.durationMs / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            "%d:%02d".format(minutes, seconds)
        } else ""
    }

    if (trackNumber != null) {
        Box(modifier = Modifier.width(32.dp), contentAlignment = Alignment.CenterStart) {
            if (isCurrentSong) {
                PlayingBars(isPlaying, Modifier.size(18.dp))
            } else {
                Text(
                    if (trackNumber > 0) "$trackNumber" else "",
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    } else Box(
        modifier = Modifier
            .size(artSize)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        AlbumArt(song = song, modifier = Modifier.fillMaxSize())
        if (isCurrentSong) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                PlayingBars(isPlaying, Modifier.size(20.dp))
            }
        }
    }

    Spacer(Modifier.width(14.dp))

    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = song.title,
            style = (if (isCompact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge).copy(
                fontWeight = if (isCurrentSong) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (isCurrentSong) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val subtitle = when {
            trackNumber != null -> song.artist.takeIf { it != albumArtist }
            song.album.isNotEmpty() && song.album != song.title -> "${song.artist} • ${song.album}"
            else -> song.artist
        }
        subtitle?.let {
            Spacer(Modifier.height(2.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (song.source != MusicSource.Local && trackNumber == null) {
            SourceTag(song.source, Modifier.padding(top = 2.dp))
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
        modifier = Modifier.padding(start = 8.dp)
    ) {
        if (preferences.showAudioQualityBadge && audioFormat != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f))
                    .padding(horizontal = 4.dp, vertical = 1.5.dp)
            ) {
                Text(
                    text = audioFormat,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = IbmPlexMonoFontFamily,
                        fontSize = 9.sp
                    ),
                    color = if (audioFormat in setOf("FLAC", "WAV", "ALAC")) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(6.dp))
        }

        if (durationText.isNotEmpty()) {
            Text(
                text = durationText,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                color = if (isCurrentSong) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        DownloadStatusIcon(song = song, modifier = Modifier.padding(start = 6.dp))

        if (onMoreClick != null) {
            PressDepthIconButton(
                iconRes = R.drawable.lucide_ic_ellipsis_vertical,
                contentDescription = stringResource(AppR.string.library_song_options),
                onClick = onMoreClick,
                modifier = Modifier.padding(start = 4.dp).size(30.dp)
            )
        }
    }
}

@Composable
fun LibrarySongRow(
    song: Song,
    onMoreClick: (() -> Unit)? = null,
    trackNumber: Int? = null,
    albumArtist: String? = null,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isSongUnavailable(song)) UNAVAILABLE_ALPHA else 1f)
            .tapScale(onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(start = 24.dp, end = 20.dp, top = 4.dp, bottom = 4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SongListRowContent(song = song, onMoreClick = onMoreClick, trackNumber = trackNumber, albumArtist = albumArtist)
        }
    }
}

@Composable
fun SongRow(
    song: Song,
    onMoreClick: (() -> Unit)? = null,
    trackNumber: Int? = null,
    albumArtist: String? = null,
    onClick: () -> Unit
) = LibrarySongRow(
    song = song,
    onMoreClick = onMoreClick,
    trackNumber = trackNumber,
    albumArtist = albumArtist,
    onClick = onClick
)

@Composable
fun QueueSwipeBox(song: Song, playbackViewModel: PlaybackViewModel, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val playing = playbackViewModel.playbackState.collectAsStateWithLifecycle().value.currentSong != null
    val controllingDesktop = playbackViewModel.controlledDesktop.collectAsStateWithLifecycle().value != null
    val roomGuest = playbackViewModel.listeningRoom.collectAsStateWithLifecycle().value.role == ListeningRoomRole.GUEST
    val queueable = playing && !controllingDesktop && !roomGuest && !isSongUnavailable(song)
    // The swipe state keeps its first callback.
    val currentSong by rememberUpdatedState(song)
    val haptics = LocalHapticFeedback.current
    val playNextLabel = stringResource(AppR.string.library_play_next)
    val addToQueueLabel = stringResource(AppR.string.library_add_to_queue)
    fun queue(next: Boolean) {
        val songs = listOf(currentSong)
        val queued = if (next) playbackViewModel.addToUpNext(songs) else playbackViewModel.addToEndOfQueue(songs)
        if (!queued) return
        val message = if (next) AppR.string.toast_playing_next else AppR.string.toast_added_to_queue
        Toast.makeText(context, resources.getString(message, currentSong.title), Toast.LENGTH_SHORT).show()
    }
    @Suppress("DEPRECATION")
    val state = rememberSwipeToDismissBoxState(positionalThreshold = { distance -> distance * 0.35f })
    // Queued only once at rest past the threshold.
    LaunchedEffect(state.settledValue) {
        val value = state.settledValue
        if (value == SwipeToDismissBoxValue.Settled) return@LaunchedEffect
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        queue(next = value == SwipeToDismissBoxValue.StartToEnd)
        state.reset()
    }
    SwipeToDismissBox(
        state = state,
        gesturesEnabled = queueable,
        modifier = Modifier.semantics {
            if (queueable) customActions = listOf(
                CustomAccessibilityAction(playNextLabel) { queue(next = true); true },
                CustomAccessibilityAction(addToQueueLabel) { queue(next = false); true }
            )
        },
        backgroundContent = {
            val offsetPx = runCatching { state.requireOffset() }.getOrNull() ?: 0f
            if (abs(offsetPx) > 1f) {
                val playNext = offsetPx > 0
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = if (playNext) Alignment.CenterStart else Alignment.CenterEnd
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(with(LocalDensity.current) { abs(offsetPx).toDp() })
                            .padding(4.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(if (playNext) R.drawable.lucide_ic_play else R.drawable.lucide_ic_list_plus),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    ) { content() }
}

@Composable
internal fun SelectionCheckboxIcon(selected: Boolean, modifier: Modifier = Modifier) {
    Icon(
        painter = painterResource(
            if (selected) R.drawable.lucide_ic_square_check_big else R.drawable.lucide_ic_square
        ),
        contentDescription = null,
        tint = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

@Composable
internal fun BoxScope.SelectionOverlay(
    selected: Boolean,
    shape: Shape = RoundedCornerShape(12.dp)
) {
    if (!selected) return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .border(2.dp, MaterialTheme.colorScheme.tertiary, shape)
    )
}

@Composable
internal fun SelectableSongRow(
    song: Song,
    selected: Boolean,
    selectionMode: Boolean,
    onMoreClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isSongUnavailable(song)) UNAVAILABLE_ALPHA else 1f)
            .tapScaleSelectable(onClick = onClick, onLongClick = onLongClick, selected = selected.takeIf { selectionMode })
            .padding(start = 24.dp, end = 20.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                SelectionCheckboxIcon(selected)
                Spacer(Modifier.width(14.dp))
            }
            SongListRowContent(song = song, onMoreClick = onMoreClick)
        }
    }
}

@Composable
internal fun SongGridCard(
    song: Song,
    selected: Boolean? = null,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tapScaleSelectable(onClick = onClick, onLongClick = onLongClick, selected = selected)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
        ) {
            AlbumArt(song = song, modifier = Modifier.fillMaxSize())
            SelectionOverlay(selected == true, RoundedCornerShape(12.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            song.artist,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun AlbumCard(
    group: AlbumGroup,
    onClick: () -> Unit,
    selected: Boolean? = null,
    onLongClick: () -> Unit = {}
) {
    val year = group.songs.firstOrNull()?.releaseYear
    Column(modifier = Modifier.fillMaxWidth().tapScaleSelectable(onClick, onLongClick, selected)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
        ) {
            AlbumArt(song = group.songs.first(), modifier = Modifier.fillMaxSize())
            if (year != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                    Text(
                        year.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily, fontSize = 9.sp),
                        color = Color.White
                    )
                }
            }
            SelectionOverlay(selected == true, RoundedCornerShape(14.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            group.album,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            group.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            pluralStringResource(AppR.plurals.library_songs, group.songs.size, group.songs.size),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
        )
    }
}

@Composable
internal fun ArtistCard(
    group: ArtistGroup,
    onClick: () -> Unit,
    selected: Boolean? = null,
    onLongClick: () -> Unit = {}
) {
    Column(modifier = Modifier.fillMaxWidth().tapScaleSelectable(onClick, onLongClick, selected)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            ArtistImage(artist = group.artist, modifier = Modifier.fillMaxSize())
            SelectionOverlay(selected == true, RoundedCornerShape(16.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            group.artist,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            pluralStringResource(AppR.plurals.library_songs, group.songs.size, group.songs.size),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
        )
    }
}

@Composable
internal fun GenreCard(
    group: GenreGroup,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    selected: Boolean? = null,
    onLongClick: () -> Unit = {}
) {
    val rule = genreRuleFor(group.genre)
    val color = rule.color
    val iconRes = rule.iconRes

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1.55f)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        color,
                        color.copy(alpha = 0.72f)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
                )
            )
            .tapScaleSelectable(onClick, onLongClick, selected)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(14.dp)
        ) {
            Text(
                text = group.genre,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = pluralStringResource(AppR.plurals.library_songs, group.songs.size, group.songs.size),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                color = Color.White.copy(alpha = 0.82f)
            )
        }

        Icon(
            painter = painterResource(iconRes),
            contentDescription = stringResource(AppR.string.library_play),
            tint = Color.White.copy(alpha = 0.88f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp)
                .size(34.dp)
                .tapScale(onPlay)
        )

        SelectionOverlay(selected == true, RoundedCornerShape(14.dp))
    }
}

@Composable
internal fun FolderCard(
    group: FolderGroup,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    onLongClick: () -> Unit = {},
    onChangeCover: (() -> Unit)? = null
) {
    val sampleSong = group.songs.firstOrNull()
    val customCover = rememberLocalFileCoverBitmap(group.customCoverPath)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tapScaleSelectable(onClick, onLongClick, selected.takeIf { selectionMode })
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(
                    0.5.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    RoundedCornerShape(14.dp)
                )
        ) {
            if (customCover != null) {
                Image(
                    bitmap = customCover.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else if (sampleSong != null) {
                AlbumArt(song = sampleSong, modifier = Modifier.fillMaxSize())
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_folder),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(44.dp)
                    )
                }
            }

            if (onChangeCover != null && !selectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .tapScale(onChangeCover),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_image_plus),
                        contentDescription = stringResource(AppR.string.desc_change_folder_cover),
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .tapScale(onPlay),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_play),
                    contentDescription = stringResource(AppR.string.library_play),
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }

            SelectionOverlay(selected, RoundedCornerShape(14.dp))
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = group.folderName,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = pluralStringResource(AppR.plurals.library_songs, group.songs.size, group.songs.size),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
        )
        group.parentName?.let { parent ->
            Text(
                text = "in $parent",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun CollectionListRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onPlay: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    onSecondaryAction: (() -> Unit)? = null,
    secondaryActionIconRes: Int = R.drawable.lucide_ic_image_plus,
    artwork: @Composable () -> Unit
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .let { if (onLongClick != null) it.tapScaleSelectable(onClick, onLongClick, selected.takeIf { selectionMode }) else it.tapScale(onClick) }
                .padding(horizontal = 24.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                SelectionCheckboxIcon(selected)
                Spacer(Modifier.width(16.dp))
            }
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                artwork()
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onSecondaryAction != null && !selectionMode) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    painter = painterResource(secondaryActionIconRes),
                    contentDescription = stringResource(AppR.string.desc_change_folder_cover),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp).tapScale(onSecondaryAction)
                )
            }
            if (onPlay != null) {
                Spacer(Modifier.width(8.dp))
                TransportButton(
                    iconRes = R.drawable.lucide_ic_play,
                    size = 36.dp,
                    tint = MaterialTheme.colorScheme.tertiary,
                    contentDescription = stringResource(AppR.string.library_play),
                    accented = true,
                    onClick = onPlay
                )
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.48f),
            modifier = Modifier.padding(start = 96.dp)
        )
    }
}

@Composable
internal fun ArtistListRow(
    group: ArtistGroup,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    selectionMode: Boolean = false
) {
    CollectionListRow(
        title = group.artist,
        subtitle = pluralStringResource(AppR.plurals.library_songs, group.songs.size, group.songs.size),
        onClick = onClick,
        onLongClick = onLongClick,
        selected = selected,
        selectionMode = selectionMode
    ) {
        ArtistImage(artist = group.artist, modifier = Modifier.fillMaxSize())
    }
}

@Composable
internal fun AlbumListRow(
    group: AlbumGroup,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    selectionMode: Boolean = false
) {
    CollectionListRow(
        title = group.album,
        subtitle = "${group.artist} · ${pluralStringResource(AppR.plurals.library_songs, group.songs.size, group.songs.size)}",
        onClick = onClick,
        onLongClick = onLongClick,
        selected = selected,
        selectionMode = selectionMode
    ) {
        AlbumArt(song = group.songs.first(), modifier = Modifier.fillMaxSize())
    }
}

@Composable
internal fun GenreListRow(
    group: GenreGroup,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    selectionMode: Boolean = false
) {
    val rule = genreRuleFor(group.genre)
    CollectionListRow(
        title = group.genre,
        subtitle = pluralStringResource(AppR.plurals.library_songs, group.songs.size, group.songs.size),
        onClick = onClick,
        onPlay = onPlay,
        onLongClick = onLongClick,
        selected = selected,
        selectionMode = selectionMode
    ) {
        Icon(
            painter = painterResource(rule.iconRes),
            contentDescription = null,
            tint = rule.color,
            modifier = Modifier.size(28.dp)
        )
    }
}

@Composable
internal fun FolderListRow(
    group: FolderGroup,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    onChangeCover: (() -> Unit)? = null
) {
    val songCountLabel = pluralStringResource(AppR.plurals.library_songs, group.songs.size, group.songs.size)
    CollectionListRow(
        title = group.folderName,
        subtitle = group.parentName?.let { "$songCountLabel · in $it" } ?: songCountLabel,
        onClick = onClick,
        onPlay = onPlay,
        onLongClick = onLongClick,
        selected = selected,
        selectionMode = selectionMode,
        onSecondaryAction = onChangeCover
    ) {
        val customCover = rememberLocalFileCoverBitmap(group.customCoverPath)
        if (customCover != null) {
            Image(
                bitmap = customCover.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_folder),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
internal fun LikedSongsCard(songs: List<Song>, onClick: () -> Unit, onPlay: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().tapScale(onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_heart),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(44.dp)
            )

            if (songs.isNotEmpty()) {
                TransportButton(
                    iconRes = R.drawable.lucide_ic_play,
                    size = 36.dp,
                    tint = MaterialTheme.colorScheme.tertiary,
                    contentDescription = stringResource(AppR.string.library_play),
                    accented = true,
                    onClick = onPlay,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(AppR.string.library_liked_songs_title), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
        Text(
            pluralStringResource(AppR.plurals.library_songs, songs.size, songs.size),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun PlaylistCard(
    playlist: Playlist,
    songs: List<Song>,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    selected: Boolean? = null,
    onLongClick: () -> Unit = {}
) {
    Column(modifier = Modifier.fillMaxWidth().tapScaleSelectable(onClick, onLongClick, selected)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            PlaylistCoverArt(playlist = playlist, fallbackSong = songs.firstOrNull(), modifier = Modifier.fillMaxSize())
            if (songs.isNotEmpty()) {
                TransportButton(
                    iconRes = R.drawable.lucide_ic_play,
                    size = 36.dp,
                    tint = MaterialTheme.colorScheme.tertiary,
                    contentDescription = stringResource(AppR.string.library_play),
                    accented = true,
                    onClick = onPlay,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                )
            }
            SelectionOverlay(selected == true, RoundedCornerShape(14.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(playlist.name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            pluralStringResource(AppR.plurals.library_songs, songs.size, songs.size),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = IbmPlexMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun PlaylistGrid(
    playlists: List<Playlist>,
    allSongs: List<Song>,
    likedSongs: List<Song>,
    favoriteIds: Set<String>,
    listBottomPadding: Dp,
    onClick: (String) -> Unit,
    onPlay: (List<Song>) -> Unit,
    onOpenLikedSongs: () -> Unit,
    onOpenSmartPlaylist: (SmartPlaylistType) -> Unit,
    selectedIds: Set<String> = emptySet(),
    selectionMode: Boolean = false,
    onToggleSelect: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(adaptiveColumns(2)),
        modifier = modifier,
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = listBottomPadding + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "liked-songs") {
            LikedSongsCard(
                songs = likedSongs,
                onClick = { if (!selectionMode) onOpenLikedSongs() },
                onPlay = { if (likedSongs.isNotEmpty()) onPlay(likedSongs) }
            )
        }
        items(SmartPlaylistType.entries.toTypedArray(), key = { "smart-${it.id}" }) { type ->
            SmartPlaylistCard(
                type = type,
                onClick = { if (!selectionMode) onOpenSmartPlaylist(type) }
            )
        }
        items(playlists, key = { it.id }) { playlist ->
            val songs = remember(playlist, allSongs, favoriteIds) { playlist.songsIn(allSongs, favoriteIds) }
            PlaylistCard(
                playlist = playlist,
                songs = songs,
                selected = (playlist.id in selectedIds).takeIf { selectionMode },
                onClick = { if (selectionMode) onToggleSelect(playlist.id) else onClick(playlist.id) },
                onLongClick = { onToggleSelect(playlist.id) },
                onPlay = { if (songs.isNotEmpty()) onPlay(songs) }
            )
        }
    }
}

@Composable
internal fun SmartPlaylistCard(
    type: SmartPlaylistType,
    onClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().tapScale(onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.linearGradient(
                        colors = type.gradient,
                        start = Offset(0f, 0f),
                        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(type.iconRes),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(42.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(type.titleRes), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            stringResource(type.descriptionRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun PlaylistList(
    playlists: List<Playlist>,
    allSongs: List<Song>,
    likedSongs: List<Song>,
    favoriteIds: Set<String>,
    state: androidx.compose.foundation.lazy.LazyListState,
    listBottomPadding: Dp,
    onClick: (String) -> Unit,
    onPlay: (List<Song>) -> Unit,
    onOpenLikedSongs: () -> Unit,
    onOpenSmartPlaylist: (SmartPlaylistType) -> Unit,
    selectedIds: Set<String> = emptySet(),
    selectionMode: Boolean = false,
    onToggleSelect: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    LazyColumn(
        state = state,
        modifier = modifier,
        contentPadding = PaddingValues(top = 4.dp, bottom = listBottomPadding)
    ) {
        item(key = "liked-songs") {
            CollectionListRow(
                title = stringResource(AppR.string.library_liked_songs_title),
                subtitle = pluralStringResource(AppR.plurals.library_songs, likedSongs.size, likedSongs.size),
                onClick = { if (!selectionMode) onOpenLikedSongs() },
                onPlay = { if (likedSongs.isNotEmpty()) onPlay(likedSongs) }
            ) {
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_heart),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        items(SmartPlaylistType.entries.toTypedArray(), key = { "smart-${it.id}" }) { type ->
            CollectionListRow(
                title = stringResource(type.titleRes),
                subtitle = stringResource(type.descriptionRes),
                onClick = { if (!selectionMode) onOpenSmartPlaylist(type) },
                onPlay = { onOpenSmartPlaylist(type) }
            ) {
                Icon(
                    painter = painterResource(type.iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
        items(playlists, key = { it.id }) { playlist ->
            val songs = remember(playlist, allSongs, favoriteIds) { playlist.songsIn(allSongs, favoriteIds) }
            CollectionListRow(
                title = playlist.name,
                subtitle = pluralStringResource(AppR.plurals.library_songs, songs.size, songs.size),
                onClick = { if (selectionMode) onToggleSelect(playlist.id) else onClick(playlist.id) },
                onPlay = { if (songs.isNotEmpty()) onPlay(songs) },
                onLongClick = { onToggleSelect(playlist.id) },
                selected = playlist.id in selectedIds,
                selectionMode = selectionMode
            ) {
                PlaylistCoverArt(
                    playlist = playlist,
                    fallbackSong = songs.firstOrNull(),
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
internal fun SourceWarningBanner(
    warnings: List<String>,
    onDismiss: (String) -> Unit = {}
) {
    if (warnings.isEmpty()) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (warning in warnings) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_triangle_alert),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    warning,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_x),
                    contentDescription = stringResource(AppR.string.action_dismiss),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable(onClick = hapticClick { onDismiss(warning) })
                )
            }
        }
    }
}

@Composable
internal fun MusicAccessBanner(onAllow: () -> Unit, onDismiss: () -> Unit) {
    Column(
        modifier = Modifier
            .padding(horizontal = 24.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(AppShapes.dialog)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(stringResource(AppR.string.library_no_access_title), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(AppR.string.library_no_access_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(stringResource(AppR.string.action_dismiss), onDismiss, style = PillStyle.PLAIN)
            PillButton(stringResource(AppR.string.library_allow_access), onAllow)
        }
    }
}

@Composable
fun SourceFilterRow(
    sources: List<LibrarySourceFilter>,
    selected: LibrarySourceFilter,
    onSelect: (LibrarySourceFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        sources.forEach { source ->
            val isSelected = source == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (isSelected) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                    .border(1.dp, if (isSelected) MaterialTheme.colorScheme.tertiary else Color.Transparent, RoundedCornerShape(7.dp))
                    .tapScaleChoice(isSelected, Role.RadioButton) { onSelect(source) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = source.displayName(),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private const val UNAVAILABLE_ALPHA = 0.4f

@Composable
internal fun adaptiveColumns(phoneColumns: Int): Int =
    maxOf(phoneColumns, phoneColumns * LocalConfiguration.current.screenWidthDp / UPRIGHT_PHONE_WIDTH_DP)

private const val UPRIGHT_PHONE_WIDTH_DP = 480
