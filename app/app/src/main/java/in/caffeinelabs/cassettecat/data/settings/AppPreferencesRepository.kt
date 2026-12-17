package `in`.caffeinelabs.cassettecat.data.settings

import `in`.caffeinelabs.cassettecat.data.ResetSettings
import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import `in`.caffeinelabs.cassettecat.data.resetWhenDamagedTo
import `in`.caffeinelabs.cassettecat.data.backup.BackupAppPreferences
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.JsonPrimitive

private val LISTENING_STATS_ENABLED = booleanPreferencesKey("listening_stats_enabled")

// Whether listening was recorded is lost with a damaged file, so it stays off until the person turns it on again.
private val Context.appPreferencesDataStore by preferencesDataStore(
    name = ResetSettings.PREFERENCES, corruptionHandler = resetWhenDamagedTo(ResetSettings.PREFERENCES, LISTENING_STATS_ENABLED to false)
)

private val THEME_ACCENT = stringPreferencesKey("theme_accent")
private val THEME_ACCENT_CUSTOM_COLOR = longPreferencesKey("theme_accent_custom_color")
// Read only to carry over the Pure Black switch that came before the theme choice.
private val AMOLED_DARK_THEME = booleanPreferencesKey("amoled_dark_theme")
private val APP_THEME = stringPreferencesKey("app_theme")
private val MATCH_COMPUTER_LOOK = booleanPreferencesKey("match_computer_look")
// When theme or accent last changed, on this phone or by the paired computer, so the newer change wins.
private val LOOK_CHANGED_AT = longPreferencesKey("look_changed_at")
private val SYSTEM_DARK_THEME = stringPreferencesKey("system_dark_theme")
private val DEFAULT_LIBRARY_TAB = stringPreferencesKey("default_library_tab")
private val ALBUM_ART_CORNER_RADIUS = intPreferencesKey("album_art_corner_radius")
private val SHOW_REMAINING_TIME = booleanPreferencesKey("show_remaining_time")
private val HAPTIC_FEEDBACK_ENABLED = booleanPreferencesKey("haptic_feedback_enabled")

private val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
private val SKIP_SILENCE = booleanPreferencesKey("skip_silence")
private val REPLAY_GAIN_PRE_AMP_DB = intPreferencesKey("replay_gain_pre_amp_db")
private val MONO_AUDIO = booleanPreferencesKey("mono_audio")
private val AUTOPLAY_ENABLED = booleanPreferencesKey("autoplay_enabled")
private val VOLUME_LIMIT_ENABLED = booleanPreferencesKey("volume_limit_enabled")
private val MAX_VOLUME_PERCENT = intPreferencesKey("max_volume_percent")
private val ROOM_SOUND_OFFSET_MS = intPreferencesKey("room_sound_offset_ms")
const val MAX_ROOM_SOUND_OFFSET_MS = 300

private val GRID_COLUMNS = intPreferencesKey("grid_columns")
private val TRACK_ROW_DENSITY = stringPreferencesKey("track_row_density")
private val DEFAULT_SORT_METRIC = stringPreferencesKey("default_sort_metric")
private val SHOW_AUDIO_QUALITY_BADGE = booleanPreferencesKey("show_audio_quality_badge")
private val SHOW_NOW_PLAYING_BLUR = booleanPreferencesKey("show_now_playing_blur")
private val NOW_PLAYING_VISUALIZER = stringPreferencesKey("now_playing_visualizer_style")
private val EFFECTS_AUTOMATIC = booleanPreferencesKey("effects_automatic")
private val EFFECTS_LEVEL = stringPreferencesKey("effects_level")
private val LIBRARY_TAB_ORDER = stringPreferencesKey("library_tab_order")
private val HIDDEN_LIBRARY_TABS = stringPreferencesKey("hidden_library_tabs")
private val NAV_TAB_ORDER = stringPreferencesKey("nav_tab_order")
private val HIDDEN_NAV_TABS = stringPreferencesKey("hidden_nav_tabs")
private val SHOWN_OPTIONAL_NAV_TABS = stringPreferencesKey("shown_optional_nav_tabs")
private val LAST_LIBRARY_TAB = stringPreferencesKey("last_library_tab")

private val LIBRARY_SORT_DIRECTION = stringPreferencesKey("library_sort_direction")
private val LIBRARY_COLLECTION_LAYOUT = stringPreferencesKey("library_collection_layout")
private val RADIO_LAYOUT = stringPreferencesKey("radio_layout")
private val LIBRARY_SONG_FILTER = stringPreferencesKey("library_song_filter")
private val LIBRARY_SOURCE_FILTER = stringPreferencesKey("library_source_filter")
private val LIBRARY_ARTIST_SORT_ORDER = stringPreferencesKey("library_artist_sort_order")
private val LIBRARY_ARTIST_SORT_DIRECTION = stringPreferencesKey("library_artist_sort_direction")
private val LIBRARY_ALBUM_SORT_ORDER = stringPreferencesKey("library_album_sort_order")
private val LIBRARY_ALBUM_SORT_DIRECTION = stringPreferencesKey("library_album_sort_direction")
private val LIBRARY_GENRE_SORT_ORDER = stringPreferencesKey("library_genre_sort_order")
private val LIBRARY_GENRE_SORT_DIRECTION = stringPreferencesKey("library_genre_sort_direction")

private val SWIPE_UP_LYRICS_ENABLED = booleanPreferencesKey("swipe_up_lyrics_enabled")
private val SHAKE_TO_SKIP_ENABLED = booleanPreferencesKey("shake_to_skip_enabled")
private val SHAKE_SENSITIVITY = intPreferencesKey("shake_sensitivity")
private val FLIP_TO_PAUSE_ENABLED = booleanPreferencesKey("flip_to_pause_enabled")
private val PROXIMITY_WAVE_SKIP_ENABLED = booleanPreferencesKey("proximity_wave_skip_enabled")
private val MINI_PLAYER_SWIPE_TO_SKIP = booleanPreferencesKey("mini_player_swipe_to_skip")
private val NOW_PLAYING_BACKDROP_STYLE = stringPreferencesKey("now_playing_backdrop_style")
private val APP_FONT_FAMILY = stringPreferencesKey("app_font_family")

private val LYRICS_ALIGNMENT = stringPreferencesKey("lyrics_alignment")
private val LYRICS_ACTIVE_STYLE = stringPreferencesKey("lyrics_active_style")
private val LYRICS_FONT_FAMILY = stringPreferencesKey("lyrics_font_family")

private val WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
private val DEFAULT_START_SCREEN = stringPreferencesKey("default_start_screen")
private val LAST_OPENED_ROUTE = stringPreferencesKey("last_opened_route")
private val REWIND_OFFERED_YEAR = intPreferencesKey("rewind_offered_year")
private val DISCORD_INVITE_OFFERED = booleanPreferencesKey("discord_invite_offered")
private val DISCORD_INVITE_SHOWN = intPreferencesKey("discord_invite_shown")
private val DISCORD_INVITE_NEXT_AT = longPreferencesKey("discord_invite_next_at")
// Later brings the invite back a week on, twice; Join ends it.
private const val DISCORD_INVITE_TIMES = 3
private const val DISCORD_INVITE_AGAIN_MS = 7 * 24 * 60 * 60 * 1000L
private val HOME_REWIND_DISMISSED = stringPreferencesKey("home_rewind_dismissed")
private val REWIND_NOTIFIED = stringPreferencesKey("rewind_notified")
private val RESUME_QUEUE_ON_LAUNCH = booleanPreferencesKey("resume_queue_on_launch")
private val REPLAY_GAIN_ENABLED = booleanPreferencesKey("replay_gain_enabled")
private val PAUSE_ON_DISCONNECT = booleanPreferencesKey("pause_on_disconnect")
private val PAUSE_FOR_OTHER_APPS = booleanPreferencesKey("pause_for_other_apps")
private val KEEP_PLAYING_WHEN_CLOSED = booleanPreferencesKey("keep_playing_when_closed")
private val KEEP_SCREEN_ON_LYRICS = booleanPreferencesKey("keep_screen_on_lyrics")
private val LYRICS_FONT_SIZE = stringPreferencesKey("lyrics_font_size")
private val LOCAL_LRC_PRIORITY = booleanPreferencesKey("local_lrc_priority")
private val LYRICS_FOR_SEARCH = booleanPreferencesKey("lyrics_for_search")
private val LYRICS_FOR_SEARCH_ON_MOBILE_DATA = booleanPreferencesKey("lyrics_for_search_on_mobile_data")
private val STREAM_QUALITY_WIFI_KBPS = intPreferencesKey("stream_quality_wifi_kbps")
private val STREAM_QUALITY_MOBILE_KBPS = intPreferencesKey("stream_quality_mobile_kbps")
private val IGNORE_SHORT_AUDIO_CLIPS = booleanPreferencesKey("ignore_short_audio_clips")
private val SHOW_HOME_RECENTLY_PLAYED = booleanPreferencesKey("show_home_recently_played")
private val SHOW_HOME_HEAVY_ROTATION = booleanPreferencesKey("show_home_heavy_rotation")
private val SHOW_HOME_RECENTLY_ADDED = booleanPreferencesKey("show_home_recently_added")
private val SHOW_HOME_FORGOTTEN_FAVORITES = booleanPreferencesKey("show_home_forgotten_favorites")
private val SHOW_HOME_ON_THIS_DAY = booleanPreferencesKey("show_home_on_this_day")
private val HOME_SECTION_ORDER = stringPreferencesKey("home_section_order")
private val SHOW_MINI_PLAYER_PROGRESS = booleanPreferencesKey("show_mini_player_progress")
// Only read when no button list is saved, so the single button picked before the list existed stays.
private val MINI_PLAYER_ACTION = stringPreferencesKey("mini_player_action")
private val MINI_PLAYER_BUTTONS = stringPreferencesKey("mini_player_buttons")
private val PLAYER_CONTROLS_STYLE = stringPreferencesKey("player_controls_style")
private val SEEK_BAR_STYLE = stringPreferencesKey("seek_bar_style")
private val ARTWORK_ACCENT_ENABLED = booleanPreferencesKey("artwork_accent_enabled")
private val AUTO_DRIVE_MODE_BLUETOOTH = booleanPreferencesKey("auto_drive_mode_bluetooth")

private val RADIO_SORT_ORDER = stringPreferencesKey("radio_sort_order")
private val RADIO_SORT_DIRECTION = stringPreferencesKey("radio_sort_direction")
private val RADIO_SELECTED_COUNTRY = stringPreferencesKey("radio_selected_country")
private val RADIO_SELECTED_STATE = stringPreferencesKey("radio_selected_state")
private val RADIO_SELECTED_LANGUAGE = stringPreferencesKey("radio_selected_language")
private val RADIO_SELECTED_TAG = stringPreferencesKey("radio_selected_tag")
private val RADIO_DEFAULT_COUNTRY_APPLIED = booleanPreferencesKey("radio_default_country_applied")

enum class ThemeAccent(val colorValue: Long, val containerValue: Long) {
    RECORD_RED(0xFFC23B30, 0xFF3A1512),
    CASSETTE_AMBER(0xFFF59E0B, 0xFF3D2606),
    ELECTRIC_CYAN(0xFF06B6D4, 0xFF082F3B),
    NEON_EMERALD(0xFF10B981, 0xFF062E20),
    TAPE_MAGENTA(0xFFEC4899, 0xFF3B0D24),
    MONOCHROME_SILVER(0xFFC4C4C0, 0xFF262624),
    WALLPAPER(0xFFC23B30, 0xFF3A1512),
    CUSTOM(0xFFC23B30, 0xFF3A1512)
}

enum class AppTheme { SYSTEM, PURE_BLACK, DARK, LIGHT }

// A look from the paired computer; a value it sent that this phone doesn't know is left null and not changed.
data class ComputerLook(val theme: AppTheme?, val accent: ThemeAccent?, val customColor: Long?, val changedAt: Long)

/** The theme to show: System resolved to Light by day and its dark theme at night. */
fun AppPreferences.shownTheme(systemDark: Boolean): AppTheme = when {
    appTheme != AppTheme.SYSTEM -> appTheme
    systemDark -> systemDarkTheme
    else -> AppTheme.LIGHT
}

enum class DefaultLibraryTab { SONGS, ARTISTS, ALBUMS, GENRES, PLAYLISTS, FOLDERS }

enum class NavTab {
    HOME, LIBRARY, RADIO, SEARCH, STATS, SETTINGS;

    // Back always returns to Library, and Settings is needed to undo this, so neither can be hidden.
    val canHide: Boolean get() = this != LIBRARY && this != SETTINGS

    // Off until it's switched on, as a phone's bar has little room; the page is also in Settings.
    val optional: Boolean get() = this == STATS
}

enum class HomeSection { HEAVY_ROTATION, RECENTLY_PLAYED, ON_THIS_DAY, RECENTLY_ADDED, FORGOTTEN_FAVORITES }

enum class MiniPlayerAction { NEXT, PREVIOUS, FAVORITE, QUEUE, REPEAT }

@Serializable
data class MiniPlayerButton(val id: MiniPlayerAction, val shown: Boolean)

/** The saved buttons in their saved order, without unknown ids, and any button missing from the save added hidden. */
internal fun miniPlayerButtons(saved: JsonArray?, legacyAction: MiniPlayerAction): List<MiniPlayerButton> {
    val known = saved?.mapNotNull { item ->
        val button = item as? JsonObject ?: return@mapNotNull null
        val id = MiniPlayerAction.entries.firstOrNull { it.name == (button["id"] as? JsonPrimitive)?.contentOrNull }
        id?.let { MiniPlayerButton(it, (button["shown"] as? JsonPrimitive)?.booleanOrNull ?: false) }
    }?.distinctBy { it.id } ?: listOf(MiniPlayerButton(legacyAction, true))
    return known + MiniPlayerAction.entries.filter { action -> known.none { it.id == action } }.map { MiniPlayerButton(it, false) }
}

private val MINI_PLAYER_BUTTONS_SERIALIZER = ListSerializer(MiniPlayerButton.serializer())

enum class PlayerControlsStyle { CLASSIC, CLICK_WHEEL }

enum class VisualizerStyle { OFF, METER, DOTS, LINES }

enum class SeekBarStyle { FADER, LINE, WAVY, WAVEFORM }

enum class AlbumArtCornerStyle(val radiusDp: Int) {
    CURVED(16),
    SOFT(8),
    SQUARE(0)
}

enum class DefaultStartScreen(val routeName: String) {
    HOME("home"),
    LIBRARY("library"),
    LAST_OPENED("")
}

enum class LyricsFontSize(val scaleMultiplier: Float) {
    SMALL(0.85f),
    MEDIUM(1.0f),
    LARGE(1.25f)
}

enum class TrackRowDensity { DETAILED, COMPACT }

enum class DefaultSortMetric { TITLE, ARTIST, ALBUM }

enum class LyricsAlignment { CENTER, LEFT }

enum class LyricsActiveStyle { ACCENT_GLOW, CLEAN_WHITE }

enum class AppFontFamily {
    SPACE_GROTESK, IBM_PLEX_SANS, IBM_PLEX_MONO, SILKSCREEN, VT323, MONOCRAFT, SYSTEM_DEFAULT, SYSTEM_SERIF, SYSTEM_MONO
}

enum class LyricsFontFamily {
    SPACE_GROTESK, IBM_PLEX_SANS, IBM_PLEX_MONO, SILKSCREEN, VT323, MONOCRAFT, SYSTEM_DEFAULT, SYSTEM_SERIF, SYSTEM_MONO
}

enum class EffectsLevel { LITE, BALANCED, FULL }

enum class NowPlayingBackdropStyle { ATMOSPHERE_BLUR, LIQUID_GRADIENT, AMBIENT_GLOW, OLED_BLACK }

data class AppPreferences(
    val themeAccent: ThemeAccent = ThemeAccent.RECORD_RED,
    val customAccentColor: Long = ThemeAccent.RECORD_RED.colorValue,
    val appTheme: AppTheme = AppTheme.DARK,
    // The dark theme System follows at night: the last of Midnight or Dark picked.
    val systemDarkTheme: AppTheme = AppTheme.DARK,
    val matchComputerLook: Boolean = false,
    val lookChangedAt: Long = 0L,
    val defaultLibraryTab: DefaultLibraryTab = DefaultLibraryTab.SONGS,
    val albumArtCornerRadiusDp: Int = 16,
    val showRemainingTime: Boolean = false,
    val hapticFeedbackEnabled: Boolean = true,
    val crossfadeSeconds: Int = 0,
    val skipSilence: Boolean = false,
    val replayGainPreAmpDb: Int = 0,
    val monoAudio: Boolean = false,
    val autoplayEnabled: Boolean = false,
    val volumeLimitEnabled: Boolean = false,
    val maxVolumePercent: Int = 80,
    // Depends on this phone and its headphones, so it stays out of backups.
    val roomSoundOffsetMs: Int = 0,
    val gridColumnCount: Int = 2,
    val trackRowDensity: TrackRowDensity = TrackRowDensity.DETAILED,
    val defaultSortMetric: DefaultSortMetric = DefaultSortMetric.TITLE,
    val showAudioQualityBadge: Boolean = true,
    val showNowPlayingBlur: Boolean = true,
    val nowPlayingVisualizer: VisualizerStyle = VisualizerStyle.OFF,
    val effectsAutomatic: Boolean = true,
    val effectsLevel: EffectsLevel = EffectsLevel.FULL,
    val libraryTabOrder: List<DefaultLibraryTab> = DefaultLibraryTab.entries,
    val hiddenLibraryTabs: Set<DefaultLibraryTab> = emptySet(),
    val navTabOrder: List<NavTab> = NavTab.entries,
    val hiddenNavTabs: Set<NavTab> = NavTab.entries.filterTo(mutableSetOf()) { it.optional },
    val lastLibraryTab: DefaultLibraryTab? = null,
    val librarySortDirection: String = "ASCENDING",
    val libraryCollectionLayout: String = "GRID",
    val radioLayout: String = "GRID",
    val librarySongFilter: String = "ALL",
    val librarySourceFilter: String = "ALL",
    val libraryArtistSortOrder: String = "NAME",
    val libraryArtistSortDirection: String = "ASCENDING",
    val libraryAlbumSortOrder: String = "ALBUM",
    val libraryAlbumSortDirection: String = "ASCENDING",
    val libraryGenreSortOrder: String = "NAME",
    val libraryGenreSortDirection: String = "ASCENDING",
    val swipeUpLyricsEnabled: Boolean = true,
    val shakeToSkipEnabled: Boolean = false,
    val shakeSensitivity: Int = 2,
    val flipToPauseEnabled: Boolean = false,
    val proximityWaveSkipEnabled: Boolean = false,
    val miniPlayerSwipeToSkip: Boolean = true,
    val nowPlayingBackdropStyle: NowPlayingBackdropStyle = NowPlayingBackdropStyle.OLED_BLACK,
    val appFontFamily: AppFontFamily = AppFontFamily.SPACE_GROTESK,
    val lyricsAlignment: LyricsAlignment = LyricsAlignment.CENTER,
    val lyricsActiveStyle: LyricsActiveStyle = LyricsActiveStyle.ACCENT_GLOW,
    val lyricsFontFamily: LyricsFontFamily = LyricsFontFamily.SPACE_GROTESK,
    val wifiOnlyDownloads: Boolean = false,
    val listeningStatsEnabled: Boolean = true,
    val defaultStartScreen: DefaultStartScreen = DefaultStartScreen.HOME,
    val lastOpenedRoute: String = "home",
    val resumeQueueOnLaunch: Boolean = true,
    val replayGainEnabled: Boolean = true,
    val pauseOnHeadphoneDisconnect: Boolean = true,
    val pauseForOtherApps: Boolean = true,
    val keepPlayingWhenClosed: Boolean = false,
    val keepScreenOnLyrics: Boolean = false,
    val lyricsFontSize: LyricsFontSize = LyricsFontSize.MEDIUM,
    val localLrcPriority: Boolean = true,
    val lyricsForSearch: Boolean = false,
    val lyricsForSearchOnMobileData: Boolean = false,
    val streamQualityWifiKbps: Int = 0,
    val streamQualityMobileKbps: Int = 0,
    val ignoreShortAudioClips: Boolean = false,
    val showHomeRecentlyPlayed: Boolean = true,
    val showHomeHeavyRotation: Boolean = true,
    val showHomeRecentlyAdded: Boolean = true,
    val showHomeForgottenFavorites: Boolean = true,
    val showHomeOnThisDay: Boolean = true,
    val homeSectionOrder: List<HomeSection> = HomeSection.entries,
    val showMiniPlayerProgress: Boolean = true,
    val miniPlayerButtons: List<MiniPlayerButton> = miniPlayerButtons(null, MiniPlayerAction.NEXT),
    val playerControlsStyle: PlayerControlsStyle = PlayerControlsStyle.CLASSIC,
    val seekBarStyle: SeekBarStyle = SeekBarStyle.FADER,
    val artworkAccentEnabled: Boolean = false,
    val autoDriveModeBluetooth: Boolean = false,
    val radioSortOrder: String = "POPULARITY",
    val radioSortDirection: String = "DESCENDING",
    val radioSelectedCountry: String = "",
    val radioSelectedState: String = "",
    val radioSelectedLanguage: String = "",
    val radioSelectedTag: String = "",
    val radioDefaultCountryApplied: Boolean = false
) {
    /** How far playback's volume is scaled down by the Volume Limit: the limit squared, as loudness rises with it. */
    val volumeLimit: Float get() = if (volumeLimitEnabled) (maxVolumePercent / 100f).let { it * it } else 1f
}

// Android 12 and later derive accent colours from the wallpaper; earlier versions don't offer this accent.
fun wallpaperAccentColor(context: Context): Long? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getColor(android.R.color.system_accent1_200).toLong() and 0xFFFFFFFFL
    } else {
        null
    }

fun AppPreferences.accentColor(wallpaperAccent: Long?): Long = when (themeAccent) {
    ThemeAccent.CUSTOM -> customAccentColor
    ThemeAccent.WALLPAPER -> wallpaperAccent ?: ThemeAccent.RECORD_RED.colorValue
    else -> themeAccent.colorValue
}

class AppPreferencesRepository(private val context: Context) {
    val preferences: Flow<AppPreferences> = context.appPreferencesDataStore.data.map { prefs ->
        AppPreferences(
            themeAccent = try {
                ThemeAccent.valueOf(prefs[THEME_ACCENT] ?: ThemeAccent.RECORD_RED.name)
            } catch (_: Exception) {
                ThemeAccent.RECORD_RED
            },
            customAccentColor = prefs[THEME_ACCENT_CUSTOM_COLOR] ?: ThemeAccent.RECORD_RED.colorValue,
            appTheme = prefs[APP_THEME]?.let { runCatching { AppTheme.valueOf(it) }.getOrNull() }
                ?: if (prefs[AMOLED_DARK_THEME] == true) AppTheme.PURE_BLACK else AppTheme.DARK,
            systemDarkTheme = systemDarkTheme(prefs),
            matchComputerLook = prefs[MATCH_COMPUTER_LOOK] ?: false,
            lookChangedAt = prefs[LOOK_CHANGED_AT] ?: 0L,
            defaultLibraryTab = try {
                DefaultLibraryTab.valueOf(prefs[DEFAULT_LIBRARY_TAB] ?: DefaultLibraryTab.SONGS.name)
            } catch (_: Exception) {
                DefaultLibraryTab.SONGS
            },
            albumArtCornerRadiusDp = prefs[ALBUM_ART_CORNER_RADIUS] ?: 16,
            showRemainingTime = prefs[SHOW_REMAINING_TIME] ?: false,
            hapticFeedbackEnabled = prefs[HAPTIC_FEEDBACK_ENABLED] ?: true,
            crossfadeSeconds = prefs[CROSSFADE_SECONDS] ?: 0,
            skipSilence = prefs[SKIP_SILENCE] ?: false,
            replayGainPreAmpDb = prefs[REPLAY_GAIN_PRE_AMP_DB] ?: 0,
            monoAudio = prefs[MONO_AUDIO] ?: false,
            autoplayEnabled = prefs[AUTOPLAY_ENABLED] ?: false,
            volumeLimitEnabled = prefs[VOLUME_LIMIT_ENABLED] ?: false,
            maxVolumePercent = (prefs[MAX_VOLUME_PERCENT] ?: 80).coerceIn(10, 100),
            roomSoundOffsetMs = prefs[ROOM_SOUND_OFFSET_MS] ?: 0,
            gridColumnCount = (prefs[GRID_COLUMNS] ?: 2).coerceIn(2, 4),
            trackRowDensity = try {
                TrackRowDensity.valueOf(prefs[TRACK_ROW_DENSITY] ?: TrackRowDensity.DETAILED.name)
            } catch (_: Exception) {
                TrackRowDensity.DETAILED
            },
            defaultSortMetric = try {
                DefaultSortMetric.valueOf(prefs[DEFAULT_SORT_METRIC] ?: DefaultSortMetric.TITLE.name)
            } catch (_: Exception) {
                DefaultSortMetric.TITLE
            },
            showAudioQualityBadge = prefs[SHOW_AUDIO_QUALITY_BADGE] ?: true,
            showNowPlayingBlur = prefs[SHOW_NOW_PLAYING_BLUR] ?: true,
            nowPlayingVisualizer = enumValueOrDefault(prefs[NOW_PLAYING_VISUALIZER], VisualizerStyle.OFF),
            effectsAutomatic = prefs[EFFECTS_AUTOMATIC] ?: true,
            effectsLevel = enumValueOrDefault(prefs[EFFECTS_LEVEL], EffectsLevel.FULL),
            libraryTabOrder = orderedEnumValues(prefs[LIBRARY_TAB_ORDER], DefaultLibraryTab.entries),
            hiddenLibraryTabs = safeHiddenEnumValues(prefs[HIDDEN_LIBRARY_TABS], DefaultLibraryTab.entries),
            navTabOrder = orderedEnumValues(prefs[NAV_TAB_ORDER], NavTab.entries),
            hiddenNavTabs = hiddenNavTabs(prefs[HIDDEN_NAV_TABS], prefs[SHOWN_OPTIONAL_NAV_TABS]),
            lastLibraryTab = prefs[LAST_LIBRARY_TAB]?.let { runCatching { DefaultLibraryTab.valueOf(it) }.getOrNull() },
            librarySortDirection = prefs[LIBRARY_SORT_DIRECTION] ?: "ASCENDING",
            libraryCollectionLayout = prefs[LIBRARY_COLLECTION_LAYOUT] ?: "GRID",
            radioLayout = prefs[RADIO_LAYOUT] ?: "GRID",
            librarySongFilter = prefs[LIBRARY_SONG_FILTER] ?: "ALL",
            librarySourceFilter = prefs[LIBRARY_SOURCE_FILTER] ?: "ALL",
            libraryArtistSortOrder = prefs[LIBRARY_ARTIST_SORT_ORDER] ?: "NAME",
            libraryArtistSortDirection = prefs[LIBRARY_ARTIST_SORT_DIRECTION] ?: "ASCENDING",
            libraryAlbumSortOrder = prefs[LIBRARY_ALBUM_SORT_ORDER] ?: "ALBUM",
            libraryAlbumSortDirection = prefs[LIBRARY_ALBUM_SORT_DIRECTION] ?: "ASCENDING",
            libraryGenreSortOrder = prefs[LIBRARY_GENRE_SORT_ORDER] ?: "NAME",
            libraryGenreSortDirection = prefs[LIBRARY_GENRE_SORT_DIRECTION] ?: "ASCENDING",
            swipeUpLyricsEnabled = prefs[SWIPE_UP_LYRICS_ENABLED] ?: true,
            shakeToSkipEnabled = prefs[SHAKE_TO_SKIP_ENABLED] ?: false,
            shakeSensitivity = prefs[SHAKE_SENSITIVITY] ?: 2,
            flipToPauseEnabled = prefs[FLIP_TO_PAUSE_ENABLED] ?: false,
            proximityWaveSkipEnabled = prefs[PROXIMITY_WAVE_SKIP_ENABLED] ?: false,
            miniPlayerSwipeToSkip = prefs[MINI_PLAYER_SWIPE_TO_SKIP] ?: true,
            nowPlayingBackdropStyle = enumValueOrDefault(prefs[NOW_PLAYING_BACKDROP_STYLE], NowPlayingBackdropStyle.OLED_BLACK),
            appFontFamily = enumValueOrDefault(prefs[APP_FONT_FAMILY], AppFontFamily.SPACE_GROTESK),
            lyricsAlignment = try {
                LyricsAlignment.valueOf(prefs[LYRICS_ALIGNMENT] ?: LyricsAlignment.CENTER.name)
            } catch (_: Exception) {
                LyricsAlignment.CENTER
            },
            lyricsActiveStyle = try {
                LyricsActiveStyle.valueOf(prefs[LYRICS_ACTIVE_STYLE] ?: LyricsActiveStyle.ACCENT_GLOW.name)
            } catch (_: Exception) {
                LyricsActiveStyle.ACCENT_GLOW
            },
            lyricsFontFamily = enumValueOrDefault(prefs[LYRICS_FONT_FAMILY], LyricsFontFamily.SPACE_GROTESK),
            wifiOnlyDownloads = prefs[WIFI_ONLY_DOWNLOADS] ?: false,
            listeningStatsEnabled = prefs[LISTENING_STATS_ENABLED] ?: true,
            defaultStartScreen = try {
                DefaultStartScreen.valueOf(prefs[DEFAULT_START_SCREEN] ?: DefaultStartScreen.HOME.name)
            } catch (_: Exception) {
                DefaultStartScreen.HOME
            },
            lastOpenedRoute = prefs[LAST_OPENED_ROUTE] ?: "home",
            resumeQueueOnLaunch = prefs[RESUME_QUEUE_ON_LAUNCH] ?: true,
            replayGainEnabled = prefs[REPLAY_GAIN_ENABLED] ?: true,
            pauseOnHeadphoneDisconnect = prefs[PAUSE_ON_DISCONNECT] ?: true,
            pauseForOtherApps = prefs[PAUSE_FOR_OTHER_APPS] ?: true,
            keepPlayingWhenClosed = prefs[KEEP_PLAYING_WHEN_CLOSED] ?: false,
            autoDriveModeBluetooth = prefs[AUTO_DRIVE_MODE_BLUETOOTH] ?: false,
            keepScreenOnLyrics = prefs[KEEP_SCREEN_ON_LYRICS] ?: false,
            lyricsFontSize = try {
                LyricsFontSize.valueOf(prefs[LYRICS_FONT_SIZE] ?: LyricsFontSize.MEDIUM.name)
            } catch (_: Exception) {
                LyricsFontSize.MEDIUM
            },
            localLrcPriority = prefs[LOCAL_LRC_PRIORITY] ?: true,
            lyricsForSearch = prefs[LYRICS_FOR_SEARCH] ?: false,
            lyricsForSearchOnMobileData = prefs[LYRICS_FOR_SEARCH_ON_MOBILE_DATA] ?: false,
            streamQualityWifiKbps = prefs[STREAM_QUALITY_WIFI_KBPS] ?: 0,
            streamQualityMobileKbps = prefs[STREAM_QUALITY_MOBILE_KBPS] ?: 0,
            ignoreShortAudioClips = prefs[IGNORE_SHORT_AUDIO_CLIPS] ?: false,
            showHomeRecentlyPlayed = prefs[SHOW_HOME_RECENTLY_PLAYED] ?: true,
            showHomeHeavyRotation = prefs[SHOW_HOME_HEAVY_ROTATION] ?: true,
            showHomeRecentlyAdded = prefs[SHOW_HOME_RECENTLY_ADDED] ?: true,
            showHomeForgottenFavorites = prefs[SHOW_HOME_FORGOTTEN_FAVORITES] ?: true,
            showHomeOnThisDay = prefs[SHOW_HOME_ON_THIS_DAY] ?: true,
            homeSectionOrder = orderedEnumValues(prefs[HOME_SECTION_ORDER], HomeSection.entries),
            showMiniPlayerProgress = prefs[SHOW_MINI_PLAYER_PROGRESS] ?: true,
            miniPlayerButtons = prefs.miniPlayerButtons(),
            playerControlsStyle = enumValueOrDefault(prefs[PLAYER_CONTROLS_STYLE], PlayerControlsStyle.CLASSIC),
            seekBarStyle = enumValueOrDefault(prefs[SEEK_BAR_STYLE], SeekBarStyle.FADER),
            artworkAccentEnabled = prefs[ARTWORK_ACCENT_ENABLED] ?: false,
            radioSortOrder = prefs[RADIO_SORT_ORDER] ?: "POPULARITY",
            radioSortDirection = prefs[RADIO_SORT_DIRECTION] ?: "DESCENDING",
            radioSelectedCountry = prefs[RADIO_SELECTED_COUNTRY] ?: "",
            radioSelectedState = prefs[RADIO_SELECTED_STATE] ?: "",
            radioSelectedLanguage = prefs[RADIO_SELECTED_LANGUAGE] ?: "",
            radioSelectedTag = prefs[RADIO_SELECTED_TAG] ?: "",
            radioDefaultCountryApplied = prefs[RADIO_DEFAULT_COUNTRY_APPLIED] ?: false
        )
    }

    suspend fun setThemeAccent(accent: ThemeAccent) {
        context.appPreferencesDataStore.edit {
            it[THEME_ACCENT] = accent.name
            it[LOOK_CHANGED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setCustomAccentColorAndAccent(colorValue: Long) {
        context.appPreferencesDataStore.edit {
            it[THEME_ACCENT_CUSTOM_COLOR] = colorValue
            it[THEME_ACCENT] = ThemeAccent.CUSTOM.name
            it[LOOK_CHANGED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setMatchComputerLook(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[MATCH_COMPUTER_LOOK] = enabled }
    }

    // Takes the computer's look unless this phone's was changed since; it keeps the computer's time, so it isn't
    // sent back as a new change.
    suspend fun applyComputerLook(look: ComputerLook) {
        context.appPreferencesDataStore.edit {
            // Matching may have been turned off while the computer was being asked.
            if (it[MATCH_COMPUTER_LOOK] != true || (it[LOOK_CHANGED_AT] ?: 0L) >= look.changedAt) return@edit
            look.theme?.let { theme -> it.putAppTheme(theme) }
            look.accent?.let { accent -> it[THEME_ACCENT] = accent.name }
            look.customColor?.let { color -> it[THEME_ACCENT_CUSTOM_COLOR] = color }
            it[LOOK_CHANGED_AT] = look.changedAt
        }
    }

    // Before System existed, the dark theme in use is the one to keep for night.
    private fun systemDarkTheme(prefs: Preferences): AppTheme {
        val saved = prefs[SYSTEM_DARK_THEME]
            ?: prefs[APP_THEME]?.takeIf { it != AppTheme.SYSTEM.name }
            ?: if (prefs[AMOLED_DARK_THEME] == true) AppTheme.PURE_BLACK.name else null
        return if (saved == AppTheme.PURE_BLACK.name) AppTheme.PURE_BLACK else AppTheme.DARK
    }

    suspend fun setAppTheme(theme: AppTheme) {
        context.appPreferencesDataStore.edit {
            it.putAppTheme(theme)
            it[LOOK_CHANGED_AT] = System.currentTimeMillis()
        }
    }

    private fun MutablePreferences.putAppTheme(theme: AppTheme) {
        if (this[SYSTEM_DARK_THEME] == null) this[SYSTEM_DARK_THEME] = systemDarkTheme(this).name
        this[APP_THEME] = theme.name
        if (theme == AppTheme.PURE_BLACK || theme == AppTheme.DARK) this[SYSTEM_DARK_THEME] = theme.name
    }

    suspend fun setDefaultLibraryTab(tab: DefaultLibraryTab) {
        context.appPreferencesDataStore.edit { it[DEFAULT_LIBRARY_TAB] = tab.name }
    }

    suspend fun setAlbumArtCornerRadiusDp(radius: Int) {
        context.appPreferencesDataStore.edit { it[ALBUM_ART_CORNER_RADIUS] = radius }
    }

    suspend fun setShowRemainingTime(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SHOW_REMAINING_TIME] = enabled }
    }

    suspend fun setHapticFeedbackEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[HAPTIC_FEEDBACK_ENABLED] = enabled }
    }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        context.appPreferencesDataStore.edit { it[CROSSFADE_SECONDS] = seconds }
    }

    suspend fun setSkipSilence(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SKIP_SILENCE] = enabled }
    }

    suspend fun setReplayGainPreAmpDb(db: Int) {
        context.appPreferencesDataStore.edit { it[REPLAY_GAIN_PRE_AMP_DB] = db }
    }

    suspend fun setMonoAudio(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[MONO_AUDIO] = enabled }
    }

    suspend fun setAutoplayEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[AUTOPLAY_ENABLED] = enabled }
    }

    suspend fun setVolumeLimitEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[VOLUME_LIMIT_ENABLED] = enabled }
    }

    suspend fun setRoomSoundOffsetMs(offsetMs: Int) {
        context.appPreferencesDataStore.edit {
            it[ROOM_SOUND_OFFSET_MS] = offsetMs.coerceIn(-MAX_ROOM_SOUND_OFFSET_MS, MAX_ROOM_SOUND_OFFSET_MS)
        }
    }

    suspend fun setMaxVolumePercent(percent: Int) {
        context.appPreferencesDataStore.edit { it[MAX_VOLUME_PERCENT] = percent.coerceIn(10, 100) }
    }

    suspend fun setGridColumnCount(columns: Int) {
        context.appPreferencesDataStore.edit { it[GRID_COLUMNS] = columns }
    }

    suspend fun setTrackRowDensity(density: TrackRowDensity) {
        context.appPreferencesDataStore.edit { it[TRACK_ROW_DENSITY] = density.name }
    }

    suspend fun setDefaultSortMetric(metric: DefaultSortMetric) {
        context.appPreferencesDataStore.edit { it[DEFAULT_SORT_METRIC] = metric.name }
    }

    suspend fun setShowAudioQualityBadge(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SHOW_AUDIO_QUALITY_BADGE] = enabled }
    }

    suspend fun setShowNowPlayingBlur(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SHOW_NOW_PLAYING_BLUR] = enabled }
    }

    suspend fun setNowPlayingVisualizer(style: VisualizerStyle) {
        context.appPreferencesDataStore.edit { it[NOW_PLAYING_VISUALIZER] = style.name }
    }

    /** A level, or null for Automatic. */
    suspend fun setEffects(level: EffectsLevel?) {
        context.appPreferencesDataStore.edit {
            it[EFFECTS_AUTOMATIC] = level == null
            if (level != null) it[EFFECTS_LEVEL] = level.name
        }
    }

    suspend fun moveNavTab(tab: NavTab, offset: Int) {
        context.appPreferencesDataStore.edit { prefs ->
            val order = orderedEnumValues(prefs[NAV_TAB_ORDER], NavTab.entries).toMutableList()
            val from = order.indexOf(tab)
            order.add((from + offset).coerceIn(order.indices), order.removeAt(from))
            prefs[NAV_TAB_ORDER] = order.joinToString(",") { it.name }
        }
    }

    suspend fun setNavTabVisible(tab: NavTab, visible: Boolean) {
        if (!tab.canHide) return
        context.appPreferencesDataStore.edit { prefs ->
            val hidden = enumValueSet(prefs[HIDDEN_NAV_TABS], NavTab.entries).toMutableSet()
            if (visible) hidden -= tab else hidden += tab
            prefs[HIDDEN_NAV_TABS] = hidden.joinToString(",") { it.name }
            if (tab.optional) {
                val shown = enumValueSet(prefs[SHOWN_OPTIONAL_NAV_TABS], NavTab.entries).toMutableSet()
                if (visible) shown += tab else shown -= tab
                prefs[SHOWN_OPTIONAL_NAV_TABS] = shown.joinToString(",") { it.name }
            }
        }
    }

    suspend fun setLibraryTabOrder(tabs: List<DefaultLibraryTab>) {
        context.appPreferencesDataStore.edit { it[LIBRARY_TAB_ORDER] = tabs.joinToString(",") { tab -> tab.name } }
    }

    suspend fun setLibraryTabVisible(tab: DefaultLibraryTab, visible: Boolean) {
        context.appPreferencesDataStore.edit { prefs ->
            val hidden = safeHiddenEnumValues(prefs[HIDDEN_LIBRARY_TABS], DefaultLibraryTab.entries).toMutableSet()
            if (visible) {
                hidden -= tab
            } else if (DefaultLibraryTab.entries.count { it !in hidden } > 1) {
                hidden += tab
            }
            prefs[HIDDEN_LIBRARY_TABS] = hidden.joinToString(",") { it.name }
            if (tab in hidden && enumValueOrDefault(prefs[DEFAULT_LIBRARY_TAB], DefaultLibraryTab.SONGS) == tab) {
                prefs[DEFAULT_LIBRARY_TAB] = orderedEnumValues(prefs[LIBRARY_TAB_ORDER], DefaultLibraryTab.entries)
                    .first { it !in hidden }
                    .name
            }
        }
    }

    suspend fun setLastLibraryTab(tab: DefaultLibraryTab) {
        context.appPreferencesDataStore.edit { it[LAST_LIBRARY_TAB] = tab.name }
    }

    suspend fun setLibrarySortDirection(direction: String) {
        context.appPreferencesDataStore.edit { it[LIBRARY_SORT_DIRECTION] = direction }
    }

    suspend fun setLibraryCollectionLayout(layout: String) {
        context.appPreferencesDataStore.edit { it[LIBRARY_COLLECTION_LAYOUT] = layout }
    }

    suspend fun setRadioLayout(layout: String) {
        context.appPreferencesDataStore.edit { it[RADIO_LAYOUT] = layout }
    }

    suspend fun setLibrarySongFilter(filter: String) {
        context.appPreferencesDataStore.edit { it[LIBRARY_SONG_FILTER] = filter }
    }

    suspend fun setLibrarySourceFilter(filter: String) {
        context.appPreferencesDataStore.edit { it[LIBRARY_SOURCE_FILTER] = filter }
    }

    suspend fun setLibraryArtistSortOrder(order: String) {
        context.appPreferencesDataStore.edit { it[LIBRARY_ARTIST_SORT_ORDER] = order }
    }

    suspend fun setLibraryArtistSortDirection(direction: String) {
        context.appPreferencesDataStore.edit { it[LIBRARY_ARTIST_SORT_DIRECTION] = direction }
    }

    suspend fun setLibraryAlbumSortOrder(order: String) {
        context.appPreferencesDataStore.edit { it[LIBRARY_ALBUM_SORT_ORDER] = order }
    }

    suspend fun setLibraryAlbumSortDirection(direction: String) {
        context.appPreferencesDataStore.edit { it[LIBRARY_ALBUM_SORT_DIRECTION] = direction }
    }

    suspend fun setLibraryGenreSortOrder(order: String) {
        context.appPreferencesDataStore.edit { it[LIBRARY_GENRE_SORT_ORDER] = order }
    }

    suspend fun setLibraryGenreSortDirection(direction: String) {
        context.appPreferencesDataStore.edit { it[LIBRARY_GENRE_SORT_DIRECTION] = direction }
    }

    suspend fun setSwipeUpLyricsEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SWIPE_UP_LYRICS_ENABLED] = enabled }
    }

    suspend fun setShakeToSkipEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SHAKE_TO_SKIP_ENABLED] = enabled }
    }

    suspend fun setShakeSensitivity(sensitivity: Int) {
        context.appPreferencesDataStore.edit { it[SHAKE_SENSITIVITY] = sensitivity.coerceIn(1, 5) }
    }

    suspend fun setFlipToPauseEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[FLIP_TO_PAUSE_ENABLED] = enabled }
    }

    suspend fun setProximityWaveSkipEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[PROXIMITY_WAVE_SKIP_ENABLED] = enabled }
    }

    suspend fun setLyricsAlignment(alignment: LyricsAlignment) {
        context.appPreferencesDataStore.edit { it[LYRICS_ALIGNMENT] = alignment.name }
    }

    suspend fun setLyricsActiveStyle(style: LyricsActiveStyle) {
        context.appPreferencesDataStore.edit { it[LYRICS_ACTIVE_STYLE] = style.name }
    }

    suspend fun setLyricsFontFamily(fontFamily: LyricsFontFamily) {
        context.appPreferencesDataStore.edit { it[LYRICS_FONT_FAMILY] = fontFamily.name }
    }

    suspend fun setAppFontFamily(fontFamily: AppFontFamily) {
        context.appPreferencesDataStore.edit { it[APP_FONT_FAMILY] = fontFamily.name }
    }

    suspend fun setWifiOnlyDownloads(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[WIFI_ONLY_DOWNLOADS] = enabled }
    }

    suspend fun setListeningStatsEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[LISTENING_STATS_ENABLED] = enabled }
    }

    suspend fun setDefaultStartScreen(screen: DefaultStartScreen) {
        context.appPreferencesDataStore.edit { it[DEFAULT_START_SCREEN] = screen.name }
    }

    suspend fun setLastOpenedRoute(route: String) {
        context.appPreferencesDataStore.edit { it[LAST_OPENED_ROUTE] = route }
    }

    /** The last year whose Rewind was offered when the app opened on New Year's Eve. */
    suspend fun rewindOfferedYear(): Int? = context.appPreferencesDataStore.data.first()[REWIND_OFFERED_YEAR]

    suspend fun setRewindOfferedYear(year: Int) {
        context.appPreferencesDataStore.edit { it[REWIND_OFFERED_YEAR] = year }
    }

    // Earlier versions showed it once and kept only that it had been, so those listeners get just one more ask.
    private fun Preferences.discordInviteShown() = this[DISCORD_INVITE_SHOWN] ?: if (this[DISCORD_INVITE_OFFERED] == true) DISCORD_INVITE_TIMES - 1 else 0

    suspend fun discordInviteDue(firstDueAt: Long, now: Long): Boolean {
        val prefs = context.appPreferencesDataStore.data.first()
        return prefs.discordInviteShown() < DISCORD_INVITE_TIMES && now >= (prefs[DISCORD_INVITE_NEXT_AT] ?: firstDueAt)
    }

    /** Saved as it's shown, so closing the app over it doesn't bring it straight back. */
    suspend fun setDiscordInviteShown(now: Long) {
        context.appPreferencesDataStore.edit {
            it[DISCORD_INVITE_SHOWN] = it.discordInviteShown() + 1
            it[DISCORD_INVITE_NEXT_AT] = now + DISCORD_INVITE_AGAIN_MS
        }
    }

    suspend fun setDiscordInviteJoined() {
        context.appPreferencesDataStore.edit { it[DISCORD_INVITE_SHOWN] = DISCORD_INVITE_TIMES }
    }

    suspend fun homeRewindDismissed(): String? = context.appPreferencesDataStore.data.first()[HOME_REWIND_DISMISSED]

    suspend fun setHomeRewindDismissed(key: String) {
        context.appPreferencesDataStore.edit { it[HOME_REWIND_DISMISSED] = key }
    }

    suspend fun rewindNotified(): String? = context.appPreferencesDataStore.data.first()[REWIND_NOTIFIED]

    suspend fun setRewindNotified(key: String) {
        context.appPreferencesDataStore.edit { it[REWIND_NOTIFIED] = key }
    }

    suspend fun setResumeQueueOnLaunch(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[RESUME_QUEUE_ON_LAUNCH] = enabled }
    }

    suspend fun setReplayGainEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[REPLAY_GAIN_ENABLED] = enabled }
    }

    suspend fun setPauseOnHeadphoneDisconnect(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[PAUSE_ON_DISCONNECT] = enabled }
    }

    suspend fun setKeepPlayingWhenClosed(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[KEEP_PLAYING_WHEN_CLOSED] = enabled }
    }

    suspend fun setPauseForOtherApps(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[PAUSE_FOR_OTHER_APPS] = enabled }
    }

    suspend fun setKeepScreenOnLyrics(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[KEEP_SCREEN_ON_LYRICS] = enabled }
    }

    suspend fun setLyricsFontSize(size: LyricsFontSize) {
        context.appPreferencesDataStore.edit { it[LYRICS_FONT_SIZE] = size.name }
    }

    suspend fun setLocalLrcPriority(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[LOCAL_LRC_PRIORITY] = enabled }
    }

    suspend fun setLyricsForSearch(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[LYRICS_FOR_SEARCH] = enabled }
    }

    suspend fun setLyricsForSearchOnMobileData(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[LYRICS_FOR_SEARCH_ON_MOBILE_DATA] = enabled }
    }

    suspend fun setStreamQualityWifiKbps(kbps: Int) {
        context.appPreferencesDataStore.edit { it[STREAM_QUALITY_WIFI_KBPS] = kbps }
    }

    suspend fun setStreamQualityMobileKbps(kbps: Int) {
        context.appPreferencesDataStore.edit { it[STREAM_QUALITY_MOBILE_KBPS] = kbps }
    }

    suspend fun setIgnoreShortAudioClips(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[IGNORE_SHORT_AUDIO_CLIPS] = enabled }
    }

    suspend fun setShowHomeRecentlyPlayed(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SHOW_HOME_RECENTLY_PLAYED] = enabled }
    }

    suspend fun setShowHomeHeavyRotation(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SHOW_HOME_HEAVY_ROTATION] = enabled }
    }

    suspend fun setShowHomeRecentlyAdded(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SHOW_HOME_RECENTLY_ADDED] = enabled }
    }

    suspend fun setShowHomeForgottenFavorites(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SHOW_HOME_FORGOTTEN_FAVORITES] = enabled }
    }

    suspend fun setShowHomeOnThisDay(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SHOW_HOME_ON_THIS_DAY] = enabled }
    }

    suspend fun setShowMiniPlayerProgress(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[SHOW_MINI_PLAYER_PROGRESS] = enabled }
    }

    suspend fun setHomeSectionOrder(sections: List<HomeSection>) {
        context.appPreferencesDataStore.edit { it[HOME_SECTION_ORDER] = sections.joinToString(",") { section -> section.name } }
    }

    // Changes the saved list rather than the one on screen, so quick changes in a row don't undo each other.
    suspend fun updateMiniPlayerButtons(change: (List<MiniPlayerButton>) -> List<MiniPlayerButton>) {
        context.appPreferencesDataStore.edit {
            it[MINI_PLAYER_BUTTONS] = sharedJson.encodeToString(MINI_PLAYER_BUTTONS_SERIALIZER, change(it.miniPlayerButtons()))
        }
    }

    private fun Preferences.miniPlayerButtons() = miniPlayerButtons(
        this[MINI_PLAYER_BUTTONS]?.let { runCatching { sharedJson.parseToJsonElement(it).jsonArray }.getOrNull() },
        enumValueOrDefault(this[MINI_PLAYER_ACTION], MiniPlayerAction.NEXT)
    )

    suspend fun setPlayerControlsStyle(style: PlayerControlsStyle) {
        context.appPreferencesDataStore.edit { it[PLAYER_CONTROLS_STYLE] = style.name }
    }

    suspend fun setSeekBarStyle(style: SeekBarStyle) {
        context.appPreferencesDataStore.edit { it[SEEK_BAR_STYLE] = style.name }
    }

    suspend fun setArtworkAccentEnabled(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[ARTWORK_ACCENT_ENABLED] = enabled }
    }

    suspend fun setRadioSortOrder(order: String) {
        context.appPreferencesDataStore.edit { it[RADIO_SORT_ORDER] = order }
    }

    suspend fun setRadioSortDirection(direction: String) {
        context.appPreferencesDataStore.edit { it[RADIO_SORT_DIRECTION] = direction }
    }

    suspend fun setRadioSelectedCountry(country: String) {
        context.appPreferencesDataStore.edit { it[RADIO_SELECTED_COUNTRY] = country }
    }

    suspend fun setRadioSelectedState(state: String) {
        context.appPreferencesDataStore.edit { it[RADIO_SELECTED_STATE] = state }
    }

    suspend fun setRadioSelectedLanguage(language: String) {
        context.appPreferencesDataStore.edit { it[RADIO_SELECTED_LANGUAGE] = language }
    }

    suspend fun setRadioSelectedTag(tag: String) {
        context.appPreferencesDataStore.edit { it[RADIO_SELECTED_TAG] = tag }
    }

    suspend fun setNowPlayingBackdropStyle(style: NowPlayingBackdropStyle) {
        context.appPreferencesDataStore.edit { it[NOW_PLAYING_BACKDROP_STYLE] = style.name }
    }

    suspend fun setMiniPlayerSwipeToSkip(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[MINI_PLAYER_SWIPE_TO_SKIP] = enabled }
    }

    suspend fun setRadioDefaultCountryApplied(applied: Boolean) {
        context.appPreferencesDataStore.edit { it[RADIO_DEFAULT_COUNTRY_APPLIED] = applied }
    }

    suspend fun setAutoDriveModeBluetooth(enabled: Boolean) {
        context.appPreferencesDataStore.edit { it[AUTO_DRIVE_MODE_BLUETOOTH] = enabled }
    }

    suspend fun exportForBackup(): BackupAppPreferences {
        val current = preferences.first()
        return BackupAppPreferences(
            themeAccent = current.themeAccent.name,
            customAccentColor = current.customAccentColor,
            appTheme = current.appTheme.name,
            amoledDarkTheme = current.appTheme == AppTheme.PURE_BLACK,
            systemDarkTheme = current.systemDarkTheme.name,
            defaultLibraryTab = current.defaultLibraryTab.name,
            albumArtCornerRadiusDp = current.albumArtCornerRadiusDp,
            showRemainingTime = current.showRemainingTime,
            hapticFeedbackEnabled = current.hapticFeedbackEnabled,
            crossfadeSeconds = current.crossfadeSeconds,
            skipSilence = current.skipSilence,
            replayGainPreAmpDb = current.replayGainPreAmpDb,
            monoAudio = current.monoAudio,
            autoplayEnabled = current.autoplayEnabled,
            volumeLimitEnabled = current.volumeLimitEnabled,
            maxVolumePercent = current.maxVolumePercent,
            gridColumnCount = current.gridColumnCount,
            trackRowDensity = current.trackRowDensity.name,
            defaultSortMetric = current.defaultSortMetric.name,
            showAudioQualityBadge = current.showAudioQualityBadge,
            showNowPlayingBlur = current.showNowPlayingBlur,
            nowPlayingVisualizer = current.nowPlayingVisualizer.name,
            effectsAutomatic = current.effectsAutomatic,
            effectsLevel = current.effectsLevel.name,
            libraryTabOrder = current.libraryTabOrder.map { it.name },
            hiddenLibraryTabs = current.hiddenLibraryTabs.map { it.name }.toSet(),
            navTabOrder = current.navTabOrder.map { it.name },
            hiddenNavTabs = current.hiddenNavTabs.map { it.name }.toSet(),
            shownOptionalNavTabs = NavTab.entries.filter { it.optional && it !in current.hiddenNavTabs }.map { it.name }.toSet(),
            librarySortDirection = current.librarySortDirection,
            libraryCollectionLayout = current.libraryCollectionLayout,
            radioLayout = current.radioLayout,
            librarySongFilter = current.librarySongFilter,
            librarySourceFilter = current.librarySourceFilter,
            libraryArtistSortOrder = current.libraryArtistSortOrder,
            libraryArtistSortDirection = current.libraryArtistSortDirection,
            libraryAlbumSortOrder = current.libraryAlbumSortOrder,
            libraryAlbumSortDirection = current.libraryAlbumSortDirection,
            libraryGenreSortOrder = current.libraryGenreSortOrder,
            libraryGenreSortDirection = current.libraryGenreSortDirection,
            swipeUpLyricsEnabled = current.swipeUpLyricsEnabled,
            shakeToSkipEnabled = current.shakeToSkipEnabled,
            shakeSensitivity = current.shakeSensitivity,
            flipToPauseEnabled = current.flipToPauseEnabled,
            proximityWaveSkipEnabled = current.proximityWaveSkipEnabled,
            miniPlayerSwipeToSkip = current.miniPlayerSwipeToSkip,
            nowPlayingBackdropStyle = current.nowPlayingBackdropStyle.name,
            appFontFamily = current.appFontFamily.name,
            lyricsAlignment = current.lyricsAlignment.name,
            lyricsActiveStyle = current.lyricsActiveStyle.name,
            lyricsFontFamily = current.lyricsFontFamily.name,
            wifiOnlyDownloads = current.wifiOnlyDownloads,
            listeningStatsEnabled = current.listeningStatsEnabled,
            defaultStartScreen = current.defaultStartScreen.name,
            lastOpenedRoute = current.lastOpenedRoute,
            resumeQueueOnLaunch = current.resumeQueueOnLaunch,
            replayGainEnabled = current.replayGainEnabled,
            pauseOnHeadphoneDisconnect = current.pauseOnHeadphoneDisconnect,
            pauseForOtherApps = current.pauseForOtherApps,
            keepPlayingWhenClosed = current.keepPlayingWhenClosed,
            keepScreenOnLyrics = current.keepScreenOnLyrics,
            lyricsFontSize = current.lyricsFontSize.name,
            localLrcPriority = current.localLrcPriority,
            lyricsForSearch = current.lyricsForSearch,
            lyricsForSearchOnMobileData = current.lyricsForSearchOnMobileData,
            streamQualityWifiKbps = current.streamQualityWifiKbps,
            streamQualityMobileKbps = current.streamQualityMobileKbps,
            ignoreShortAudioClips = current.ignoreShortAudioClips,
            showHomeRecentlyPlayed = current.showHomeRecentlyPlayed,
            showHomeHeavyRotation = current.showHomeHeavyRotation,
            showHomeRecentlyAdded = current.showHomeRecentlyAdded,
            showHomeForgottenFavorites = current.showHomeForgottenFavorites,
            showHomeOnThisDay = current.showHomeOnThisDay,
            homeSectionOrder = current.homeSectionOrder.map { it.name },
            showMiniPlayerProgress = current.showMiniPlayerProgress,
            miniPlayerAction = current.miniPlayerButtons.firstOrNull { it.shown }?.id?.name ?: MiniPlayerAction.NEXT.name,
            miniPlayerButtons = sharedJson.encodeToJsonElement(MINI_PLAYER_BUTTONS_SERIALIZER, current.miniPlayerButtons).jsonArray,
            playerControlsStyle = current.playerControlsStyle.name,
            seekBarStyle = current.seekBarStyle.name,
            artworkAccentEnabled = current.artworkAccentEnabled,
            autoDriveModeBluetooth = current.autoDriveModeBluetooth,
            radioSortOrder = current.radioSortOrder,
            radioSortDirection = current.radioSortDirection,
            radioSelectedCountry = current.radioSelectedCountry,
            radioSelectedState = current.radioSelectedState,
            radioSelectedLanguage = current.radioSelectedLanguage,
            radioSelectedTag = current.radioSelectedTag,
            radioDefaultCountryApplied = current.radioDefaultCountryApplied,
            fullScreenNowPlayingArt = false
        )
    }

    suspend fun restoreFromBackup(backup: BackupAppPreferences) {
        context.appPreferencesDataStore.edit { prefs ->
            // A restore is a change of look too, so a computer's older reply under way can't undo it.
            prefs[LOOK_CHANGED_AT] = System.currentTimeMillis()
            prefs[THEME_ACCENT] = backup.themeAccent
            prefs[THEME_ACCENT_CUSTOM_COLOR] = backup.customAccentColor
            prefs[APP_THEME] = backup.appTheme ?: if (backup.amoledDarkTheme) AppTheme.PURE_BLACK.name else AppTheme.DARK.name
            // Older backups have none, so it's worked out again from the restored theme.
            backup.systemDarkTheme?.let { prefs[SYSTEM_DARK_THEME] = it } ?: prefs.remove(SYSTEM_DARK_THEME)
            prefs[DEFAULT_LIBRARY_TAB] = backup.defaultLibraryTab
            prefs[ALBUM_ART_CORNER_RADIUS] = backup.albumArtCornerRadiusDp.coerceIn(0, AlbumArtCornerStyle.entries.maxOf { it.radiusDp })
            prefs[SHOW_REMAINING_TIME] = backup.showRemainingTime
            prefs[HAPTIC_FEEDBACK_ENABLED] = backup.hapticFeedbackEnabled
            prefs[CROSSFADE_SECONDS] = backup.crossfadeSeconds.coerceIn(0, 12)
            prefs[SKIP_SILENCE] = backup.skipSilence
            prefs[REPLAY_GAIN_PRE_AMP_DB] = backup.replayGainPreAmpDb.coerceIn(-6, 6)
            prefs[MONO_AUDIO] = backup.monoAudio
            prefs[AUTOPLAY_ENABLED] = backup.autoplayEnabled
            prefs[VOLUME_LIMIT_ENABLED] = backup.volumeLimitEnabled
            prefs[MAX_VOLUME_PERCENT] = backup.maxVolumePercent
            prefs[GRID_COLUMNS] = backup.gridColumnCount
            prefs[TRACK_ROW_DENSITY] = backup.trackRowDensity
            prefs[DEFAULT_SORT_METRIC] = backup.defaultSortMetric
            prefs[SHOW_AUDIO_QUALITY_BADGE] = backup.showAudioQualityBadge
            prefs[SHOW_NOW_PLAYING_BLUR] = backup.showNowPlayingBlur
            prefs[NOW_PLAYING_VISUALIZER] = backup.nowPlayingVisualizer
            prefs[EFFECTS_AUTOMATIC] = backup.effectsAutomatic
            prefs[EFFECTS_LEVEL] = backup.effectsLevel
            if (backup.libraryTabOrder.isNotEmpty()) {
                prefs[LIBRARY_TAB_ORDER] = backup.libraryTabOrder.joinToString(",")
            }
            prefs[HIDDEN_LIBRARY_TABS] = backup.hiddenLibraryTabs.joinToString(",")
            if (backup.navTabOrder.isNotEmpty()) {
                prefs[NAV_TAB_ORDER] = backup.navTabOrder.joinToString(",")
            }
            backup.hiddenNavTabs?.let { prefs[HIDDEN_NAV_TABS] = it.joinToString(",") }
            backup.shownOptionalNavTabs?.let { prefs[SHOWN_OPTIONAL_NAV_TABS] = it.joinToString(",") }
            prefs[LIBRARY_SORT_DIRECTION] = backup.librarySortDirection
            prefs[LIBRARY_COLLECTION_LAYOUT] = backup.libraryCollectionLayout
            prefs[RADIO_LAYOUT] = backup.radioLayout
            prefs[LIBRARY_SONG_FILTER] = backup.librarySongFilter
            prefs[LIBRARY_SOURCE_FILTER] = backup.librarySourceFilter
            prefs[LIBRARY_ARTIST_SORT_ORDER] = backup.libraryArtistSortOrder
            prefs[LIBRARY_ARTIST_SORT_DIRECTION] = backup.libraryArtistSortDirection
            prefs[LIBRARY_ALBUM_SORT_ORDER] = backup.libraryAlbumSortOrder
            prefs[LIBRARY_ALBUM_SORT_DIRECTION] = backup.libraryAlbumSortDirection
            prefs[LIBRARY_GENRE_SORT_ORDER] = backup.libraryGenreSortOrder
            prefs[LIBRARY_GENRE_SORT_DIRECTION] = backup.libraryGenreSortDirection
            prefs[SWIPE_UP_LYRICS_ENABLED] = backup.swipeUpLyricsEnabled
            prefs[SHAKE_TO_SKIP_ENABLED] = backup.shakeToSkipEnabled
            prefs[SHAKE_SENSITIVITY] = backup.shakeSensitivity.coerceIn(1, 5)
            prefs[FLIP_TO_PAUSE_ENABLED] = backup.flipToPauseEnabled
            prefs[PROXIMITY_WAVE_SKIP_ENABLED] = backup.proximityWaveSkipEnabled
            prefs[MINI_PLAYER_SWIPE_TO_SKIP] = backup.miniPlayerSwipeToSkip
            prefs[NOW_PLAYING_BACKDROP_STYLE] = backup.nowPlayingBackdropStyle
            prefs[APP_FONT_FAMILY] = backup.appFontFamily
            prefs[LYRICS_ALIGNMENT] = backup.lyricsAlignment
            prefs[LYRICS_ACTIVE_STYLE] = backup.lyricsActiveStyle
            prefs[LYRICS_FONT_FAMILY] = backup.lyricsFontFamily
            prefs[WIFI_ONLY_DOWNLOADS] = backup.wifiOnlyDownloads
            prefs[LISTENING_STATS_ENABLED] = backup.listeningStatsEnabled
            prefs[DEFAULT_START_SCREEN] = backup.defaultStartScreen
            prefs[LAST_OPENED_ROUTE] = backup.lastOpenedRoute
            prefs[RESUME_QUEUE_ON_LAUNCH] = backup.resumeQueueOnLaunch
            prefs[REPLAY_GAIN_ENABLED] = backup.replayGainEnabled
            prefs[PAUSE_ON_DISCONNECT] = backup.pauseOnHeadphoneDisconnect
            prefs[PAUSE_FOR_OTHER_APPS] = backup.pauseForOtherApps
            prefs[KEEP_PLAYING_WHEN_CLOSED] = backup.keepPlayingWhenClosed
            prefs[KEEP_SCREEN_ON_LYRICS] = backup.keepScreenOnLyrics
            prefs[LYRICS_FONT_SIZE] = backup.lyricsFontSize
            prefs[LOCAL_LRC_PRIORITY] = backup.localLrcPriority
            prefs[LYRICS_FOR_SEARCH] = backup.lyricsForSearch
            prefs[LYRICS_FOR_SEARCH_ON_MOBILE_DATA] = backup.lyricsForSearchOnMobileData
            prefs[STREAM_QUALITY_WIFI_KBPS] = backup.streamQualityWifiKbps
            prefs[STREAM_QUALITY_MOBILE_KBPS] = backup.streamQualityMobileKbps
            prefs[IGNORE_SHORT_AUDIO_CLIPS] = backup.ignoreShortAudioClips
            prefs[SHOW_HOME_RECENTLY_PLAYED] = backup.showHomeRecentlyPlayed
            prefs[SHOW_HOME_HEAVY_ROTATION] = backup.showHomeHeavyRotation
            prefs[SHOW_HOME_RECENTLY_ADDED] = backup.showHomeRecentlyAdded
            prefs[SHOW_HOME_FORGOTTEN_FAVORITES] = backup.showHomeForgottenFavorites
            prefs[SHOW_HOME_ON_THIS_DAY] = backup.showHomeOnThisDay
            if (backup.homeSectionOrder.isNotEmpty()) {
                prefs[HOME_SECTION_ORDER] = backup.homeSectionOrder.joinToString(",")
            }
            prefs[SHOW_MINI_PLAYER_PROGRESS] = backup.showMiniPlayerProgress
            prefs[MINI_PLAYER_ACTION] = backup.miniPlayerAction
            if (backup.miniPlayerButtons != null) prefs[MINI_PLAYER_BUTTONS] = backup.miniPlayerButtons.toString()
            else prefs.remove(MINI_PLAYER_BUTTONS)
            prefs[PLAYER_CONTROLS_STYLE] = backup.playerControlsStyle
            prefs[SEEK_BAR_STYLE] = backup.seekBarStyle
            prefs[ARTWORK_ACCENT_ENABLED] = backup.artworkAccentEnabled
            prefs[AUTO_DRIVE_MODE_BLUETOOTH] = backup.autoDriveModeBluetooth
            prefs[RADIO_SORT_ORDER] = backup.radioSortOrder
            prefs[RADIO_SORT_DIRECTION] = backup.radioSortDirection
            prefs[RADIO_SELECTED_COUNTRY] = backup.radioSelectedCountry
            prefs[RADIO_SELECTED_STATE] = backup.radioSelectedState
            prefs[RADIO_SELECTED_LANGUAGE] = backup.radioSelectedLanguage
            prefs[RADIO_SELECTED_TAG] = backup.radioSelectedTag
            prefs[RADIO_DEFAULT_COUNTRY_APPLIED] = backup.radioDefaultCountryApplied
        }
    }
}

internal fun <T : Enum<T>> orderedEnumValues(raw: String?, entries: List<T>): List<T> {
    val byName = entries.associateBy { it.name }
    val order = raw.orEmpty().split(',').mapNotNull(byName::get).distinct().toMutableList()
    // One missing from the save, such as a section added since, goes after the one it follows in the app's own order.
    entries.forEachIndexed { i, entry ->
        if (entry !in order) order.add(if (i == 0) 0 else order.indexOf(entries[i - 1]) + 1, entry)
    }
    return order
}

private fun hiddenNavTabs(hiddenRaw: String?, shownOptionalRaw: String?): Set<NavTab> {
    val shownOptional = enumValueSet(shownOptionalRaw, NavTab.entries)
    return enumValueSet(hiddenRaw, NavTab.entries).filterTo(mutableSetOf()) { it.canHide } +
        NavTab.entries.filter { it.optional && it !in shownOptional }
}

private fun <T : Enum<T>> enumValueSet(raw: String?, entries: List<T>): Set<T> {
    val byName = entries.associateBy { it.name }
    return raw.orEmpty().split(',').mapNotNull(byName::get).toSet()
}

private fun <T : Enum<T>> safeHiddenEnumValues(raw: String?, entries: List<T>): Set<T> =
    enumValueSet(raw, entries).let { if (it.size == entries.size) it - entries.first() else it }

private inline fun <reified T : Enum<T>> enumValueOrDefault(raw: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == raw } ?: default
