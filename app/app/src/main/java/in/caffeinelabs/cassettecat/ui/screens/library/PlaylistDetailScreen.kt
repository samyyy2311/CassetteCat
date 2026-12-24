package `in`.caffeinelabs.cassettecat.ui.screens.library

import androidx.compose.ui.semantics.Role
import `in`.caffeinelabs.cassettecat.ui.util.tapScaleToggle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.ui.components.PillStyle
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import android.content.res.Resources
import android.widget.Toast
import `in`.caffeinelabs.cassettecat.data.scrobble.ListenBrainzPlaylists
import `in`.caffeinelabs.cassettecat.data.scrobble.PlaylistSave
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleSettings
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleSettingsRepository
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.SmartPlaylistCriteria
import `in`.caffeinelabs.cassettecat.data.library.SmartRuleType
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.buildM3u
import `in`.caffeinelabs.cassettecat.data.library.songsIn
import `in`.caffeinelabs.cassettecat.data.library.isFromAnotherDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import `in`.caffeinelabs.cassettecat.ui.components.EmptyState
import `in`.caffeinelabs.cassettecat.ui.components.PlaylistCoverArt
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.FullOpenBottomSheet
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import `in`.caffeinelabs.cassettecat.ui.util.tapScale

private enum class PlaylistSortOrder(override val labelRes: Int, override val kind: SortKind) : SortOption {
    PLAYLIST_ORDER(AppR.string.library_sort_playlist_order, SortKind.TEXT),
    TITLE(AppR.string.library_sort_title, SortKind.TEXT),
    ARTIST(AppR.string.library_sort_artist, SortKind.ARTIST),
    ALBUM(AppR.string.library_sort_album, SortKind.ALBUM),
    DURATION(AppR.string.library_sort_duration, SortKind.DURATION)
}

private fun List<Pair<Song, Int>>.sortedForPlaylist(order: PlaylistSortOrder, direction: SortDirection): List<Pair<Song, Int>> {
    val comparator = when (order) {
        PlaylistSortOrder.PLAYLIST_ORDER -> null
        PlaylistSortOrder.TITLE -> SongSortOrder.TITLE.comparator()
        PlaylistSortOrder.ARTIST -> SongSortOrder.ARTIST.comparator()
        PlaylistSortOrder.ALBUM -> SongSortOrder.ALBUM.comparator()
        PlaylistSortOrder.DURATION -> SongSortOrder.DURATION.comparator()
    }
    val base = if (comparator == null) this else sortedWith { a, b -> comparator.compare(a.first, b.first) }
    return if (direction == SortDirection.DESCENDING) base.reversed() else base
}

@Composable
fun PlaylistDetailScreen(
    playlistId: String,
    libraryViewModel: LibraryViewModel,
    playlistViewModel: PlaylistViewModel,
    playbackViewModel: PlaybackViewModel,
    onBack: () -> Unit,
    onNavigateToNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp
) {
    val context = LocalContext.current
    val desktop = remember { DesktopRemoteRepository.getInstance(context) }
    val desktopState by desktop.state.collectAsStateWithLifecycle()
    val downloadRepository = remember { SongDownloadRepository.getInstance(context) }
    val libraryState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val playlists by playlistViewModel.playlists.collectAsStateWithLifecycle()
    val favoritesRepository = remember { FavoritesRepository(context) }
    val favoriteIds by favoritesRepository.favoriteIds.collectAsStateWithLifecycle(initialValue = emptySet())
    val scrobbleSettings by remember { ScrobbleSettingsRepository(context).settings }.collectAsStateWithLifecycle(ScrobbleSettings())
    val savingToListenBrainz by ListenBrainzPlaylists.saving.collectAsStateWithLifecycle()
    val allSongs = (libraryState as? LibraryUiState.Loaded)?.songs.orEmpty()
    val playlist = playlists.find { it.id == playlistId }
        // Briefly null right after delete.
        ?: return

    val songs = remember(playlist, allSongs, favoriteIds) {
        playlist.songsIn(allSongs, favoriteIds)
    }

    var sortOrder by rememberSaveable { mutableStateOf(PlaylistSortOrder.PLAYLIST_ORDER) }
    var sortDirection by rememberSaveable { mutableStateOf(SortDirection.ASCENDING) }
    val sortedRows = remember(songs, sortOrder, sortDirection) {
        val copies = HashMap<String, Int>()
        songs.map { song -> song to copies.merge(song.id, 1, Int::plus)!! }.sortedForPlaylist(sortOrder, sortDirection)
    }
    val sortedSongs = remember(sortedRows) { sortedRows.map { it.first } }

    var showActionsSheet by remember { mutableStateOf(false) }
    var showRenameSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAddSongsSheet by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showCoverPickerSheet by remember { mutableStateOf(false) }
    var showPlaylistPickerSheet by remember { mutableStateOf(false) }
    var songForOptions by remember { mutableStateOf<Song?>(null) }
    var copyForOptions by remember { mutableIntStateOf(1) }
    var songForTagEdit by remember { mutableStateOf<Song?>(null) }
    val scope = rememberCoroutineScope()
    var skippedExportCount by remember { mutableStateOf<Int?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        if (uri != null) {
            val (text, skipped) = buildM3u(sortedSongs)
            scope.launch {
                withContext(NonCancellable + Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
                if (skipped > 0) skippedExportCount = skipped
            }
        }
    }

    val totalDurationMs = remember(songs) { songs.sumOf { it.durationMs } }
    val durationText = collectionDurationText(totalDurationMs)

    val subtitleDetails = listOfNotNull(
        pluralStringResource(AppR.plurals.library_songs, songs.size, songs.size),
        durationText.takeIf { it.isNotBlank() }
    ).joinToString(" · ")

    val isRefreshing by libraryViewModel.isRefreshing.collectAsStateWithLifecycle()

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { libraryViewModel.refresh() },
        modifier = modifier.fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_chevron_left,
                    contentDescription = stringResource(AppR.string.action_back),
                    onClick = onBack
                )
                Spacer(Modifier.weight(1f))
                if (songs.isNotEmpty()) {
                    PressDepthIconButton(
                        iconRes = R.drawable.lucide_ic_arrow_up_down,
                        contentDescription = stringResource(AppR.string.desc_sort_by),
                        onClick = { showSortSheet = true }
                    )
                }
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_ellipsis_vertical,
                    contentDescription = stringResource(AppR.string.desc_playlist_options),
                    onClick = { showActionsSheet = true }
                )
            }

            LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = listBottomPadding)) {
                item(key = "hero") {
                    CollectionHero(
                        title = playlist.name,
                        subtitle = null,
                        details = subtitleDetails,
                        onPlay = if (songs.isEmpty()) null else {
                            { playbackViewModel.play(sortedSongs, 0, shuffle = false, onFirstPlay = onNavigateToNowPlaying) }
                        },
                        onShuffle = { playbackViewModel.play(sortedSongs, shuffle = true, onFirstPlay = onNavigateToNowPlaying) },
                        onMix = { playbackViewModel.playInstantMix(songs) }.takeIf { songs.any { !it.isFromAnotherDevice } }
                    ) {
                        PlaylistCoverArt(playlist = playlist, fallbackSong = songs.firstOrNull(), modifier = Modifier.fillMaxSize(), thumbnail = false)
                    }
                }

                if (!playlist.isSmart) {
                    item(key = "add") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .tapScale { showAddSongsSheet = true }
                                .padding(horizontal = 24.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.lucide_ic_plus),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(16.dp))
                            Text(stringResource(AppR.string.playlist_add_songs), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }

                if (songs.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            catRes = AppR.drawable.cat_calico_player,
                            title = stringResource(AppR.string.playlist_empty_title),
                            message = stringResource(if (playlist.isSmart) AppR.string.playlist_smart_empty_message else AppR.string.playlist_empty_message),
                            actionLabel = if (playlist.isSmart) null else stringResource(AppR.string.playlist_add_songs),
                            onAction = if (playlist.isSmart) null else { { showAddSongsSheet = true } },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Playlists from 1.12.0 can list a song twice.
                itemsIndexed(sortedRows, key = { _, (song, copy) -> "${song.id}#$copy" }) { index, (song, copy) ->
                    QueueSwipeBox(song, playbackViewModel) {
                        SongRow(
                            song = song,
                            onMoreClick = {
                                songForOptions = song
                                copyForOptions = copy
                            },
                            onClick = { playbackViewModel.play(sortedSongs, index, onFirstPlay = onNavigateToNowPlaying) }
                        )
                    }
                }
            }
        }
    }

    if (showActionsSheet) {
        PlaylistActionsSheet(
            onChangeCover = { showActionsSheet = false; showCoverPickerSheet = true },
            onDownloadAll = {
                showActionsSheet = false
                sortedSongs.filter { it.source != MusicSource.Local }.forEach(downloadRepository::download)
            },
            onExport = {
                showActionsSheet = false
                val safeName = playlist.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                exportLauncher.launch("$safeName.m3u8")
            },
            onSendToComputer = if (desktopState.address != null && !desktopState.offlineBlackout) {
                {
                    showActionsSheet = false
                    val appContext = context.applicationContext
                    desktop.sendPlaylist(playlist.name, sortedSongs) { result ->
                        val message = result?.let { appContext.resources.getQuantityString(AppR.plurals.toast_playlist_sent, it.total, it.matched, it.total) }
                            ?: appContext.getString(AppR.string.toast_computer_unreachable)
                        Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
                    }
                }
            } else null,
            onSaveToListenBrainz = if (scrobbleSettings.listenBrainz.canSavePlaylists && !desktopState.offlineBlackout && songs.isNotEmpty()) {
                {
                    showActionsSheet = false
                    val appContext = context.applicationContext
                    val started = ListenBrainzPlaylists.save(appContext, playlist.id, playlist.name, songs) { result ->
                        Toast.makeText(appContext, result.message(appContext.resources), Toast.LENGTH_LONG).show()
                    }
                    if (started) Toast.makeText(appContext, AppR.string.toast_listenbrainz_saving, Toast.LENGTH_SHORT).show()
                }
            } else null,
            isSavingToListenBrainz = playlist.id in savingToListenBrainz,
            onRename = { showActionsSheet = false; showRenameSheet = true },
            onDelete = { showActionsSheet = false; showDeleteConfirm = true },
            onDismiss = { showActionsSheet = false }
        )
    }

    val skipped = skippedExportCount
    if (skipped != null) {
        AppDialog(
            title = stringResource(AppR.string.playlist_export_skipped_title),
            message = pluralStringResource(AppR.plurals.playlist_export_skipped, skipped, skipped),
            onDismiss = { skippedExportCount = null },
            confirmLabel = stringResource(AppR.string.action_ok)
        )
    }

    if (showCoverPickerSheet) {
        PlaylistCoverPickerSheet(
            playlist = playlist,
            onSetCover = { type, value -> playlistViewModel.setCover(playlist.id, type, value) },
            onClearCover = { playlistViewModel.clearCover(playlist.id) },
            onDismiss = { showCoverPickerSheet = false }
        )
    }

    if (showRenameSheet) {
        PlaylistNameSheet(
            title = stringResource(AppR.string.playlist_action_rename),
            initialName = playlist.name,
            onConfirm = { name ->
                showRenameSheet = false
                playlistViewModel.rename(playlist.id, name)
            },
            onDismiss = { showRenameSheet = false }
        )
    }

    if (showDeleteConfirm) {
        AppDialog(
            title = stringResource(AppR.string.playlist_delete_confirm_title, playlist.name),
            message = stringResource(AppR.string.playlist_delete_confirm_message),
            onDismiss = { showDeleteConfirm = false },
            dismissLabel = stringResource(AppR.string.action_cancel),
            confirmLabel = stringResource(AppR.string.action_delete),
            confirmStyle = PillStyle.DESTRUCTIVE,
            onConfirm = {
                showDeleteConfirm = false
                playlistViewModel.delete(playlist.id)
                onBack()
            }
        )
    }

    if (showAddSongsSheet) {
        AddSongsSheet(
            allSongs = allSongs,
            selectedIds = playlist.songIds.toSet(),
            onToggle = { songId, selected ->
                if (selected) playlistViewModel.addSong(playlist.id, songId) else playlistViewModel.removeSong(playlist.id, songId)
            },
            onDismiss = { showAddSongsSheet = false }
        )
    }

    if (showSortSheet) {
        SortOptionsSheet(
            options = PlaylistSortOrder.entries,
            selected = sortOrder,
            direction = sortDirection,
            onSelect = { order ->
                if (order == sortOrder) {
                    sortDirection = sortDirection.flipped()
                } else {
                    sortOrder = order
                    sortDirection = SortDirection.ASCENDING
                }
            },
            onDismiss = { showSortSheet = false }
        )
    }

    if (showPlaylistPickerSheet) {
        PlaylistPickerSheet(
            playlists = playlists,
            onSelect = { destPlaylist ->
                songForOptions?.let { playlistViewModel.addSongs(destPlaylist.id, listOf(it.id)) }
                showPlaylistPickerSheet = false
                songForOptions = null
            },
            onDismiss = {
                showPlaylistPickerSheet = false
                songForOptions = null
            }
        )
    }

    if (!showPlaylistPickerSheet) songForOptions?.let { song ->
        SongOptionsSheet(
            song = song,
            playbackViewModel = playbackViewModel,
            onAddToPlaylist = {
                showPlaylistPickerSheet = true
            },
            onEditTags = {
                val s = song
                songForOptions = null
                songForTagEdit = s
            },
            onRemoveFromPlaylist = if (!playlist.isSmart) {
                {
                    playlistViewModel.removeSong(playlist.id, song.id, copyForOptions)
                    songForOptions = null
                }
            } else null,
            onDismiss = { songForOptions = null }
        )
    }

    songForTagEdit?.let { song ->
        SongTagEditorSheet(
            songs = listOf(song),
            onDismiss = { songForTagEdit = null },
            onSaved = { updated ->
                updated.forEach {
                    libraryViewModel.updateSongMetadata(it)
                    playbackViewModel.updateSongMetadata(it)
                }
                songForTagEdit = null
            }
        )
    }
}

private fun PlaylistSave.message(resources: Resources): String = when (this) {
    is PlaylistSave.Saved -> resources.getQuantityString(AppR.plurals.toast_listenbrainz_saved, total, songs, total)
    is PlaylistSave.Partial -> resources.getQuantityString(AppR.plurals.toast_listenbrainz_partial, total, songs, total)
    PlaylistSave.NoneFound -> resources.getString(AppR.string.toast_listenbrainz_none_found)
    PlaylistSave.SignInRefused -> resources.getString(AppR.string.toast_listenbrainz_sign_in)
    PlaylistSave.Unreachable -> resources.getString(AppR.string.toast_listenbrainz_unreachable)
    PlaylistSave.Failed -> resources.getString(AppR.string.toast_listenbrainz_failed)
    PlaylistSave.Unknown -> resources.getString(AppR.string.toast_listenbrainz_unknown)
}

@Composable
private fun PlaylistActionsSheet(
    onChangeCover: () -> Unit,
    onDownloadAll: () -> Unit,
    onExport: () -> Unit,
    onSendToComputer: (() -> Unit)?,
    onSaveToListenBrainz: (() -> Unit)?,
    isSavingToListenBrainz: Boolean,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    FullOpenBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            Text(
                stringResource(AppR.string.playlist_options_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PlaylistActionRow(iconRes = R.drawable.lucide_ic_image, label = stringResource(AppR.string.playlist_action_change_cover), subtitle = stringResource(AppR.string.playlist_action_change_cover_desc), destructive = false, onClick = onChangeCover)
                PlaylistActionRow(iconRes = R.drawable.lucide_ic_download, label = stringResource(AppR.string.playlist_action_download_all), subtitle = stringResource(AppR.string.playlist_action_download_all_desc), destructive = false, onClick = onDownloadAll)
                PlaylistActionRow(iconRes = R.drawable.lucide_ic_upload, label = stringResource(AppR.string.playlist_action_export), subtitle = stringResource(AppR.string.playlist_action_export_desc), destructive = false, onClick = onExport)
                if (onSendToComputer != null) {
                    PlaylistActionRow(iconRes = R.drawable.lucide_ic_monitor, label = stringResource(AppR.string.playlist_action_send_to_computer), subtitle = stringResource(AppR.string.playlist_action_send_to_computer_desc), destructive = false, onClick = onSendToComputer)
                }
                if (onSaveToListenBrainz != null) {
                    val subtitle = if (isSavingToListenBrainz) AppR.string.toast_listenbrainz_saving else AppR.string.playlist_action_save_to_listenbrainz_desc
                    PlaylistActionRow(iconRes = AppR.drawable.ic_logo_listenbrainz, label = stringResource(AppR.string.playlist_action_save_to_listenbrainz), subtitle = stringResource(subtitle), destructive = false, onClick = onSaveToListenBrainz)
                }
                PlaylistActionRow(iconRes = R.drawable.lucide_ic_pencil, label = stringResource(AppR.string.playlist_action_rename), subtitle = stringResource(AppR.string.playlist_action_rename_desc), destructive = false, onClick = onRename)
                PlaylistActionRow(iconRes = R.drawable.lucide_ic_trash_2, label = stringResource(AppR.string.playlist_action_delete), subtitle = stringResource(AppR.string.playlist_action_delete_desc), destructive = true, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun PlaylistActionRow(
    iconRes: Int,
    label: String,
    subtitle: String? = null,
    destructive: Boolean,
    onClick: () -> Unit
) {
    val iconTint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    val labelColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .tapScale(onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = labelColor
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (destructive) MaterialTheme.colorScheme.error.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Icon(
            painter = painterResource(R.drawable.lucide_ic_chevron_right),
            contentDescription = null,
            tint = if (destructive) MaterialTheme.colorScheme.error.copy(alpha = 0.4f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.size(16.dp)
        )
    }
}
private fun SmartRuleType.labelRes(): Int = when (this) {
    SmartRuleType.RECENTLY_ADDED -> AppR.string.smart_rule_recently_added
    SmartRuleType.FAVORITES_ONLY -> AppR.string.smart_rule_favorites_only
    SmartRuleType.MIN_DURATION -> AppR.string.smart_rule_min_duration
    SmartRuleType.MAX_DURATION -> AppR.string.smart_rule_max_duration
    SmartRuleType.DECADE_90S -> AppR.string.smart_rule_decade_90s
    SmartRuleType.DECADE_2000S -> AppR.string.smart_rule_decade_2000s
    SmartRuleType.DECADE_2010S -> AppR.string.smart_rule_decade_2010s
    SmartRuleType.DECADE_2020S -> AppR.string.smart_rule_decade_2020s
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistNameSheet(
    title: String,
    initialName: String,
    onConfirm: (String) -> Unit,
    onConfirmSmart: ((String, SmartPlaylistCriteria) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val ruleNames = SmartRuleType.entries.associateWith { stringResource(it.labelRes()) }
    var name by remember { mutableStateOf(initialName) }
    var isSmartMode by remember { mutableStateOf(false) }
    var selectedRules by remember { mutableStateOf(setOf<SmartRuleType>()) }

    FullOpenBottomSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 8.dp))

            if (onConfirmSmart != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (!isSmartMode) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                            .clickable { isSmartMode = false }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            stringResource(AppR.string.playlist_type_standard),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (!isSmartMode) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (!isSmartMode) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSmartMode) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                            .clickable { isSmartMode = true }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            stringResource(AppR.string.playlist_type_smart),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSmartMode) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSmartMode) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text(if (isSmartMode) stringResource(AppR.string.playlist_smart_name_placeholder) else stringResource(AppR.string.playlist_name_placeholder)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (isSmartMode) {
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(AppR.string.playlist_auto_filter_rules),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(SmartRuleType.entries) { rule ->
                        val selected = selectedRules.contains(rule)
                        val bg = if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLow
                        val borderColor = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        val fg = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(bg)
                                .border(if (selected) 1.dp else 0.5.dp, borderColor, RoundedCornerShape(100.dp))
                                .clickable {
                                    selectedRules = if (selected) {
                                        selectedRules - rule
                                    } else {
                                        val withoutConflicts = rule.exclusivityGroup?.let { group ->
                                            selectedRules.filterNot { it.exclusivityGroup == group }.toSet()
                                        } ?: selectedRules
                                        withoutConflicts + rule
                                    }
                                    if (name.isBlank() && selectedRules.isNotEmpty()) {
                                        name = ruleNames.getValue(selectedRules.first())
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                ruleNames.getValue(rule),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium
                                ),
                                color = fg
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = hapticClick {
                    if (name.isNotBlank()) {
                        if (isSmartMode && onConfirmSmart != null) {
                            onConfirmSmart(name.trim(), SmartPlaylistCriteria(rules = selectedRules.toList()))
                        } else {
                            onConfirm(name.trim())
                        }
                    }
                },
                enabled = name.isNotBlank() && (!isSmartMode || selectedRules.isNotEmpty()),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (isSmartMode) stringResource(AppR.string.playlist_create_smart) else stringResource(AppR.string.action_save))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSongsSheet(
    allSongs: List<Song>,
    selectedIds: Set<String>,
    onToggle: (songId: String, selected: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filteredSongs = remember(allSongs, query) {
        if (query.isBlank()) {
            allSongs
        } else {
            allSongs.filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.artist.contains(query, ignoreCase = true) ||
                    it.album.contains(query, ignoreCase = true)
            }
        }
    }

    FullOpenBottomSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                stringResource(AppR.string.playlist_add_songs),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(AppR.string.playlist_search_placeholder)) },
                leadingIcon = {
                    Icon(painter = painterResource(R.drawable.lucide_ic_search), contentDescription = null)
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        PressDepthIconButton(
                            iconRes = R.drawable.lucide_ic_x,
                            contentDescription = stringResource(AppR.string.action_clear),
                            onClick = { query = "" }
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
            )
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
            )
            LazyColumn {
                items(filteredSongs, key = { it.id }) { song ->
                    SongPickerRow(
                        song = song,
                        selected = song.id in selectedIds,
                        onToggle = { onToggle(song.id, song.id !in selectedIds) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SongPickerRow(song: Song, selected: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().tapScaleToggle(selected, Role.Checkbox, onClick = onToggle).padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp))) {
            AlbumArt(song = song, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                song.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            painter = painterResource(if (selected) R.drawable.lucide_ic_circle_check_big else R.drawable.lucide_ic_circle),
            contentDescription = stringResource(if (selected) AppR.string.playlist_remove_song else AppR.string.playlist_add_song),
            tint = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
