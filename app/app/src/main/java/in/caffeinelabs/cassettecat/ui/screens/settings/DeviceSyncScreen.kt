package `in`.caffeinelabs.cassettecat.ui.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.device.SyncItemState
import `in`.caffeinelabs.cassettecat.data.device.isUnderWay
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import `in`.caffeinelabs.cassettecat.ui.components.EmptyState
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryUiState
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.onboarding.PairingViewModel
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily

@Composable
fun DeviceSyncScreen(
    libraryViewModel: LibraryViewModel,
    pairingViewModel: PairingViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp
) {
    val libraryState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val localSongs = remember(libraryState) {
        (libraryState as? LibraryUiState.Loaded)?.songs.orEmpty().filter { it.source == MusicSource.Local && it.filePath != null }
    }
    val syncStates by pairingViewModel.syncStates.collectAsStateWithLifecycle()
    val remoteManifest by pairingViewModel.remoteManifest.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { pairingViewModel.refreshSyncManifest() }

    // Null until it's known which of these songs the player is missing.
    var pending by remember(localSongs) { mutableStateOf<List<Song>?>(null) }
    LaunchedEffect(localSongs, remoteManifest) { pending = pairingViewModel.pendingSyncSongs(localSongs) }
    val missing = pending.orEmpty()
    val syncing = syncStates.values.any { it.isUnderWay }
    val pendingIds = remember(pending) { pending?.map { it.id }?.toSet() }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp, end = 24.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PressDepthIconButton(
                iconRes = R.drawable.lucide_ic_chevron_left,
                contentDescription = stringResource(AppR.string.action_back),
                onClick = onBack
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(AppR.string.device_sync_title), style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (pending == null) "" else pluralStringResource(
                        AppR.plurals.device_sync_summary,
                        localSongs.size,
                        localSongs.size - missing.size,
                        localSongs.size
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (localSongs.isEmpty()) {
            EmptyState(
                iconRes = R.drawable.lucide_ic_cassette_tape,
                title = stringResource(AppR.string.device_sync_empty_title),
                message = stringResource(AppR.string.device_sync_empty_message),
                modifier = Modifier.weight(1f)
            )
        } else {
            if (missing.isNotEmpty()) {
                Button(
                    onClick = { pairingViewModel.syncSongs(missing) },
                    enabled = !syncing,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
                ) {
                    Text(stringResource(AppR.string.device_sync_all_missing, missing.size))
                }
            }
            LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = listBottomPadding + 24.dp)) {
                items(localSongs, key = { it.id }) { song ->
                    SyncSongRow(song = song, state = syncStates[song.id], isPending = pendingIds == null || song.id in pendingIds)
                }
            }
        }
    }
}

@Composable
private fun SyncSongRow(song: Song, state: SyncItemState?, isPending: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp))) {
            AlbumArt(song = song, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when (state) {
                is SyncItemState.Uploading -> {
                    Text(
                        stringResource(AppR.string.device_sync_uploading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        color = MaterialTheme.colorScheme.tertiary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                }
                is SyncItemState.Failed -> Text(stringResource(AppR.string.device_sync_upload_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                SyncItemState.Queued -> Text(
                    stringResource(AppR.string.device_sync_queued),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SyncItemState.Done -> Text(
                    stringResource(AppR.string.device_sync_on_device),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary
                )
                null -> Text(
                    if (isPending) stringResource(AppR.string.device_sync_not_synced)
                    else stringResource(AppR.string.device_sync_on_device),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isPending) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.tertiary
                )
            }
        }
        if (state == SyncItemState.Done || (state == null && !isPending)) {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_circle_check_big),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(20.dp)
            )
        } else if (state is SyncItemState.Failed) {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_triangle_alert),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
