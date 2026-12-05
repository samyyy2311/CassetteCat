package `in`.caffeinelabs.cassettecat.ui.screens.settings

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.BuildConfig
import `in`.caffeinelabs.cassettecat.ui.navigation.MainRoute
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.update.releaseNotes
import `in`.caffeinelabs.cassettecat.ui.components.WhatsNewSheet
import `in`.caffeinelabs.cassettecat.data.library.FolderFilterMode
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.listeningroom.ListeningRoomRole
import `in`.caffeinelabs.cassettecat.data.listeningroom.ListeningRoomState
import `in`.caffeinelabs.cassettecat.data.settings.ExternalService
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.update.ReleaseSection
import `in`.caffeinelabs.cassettecat.data.update.UpdateCheckResult
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryUiState
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibraryViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.ListeningRoomSheet
import `in`.caffeinelabs.cassettecat.ui.theme.RecordRed
import `in`.caffeinelabs.cassettecat.ui.util.hapticToggle
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import `in`.caffeinelabs.cassettecat.ui.util.openLink
import java.util.Date

val externalServices = ExternalService.entries.filter { it != ExternalService.GITHUB_UPDATES }

@Composable
fun SettingsScreen(
    playbackViewModel: PlaybackViewModel,
    libraryViewModel: LibraryViewModel,
    onConnectServer: (StreamingProtocol) -> Unit,
    onNavigateToStats: () -> Unit,
    onManageScanFolders: () -> Unit,
    onManageExternalServices: () -> Unit,
    onNavigateToEqualizer: () -> Unit,
    onNavigateToBackupRestore: () -> Unit,
    onNavigateToDownloads: () -> Unit,
    onNavigateToStorage: () -> Unit,
    onNavigateToPrivacy: () -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToPairing: () -> Unit = {},
    onNavigateToDesktopRemote: () -> Unit = {},
    onNavigateToAboutLegal: () -> Unit = {},
    onNavigateToCredits: () -> Unit = {},
    onNavigateToScrobbling: () -> Unit = {},
    onOpenSetting: (String) -> Unit = {},
    listBottomPadding: Dp = 0.dp,
    viewModel: SettingsViewModel = viewModel()
) {
    val context = LocalContext.current
    val openUrl: (String) -> Unit = { url ->
        openLink(context, url)
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var whatsNew by remember { mutableStateOf(emptyList<ReleaseSection>()) }
    val updateCheckResult by viewModel.updateCheckResult.collectAsStateWithLifecycle()
    val listeningRoom by playbackViewModel.listeningRoom.collectAsStateWithLifecycle()
    val libraryState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val lastRefreshAtMs by libraryViewModel.lastRefreshAtMs.collectAsStateWithLifecycle()
    var showListeningRoom by remember { mutableStateOf(false) }
    var showCleanUp by remember { mutableStateOf(false) }
    var showSupport by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 8.dp)
    ) {
        val enabledServices = externalServices.count { uiState.services.isEnabled(it) }
        val prefs = uiState.preferences
        val statusOn = stringResource(AppR.string.customization_on)
        val statusOff = stringResource(AppR.string.customization_off)
        val crossfadeLabel = if (prefs.crossfadeSeconds == 0) {
            stringResource(AppR.string.customization_crossfade_off)
        } else {
            stringResource(AppR.string.customization_crossfade_summary, prefs.crossfadeSeconds)
        }
        val homeFeedCount = listOf(
            prefs.showHomeRecentlyPlayed,
            prefs.showHomeHeavyRotation,
            prefs.showHomeRecentlyAdded,
            prefs.showHomeForgottenFavorites
        ).count { it }

        SettingsHeader()
        Spacer(Modifier.height(12.dp))
        SettingsSearchField(searchQuery) { searchQuery = it }
        Spacer(Modifier.height(16.dp))

        if (searchQuery.isNotBlank()) {
            SettingsSearchResults(searchQuery) { route ->
                when (route) {
                    LISTENING_ROOM_SHEET -> showListeningRoom = true
                    WHATS_NEW_SHEET -> whatsNew = releaseNotes(context, BuildConfig.VERSION_NAME)
                    else -> onOpenSetting(route)
                }
            }
        } else {
        SettingsSection(title = stringResource(AppR.string.settings_appearance_section)) {
            NavigationRow(
                title = stringResource(AppR.string.customization_theme),
                subtitle = stringResource(AppR.string.customization_theme_summary, themeAccentLabel(prefs.themeAccent), if (prefs.amoledDarkTheme) statusOn else statusOff),
                iconRes = R.drawable.lucide_ic_palette,
                iconTint = Color(0xFF38BDF8),
                onClick = { onOpenSetting(CustomizationRoute.THEME) }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.customization_now_playing),
                subtitle = backdropLabel(prefs.nowPlayingBackdropStyle),
                iconRes = R.drawable.lucide_ic_disc_3,
                iconTint = RecordRed,
                onClick = { onOpenSetting(CustomizationRoute.NOW_PLAYING) }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.customization_startup_library),
                subtitle = stringResource(AppR.string.customization_startup_summary, startScreenLabel(prefs.defaultStartScreen), libraryTabLabel(prefs.defaultLibraryTab)),
                iconRes = R.drawable.lucide_ic_panel_bottom,
                iconTint = Color(0xFFC4C4C0),
                onClick = { onOpenSetting(CustomizationRoute.STARTUP_LIBRARY) }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.customization_home_feed),
                subtitle = stringResource(AppR.string.customization_home_summary, homeFeedCount),
                iconRes = R.drawable.lucide_ic_history,
                iconTint = Color(0xFFA5B4FC),
                onClick = { onOpenSetting(CustomizationRoute.HOME_FEED) }
            )
        }

        Spacer(Modifier.height(20.dp))

        SettingsSection(title = stringResource(AppR.string.settings_listening_section)) {
            NavigationRow(
                title = stringResource(AppR.string.customization_audio_engine),
                subtitle = stringResource(AppR.string.customization_audio_summary, crossfadeLabel, if (prefs.replayGainEnabled) statusOn else statusOff),
                iconRes = R.drawable.lucide_ic_waves,
                iconTint = Color(0xFF38BDF8),
                onClick = { onOpenSetting(CustomizationRoute.AUDIO_ENGINE) }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.settings_equalizer),
                subtitle = stringResource(AppR.string.settings_equalizer_description),
                iconRes = R.drawable.lucide_ic_sliders_horizontal,
                iconTint = Color(0xFFF59E0B),
                onClick = onNavigateToEqualizer
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.customization_playback),
                subtitle = stringResource(AppR.string.customization_playback_summary),
                iconRes = R.drawable.lucide_ic_play,
                iconTint = Color(0xFF10B981),
                onClick = { onOpenSetting(CustomizationRoute.PLAYBACK) }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.customization_lyrics),
                subtitle = stringResource(AppR.string.customization_lyrics_summary, lyricsFontSizeLabel(prefs.lyricsFontSize), lyricsAlignmentLabel(prefs.lyricsAlignment)),
                iconRes = R.drawable.lucide_ic_file_text,
                iconTint = Color(0xFF60A5FA),
                onClick = { onOpenSetting(CustomizationRoute.LYRICS) }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.customization_gestures),
                subtitle = stringResource(AppR.string.customization_gestures_summary),
                iconRes = R.drawable.lucide_ic_hand,
                iconTint = Color(0xFFC4C4C0),
                onClick = { onOpenSetting(CustomizationRoute.GESTURES) }
            )
        }

        Spacer(Modifier.height(20.dp))

        SettingsSection(title = stringResource(AppR.string.settings_library_section)) {
            NavigationRow(
                title = stringResource(AppR.string.settings_listening_record),
                subtitle = stringResource(AppR.string.settings_listening_record_description),
                iconRes = R.drawable.lucide_ic_disc_3,
                iconTint = RecordRed,
                onClick = onNavigateToStats
            )
            SettingsDivider()
            val folderCount = uiState.folderFilter.folders.size
            NavigationRow(
                title = stringResource(AppR.string.settings_scan_folders),
                subtitle = when (uiState.folderFilter.mode) {
                    FolderFilterMode.NONE -> stringResource(AppR.string.settings_scan_all_music)
                    FolderFilterMode.WHITELIST -> pluralStringResource(
                        AppR.plurals.settings_scan_folders_included,
                        folderCount,
                        folderCount
                    )
                    FolderFilterMode.BLACKLIST -> pluralStringResource(
                        AppR.plurals.settings_scan_folders_excluded,
                        folderCount,
                        folderCount
                    )
                },
                iconRes = R.drawable.lucide_ic_folder,
                iconTint = Color(0xFFC4C4C0),
                onClick = onManageScanFolders
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.settings_clean_up_library),
                subtitle = stringResource(AppR.string.settings_clean_up_library_description),
                iconRes = R.drawable.lucide_ic_wand_sparkles,
                iconTint = Color(0xFF38BDF8),
                onClick = { showCleanUp = true }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.downloads_title),
                subtitle = stringResource(AppR.string.settings_downloads_description),
                iconRes = R.drawable.lucide_ic_download,
                iconTint = Color(0xFF38BDF8),
                onClick = onNavigateToDownloads
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.customization_storage),
                subtitle = stringResource(AppR.string.customization_storage_summary),
                iconRes = R.drawable.lucide_ic_hard_drive,
                iconTint = Color(0xFFC4C4C0),
                onClick = onNavigateToStorage
            )
        }

        Spacer(Modifier.height(20.dp))

        SettingsSection(title = stringResource(AppR.string.settings_servers_section)) {
            OfflineBlackoutRow(uiState.services.offlineBlackoutMode, viewModel::setOfflineBlackoutMode)
            SettingsDivider()
            ServerRow(
                title = stringResource(AppR.string.settings_subsonic_name),
                subtitle = stringResource(AppR.string.settings_subsonic_description),
                config = uiState.subsonic,
                status = serverStatus(
                    config = uiState.subsonic,
                    source = MusicSource.Subsonic,
                    warningLabel = "Subsonic",
                    offline = uiState.services.offlineBlackoutMode,
                    libraryState = libraryState,
                    lastRefreshAtMs = lastRefreshAtMs
                ),
                isChecking = !uiState.services.offlineBlackoutMode && libraryState is LibraryUiState.Loading,
                onRetry = libraryViewModel::refresh,
                iconRes = AppR.drawable.ic_logo_subsonic,
                iconTint = Color.Unspecified,
                onConnect = { onConnectServer(StreamingProtocol.SUBSONIC) },
                onDisconnect = { viewModel.disconnect(StreamingProtocol.SUBSONIC) }
            )
            SettingsDivider()
            ServerRow(
                title = stringResource(AppR.string.settings_jellyfin_name),
                subtitle = stringResource(AppR.string.settings_jellyfin_description),
                config = uiState.jellyfin,
                status = serverStatus(
                    config = uiState.jellyfin,
                    source = MusicSource.Jellyfin,
                    warningLabel = "Jellyfin",
                    offline = uiState.services.offlineBlackoutMode,
                    libraryState = libraryState,
                    lastRefreshAtMs = lastRefreshAtMs
                ),
                isChecking = !uiState.services.offlineBlackoutMode && libraryState is LibraryUiState.Loading,
                onRetry = libraryViewModel::refresh,
                iconRes = AppR.drawable.ic_logo_jellyfin,
                iconTint = Color.Unspecified,
                onConnect = { onConnectServer(StreamingProtocol.JELLYFIN) },
                onDisconnect = { viewModel.disconnect(StreamingProtocol.JELLYFIN) }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.scrobbling_title),
                subtitle = stringResource(AppR.string.settings_scrobbling_description),
                iconRes = AppR.drawable.ic_logo_listenbrainz,
                iconTint = Color.Unspecified,
                onClick = onNavigateToScrobbling
            )
        }

        Spacer(Modifier.height(20.dp))

        SettingsSection(title = stringResource(AppR.string.settings_devices_section)) {
            NavigationRow(
                title = stringResource(AppR.string.settings_player_name),
                subtitle = stringResource(AppR.string.settings_player_description),
                iconRes = R.drawable.lucide_ic_cassette_tape,
                iconTint = Color(0xFFF4F4F5),
                onClick = onNavigateToPairing
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.desktop_remote_title),
                subtitle = stringResource(AppR.string.desktop_remote_description),
                iconRes = R.drawable.lucide_ic_monitor,
                iconTint = Color(0xFFF4F4F5),
                onClick = onNavigateToDesktopRemote
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.settings_listening_room),
                subtitle = listeningRoomStatus(listeningRoom),
                iconRes = R.drawable.lucide_ic_users,
                iconTint = RecordRed,
                onClick = { showListeningRoom = true }
            )
        }

        Spacer(Modifier.height(20.dp))

        SettingsSection(title = stringResource(AppR.string.settings_privacy_data_section)) {
            NavigationRow(
                title = stringResource(AppR.string.settings_privacy_security),
                subtitle = stringResource(AppR.string.settings_privacy_security_description),
                iconRes = R.drawable.lucide_ic_shield,
                iconTint = Color(0xFF10B981),
                onClick = onNavigateToPrivacy
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.settings_external_services),
                subtitle = pluralStringResource(
                    AppR.plurals.settings_external_services_count,
                    enabledServices,
                    enabledServices,
                    externalServices.size
                ),
                iconRes = R.drawable.lucide_ic_globe,
                iconTint = Color(0xFF38BDF8),
                onClick = onManageExternalServices
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.settings_backup_restore),
                subtitle = stringResource(AppR.string.settings_backup_restore_description),
                iconRes = R.drawable.lucide_ic_archive_restore,
                iconTint = Color(0xFF60A5FA),
                onClick = onNavigateToBackupRestore
            )
            if (BuildConfig.UPDATE_CHECKS) {
                SettingsDivider()
                ServiceToggleRow(
                    service = ExternalService.GITHUB_UPDATES,
                    enabled = uiState.services.githubUpdatesEnabled,
                    isBlackedOut = uiState.services.offlineBlackoutMode,
                    onToggle = { enabled -> viewModel.setServiceEnabled(ExternalService.GITHUB_UPDATES, enabled) },
                    iconRes = AppR.drawable.ic_logo_github,
                    iconTint = Color.Unspecified
                )
                if (uiState.services.isEnabled(ExternalService.GITHUB_UPDATES)) {
                    SettingsDivider(startPadding = 24.dp)
                    UpdateCheckRow(
                        result = updateCheckResult,
                        checkEnabled = true,
                        onCheck = { viewModel.checkForUpdate() },
                        onOpenUrl = openUrl
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))

        SettingsSection(title = stringResource(AppR.string.settings_support_about_section)) {
            NavigationRow(
                title = stringResource(AppR.string.whats_new_title),
                subtitle = stringResource(AppR.string.settings_whats_new_description),
                iconRes = R.drawable.lucide_ic_list,
                onClick = { whatsNew = releaseNotes(context, BuildConfig.VERSION_NAME) }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.settings_about_legal),
                subtitle = stringResource(AppR.string.settings_about_legal_description),
                iconRes = R.drawable.lucide_ic_file_text,
                iconTint = Color(0xFF38BDF8),
                onClick = onNavigateToAboutLegal
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.settings_credits),
                subtitle = stringResource(AppR.string.settings_credits_description),
                iconRes = R.drawable.lucide_ic_heart,
                iconTint = RecordRed,
                onClick = onNavigateToCredits
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.settings_support_cassettecat),
                subtitle = stringResource(AppR.string.settings_support_cassettecat_description),
                iconRes = R.drawable.lucide_ic_heart_handshake,
                iconTint = RecordRed,
                onClick = { showSupport = true }
            )
        }
        }

        Spacer(Modifier.height(listBottomPadding + 24.dp))
    }

    if (showCleanUp) {
        RowsSheet(stringResource(AppR.string.settings_clean_up_library), onDismiss = { showCleanUp = false }) {
            NavigationRow(
                title = stringResource(AppR.string.fix_tags_title),
                subtitle = stringResource(AppR.string.fix_tags_description),
                iconRes = R.drawable.lucide_ic_search,
                iconTint = Color(0xFF38BDF8),
                onClick = {
                    showCleanUp = false
                    onOpenSetting(MainRoute.FIX_TAGS)
                }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.duplicates_title),
                subtitle = stringResource(AppR.string.duplicates_description),
                iconRes = R.drawable.lucide_ic_copy,
                iconTint = Color(0xFFF59E0B),
                onClick = {
                    showCleanUp = false
                    onOpenSetting(MainRoute.DUPLICATES)
                }
            )
        }
    }

    if (showSupport) {
        RowsSheet(stringResource(AppR.string.settings_support_cassettecat), onDismiss = { showSupport = false }) {
            NavigationRow(
                title = stringResource(AppR.string.settings_github_sponsors),
                subtitle = stringResource(AppR.string.settings_github_sponsors_description),
                iconRes = AppR.drawable.ic_logo_github,
                iconTint = Color.Unspecified,
                onClick = { openUrl("https://github.com/sponsors/samyyy2311") }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.settings_kofi),
                subtitle = stringResource(AppR.string.settings_kofi_description),
                iconRes = AppR.drawable.ic_logo_kofi,
                iconTint = Color.Unspecified,
                onClick = { openUrl("https://ko-fi.com/samyyy2311") }
            )
            SettingsDivider()
            NavigationRow(
                title = stringResource(AppR.string.settings_buy_me_a_coffee),
                subtitle = stringResource(AppR.string.settings_buy_me_a_coffee_description),
                iconRes = AppR.drawable.ic_logo_buymeacoffee,
                iconTint = Color.Unspecified,
                onClick = { openUrl("https://buymeacoffee.com/samyyy2311") }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(AppR.string.settings_sponsor_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
            )
        }
    }

    if (whatsNew.isNotEmpty()) {
        WhatsNewSheet(notes = whatsNew, onDismiss = { whatsNew = emptyList() })
    }

    if (showListeningRoom) {
        ListeningRoomSheet(
            state = listeningRoom,
            onStart = playbackViewModel::startListeningRoom,
            onFindNearby = playbackViewModel::findNearbyListeningRooms,
            onJoin = playbackViewModel::joinListeningRoom,
            onJoinManual = playbackViewModel::joinListeningRoomManually,
            onLeave = playbackViewModel::leaveListeningRoom,
            onDismiss = {
                showListeningRoom = false
                playbackViewModel.stopFindingNearbyListeningRooms()
            }
        )
    }
}

@Composable
private fun SettingsHeader() {
    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
        Text(stringResource(AppR.string.settings_title), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(AppR.string.settings_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun serverStatus(
    config: StreamingServerConfig,
    source: MusicSource,
    warningLabel: String,
    offline: Boolean,
    libraryState: LibraryUiState,
    lastRefreshAtMs: Long?
): String {
    if (offline) return stringResource(AppR.string.settings_server_paused)
    if (libraryState is LibraryUiState.Loading) return stringResource(AppR.string.settings_server_checking)

    val context = LocalContext.current
    val loaded = libraryState as? LibraryUiState.Loaded
    val warning = loaded?.sourceWarnings?.firstOrNull { it.startsWith("$warningLabel:") }
    val checkedAt = lastRefreshAtMs?.let { DateFormat.getTimeFormat(context).format(Date(it)) }

    if (warning != null) {
        val message = warning.substringAfter(':').trim()
        return if (checkedAt != null) {
            stringResource(AppR.string.settings_server_unavailable_checked, message, checkedAt)
        } else {
            stringResource(AppR.string.settings_server_unavailable, message)
        }
    }

    val count = loaded?.songs?.count { it.source == source } ?: 0
    return if (checkedAt != null) {
        pluralStringResource(
            AppR.plurals.settings_server_songs_refreshed,
            count,
            config.username,
            count,
            checkedAt
        )
    } else {
        pluralStringResource(
            AppR.plurals.settings_server_songs,
            count,
            config.username,
            count
        )
    }
}

@Composable
internal fun listeningRoomStatus(state: ListeningRoomState): String = when (state.role) {
    ListeningRoomRole.HOST -> pluralStringResource(
        AppR.plurals.settings_listening_room_hosting,
        state.participantCount,
        state.participantCount
    )
    ListeningRoomRole.GUEST -> state.roomName?.let {
        stringResource(AppR.string.settings_listening_room_following, it)
    } ?: stringResource(AppR.string.settings_listening_room_following_room)
    ListeningRoomRole.NONE -> stringResource(AppR.string.settings_listening_room_inactive)
}

@Composable
fun ServiceToggleRow(
    service: ExternalService,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    isBlackedOut: Boolean = false,
    iconRes: Int? = null,
    iconTint: Color = MaterialTheme.colorScheme.secondary
) {
    val onSwitchToggle = hapticToggle(onToggle)
    val description = serviceDescription(service)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tapScale { onToggle(!enabled) }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = if (isBlackedOut) iconTint.copy(alpha = 0.5f) else iconTint,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(18.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                serviceLabel(service),
                style = MaterialTheme.typography.bodyLarge,
                color = if (isBlackedOut) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface
            )
            Text(
                if (isBlackedOut) stringResource(AppR.string.settings_service_paused, description) else description,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isBlackedOut) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = enabled,
            onCheckedChange = onSwitchToggle,
            colors = appSwitchColors()
        )
    }
}

@Composable
private fun serviceLabel(service: ExternalService): String = stringResource(
    when (service) {
        ExternalService.DEEZER -> AppR.string.settings_service_deezer
        ExternalService.AUDIODB -> AppR.string.settings_service_audiodb
        ExternalService.LRCLIB -> AppR.string.settings_service_lrclib
        ExternalService.COVER_ART_ARCHIVE -> AppR.string.settings_service_cover_art_archive
        ExternalService.WIKIPEDIA -> AppR.string.settings_service_wikipedia
        ExternalService.GITHUB_UPDATES -> AppR.string.settings_service_github
        ExternalService.RADIO_BROWSER -> AppR.string.settings_service_radio_browser
    }
)

@Composable
private fun serviceDescription(service: ExternalService): String = stringResource(
    when (service) {
        ExternalService.DEEZER -> AppR.string.settings_service_deezer_description
        ExternalService.AUDIODB -> AppR.string.settings_service_audiodb_description
        ExternalService.LRCLIB -> AppR.string.settings_service_lrclib_description
        ExternalService.COVER_ART_ARCHIVE -> AppR.string.settings_service_cover_art_archive_description
        ExternalService.WIKIPEDIA -> AppR.string.settings_service_wikipedia_description
        ExternalService.GITHUB_UPDATES -> AppR.string.settings_service_github_description
        ExternalService.RADIO_BROWSER -> AppR.string.settings_service_radio_browser_description
    }
)

@Composable
private fun UpdateCheckRow(
    result: UpdateCheckResult?,
    checkEnabled: Boolean,
    onCheck: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val available = result as? UpdateCheckResult.UpdateAvailable

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (checkEnabled) {
                    Modifier.tapScale {
                        if (available != null) {
                            onOpenUrl(available.url)
                        } else {
                            onCheck()
                        }
                    }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(R.drawable.lucide_ic_refresh_cw),
            contentDescription = null,
            tint = if (available != null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(AppR.string.settings_check_updates), style = MaterialTheme.typography.bodyLarge)
            Text(
                when {
                    !checkEnabled -> stringResource(AppR.string.settings_updates_disabled)
                    result == null -> stringResource(AppR.string.settings_updates_tap)
                    result is UpdateCheckResult.UpToDate -> stringResource(AppR.string.settings_updates_current)
                    available != null -> stringResource(AppR.string.settings_updates_available, available.version)
                    else -> stringResource(AppR.string.settings_updates_failed)
                },
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (available != null) {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowsSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            content()
        }
    }
}
