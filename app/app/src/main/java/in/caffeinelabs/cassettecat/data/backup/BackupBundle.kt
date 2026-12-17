package `in`.caffeinelabs.cassettecat.data.backup

import `in`.caffeinelabs.cassettecat.data.download.DownloadRules
import `in`.caffeinelabs.cassettecat.data.library.FolderFilterConfig
import `in`.caffeinelabs.cassettecat.data.library.PlaylistCoverType
import `in`.caffeinelabs.cassettecat.data.library.SmartPlaylistCriteria
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerLevels
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettings
import `in`.caffeinelabs.cassettecat.data.settings.ThemeAccent
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.data.stats.MonthlyStats
import `in`.caffeinelabs.cassettecat.data.stats.withSongIds
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlin.math.abs

@Serializable
data class BackupBundle(
    val version: Int = 2,
    // The install it was made on. Null in backups from before this was kept, which count as another install's.
    val installId: String? = null,
    val createdAt: Long,
    val serviceSettings: ServiceSettings,
    val equalizer: EqualizerLevels,
    val favoriteIds: Set<String>,
    // Null in backups made before artists could be liked.
    val likedArtists: Set<String>? = null,
    val folderFilter: FolderFilterConfig,
    val playlists: List<BackupPlaylist>,
    // keyed by YearMonth.toString(), e.g. "2026-06"
    val listeningStatsMonthly: Map<String, MonthlyStats>,
    val listeningMilestones: List<Milestone>,
    val listeningLog: List<Listen> = emptyList(),
    // keyed by StreamingProtocol.name
    val streamingServers: Map<String, StreamingServerConfig>,
    val appPreferences: BackupAppPreferences? = null,
    val downloadRules: DownloadRules? = null,
    // The phone's songs the backup names by id, as another phone gives the same songs other ids.
    val localSongs: List<BackupSong> = emptyList()
)

@Serializable
data class BackupSong(val id: String, val title: String, val artist: String, val album: String = "", val durationMs: Long = 0L)

private const val SAME_LENGTH_MS = 1_000L

/** The song here most like [song], which they all share a title and artist with: the same album, then the same length. */
internal fun List<Song>.closestTo(song: BackupSong): Song? = minWithOrNull(
    compareBy(
        { it.album != song.album },
        { song.durationMs > 0 && abs(it.durationMs - song.durationMs) > SAME_LENGTH_MS },
        { it.id != song.id },
        { abs(it.durationMs - song.durationMs) }
    )
)

/** Every local song id the backup uses. */
internal fun BackupBundle.localSongIds(): Set<String> = buildSet {
    addAll(favoriteIds)
    playlists.forEach { addAll(it.songIds) }
    listeningLog.forEach { listen -> listen.songId?.let(::add) }
    listeningStatsMonthly.values.forEach { addAll(it.songPlayCounts.keys + it.songListeningMs.keys) }
}.filterTo(mutableSetOf()) { it.startsWith("local:") }

/**
 * The backup with its local songs under the ids [library] gives them, matched by title and artist, then album and
 * length. A song that isn't there and whose id now belongs to another song gets one that matches nothing, so the other
 * song isn't liked or added in its place. Backups from before songs were described go by the titles in their listens.
 * From [anotherInstall], an id that finds no song means nothing here and could later be given to any song.
 */
internal fun BackupBundle.withSongIdsOf(library: List<Song>, anotherInstall: Boolean = false): BackupBundle {
    val byId = library.associateBy { it.id }
    val byKey = library.groupBy { songMatchKey(it.title, it.artist) }
    val listened = listeningLog.mapNotNull { listen -> listen.songId?.let { BackupSong(it, listen.title, listen.artist, listen.album) } }
    val described = (listened + localSongs).filter { it.id.startsWith("local:") }.associateBy { it.id }
    val undescribed = if (anotherInstall) (localSongIds() - described.keys).associateWith { "song:$it" } else emptyMap()
    val newIds = undescribed + described.mapNotNull { (id, song) ->
        val key = songMatchKey(song.title, song.artist)
        val found = byKey[key].orEmpty()
        val there = byId[id]
        val newId = when {
            found.isNotEmpty() -> found.closestTo(song)!!.id
            // The same file on the same phone, with its tags changed since; two songs are hardly ever as long to the millisecond.
            there != null && there.durationMs == song.durationMs -> id
            there != null || anotherInstall -> "song:$key"
            else -> id
        }
        if (newId == id) null else id to newId
    }.toMap()
    if (newIds.isEmpty()) return this
    fun new(id: String) = newIds[id] ?: id
    return copy(
        favoriteIds = favoriteIds.mapTo(mutableSetOf(), ::new),
        playlists = playlists.map { it.copy(songIds = it.songIds.map(::new)) },
        listeningLog = listeningLog.map { listen -> listen.copy(songId = listen.songId?.let(::new)) },
        listeningStatsMonthly = listeningStatsMonthly.mapValues { (_, month) -> month.withSongIds(::new) }
    )
}

/** A restore that stopped partway, with the data from before it back in place, or only some of it when not [complete]. */
internal class RestorePutBackException(cause: Throwable, val complete: Boolean = true, val downloadsGone: Boolean = false) : Exception(cause)

/** [downloadsGone] says whether downloads were removed by then, which putting back can't bring back. */
internal suspend fun applyOrPutBack(apply: suspend () -> Unit, putBack: suspend () -> Unit, downloadsGone: () -> Boolean = { false }) {
    try {
        apply()
    } catch (failure: Throwable) {
        runCatching { putBack() }.onFailure { failure.addSuppressed(it); throw RestorePutBackException(failure, complete = false) }
        throw RestorePutBackException(failure, downloadsGone = downloadsGone())
    }
}

@Serializable
data class BackupAppPreferences(
    val themeAccent: String = "RECORD_RED",
    val customAccentColor: Long = ThemeAccent.RECORD_RED.colorValue,
    // Kept so a backup still restores Pure Black on versions from before the theme choice.
    val amoledDarkTheme: Boolean = false,
    val appTheme: String? = null,
    val systemDarkTheme: String? = null,
    val defaultLibraryTab: String = "SONGS",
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
    val gridColumnCount: Int = 2,
    val trackRowDensity: String = "DETAILED",
    val defaultSortMetric: String = "TITLE",
    val showAudioQualityBadge: Boolean = true,
    val showNowPlayingBlur: Boolean = true,
    val nowPlayingVisualizer: String = "OFF",
    val effectsAutomatic: Boolean = true,
    val effectsLevel: String = "FULL",
    val libraryTabOrder: List<String> = emptyList(),
    val hiddenLibraryTabs: Set<String> = emptySet(),
    val navTabOrder: List<String> = emptyList(),
    // Null in backups made before the bottom bar could be changed; empty means every tab shows.
    val hiddenNavTabs: Set<String>? = null,
    val shownOptionalNavTabs: Set<String>? = null,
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
    val nowPlayingBackdropStyle: String = "OLED_BLACK",
    val appFontFamily: String = "SPACE_GROTESK",
    val lyricsAlignment: String = "CENTER",
    val lyricsActiveStyle: String = "ACCENT_GLOW",
    val lyricsFontFamily: String = "SPACE_GROTESK",
    val wifiOnlyDownloads: Boolean = false,
    val listeningStatsEnabled: Boolean = true,
    val defaultStartScreen: String = "HOME",
    val lastOpenedRoute: String = "home",
    val resumeQueueOnLaunch: Boolean = true,
    val replayGainEnabled: Boolean = true,
    val pauseOnHeadphoneDisconnect: Boolean = true,
    val pauseForOtherApps: Boolean = true,
    val keepPlayingWhenClosed: Boolean = false,
    val keepScreenOnLyrics: Boolean = false,
    val lyricsFontSize: String = "MEDIUM",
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
    val homeSectionOrder: List<String> = emptyList(),
    val showMiniPlayerProgress: Boolean = true,
    val miniPlayerAction: String = "NEXT",
    // Kept as plain JSON so a button this version doesn't know can't stop the backup from loading.
    val miniPlayerButtons: JsonArray? = null,
    val playerControlsStyle: String = "CLASSIC",
    val seekBarStyle: String = "FADER",
    val artworkAccentEnabled: Boolean = false,
    val autoDriveModeBluetooth: Boolean = false,
    val radioSortOrder: String = "POPULARITY",
    val radioSortDirection: String = "DESCENDING",
    val radioSelectedCountry: String = "",
    val radioSelectedState: String = "",
    val radioSelectedLanguage: String = "",
    val radioSelectedTag: String = "",
    val radioDefaultCountryApplied: Boolean = false,
    val fullScreenNowPlayingArt: Boolean = false
)

@Serializable
data class BackupPlaylist(
    val id: String,
    val name: String,
    val songIds: List<String>,
    val coverType: PlaylistCoverType,
    val coverValue: String?,
    // only set when coverType == IMAGE; base64 of the downscaled JPEG
    val coverImageBase64: String? = null,
    val isSmart: Boolean = false,
    val smartCriteria: SmartPlaylistCriteria? = null
)
