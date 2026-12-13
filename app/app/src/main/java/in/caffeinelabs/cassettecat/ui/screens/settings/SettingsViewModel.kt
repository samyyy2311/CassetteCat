package `in`.caffeinelabs.cassettecat.ui.screens.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.caffeinelabs.cassettecat.BuildConfig
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteState
import `in`.caffeinelabs.cassettecat.data.download.DownloadSettingsRepository
import `in`.caffeinelabs.cassettecat.data.download.SongDownloadRepository
import `in`.caffeinelabs.cassettecat.data.library.FolderFilterConfig
import `in`.caffeinelabs.cassettecat.data.library.LibraryFolderRepository
import `in`.caffeinelabs.cassettecat.data.settings.EffectsLevel
import `in`.caffeinelabs.cassettecat.data.settings.AppFontFamily
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferences
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.DefaultLibraryTab
import `in`.caffeinelabs.cassettecat.data.settings.NavTab
import `in`.caffeinelabs.cassettecat.data.settings.DefaultSortMetric
import `in`.caffeinelabs.cassettecat.data.settings.DefaultStartScreen
import `in`.caffeinelabs.cassettecat.data.settings.ExternalService
import `in`.caffeinelabs.cassettecat.data.settings.HomeSection
import `in`.caffeinelabs.cassettecat.data.settings.LyricsActiveStyle
import `in`.caffeinelabs.cassettecat.data.settings.LyricsAlignment
import `in`.caffeinelabs.cassettecat.data.settings.LyricsFontFamily
import `in`.caffeinelabs.cassettecat.data.settings.LyricsFontSize
import `in`.caffeinelabs.cassettecat.data.settings.MiniPlayerAction
import `in`.caffeinelabs.cassettecat.data.settings.VisualizerStyle
import `in`.caffeinelabs.cassettecat.data.settings.NowPlayingBackdropStyle
import `in`.caffeinelabs.cassettecat.data.settings.PlayerControlsStyle
import `in`.caffeinelabs.cassettecat.data.settings.SeekBarStyle
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettings
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.settings.AppTheme
import `in`.caffeinelabs.cassettecat.data.settings.ThemeAccent
import `in`.caffeinelabs.cassettecat.data.settings.TrackRowDensity
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.update.GitHubUpdateChecker
import `in`.caffeinelabs.cassettecat.data.update.UpdateCheckResult
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val subsonic: StreamingServerConfig = StreamingServerConfig(),
    val jellyfin: StreamingServerConfig = StreamingServerConfig(),
    val services: ServiceSettings = ServiceSettings(),
    val folderFilter: FolderFilterConfig = FolderFilterConfig(),
    val preferences: AppPreferences = AppPreferences()
)

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    /** Deletes the listening record, and what's waiting to reach the computer; [onFailed] runs if it couldn't. */
    fun deleteListeningRecord(onFailed: () -> Unit) = ListeningStatsRepository(getApplication()).deleteRecord(onFailed)

    /** The paired computer, by its saved address, so one that's offline still counts as keeping its own record. */
    val pairedComputer: StateFlow<DesktopRemoteState> = DesktopRemoteRepository.getInstance(app).state

    private val serverRepository = StreamingServerRepository(app)
    private val credentialStore = CredentialStore(app)
    private val serviceSettingsRepository = ServiceSettingsRepository(app)
    private val libraryFolderRepository = LibraryFolderRepository(app)
    private val appPreferencesRepository = AppPreferencesRepository(app)
    private val downloadSettingsRepository = DownloadSettingsRepository(app)
    private val updateChecker = GitHubUpdateChecker()
    private val currentVersion = BuildConfig.VERSION_NAME

    val downloadRules = downloadSettingsRepository.rules
    val downloadPlan = SongDownloadRepository.getInstance(app).plan
    val downloads = SongDownloadRepository.getInstance(app).downloads

    val uiState: StateFlow<SettingsUiState> = combine(
        serverRepository.config(StreamingProtocol.SUBSONIC),
        serverRepository.config(StreamingProtocol.JELLYFIN),
        serviceSettingsRepository.settings,
        libraryFolderRepository.folderFilterConfig,
        appPreferencesRepository.preferences
    ) { subsonic, jellyfin, services, folderFilter, preferences ->
        SettingsUiState(subsonic, jellyfin, services, folderFilter, preferences)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState())

    private val _updateCheckResult = MutableStateFlow<UpdateCheckResult?>(null)
    val updateCheckResult: StateFlow<UpdateCheckResult?> = _updateCheckResult.asStateFlow()

    fun disconnect(protocol: StreamingProtocol) {
        viewModelScope.launch {
            serverRepository.disconnect(protocol)
            credentialStore.clear(protocol)
        }
    }

    fun setOfflineBlackoutMode(enabled: Boolean) {
        viewModelScope.launch { serviceSettingsRepository.setOfflineBlackoutMode(enabled) }
    }

    fun setServiceEnabled(service: ExternalService, enabled: Boolean) {
        viewModelScope.launch { serviceSettingsRepository.setEnabled(service, enabled) }
    }

    fun checkForUpdate() {
        viewModelScope.launch {
            if (!serviceSettingsRepository.settings.first().isEnabled(ExternalService.GITHUB_UPDATES)) {
                _updateCheckResult.value = UpdateCheckResult.UpToDate
                return@launch
            }
            _updateCheckResult.value = null
            _updateCheckResult.value = updateChecker.checkForUpdate(currentVersion)
        }
    }

    fun setDefaultStartScreen(screen: DefaultStartScreen) {
        viewModelScope.launch { appPreferencesRepository.setDefaultStartScreen(screen) }
    }

    fun setResumeQueueOnLaunch(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setResumeQueueOnLaunch(enabled) }
    }

    fun setReplayGainEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setReplayGainEnabled(enabled) }
    }

    fun setPauseOnHeadphoneDisconnect(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setPauseOnHeadphoneDisconnect(enabled) }
    }

    fun setPauseForOtherApps(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setPauseForOtherApps(enabled) }
    }

    fun setKeepScreenOnLyrics(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setKeepScreenOnLyrics(enabled) }
    }

    fun setLyricsFontSize(size: LyricsFontSize) {
        viewModelScope.launch { appPreferencesRepository.setLyricsFontSize(size) }
    }

    fun setLocalLrcPriority(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setLocalLrcPriority(enabled) }
    }

    fun setLyricsForSearch(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setLyricsForSearch(enabled) }
    }

    fun setLyricsForSearchOnMobileData(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setLyricsForSearchOnMobileData(enabled) }
    }

    fun setIgnoreShortAudioClips(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setIgnoreShortAudioClips(enabled) }
    }

    fun setShowHomeRecentlyPlayed(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setShowHomeRecentlyPlayed(enabled) }
    }

    fun setShowHomeHeavyRotation(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setShowHomeHeavyRotation(enabled) }
    }

    fun setShowHomeRecentlyAdded(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setShowHomeRecentlyAdded(enabled) }
    }

    fun setShowHomeForgottenFavorites(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setShowHomeForgottenFavorites(enabled) }
    }

    fun setShowHomeOnThisDay(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setShowHomeOnThisDay(enabled) }
    }

    fun setShowMiniPlayerProgress(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setShowMiniPlayerProgress(enabled) }
    }

    fun moveHomeSection(section: HomeSection, offset: Int) {
        val order = uiState.value.preferences.homeSectionOrder.toMutableList()
        val from = order.indexOf(section)
        val to = (from + offset).coerceIn(order.indices)
        if (from != -1 && from != to) {
            order.add(to, order.removeAt(from))
            viewModelScope.launch { appPreferencesRepository.setHomeSectionOrder(order) }
        }
    }

    fun setMiniPlayerButtonShown(id: MiniPlayerAction, shown: Boolean) {
        val buttons = uiState.value.preferences.miniPlayerButtons.map { if (it.id == id) it.copy(shown = shown) else it }
        viewModelScope.launch { appPreferencesRepository.setMiniPlayerButtons(buttons) }
    }

    fun moveMiniPlayerButton(id: MiniPlayerAction, offset: Int) {
        val buttons = uiState.value.preferences.miniPlayerButtons.toMutableList()
        val from = buttons.indexOfFirst { it.id == id }
        val to = (from + offset).coerceIn(buttons.indices)
        if (from != -1 && from != to) {
            buttons.add(to, buttons.removeAt(from))
            viewModelScope.launch { appPreferencesRepository.setMiniPlayerButtons(buttons) }
        }
    }

    fun setPlayerControlsStyle(style: PlayerControlsStyle) {
        viewModelScope.launch { appPreferencesRepository.setPlayerControlsStyle(style) }
    }

    fun setSeekBarStyle(style: SeekBarStyle) {
        viewModelScope.launch { appPreferencesRepository.setSeekBarStyle(style) }
    }

    fun setArtworkAccentEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setArtworkAccentEnabled(enabled) }
    }

    fun setMatchComputerLook(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setMatchComputerLook(enabled) }
    }

    fun setThemeAccent(accent: ThemeAccent) {
        viewModelScope.launch { appPreferencesRepository.setThemeAccent(accent) }
    }

    fun setCustomAccentColor(colorValue: Long) {
        viewModelScope.launch { appPreferencesRepository.setCustomAccentColorAndAccent(colorValue) }
    }

    fun setAppTheme(theme: AppTheme) {
        viewModelScope.launch { appPreferencesRepository.setAppTheme(theme) }
    }

    fun setDefaultLibraryTab(tab: DefaultLibraryTab) {
        viewModelScope.launch { appPreferencesRepository.setDefaultLibraryTab(tab) }
    }

    fun moveLibraryTab(tab: DefaultLibraryTab, offset: Int) {
        val order = uiState.value.preferences.libraryTabOrder.toMutableList()
        val from = order.indexOf(tab)
        val to = (from + offset).coerceIn(order.indices)
        if (from != -1 && from != to) {
            order.add(to, order.removeAt(from))
            viewModelScope.launch { appPreferencesRepository.setLibraryTabOrder(order) }
        }
    }

    fun moveNavTab(tab: NavTab, offset: Int) {
        viewModelScope.launch { appPreferencesRepository.moveNavTab(tab, offset) }
    }

    fun setNavTabVisible(tab: NavTab, visible: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setNavTabVisible(tab, visible) }
    }

    fun setLibraryTabVisible(tab: DefaultLibraryTab, visible: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setLibraryTabVisible(tab, visible) }
    }

    fun setAlbumArtCornerRadiusDp(radius: Int) {
        viewModelScope.launch { appPreferencesRepository.setAlbumArtCornerRadiusDp(radius) }
    }

    fun setShowRemainingTime(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setShowRemainingTime(enabled) }
    }

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setHapticFeedbackEnabled(enabled) }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch { appPreferencesRepository.setCrossfadeSeconds(seconds) }
    }

    fun setStreamQualityWifiKbps(kbps: Int) {
        viewModelScope.launch { appPreferencesRepository.setStreamQualityWifiKbps(kbps) }
    }

    fun setStreamQualityMobileKbps(kbps: Int) {
        viewModelScope.launch { appPreferencesRepository.setStreamQualityMobileKbps(kbps) }
    }

    fun setSkipSilence(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setSkipSilence(enabled) }
    }

    fun setReplayGainPreAmpDb(db: Int) {
        viewModelScope.launch { appPreferencesRepository.setReplayGainPreAmpDb(db) }
    }

    fun setMonoAudio(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setMonoAudio(enabled) }
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setAutoplayEnabled(enabled) }
    }

    fun setVolumeLimitEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setVolumeLimitEnabled(enabled) }
    }

    fun setMaxVolumePercent(percent: Int) {
        viewModelScope.launch { appPreferencesRepository.setMaxVolumePercent(percent) }
    }

    fun setGridColumnCount(columns: Int) {
        viewModelScope.launch { appPreferencesRepository.setGridColumnCount(columns) }
    }

    fun setTrackRowDensity(density: TrackRowDensity) {
        viewModelScope.launch { appPreferencesRepository.setTrackRowDensity(density) }
    }

    fun setDefaultSortMetric(metric: DefaultSortMetric) {
        viewModelScope.launch { appPreferencesRepository.setDefaultSortMetric(metric) }
    }

    fun setShowAudioQualityBadge(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setShowAudioQualityBadge(enabled) }
    }

    fun setEffects(level: EffectsLevel?) {
        viewModelScope.launch { appPreferencesRepository.setEffects(level) }
    }

    fun setShowNowPlayingBlur(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setShowNowPlayingBlur(enabled) }
    }

    fun setNowPlayingVisualizer(style: VisualizerStyle) {
        viewModelScope.launch { appPreferencesRepository.setNowPlayingVisualizer(style) }
    }

    fun setSwipeUpLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setSwipeUpLyricsEnabled(enabled) }
    }

    fun setShakeToSkipEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setShakeToSkipEnabled(enabled) }
    }

    fun setShakeSensitivity(sensitivity: Int) {
        viewModelScope.launch { appPreferencesRepository.setShakeSensitivity(sensitivity) }
    }

    fun setFlipToPauseEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setFlipToPauseEnabled(enabled) }
    }

    fun setProximityWaveSkipEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setProximityWaveSkipEnabled(enabled) }
    }

    fun setMiniPlayerSwipeToSkip(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setMiniPlayerSwipeToSkip(enabled) }
    }

    fun setNowPlayingBackdropStyle(style: NowPlayingBackdropStyle) {
        viewModelScope.launch { appPreferencesRepository.setNowPlayingBackdropStyle(style) }
    }

    fun setLyricsAlignment(alignment: LyricsAlignment) {
        viewModelScope.launch { appPreferencesRepository.setLyricsAlignment(alignment) }
    }

    fun setLyricsActiveStyle(style: LyricsActiveStyle) {
        viewModelScope.launch { appPreferencesRepository.setLyricsActiveStyle(style) }
    }

    fun setLyricsFontFamily(fontFamily: LyricsFontFamily) {
        viewModelScope.launch { appPreferencesRepository.setLyricsFontFamily(fontFamily) }
    }

    fun setAppFontFamily(fontFamily: AppFontFamily) {
        viewModelScope.launch { appPreferencesRepository.setAppFontFamily(fontFamily) }
    }

    fun setMaxCacheSizeMb(sizeMb: Int) {
        viewModelScope.launch { downloadSettingsRepository.setMaxCacheBytes(sizeMb * 1024L * 1024L) }
    }

    fun setAutoDownloadFavorites(enabled: Boolean) {
        viewModelScope.launch { downloadSettingsRepository.setAutoDownloadFavorites(enabled) }
    }

    fun setDownloadMostPlayed(count: Int) {
        viewModelScope.launch { downloadSettingsRepository.setMostPlayed(count) }
    }

    fun setDownloadRecentlyPlayed(count: Int) {
        viewModelScope.launch { downloadSettingsRepository.setRecentlyPlayed(count) }
    }

    fun setDownloadKbps(kbps: Int) {
        viewModelScope.launch { downloadSettingsRepository.setDownloadKbps(kbps) }
    }

    // The rules go off first, so they don't fetch the songs again.
    fun removeAllDownloads() {
        viewModelScope.launch {
            val rules = downloadSettingsRepository.rules.first()
            downloadSettingsRepository.setRules(rules.copy(liked = false, mostPlayed = 0, recentlyPlayed = 0))
            SongDownloadRepository.getInstance(getApplication()).removeAll()
        }
    }

    fun setAutoDriveModeBluetooth(enabled: Boolean) {
        viewModelScope.launch { appPreferencesRepository.setAutoDriveModeBluetooth(enabled) }
    }
}
