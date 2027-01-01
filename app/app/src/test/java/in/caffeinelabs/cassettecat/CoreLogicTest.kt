package `in`.caffeinelabs.cassettecat

import `in`.caffeinelabs.cassettecat.data.playback.serverRetryDelayMs
import `in`.caffeinelabs.cassettecat.data.playback.sleepFade
import `in`.caffeinelabs.cassettecat.data.playback.fromSameSource
import `in`.caffeinelabs.cassettecat.data.device.checkInDelayMs
import `in`.caffeinelabs.cassettecat.data.backup.RestorePutBackException
import `in`.caffeinelabs.cassettecat.data.backup.applyOrPutBack
import `in`.caffeinelabs.cassettecat.data.scrobble.renewedFor
import `in`.caffeinelabs.cassettecat.data.scrobble.withinPlayLimit
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.trimOldest
import `in`.caffeinelabs.cassettecat.data.streaming.withMissingNames
import `in`.caffeinelabs.cassettecat.data.playback.normalized
import java.io.SequenceInputStream
import java.io.InputStream
import `in`.caffeinelabs.cassettecat.data.stats.HistoryTooLargeException
import `in`.caffeinelabs.cassettecat.ui.screens.search.searchLibrary
import `in`.caffeinelabs.cassettecat.ui.screens.search.LibraryGroups
import androidx.datastore.preferences.core.stringPreferencesKey
import `in`.caffeinelabs.cassettecat.data.library.unusedCovers
import `in`.caffeinelabs.cassettecat.data.savedCovers
import kotlinx.coroutines.CancellationException
import `in`.caffeinelabs.cassettecat.ui.screens.library.showsPhoneSongs
import `in`.caffeinelabs.cassettecat.ui.screens.library.splitArtists
import `in`.caffeinelabs.cassettecat.data.streaming.coverId
import `in`.caffeinelabs.cassettecat.ui.screens.library.LibrarySourceFilter
import `in`.caffeinelabs.cassettecat.data.streaming.DifferentServerException
import `in`.caffeinelabs.cassettecat.data.streaming.findUntrustedCertificateCause
import `in`.caffeinelabs.cassettecat.data.streaming.UntrustedCertificateException
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.loadAlbums
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.loadEach
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.withSongs
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.retryingDropouts
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicSong
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicAlbum
import androidx.datastore.core.CorruptionException
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import kotlinx.coroutines.flow.first
import java.io.File
import androidx.datastore.preferences.core.booleanPreferencesKey
import `in`.caffeinelabs.cassettecat.data.resetWhenDamagedTo
import `in`.caffeinelabs.cassettecat.data.readable
import `in`.caffeinelabs.cassettecat.data.ResetSettings
import `in`.caffeinelabs.cassettecat.data.library.Playlist
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.library.withoutCopies
import `in`.caffeinelabs.cassettecat.data.library.withImported
import `in`.caffeinelabs.cassettecat.data.library.withRestored
import `in`.caffeinelabs.cassettecat.data.stats.ImportedPlaylist
import `in`.caffeinelabs.cassettecat.data.stats.writeListensCsv
import `in`.caffeinelabs.cassettecat.data.stats.writeListensJsonl
import `in`.caffeinelabs.cassettecat.data.playback.lyricsText
import `in`.caffeinelabs.cassettecat.data.scrobble.AudioscrobblerClient
import `in`.caffeinelabs.cassettecat.data.scrobble.ListenBrainzClient
import `in`.caffeinelabs.cassettecat.data.streaming.RemoteAlbumArtLoader
import `in`.caffeinelabs.cassettecat.data.streaming.ServerAddresses
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicApiClient
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicEnvelope
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicSignIn
import `in`.caffeinelabs.cassettecat.ui.screens.search.nameMatchRank
import `in`.caffeinelabs.cassettecat.data.streaming.StreamQuality
import `in`.caffeinelabs.cassettecat.data.streaming.completeServerUrl
import `in`.caffeinelabs.cassettecat.data.update.ReleaseSection
import `in`.caffeinelabs.cassettecat.data.update.releaseNotesFrom
import `in`.caffeinelabs.cassettecat.data.streaming.shouldClearArtworkThumbnails

import `in`.caffeinelabs.cassettecat.data.library.MusicBrainzTags
import `in`.caffeinelabs.cassettecat.data.library.TagChange
import `in`.caffeinelabs.cassettecat.data.library.TagEdits
import `in`.caffeinelabs.cassettecat.data.library.TagField
import `in`.caffeinelabs.cassettecat.data.library.applyTagEdits
import `in`.caffeinelabs.cassettecat.data.library.musicBrainzTagsFrom
import `in`.caffeinelabs.cassettecat.data.library.tagChanges
import `in`.caffeinelabs.cassettecat.data.streaming.ServerSongMatch
import `in`.caffeinelabs.cassettecat.data.streaming.isSameAccountAs
import `in`.caffeinelabs.cassettecat.data.streaming.ServerSongs
import `in`.caffeinelabs.cassettecat.data.streaming.libraryOf
import `in`.caffeinelabs.cassettecat.data.streaming.ofAccount
import `in`.caffeinelabs.cassettecat.data.streaming.saved
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.stats.withSongIds
import `in`.caffeinelabs.cassettecat.data.device.TypedCode
import `in`.caffeinelabs.cassettecat.data.device.codeCheck
import `in`.caffeinelabs.cassettecat.data.device.nonceBytes
import `in`.caffeinelabs.cassettecat.data.device.pairingNumber
import `in`.caffeinelabs.cassettecat.data.device.sha256
import `in`.caffeinelabs.cassettecat.data.device.toHex
import `in`.caffeinelabs.cassettecat.ui.playback.matchRoomTracks
import `in`.caffeinelabs.cassettecat.data.listeningroom.HostClock
import `in`.caffeinelabs.cassettecat.data.listeningroom.MAX_WRONG_ROOM_CODES
import `in`.caffeinelabs.cassettecat.data.listeningroom.RoomTrack
import `in`.caffeinelabs.cassettecat.data.listeningroom.WrongRoomCodes
import `in`.caffeinelabs.cassettecat.data.listeningroom.closingAfter
import `in`.caffeinelabs.cassettecat.data.listeningroom.readLineBounded
import `in`.caffeinelabs.cassettecat.data.listeningroom.roomAddress
import `in`.caffeinelabs.cassettecat.data.listeningroom.roomCatchUp
import `in`.caffeinelabs.cassettecat.data.listeningroom.isInvalidLocalRange
import `in`.caffeinelabs.cassettecat.data.listeningroom.skipFully
import `in`.caffeinelabs.cassettecat.data.device.DESKTOP_ADDRESS
import `in`.caffeinelabs.cassettecat.data.device.DESKTOP_CODE
import `in`.caffeinelabs.cassettecat.data.device.DESKTOP_HISTORY_SENT_TO
import `in`.caffeinelabs.cassettecat.data.device.DESKTOP_IMPORTS_FETCHED
import `in`.caffeinelabs.cassettecat.data.device.DESKTOP_TOTALS_SENT_TO
import `in`.caffeinelabs.cassettecat.data.device.DiscoveredDesktop
import `in`.caffeinelabs.cassettecat.data.settings.ComputerLook
import `in`.caffeinelabs.cassettecat.data.device.newerThan
import `in`.caffeinelabs.cassettecat.data.device.sharedLook
import `in`.caffeinelabs.cassettecat.data.device.SharedLook
import `in`.caffeinelabs.cassettecat.data.device.parseDiscoveryReply
import `in`.caffeinelabs.cassettecat.data.playback.adjustLyricsSync
import `in`.caffeinelabs.cassettecat.data.radio.radioBrowserMirrors
import `in`.caffeinelabs.cassettecat.data.playback.lrcText
import `in`.caffeinelabs.cassettecat.data.playback.parseLrc
import `in`.caffeinelabs.cassettecat.data.playback.TimedWord
import `in`.caffeinelabs.cassettecat.data.playback.updateResumePositions
import `in`.caffeinelabs.cassettecat.data.playback.resumableQueue
import `in`.caffeinelabs.cassettecat.data.scrobble.credentialToMigrate
import `in`.caffeinelabs.cassettecat.data.update.isNewer
import `in`.caffeinelabs.cassettecat.ui.screens.search.songLyrics
import `in`.caffeinelabs.cassettecat.ui.screens.search.lyricMatches
import `in`.caffeinelabs.cassettecat.ui.screens.search.foldedForSearch
import `in`.caffeinelabs.cassettecat.data.update.releaseNotesFrom
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferences
import `in`.caffeinelabs.cassettecat.data.settings.AppTheme
import `in`.caffeinelabs.cassettecat.data.settings.HomeSection
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.Json
import `in`.caffeinelabs.cassettecat.data.settings.miniPlayerButtons
import `in`.caffeinelabs.cassettecat.data.settings.MiniPlayerButton
import `in`.caffeinelabs.cassettecat.data.settings.MiniPlayerAction
import `in`.caffeinelabs.cassettecat.data.settings.shownTheme
import `in`.caffeinelabs.cassettecat.data.playback.EqFilter
import `in`.caffeinelabs.cassettecat.data.playback.EqFilterType
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerCurve
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerEngine
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerProcessor
import `in`.caffeinelabs.cassettecat.data.playback.responseDb
import `in`.caffeinelabs.cassettecat.data.playback.toTenBands
import `in`.caffeinelabs.cassettecat.data.playback.equalizerFromText
import `in`.caffeinelabs.cassettecat.data.playback.equalizerText
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerLevels
import `in`.caffeinelabs.cassettecat.data.playback.OutputEqualizer
import `in`.caffeinelabs.cassettecat.data.download.DownloadRules
import `in`.caffeinelabs.cassettecat.data.download.plannedDownloads
import `in`.caffeinelabs.cassettecat.data.stats.FriendYear
import `in`.caffeinelabs.cassettecat.data.stats.friendYearFromJson
import `in`.caffeinelabs.cassettecat.data.stats.toJson
import `in`.caffeinelabs.cassettecat.data.playback.biquadFor
import `in`.caffeinelabs.cassettecat.data.playback.changedFor
import `in`.caffeinelabs.cassettecat.data.playback.curve
import `in`.caffeinelabs.cassettecat.data.playback.onOutput
import `in`.caffeinelabs.cassettecat.data.playback.reset
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.net.Inet4Address
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import `in`.caffeinelabs.cassettecat.data.settings.DefaultLibraryTab
import `in`.caffeinelabs.cassettecat.data.settings.accentColor
import `in`.caffeinelabs.cassettecat.data.settings.ThemeAccent
import `in`.caffeinelabs.cassettecat.data.settings.orderedEnumValues
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.filterSongsForSmartCriteria
import `in`.caffeinelabs.cassettecat.data.playback.SessionSkipTracker
import `in`.caffeinelabs.cassettecat.data.playback.SmartShuffle
import `in`.caffeinelabs.cassettecat.ui.theme.artworkAccentFromPixels
import `in`.caffeinelabs.cassettecat.ui.theme.normalizeArtworkAccent
import `in`.caffeinelabs.cassettecat.data.stats.countsAsPlay
import `in`.caffeinelabs.cassettecat.data.playback.countsAsScrobble
import kotlinx.coroutines.flow.flowOf
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import `in`.caffeinelabs.cassettecat.data.playback.AutoplayPicker
import `in`.caffeinelabs.cassettecat.data.playback.ROOM_SONG_PREFIX
import `in`.caffeinelabs.cassettecat.data.playback.carriesOnWhenClosed
import `in`.caffeinelabs.cassettecat.data.playback.endOfChosen
import `in`.caffeinelabs.cassettecat.data.playback.listeningAround
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.ui.screens.library.isExtendedCut
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.isSeekablePlayback
import `in`.caffeinelabs.cassettecat.data.streaming.pictureBytes
import `in`.caffeinelabs.cassettecat.data.streaming.isPinnedAt
import `in`.caffeinelabs.cassettecat.data.streaming.pinsWithout
import okhttp3.ResponseBody.Companion.asResponseBody
import `in`.caffeinelabs.cassettecat.data.device.DesktopAddress
import `in`.caffeinelabs.cassettecat.data.device.EncryptPairingCode
import `in`.caffeinelabs.cassettecat.data.device.FirmwareUpdateInfo
import `in`.caffeinelabs.cassettecat.data.device.newestFirmware
import `in`.caffeinelabs.cassettecat.data.device.HandoffTrack
import `in`.caffeinelabs.cassettecat.data.device.findAllInLibrary
import `in`.caffeinelabs.cassettecat.data.device.matchInLibrary
import `in`.caffeinelabs.cassettecat.data.device.movedDesktop
import `in`.caffeinelabs.cassettecat.data.device.planLikesSync
import `in`.caffeinelabs.cassettecat.data.device.likesSyncFor
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.playback.spectrumBands
import `in`.caffeinelabs.cassettecat.ui.screens.home.onThisDay
import `in`.caffeinelabs.cassettecat.data.stats.HistoryImport
import `in`.caffeinelabs.cassettecat.data.stats.csvRows
import `in`.caffeinelabs.cassettecat.ui.screens.stats.genreKey
import `in`.caffeinelabs.cassettecat.ui.screens.stats.librarySongFinder
import `in`.caffeinelabs.cassettecat.ui.screens.stats.newArtistsIn
import `in`.caffeinelabs.cassettecat.ui.screens.stats.RecordPeriod
import `in`.caffeinelabs.cassettecat.ui.screens.stats.dueRewind
import java.time.LocalDate
import `in`.caffeinelabs.cassettecat.data.stats.Milestone
import `in`.caffeinelabs.cassettecat.data.stats.MilestoneType
import `in`.caffeinelabs.cassettecat.data.stats.MonthlyStats
import `in`.caffeinelabs.cassettecat.data.stats.milestonesReached
import `in`.caffeinelabs.cassettecat.data.stats.monthKey
import `in`.caffeinelabs.cassettecat.data.stats.monthlyStatsOf
import `in`.caffeinelabs.cassettecat.ui.screens.stats.periodRecord
import `in`.caffeinelabs.cassettecat.data.stats.withListens
import `in`.caffeinelabs.cassettecat.data.stats.withMilestones
import `in`.caffeinelabs.cassettecat.data.device.parseDesktopAddress
import `in`.caffeinelabs.cassettecat.ui.screens.settings.MAX_FIRMWARE_BYTES
import `in`.caffeinelabs.cassettecat.ui.screens.settings.copyFirmwareTo
import `in`.caffeinelabs.cassettecat.ui.screens.settings.findDuplicateGroups
import `in`.caffeinelabs.cassettecat.ui.widget.nextRepeatMode
import androidx.media3.common.Player
import android.net.Uri
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import `in`.caffeinelabs.cassettecat.data.listeningroom.RoomTrustManager
import `in`.caffeinelabs.cassettecat.data.streaming.sha256Fingerprint
import `in`.caffeinelabs.cassettecat.data.streaming.DesktopCertificate
import `in`.caffeinelabs.cassettecat.data.streaming.TofuTrustManager
import `in`.caffeinelabs.cassettecat.data.streaming.trustRoomHostCertificate
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.io.StringReader
import `in`.caffeinelabs.cassettecat.data.stats.identity
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.log10
import kotlin.math.roundToInt
import org.junit.Test
import `in`.caffeinelabs.cassettecat.data.library.parseM3u
import `in`.caffeinelabs.cassettecat.data.library.matchM3uEntries
import `in`.caffeinelabs.cassettecat.data.library.FolderFilterConfig
import `in`.caffeinelabs.cassettecat.data.library.FolderFilterMode
import `in`.caffeinelabs.cassettecat.data.library.matchesFolderFilter
import `in`.caffeinelabs.cassettecat.data.download.streamCacheKey
import `in`.caffeinelabs.cassettecat.data.device.remoteSyncPath
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import `in`.caffeinelabs.cassettecat.data.backup.BackupBundle
import `in`.caffeinelabs.cassettecat.data.backup.BackupPlaylist
import `in`.caffeinelabs.cassettecat.data.backup.BackupSong
import `in`.caffeinelabs.cassettecat.data.backup.withSongIdsOf
import `in`.caffeinelabs.cassettecat.data.library.isAboutMusic
import `in`.caffeinelabs.cassettecat.data.library.isSameAlbum
import `in`.caffeinelabs.cassettecat.data.playback.lyricsFromId3
import `in`.caffeinelabs.cassettecat.data.playback.parseGainDb
import `in`.caffeinelabs.cassettecat.data.library.isSameArtistAs
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.preferencesOf
import `in`.caffeinelabs.cassettecat.data.library.LIKES_STARTED_OVER
import `in`.caffeinelabs.cassettecat.data.library.recoverLikesFromDesktop
import `in`.caffeinelabs.cassettecat.data.library.agreeWithDesktop
import `in`.caffeinelabs.cassettecat.data.library.findLikesAgain
import `in`.caffeinelabs.cassettecat.data.library.likeChangesSoFar
import `in`.caffeinelabs.cassettecat.data.library.mirrorDesktop
import `in`.caffeinelabs.cassettecat.data.library.mirrorServer
import `in`.caffeinelabs.cassettecat.data.library.moveLikesToServer
import `in`.caffeinelabs.cassettecat.data.library.savedLikes
import `in`.caffeinelabs.cassettecat.data.library.setLike
import `in`.caffeinelabs.cassettecat.data.library.startDesktopSync
import `in`.caffeinelabs.cassettecat.data.scrobble.OutboxItem
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleAccount
import `in`.caffeinelabs.cassettecat.data.scrobble.itemsStillWanted
import `in`.caffeinelabs.cassettecat.data.playback.ListenTracker
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettings
import `in`.caffeinelabs.cassettecat.data.library.PlaylistCoverType
import `in`.caffeinelabs.cassettecat.data.library.SmartPlaylistCriteria
import `in`.caffeinelabs.cassettecat.data.library.SmartRuleType
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import `in`.caffeinelabs.cassettecat.data.playback.ReplayGain
import `in`.caffeinelabs.cassettecat.data.playback.volumeMultiplier
import `in`.caffeinelabs.cassettecat.data.playback.movedResumePosition
import `in`.caffeinelabs.cassettecat.data.playback.EQ_BAND_Q

class CoreLogicTest {
    @Test
    fun audioscrobblerRefusalsSettleButOutagesRetry() {
        assertEquals(6, AudioscrobblerClient.errorCode("""{"error":6,"message":"Track not found"}"""))
        assertEquals(29, AudioscrobblerClient.errorCode("""{"error": 29, "message":"Rate limit"}"""))
        assertNull(AudioscrobblerClient.errorCode("""{"lovetrack":{}}"""))
        assertFalse(AudioscrobblerClient.isTemporaryError(6))

        // A page of one gives the song on its own.
        val (two, pages) = AudioscrobblerClient.lovedPage(
            """{"lovedtracks":{"track":[{"name":"One","artist":{"name":"A"}},{"name":"Two","artist":{"name":"B"}}],"@attr":{"totalPages":"3"}}}"""
        )!!
        assertEquals(setOf(songMatchKey("One", "A"), songMatchKey("Two", "B")), two)
        assertEquals(3, pages)
        assertEquals(
            setOf(songMatchKey("Solo", "C")),
            AudioscrobblerClient.lovedPage("""{"lovedtracks":{"track":{"name":"Solo","artist":{"name":"C"}},"@attr":{"totalPages":"1"}}}""")!!.first
        )
        assertNull(AudioscrobblerClient.lovedPage("""{"error":6,"message":"User not found"}"""))

        // Skipped without the recording's details.
        val (loved, total) = ListenBrainzClient.feedbackPage(
            """{"feedback":[{"track_metadata":{"artist_name":"A","track_name":"One"}},{"track_metadata":null}],"total_count":1500}"""
        )
        assertEquals(setOf(songMatchKey("One", "A")), loved)
        assertEquals(1500, total)
        assertTrue(AudioscrobblerClient.isTemporaryError(29))
        assertTrue(AudioscrobblerClient.isTemporaryError(9))
        assertTrue(AudioscrobblerClient.isTemporaryError(26))
    }

    @Test
    fun serverAddressGetsHttpOnlyOnTheHomeNetwork() {
        assertEquals("http://192.168.1.10:8096", completeServerUrl(" 192.168.1.10:8096 "))
        assertEquals("http://jellyfin:8096", completeServerUrl("jellyfin:8096"))
        assertEquals("http://nas.local", completeServerUrl("nas.local"))
        assertEquals("http://nas.local.:8096", completeServerUrl("nas.local.:8096"))
        assertEquals("http://100.101.1.2:8096", completeServerUrl("100.101.1.2:8096"))
        assertEquals("http://[fd00::5]:8096", completeServerUrl("[fd00::5]:8096"))
        assertEquals("http://[0:0:0:0:0:0:0:1]:8096", completeServerUrl("[0:0:0:0:0:0:0:1]:8096"))
        assertEquals("http://[::ffff:192.168.1.10]:8096", completeServerUrl("[::ffff:192.168.1.10]:8096"))
        assertEquals("https://[2001:db8::1]:8096", completeServerUrl("[2001:db8::1]:8096"))
        assertEquals("https://music.example.com", completeServerUrl("music.example.com"))
        assertEquals("https://8.8.8.8", completeServerUrl("8.8.8.8"))
        assertEquals("http://music.example.com", completeServerUrl("http://music.example.com"))
        assertEquals("HTTPS://192.168.1.10", completeServerUrl("HTTPS://192.168.1.10"))
    }

    @Test
    fun resumesSavedQueueWithoutDeletedSongs() {
        val found = mapOf("a" to 1, "c" to 3, "d" to 4)

        assertEquals(listOf(1, 3, 4) to 1, resumableQueue(listOf("a", "b", "c", "d"), 2, found))
        assertEquals(listOf(1, 3, 4) to 2, resumableQueue(listOf("a", "b", "c", "d", "e"), 4, found))
        assertNull(resumableQueue(listOf("x"), 0, found))
    }

    @Test
    fun widgetRepeatCyclesOffAllOne() {
        assertEquals(Player.REPEAT_MODE_ALL, nextRepeatMode(Player.REPEAT_MODE_OFF))
        assertEquals(Player.REPEAT_MODE_ONE, nextRepeatMode(Player.REPEAT_MODE_ALL))
        assertEquals(Player.REPEAT_MODE_OFF, nextRepeatMode(Player.REPEAT_MODE_ONE))
    }

    @Test
    fun widgetAccentFollowsCustomColour() {
        assertEquals(ThemeAccent.RECORD_RED.colorValue, AppPreferences().accentColor(null))
        assertEquals(
            0xFF123456,
            AppPreferences(themeAccent = ThemeAccent.CUSTOM, customAccentColor = 0xFF123456).accentColor(null)
        )
        val wallpaper = AppPreferences(themeAccent = ThemeAccent.WALLPAPER)
        assertEquals(0xFF336699, wallpaper.accentColor(0xFF336699))
        assertEquals(ThemeAccent.RECORD_RED.colorValue, wallpaper.accentColor(null))
    }

    @Test
    fun parsesAndAdjustsLyrics() {
        val lines = parseLrc("[00:01.2]First\n[01:02.345]Second")

        assertEquals(listOf(1_200L, 62_345L), lines.map { it.timestampMs })
        assertEquals(0L, adjustLyricsSync(lines, -2_000L).first().timestampMs)
    }

    @Test
    fun aSmartPlaylistWithADamagedLimitIsEmpty() {
        val songs = listOf(localSong("1", "One", 1_000L))
        assertEquals(songs, filterSongsForSmartCriteria(songs, emptySet(), SmartPlaylistCriteria(emptyList(), maxSongs = 1)))
        assertEquals(emptyList<Song>(), filterSongsForSmartCriteria(songs, emptySet(), SmartPlaylistCriteria(emptyList(), maxSongs = -1)))
    }

    @Test
    fun showsARepeatedLyricsLineAtEachOfItsTimes() {
        val lines = parseLrc("[00:12.00] [01:05.00]Chorus\n[00:20.00]Verse\n[00:30.00][00:40.00]")
        assertEquals(listOf(12_000L to "Chorus", 20_000L to "Verse", 65_000L to "Chorus"), lines.map { it.timestampMs to it.text })

        val latestFirst = parseLrc("[00:50.00][00:10.00]<00:10.20>Hey <00:10.50>you")
        assertEquals(listOf(10_000L, 50_000L), latestFirst.map { it.timestampMs })
        latestFirst.forEach { line -> assertEquals(listOf(200L, 500L), line.words?.map { it.offsetMs }) }
        val timedByWord = parseLrc("[00:10.00][00:50.00]<00:10.00>Hey <00:10.50>you")
        assertEquals(listOf(0L, 500L), timedByWord.last().words?.map { it.offsetMs })
    }

    @Test
    fun keepsOnlyNamedRadioBrowserMirrors() {
        val mirrors = radioBrowserMirrors(
            listOf("de1.api.radio-browser.info", "91.132.145.114", "all.api.radio-browser.info", "de1.api.radio-browser.info")
        )
        assertEquals(listOf("de1.api.radio-browser.info"), mirrors)
    }

    @Test
    fun batchTagEditChangesOnlyEditedFields() {
        val song = testSong("1", artist = "Old", title = "Keep", genres = listOf("Rock"), releaseYear = 1999)
        val (override, updated) = applyTagEdits(song, existing = null, edits = TagEdits(artist = " New "))

        assertEquals("Keep", updated.title)
        assertEquals("New", updated.artist)
        assertEquals(listOf("Rock"), updated.genres)
        assertEquals(1999, updated.releaseYear)
        assertEquals("Old", override.originalArtist)
        assertNull(override.title)
        assertNull(override.genres)
        assertFalse(override.releaseYearSet)

        val (second, _) = applyTagEdits(updated, existing = override, edits = TagEdits(artist = "Newer"))
        assertEquals("Old", second.originalArtist)

        val noYear = testSong("2", releaseYear = null)
        val (dated, datedSong) = applyTagEdits(noYear, existing = null, edits = TagEdits(yearEdited = true, year = 2020))
        val (redated, _) = applyTagEdits(datedSong, existing = dated, edits = TagEdits(yearEdited = true, year = 2021))
        assertNull(redated.originalReleaseYear)
    }

    @Test
    fun parsesDesktopDiscoveryReplies() {
        assertEquals(
            DiscoveredDesktop("STUDIO-PC", "192.168.1.20", 47800),
            parseDiscoveryReply("""{"name":"STUDIO-PC","port":47800}""", "192.168.1.20")
        )
        assertNull(parseDiscoveryReply("CASSETTECAT_DISCOVER", "192.168.1.20"))
        assertNull(parseDiscoveryReply("""{"name":"","port":47800}""", "192.168.1.20"))
        assertNull(parseDiscoveryReply("""{"name":"PC","port":0}""", "192.168.1.20"))
    }

    @Test
    fun handsOffOnlyWhenTheCurrentSongIsInTheLibrary() {
        val library = listOf(testSong("a", artist = "Ann", title = "One"), testSong("b", artist = "Bo", title = "Two"))
        val fromDesktop = listOf(
            testSong("desktop:1", artist = " ann ", title = "ONE"),
            testSong("desktop:2", artist = "Cy", title = "Missing"),
            testSong("desktop:3", artist = "Bo", title = "Two")
        )

        assertEquals(listOf("a", "b"), matchInLibrary(fromDesktop, library).map { it.id })
        assertEquals(emptyList<Song>(), matchInLibrary(fromDesktop.drop(1), library))
    }

    @Test
    fun likesTheComputerLacksStayLostForTheAccountsAfterItBringsBackItsOwn() {
        val prefs = mutablePreferencesOf(*LIKES_STARTED_OVER)
        assertTrue(prefs.savedLikes().lostForDesktop)
        prefs.recoverLikesFromDesktop()
        assertFalse(prefs.savedLikes().lostForDesktop)
        assertTrue(prefs.savedLikes().lost)
    }

    @Test
    fun likesChangedByHandAreRememberedForTheNextSync() {
        val prefs = mutablePreferencesOf()
        prefs.setLike("local:1", true)
        prefs.setLike("local:2", false)
        assertEquals(setOf("local:1"), prefs.savedLikes().ids)
        assertEquals(setOf("local:1", "local:2"), prefs.savedLikes().edited)
    }

    @Test
    fun aLikeChangedByHandWhileASyncWaitsIsKeptForTheNextOne() {
        val prefs = mutablePreferencesOf()
        prefs.setLike("jellyfin:1", false)
        prefs.setLike("jellyfin:2", true)
        prefs.startDesktopSync()
        assertEquals(setOf("jellyfin:1", "jellyfin:2"), prefs.savedLikes().edited)
        prefs.setLike("jellyfin:1", true)

        assertEquals(setOf("jellyfin:1"), prefs.mirrorDesktop(like = setOf("jellyfin:3"), unlike = setOf("jellyfin:1", "jellyfin:2")))
        prefs.agreeWithDesktop(setOf("jellyfin:1", "jellyfin:2", "jellyfin:3"))
        assertEquals(setOf("jellyfin:1", "jellyfin:3"), prefs.savedLikes().ids)
        assertEquals(setOf("jellyfin:1"), prefs.savedLikes().edited)
    }

    @Test
    fun aLikeChangedWhileTheLibraryRefreshesIsNotPutBackByTheOlderList() {
        val prefs = mutablePreferencesOf()
        prefs.setLike("jellyfin:1", true)
        prefs.setLike("jellyfin:3", true)
        val before = likeChangesSoFar()
        prefs.setLike("jellyfin:1", false)
        prefs.setLike("jellyfin:2", true)
        prefs.mirrorDesktop(like = setOf("jellyfin:4"), unlike = emptySet())

        val songs = setOf("jellyfin:1", "jellyfin:2", "jellyfin:3", "jellyfin:4", "jellyfin:5")
        val changed = prefs.mirrorServer(songs, likedIds = setOf("jellyfin:1", "jellyfin:5"), before)
        assertEquals(setOf("jellyfin:1", "jellyfin:2", "jellyfin:4"), changed)
        assertEquals(setOf("jellyfin:2", "jellyfin:4", "jellyfin:5"), prefs.savedLikes().ids)

        prefs.mirrorServer(songs, likedIds = setOf("jellyfin:1"), likeChangesSoFar())
        assertEquals(setOf("jellyfin:1"), prefs.savedLikes().ids)
    }

    @Test
    fun aSyncThatDoesNotFinishKeepsItsEdits() {
        val prefs = mutablePreferencesOf()
        prefs.setLike("local:1", false)
        prefs.startDesktopSync()
        prefs.startDesktopSync()
        assertEquals(setOf("local:1"), prefs.savedLikes().edited)
    }

    @Test
    fun anUnlikeTheComputerHasNotHeardOfFollowsItsSongToAnotherServer() {
        val prefs = mutablePreferencesOf()
        prefs.setLike("subsonic:1", false)
        prefs.setLike("local:1", false)
        val old = listOf(serverSong(1, "Song"), serverSong(2, "Kept"))
        val there = serverMatch(old, listOf(serverSong(7, "Song")))
        val moved = mutablePreferencesOf().apply { setLike("subsonic:1", false); moveLikesToServer(there::isFrom, there::newId, there::isInLibrary) }
        assertEquals(setOf("subsonic:7"), moved.savedLikes().edited)

        val left = serverMatch(old, emptyList())
        prefs.moveLikesToServer(left::isFrom, left::newId, left::isInLibrary)
        val back = serverMatch(emptyList(), listOf(serverSong(9, "Song")))
        assertEquals(emptySet<String>(), prefs.findLikesAgain(back::isSetAside, back::foundAgain))
        assertEquals(setOf("subsonic:9", "local:1"), prefs.savedLikes().edited)
        assertEquals(emptySet<String>(), prefs.savedLikes().ids)
    }

    @Test
    fun oldLikesAreKeptUntilTheAccountSignedInToAgainHasThem() {
        val old = OutboxItem(1L, OutboxItem.Kind.LOVE, "Artist", "Title", "Album")
        val now = System.currentTimeMillis()
        assertEquals(listOf(old), itemsStillWanted(listOf(old), now, setOf(ScrobbleAccount.LAST_FM)))
        assertEquals(emptyList<OutboxItem>(), itemsStillWanted(listOf(old.copy(delivered = setOf("lastfm"))), now, setOf(ScrobbleAccount.LAST_FM)))
        assertEquals(emptyList<OutboxItem>(), itemsStillWanted(listOf(old), now, emptySet()))
    }

    @Test
    fun likesSyncAddsOnFirstSyncAndThenCarriesLikesAndUnlikesBothWays() {
        val shared = setOf("a", "b", "c")

        val first = planLikesSync(setOf("a", "x"), setOf("b"), shared, lastAgreed = null)
        assertEquals(setOf("b"), first.likeOnPhone)
        assertEquals(setOf("a"), first.likeOnDesktop)
        assertEquals(setOf("a", "b"), first.agreed)

        val unlikedOnPhone = planLikesSync(setOf("b"), setOf("a", "b"), shared, lastAgreed = setOf("a", "b"))
        assertEquals(setOf("a"), unlikedOnPhone.unlikeOnDesktop)
        assertEquals(emptySet<String>(), unlikedOnPhone.unlikeOnPhone + unlikedOnPhone.likeOnPhone + unlikedOnPhone.likeOnDesktop)

        val likedOnDesktop = planLikesSync(setOf("b"), setOf("b", "c"), shared, lastAgreed = setOf("b"))
        assertEquals(setOf("c"), likedOnDesktop.likeOnPhone)
        assertEquals(setOf("b", "c"), likedOnDesktop.agreed)

        val songMissingForNow = planLikesSync(setOf("b"), setOf("b"), shared = setOf("b"), lastAgreed = setOf("b", "gone"))
        assertEquals(setOf("b", "gone"), songMissingForNow.agreed)
    }

    @Test
    fun likesSyncCarriesServerSongsBothWaysAndKeepsThemWhileTheServerIsMissing() {
        fun song(id: String, title: String, source: MusicSource) = localSong(id, title, 1_000L).copy(source = source)
        val songs = listOf(
            song("local:1", "File", MusicSource.Local),
            song("jellyfin:2", "Jelly", MusicSource.Jellyfin),
            song("local:3", "Both", MusicSource.Local),
            song("subsonic:3", "Both", MusicSource.Subsonic)
        )
        val withServer = songs.groupBy { songMatchKey(it.title, it.artist) }
        val filesOnly = songs.filter { it.source == MusicSource.Local }.groupBy { songMatchKey(it.title, it.artist) }
        val jelly = songMatchKey("Jelly", "Artist")
        val both = songMatchKey("Both", "Artist")
        val library = setOf(songMatchKey("File", "Artist"), jelly, both)
        val none = emptySet<String>()
        val keyOf = songs.associate { it.id to songMatchKey(it.title, it.artist) }
        fun ids(found: List<Song>) = found.map { it.id }.toSet()
        fun sync(liked: Set<String>, desktop: Set<String>, agreed: Set<String>?, agreedIds: Set<String>?, unsent: Set<String> = none, byKey: Map<String, List<Song>> = withServer, edited: Set<String> = none) =
            likesSyncFor(byKey, liked, library, desktop, agreed, agreedIds?.associateWith(keyOf::getValue), edited, unsent)

        val first = sync(setOf("jellyfin:2"), none, agreed = null, agreedIds = null)
        assertEquals(setOf(jelly), first.plan.likeOnDesktop)
        assertEquals(setOf("jellyfin:2"), first.agreedCopies.keys)
        assertEquals(setOf("jellyfin:2"), ids(sync(none, setOf(jelly), none, none).toLike))
        assertEquals(setOf("jellyfin:2"), ids(sync(setOf("jellyfin:2"), none, setOf(jelly), setOf("jellyfin:2")).toUnlike))
        assertEquals(setOf(jelly), sync(none, setOf(jelly), setOf(jelly), setOf("jellyfin:2")).plan.unlikeOnDesktop)

        val likedFromDesktop = sync(none, setOf(both), none, none)
        assertEquals(setOf("local:3", "subsonic:3"), ids(likedFromDesktop.toLike))
        val oneCopyUnliked = sync(setOf("subsonic:3"), setOf(both), likedFromDesktop.plan.agreed, likedFromDesktop.agreedCopies.keys)
        assertEquals(setOf(both), oneCopyUnliked.plan.unlikeOnDesktop)
        assertEquals(setOf("subsonic:3"), ids(oneCopyUnliked.toUnlike))
        assertFalse("subsonic:3" in oneCopyUnliked.agreedCopies.keys)

        val copySeenSince = sync(setOf("local:3"), setOf(both), setOf(both), setOf("local:3"))
        assertEquals(none, copySeenSince.plan.unlikeOnDesktop + copySeenSince.plan.unlikeOnPhone)
        assertEquals(setOf("subsonic:3"), ids(copySeenSince.toLike))
        val newCopyUnliked = sync(setOf("local:3"), setOf(both), setOf(both), setOf("local:3"), edited = setOf("subsonic:3"))
        assertEquals(setOf(both), newCopyUnliked.plan.unlikeOnDesktop)
        assertEquals(setOf("local:3"), ids(newCopyUnliked.toUnlike))
        val idOfAnotherSongBefore = likesSyncFor(withServer, setOf("local:3"), library, setOf(both), setOf(both), mapOf("local:3" to both, "subsonic:3" to jelly))
        assertEquals(none, idOfAnotherSongBefore.plan.unlikeOnDesktop)
        assertEquals(setOf("subsonic:3"), ids(idOfAnotherSongBefore.toLike))
        val copyRefused = sync(setOf("local:3"), setOf(both), setOf(both), setOf("local:3"), unsent = setOf(both))
        assertEquals(emptyList<Song>(), copyRefused.toLike + copyRefused.toUnlike)
        assertEquals(setOf("local:3"), copyRefused.agreedCopies.keys)
        assertTrue(both in copyRefused.plan.agreed)

        val replacementOnly = filesOnly.filterKeys { it == both }
        val copyReplaced = sync(none, setOf(both), setOf(both), setOf("subsonic:3"), byKey = replacementOnly)
        assertEquals(setOf("local:3"), ids(copyReplaced.toLike))
        assertEquals(none, copyReplaced.plan.unlikeOnDesktop)
        val replacementUnliked = sync(none, setOf(both), setOf(both), setOf("subsonic:3"), byKey = replacementOnly, edited = setOf("local:3"))
        assertEquals(setOf(both), replacementUnliked.plan.unlikeOnDesktop)
        assertEquals(emptyList<Song>(), replacementUnliked.toLike)

        val unlikedWhileHidden = sync(setOf("subsonic:3"), setOf(both), setOf(both), setOf("local:3", "subsonic:3"), byKey = filesOnly)
        assertEquals(setOf(both), unlikedWhileHidden.plan.unlikeOnDesktop)
        val hiddenCopyBack = sync(setOf("subsonic:3"), none, unlikedWhileHidden.plan.agreed, unlikedWhileHidden.agreedCopies.keys)
        assertEquals(setOf("subsonic:3"), ids(hiddenCopyBack.toUnlike))
        assertEquals(none, hiddenCopyBack.plan.likeOnDesktop + hiddenCopyBack.agreedCopies.keys)
        val likedAgainByHand = sync(setOf("subsonic:3"), none, unlikedWhileHidden.plan.agreed, unlikedWhileHidden.agreedCopies.keys, edited = setOf("subsonic:3"))
        assertEquals(setOf(both), likedAgainByHand.plan.likeOnDesktop)
        val retagged = likesSyncFor(withServer, setOf("jellyfin:2"), library, none, setOf("oldkey"), mapOf("jellyfin:2" to "oldkey"))
        assertEquals(setOf(jelly), retagged.plan.likeOnDesktop)

        val serverMissing = sync(setOf("local:3", "subsonic:3"), setOf(jelly, both), setOf(jelly, both), setOf("jellyfin:2", "local:3", "subsonic:3"), byKey = filesOnly)
        assertEquals(none, serverMissing.plan.unlikeOnDesktop + serverMissing.plan.likeOnPhone + serverMissing.plan.unlikeOnPhone)
        assertEquals(setOf(jelly, both), serverMissing.plan.agreed)
        assertEquals(setOf("jellyfin:2", "local:3", "subsonic:3"), serverMissing.agreedCopies.keys)

        val beforeIdsWereKept = sync(setOf("subsonic:3"), setOf(both), setOf(both), agreedIds = null)
        assertEquals(setOf(both), beforeIdsWereKept.plan.unlikeOnDesktop)
        val stillLikedAsFile = sync(setOf("local:3"), setOf(both), setOf(both), agreedIds = null)
        assertEquals(none, stillLikedAsFile.plan.unlikeOnDesktop + stillLikedAsFile.plan.unlikeOnPhone)
        assertEquals(setOf("subsonic:3"), ids(stillLikedAsFile.toLike))

        val likeNotTaken = sync(none, setOf(jelly), none, none, unsent = setOf(jelly))
        assertEquals(emptyList<Song>(), likeNotTaken.toLike)
        assertEquals(setOf("jellyfin:2"), ids(sync(none, setOf(jelly), likeNotTaken.plan.agreed, likeNotTaken.agreedCopies.keys).toLike))
        val unlikeNotTaken = sync(setOf("jellyfin:2"), none, setOf(jelly), setOf("jellyfin:2"), unsent = setOf(jelly))
        assertEquals(emptyList<Song>(), unlikeNotTaken.toUnlike)
        assertEquals(setOf("jellyfin:2"), ids(sync(setOf("jellyfin:2"), none, unlikeNotTaken.plan.agreed, unlikeNotTaken.agreedCopies.keys).toUnlike))
    }

    @Test
    fun playsCountAfterNinetyPercentHeardAndScrobblesFollowTheLastFmRule() {
        assertTrue(countsAsPlay(listenedMs = 40_500, durationMs = 45_000))
        assertFalse(countsAsPlay(listenedMs = 178_000, durationMs = 200_000))
        assertTrue(countsAsPlay(listenedMs = 180_000, durationMs = 200_000))
        assertTrue(countsAsPlay(listenedMs = 30_000, durationMs = 0))

        assertFalse(countsAsScrobble(listenedMs = 25_000, durationMs = 25_000))
        assertTrue(countsAsScrobble(listenedMs = 100_000, durationMs = 200_000))
        assertTrue(countsAsScrobble(listenedMs = 240_000, durationMs = 900_000))
        assertFalse(countsAsScrobble(listenedMs = 239_000, durationMs = 900_000))
    }

    @Test
    fun monthlyStatsAddTheListeningLogToEarlierTotals() {
        val local = Listen(at = 1_780_000_000_000L, title = "One", artist = "Ann", ms = 60_000, songId = "a")
        val fromComputer = Listen(at = 1_780_000_000_000L, title = " Two ", artist = "BO", ms = 30_000)
        val month = local.monthKey
        val earlier = mapOf(month to MonthlyStats(songPlayCounts = mapOf("a" to 2), listeningMs = 100_000, songListeningMs = mapOf("a" to 100_000)))

        val stats = monthlyStatsOf(listOf(local, fromComputer, fromComputer), earlier).getValue(month)

        assertEquals(3, stats.songPlayCounts["a"])
        assertEquals(2, stats.songPlayCounts["song:twobo"])
        assertEquals(220_000L, stats.listeningMs)
    }

    @Test
    fun listensUnderAnOldSongIdCountForTheLibrarySong() {
        val song = testSong("new", artist = "Ann", title = "One")
        val beforeRescan = Listen(at = 1_780_000_000_000L, title = "One", artist = "Ann", ms = 60_000, songId = "old")
        val fromComputer = Listen(at = 1_780_000_100_000L, title = " one ", artist = "ANN", ms = 30_000)
        val month = beforeRescan.monthKey
        val earlier = mapOf(month to MonthlyStats(songPlayCounts = mapOf("old" to 4), listeningMs = 400_000, songListeningMs = mapOf("old" to 400_000)))
        val listens = listOf(beforeRescan, fromComputer)

        val record = periodRecord(monthlyStatsOf(listens, earlier).values, listens, mapOf(song.id to song))

        val top = record.computed.topSongs.single()
        assertEquals(2, top.playCount)
        assertEquals(90_000L, top.listeningMs)
        assertEquals(490_000L, record.stats.listeningMs)
    }

    @Test
    fun savedServerCoversIgnoreSignIn() {
        // A fresh salt is the same file; another cover or server isn't.
        val first = RemoteAlbumArtLoader.savedName("http://192.168.1.5:4533/rest/getCoverArt.view?id=al-1&u=me&t=aa&s=11")
        assertEquals(first, RemoteAlbumArtLoader.savedName("http://192.168.1.5:4533/rest/getCoverArt.view?id=al-1&u=me&t=bb&s=22"))
        assertNotEquals(first, RemoteAlbumArtLoader.savedName("http://192.168.1.5:4533/rest/getCoverArt.view?id=al-2&u=me"))
        assertNotEquals(first, RemoteAlbumArtLoader.savedName("https://music.example.com/rest/getCoverArt.view?id=al-1&u=me"))
    }

    @Test
    fun coversShownToOtherAppsLeaveOutTheSignIn() {
        assertEquals(
            "http://192.168.1.5:4533/rest/getCoverArt.view?id=al-1",
            RemoteAlbumArtLoader.withoutSignIn("http://192.168.1.5:4533/rest/getCoverArt.view?id=al-1&u=me&t=aa&s=11&v=1&c=app&f=json")
        )
        assertEquals("http://nas:8096/Items/1/Images/Primary", RemoteAlbumArtLoader.withoutSignIn("http://nas:8096/Items/1/Images/Primary?api_key=k"))
        assertEquals("http://nas:8096/Items/1/Images/Primary", RemoteAlbumArtLoader.withoutSignIn("http://nas:8096/Items/1/Images/Primary?ApiKey=k"))
        assertEquals("http://192.168.1.9:47800/artwork?id=7", RemoteAlbumArtLoader.withoutSignIn("http://192.168.1.9:47800/artwork?id=7&code=123456"))
        assertEquals("https://music.example/cover", RemoteAlbumArtLoader.withoutSignIn("https://user:secret@music.example/cover"))
    }

    @Test
    fun coversComeOnlyFromTheSameAlbumByTheSameArtist() {
        assertTrue(isSameAlbum("Homogenic (Deluxe Edition)", "Bjork", "Homogenic", "Bj\u00f6rk"))
        assertTrue(isSameAlbum("Royals", "Lorde", "Royals - Single", "Lorde"))
        assertTrue(isSameAlbum("What a Time", "Drake feat. Future", "What a Time", "Drake & Future"))
        assertTrue(isSameAlbum("What a Time", "Drake (feat. Future)", "What a Time", "Drake"))
        assertTrue(isSameAlbum("What a Time [ft. Future]", "Drake", "What a Time", "Drake"))
        assertFalse(isSameAlbum("Blue (Featherweight)", "Queen", "Blue", "Queen"))
        assertFalse(isSameAlbum("Greatest Hits", "Queen", "Greatest Hits", "ABBA"))
        assertFalse(isSameAlbum("Greatest Hits", "Queen", "Greatest Hits II", "Queen"))
        assertFalse(isSameAlbum("Greatest Hits", "", "Greatest Hits", ""))
        assertFalse(isSameAlbum("+", "Ed Sheeran", "\u00f7", "Ed Sheeran"))
    }

    private fun localSong(id: String, title: String, durationMs: Long, album: String = "Album") =
        Song(id, title, "Artist", album, "album", durationMs, org.mockito.Mockito.mock(Uri::class.java), MusicSource.Local)

    @Test
    fun listensAreCountedOncePerPlay() {
        val started = mutableListOf<String>()
        val scrobbled = mutableListOf<Pair<String, Long>>()
        val finished = mutableListOf<Listen>()
        val tracker = ListenTracker({ started += it.id }, { song, at -> scrobbled += song.id to at }, { finished += it })
        val a = localSong("a", "A", 100_000)
        val b = localSong("b", "B", 100_000)

        tracker.advance(a, 0, 100_000, 0, nowMs = 1_000)
        tracker.advance(a, 60_000, 100_000, 60_000, nowMs = 61_000)
        tracker.advance(a, 95_000, 100_000, 35_000, nowMs = 96_000)
        // Restarting after most was heard, as on repeat, is another play.
        tracker.advance(a, 500, 100_000, 5_500, nowMs = 101_500)
        // Time before a change belongs to the previous song.
        tracker.advance(b, 0, 100_000, 10_000, nowMs = 111_500)
        // A loading song hasn't started.
        tracker.advance(a, 0, 100_000, 0, nowMs = 111_500, playing = false)
        tracker.finish(nowMs = 111_500)

        assertEquals(listOf("a", "a", "b"), started)
        assertEquals(listOf("a" to 1_000L), scrobbled)
        assertEquals(listOf(100_500L to true, 10_000L to false), finished.map { it.ms to it.counted })
    }

    @Test
    fun restoredBackupFindsItsSongsOnAnotherPhone() {
        fun listen(id: String, title: String) = Listen(at = 1, title = title, artist = "Artist", ms = 1, songId = id)
        val backup = BackupBundle(
            createdAt = 0, serviceSettings = ServiceSettings(), equalizer = EqualizerLevels(),
            favoriteIds = setOf("local:1", "local:3", "subsonic:x"), folderFilter = FolderFilterConfig(),
            playlists = listOf(BackupPlaylist("p", "P", listOf("local:2", "local:1", "local:9"), PlaylistCoverType.NONE, null)),
            listeningStatsMonthly = mapOf("2026-01" to MonthlyStats(songPlayCounts = mapOf("local:1" to 2, "local:2" to 3))),
            listeningMilestones = emptyList(), listeningLog = listOf(listen("local:1", "One")), streamingServers = emptyMap(),
            localSongs = listOf(
                BackupSong("local:1", "One", "Artist", "Album", 100_000), BackupSong("local:2", "Two", "Artist", "Album", 200_000),
                BackupSong("local:3", "Gone", "Artist", "Album", 300_000)
            )
        )
        // 1 is the backup's Two, 2 a live version, 3 a song the backup never had.
        val library = listOf(
            localSong("local:1", "Two", 200_000), localSong("local:2", "Two", 400_000, album = "Live"),
            localSong("local:3", "Other", 50_000), localSong("local:7", "One", 100_000)
        )

        val restored = backup.withSongIdsOf(library)

        assertEquals(setOf("local:7", "song:" + songMatchKey("Gone", "Artist"), "subsonic:x"), restored.favoriteIds)
        assertEquals(listOf("local:1", "local:7", "local:9"), restored.playlists.single().songIds)
        assertEquals("local:7", restored.listeningLog.single().songId)
        assertEquals(mapOf("local:7" to 2, "local:1" to 3), restored.listeningStatsMonthly.getValue("2026-01").songPlayCounts)
        assertEquals(backup, backup.withSongIdsOf(emptyList()))

        // The album decides between versions.
        val versions = listOf(localSong("local:1", "One", 100_000, album = "Live"), localSong("local:7", "One", 100_000))
        assertEquals(setOf("local:7", "local:3", "subsonic:x"), backup.withSongIdsOf(versions).favoriteIds)
        // A listen-only song has no length and isn't matched by id.
        val older = backup.copy(localSongs = emptyList()).withSongIdsOf(listOf(localSong("local:1", "Other", 50_000)))
        assertEquals(setOf("song:" + songMatchKey("One", "Artist"), "local:3", "subsonic:x"), older.favoriteIds)
    }

    @Test
    fun aSavedSongKeepsItsCoverWithoutTheSignIn() {
        assertEquals("al-9", coverId("https://music.example.com/rest/getCoverArt.view?u=sam&t=abc&id=al-9"))
        assertEquals("f00d", coverId("https://jf.example.com/Items/f00d/Images/Primary?ApiKey=secret"))
        assertNull(coverId("content://media/external/audio/albumart/4"))
        assertNull(coverId(null))
    }

    @Test
    fun aSlashInsideANameKeepsItOneArtist() {
        assertEquals(listOf("AC/DC"), "AC/DC".splitArtists())
        assertEquals(listOf("A", "B"), "A / B".splitArtists())
        assertEquals(listOf("AC/DC", "Bon Scott"), "AC/DC feat. Bon Scott".splitArtists())
    }

    @Test
    fun searchRanksAnArtistsOwnNameFirst() {
        assertEquals(0, nameMatchRank("Reble", "reble"))
        assertEquals(1, nameMatchRank("Travis Scott", "travis"))
        assertEquals(2, nameMatchRank("King Chip", "chip"))
        assertEquals(3, nameMatchRank("Skrillex", "rill"))
        // A collaborator matches only by their own name.
        assertNull(nameMatchRank("Amit Kumar", "reble"))
    }

    @Test
    fun streamQualityAsksTheServerForLess() {
        val subsonic = "http://nas:4533/rest/stream.view?id=7&u=me"
        assertEquals(subsonic, StreamQuality.limit(subsonic, 0))
        assertEquals("http://nas:4533/rest/stream.view?id=7&u=me&maxBitRate=192&format=mp3", StreamQuality.limit(subsonic, 192))
        val jellyfin = "https://jf.example.com/Audio/abc/universal?audioBitRate=320000&maxStreamingBitrate=140000000"
        assertEquals(
            "https://jf.example.com/Audio/abc/universal?maxStreamingBitrate=128000&audioBitRate=128000",
            StreamQuality.limit(jellyfin, 128)
        )
        // Non-server streams are left alone.
        assertEquals("https://radio.example.com/live.mp3", StreamQuality.limit("https://radio.example.com/live.mp3", 128))
    }

    @Test
    fun serverAddressesAreMatchedWholeAndTriedHomeFirst() {
        // :4533 isn't taken for :45330.
        assertTrue(ServerAddresses.startsWithBase("http://192.168.1.5:4533/rest/stream.view?id=1", "http://192.168.1.5:4533"))
        assertTrue(ServerAddresses.startsWithBase("http://192.168.1.5:4533", "http://192.168.1.5:4533"))
        assertFalse(ServerAddresses.startsWithBase("http://192.168.1.5:45330/rest", "http://192.168.1.5:4533"))
        // Home first, whatever the typed order.
        assertEquals(
            listOf("http://192.168.1.5:4533", "https://music.example.com"),
            ServerAddresses.byHomeNetworkFirst(listOf("https://music.example.com", "http://192.168.1.5:4533"))
        )
    }

    @Test
    fun serverLyricsBecomeLrcWhenTimed() {
        // Blank lines are dropped.
        assertEquals(
            "[01:02.50]Hello\n[00:00.00]World",
            lyricsText(listOf(62_500L to "Hello", 0L to "World", 3_000L to " "), timed = true)
        )
        assertEquals("Hello\nWorld", lyricsText(listOf(null to "Hello", 5L to "World"), timed = false))
        // One untimed line makes every line plain.
        assertEquals("Hello\nWorld", lyricsText(listOf(1_000L to "Hello", null to "World"), timed = true))
        assertEquals(null, lyricsText(emptyList(), timed = true))
    }

    @Test
    fun releaseNotesComeFromTheVersionsSection() {
        val changelog = "# Changelog\n\n## [1.1.0]\n\n* **Lyrics** sync.\n* Faster.\n\n## [1.0.0]\n\n* Old.\n"

        assertEquals(listOf(ReleaseSection(null, listOf("Lyrics sync.", "Faster."))), releaseNotesFrom(changelog, "1.1.0"))
        assertEquals(emptyList<String>(), releaseNotesFrom(changelog, "2.0.0"))

        // Notes before any section go in an untitled one.
        val notes = releaseNotesFrom(
            "## [2.0]\n* Faster\n### Lyrics\n* Words light up\n* **Bold** `code`\n### Empty\n## [1.0]\n* Old",
            "2.0"
        )
        assertEquals(
            listOf(
                ReleaseSection(null, listOf("Faster")),
                ReleaseSection("Lyrics", listOf("Words light up", "Bold code"))
            ),
            notes
        )
    }

    @Test
    fun aSkipAddsListeningTimeButNotAPlay() {
        val skip = Listen(at = 1_780_000_000_000L, title = "One", artist = "Ann", ms = 20_000, songId = "a", counted = false)

        val stats = monthlyStatsOf(listOf(skip), emptyMap()).getValue(skip.monthKey)

        assertEquals(null, stats.songPlayCounts["a"])
        assertEquals(20_000L, stats.listeningMs)
    }

    @Test
    fun theYearsRewindIsDueThroughJanuaryAndAMonthsForTwoWeeksFromThe2nd() {
        assertEquals(RecordPeriod.Year(2026), dueRewind(LocalDate.of(2026, 12, 31)))
        assertEquals(RecordPeriod.Year(2026), dueRewind(LocalDate.of(2027, 1, 10)))
        assertEquals(RecordPeriod.InMonth(YearMonth.of(2027, 1)), dueRewind(LocalDate.of(2027, 2, 2)))
        assertEquals(RecordPeriod.InMonth(YearMonth.of(2026, 11)), dueRewind(LocalDate.of(2026, 12, 15)))
        assertNull(dueRewind(LocalDate.of(2027, 2, 1)))
        assertNull(dueRewind(LocalDate.of(2027, 2, 16)))
    }

    @Test
    fun aMonthsNewArtistsLeaveOutThoseHeardInEarlierMonths() {
        fun at(month: YearMonth) = month.atDay(10).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val january = YearMonth.of(2027, 1)
        val february = january.plusMonths(1)
        val listens = listOf(
            Listen(at = at(january), title = "One", artist = "Ann", ms = 60_000),
            Listen(at = at(february), title = "Two", artist = "Ann", ms = 60_000),
            Listen(at = at(february), title = "Three", artist = "Bo", ms = 60_000),
            Listen(at = at(february.plusMonths(1)), title = "Four", artist = "Cy", ms = 60_000)
        )

        assertEquals(listOf("Bo"), newArtistsIn(february, february.plusMonths(1), listens, emptyMap(), emptyMap()).map { it.artist })
        assertEquals(setOf("Ann", "Bo"), newArtistsIn(january, february.plusMonths(1), listens, emptyMap(), emptyMap()).map { it.artist }.toSet())
    }

    @Test
    fun findsASongSentFromTheDesktopByTitleAndArtist() {
        val library = listOf(testSong("a", artist = "Ann", title = "One"), testSong("b", artist = "Bo", title = "Two"))

        val sent = listOf(HandoffTrack(" two", "BO "), HandoffTrack("Two", "Ann"), HandoffTrack("One", "ann"), HandoffTrack("TWO", "bo"))
        assertEquals(listOf("b", "a"), findAllInLibrary(sent, library).map { it.id })
    }

    @Test
    fun parsesDesktopRemoteAddress() {
        assertEquals(DesktopAddress("192.168.1.20", 47800, "ABC234"), parseDesktopAddress(" 192.168.1.20:47800#abc234 "))
        assertNull(parseDesktopAddress("192.168.1.20:47800"))
        assertNull(parseDesktopAddress("192.168.1.20#ABC234"))
        assertNull(parseDesktopAddress("192.168.1.20:70000#ABC234"))
        assertNull(parseDesktopAddress("192.168.1.20:47800#"))
    }

    @Test
    fun comparesReleaseVersions() {
        assertTrue(isNewer("1.4.0", "1.3.9"))
        assertFalse(isNewer("1.3.1", "1.3.1"))
        assertFalse(isNewer("1.3.0", "1.3.1"))
    }

    @Test
    fun musicBrainzMatchesTheLengthAndPrefersTheOriginalAlbum() {
        // The 4:00 live recording is skipped; the 1999 album beats a compilation.
        val search = """{"recordings": [
            {"score": 100, "title": "Song (Live)", "length": 240000, "artist-credit": [{"name": "Band"}],
             "releases": [{"title": "Live", "status": "Official"}]},
            {"score": 98, "title": "Song", "length": 201000,
             "artist-credit": [{"name": "Band", "joinphrase": " feat. "}, {"name": "Singer"}],
             "releases": [
                {"title": "Greatest Hits", "status": "Official", "date": "2005",
                 "release-group": {"primary-type": "Album", "secondary-types": ["Compilation"]}},
                {"title": "First Album", "status": "Official", "date": "2020", "release-group": {"primary-type": "Album"}},
                {"title": "First Album", "status": "Official", "date": "1999-03-01",
                 "release-group": {"primary-type": "Album"}}]}]}"""
        assertEquals(
            MusicBrainzTags("Song", "Band feat. Singer", "First Album", 1999),
            musicBrainzTagsFrom(search, title = "Song", durationMs = 200_000, album = "")
        )
        assertEquals("Greatest Hits", musicBrainzTagsFrom(search, title = "Song", durationMs = 200_000, album = "greatest hits")?.album)
        assertNull(musicBrainzTagsFrom(search, title = "Song", durationMs = 150_000, album = ""))
        // Takes the original's year, not a reissue's.
        assertEquals(1999, musicBrainzTagsFrom(search, title = "Song", durationMs = 200_000, album = "first album")?.year)
        // With only a live release, the album is left alone.
        assertEquals(MusicBrainzTags("Song (Live)", "Band"), musicBrainzTagsFrom(search, title = "Song", durationMs = 240_000, album = ""))
    }

    @Test
    fun fixTagsListsOnlyChangesThatMatter() {
        // Curly quotes, case and edition suffixes aren't changes.
        val tags = MusicBrainzTags("\u2019Cause I\u2019m a Man", "tame impala", "Currents", 2015)
        assertEquals(emptyList<TagChange>(), tagChanges("'Cause I'm a Man", "Tame Impala", "Currents (Deluxe)", 2020, tags))
        assertEquals(
            listOf(TagChange(TagField.TITLE, "A-Team", "The A Team"), TagChange(TagField.YEAR, "", "2011")),
            tagChanges("A-Team", "Ed Sheeran", "+", null, MusicBrainzTags("The A Team", "Ed Sheeran", "+", 2011))
        )
        // A remix isn't a title correction.
        assertEquals(emptyList<TagChange>(), tagChanges("Aa Jao", "Javed Ali", "", 2010, MusicBrainzTags("Aa Jao - Jhankar", "Javed Ali")))
        // A longer word isn't a version suffix.
        assertEquals(
            listOf(TagChange(TagField.TITLE, "Love", "Lovely")),
            tagChanges("Love", "Billie Eilish", "", 2018, MusicBrainzTags("Lovely", "Billie Eilish"))
        )
    }

    private fun serverSong(id: Int, title: String, album: String = "", durationMs: Long = 200_000L) =
        testSong("subsonic:$id").copy(title = title, artist = "Artist", album = album, durationMs = durationMs)

    private fun serverMatch(old: List<Song>, new: List<Song>) =
        ServerSongMatch("subsonic:", old.map { BackupSong(it.id, it.title, it.artist, it.album, it.durationMs) }, new)

    @Test
    fun songsOnAnotherServerAreFoundAndTheRestAreKept() {
        val old = listOf(serverSong(1, "Found"), serverSong(2, "Taken over"), serverSong(900, "Not there"))
        val match = serverMatch(old, listOf(serverSong(1, "Other"), serverSong(2, "Another"), serverSong(7, "found ")))
        assertFalse(match.sameSongs)
        assertEquals("subsonic:7", match.newId("subsonic:1"))
        // Its id now belongs to another song, so it's set aside.
        val aside = match.newId("subsonic:2")
        assertTrue(match.isFrom(aside) && !match.isInLibrary(aside))
        assertEquals("subsonic:40", serverMatch(emptyList(), listOf(serverSong(40, "Taken over"))).newId(aside))
        assertEquals(aside, match.newId(aside))
        // After a restore the backup's ids are already the new server's.
        val restored = serverMatch(emptyList(), listOf(serverSong(40, "Taken over"), serverSong(41, "From the backup")))
        assertEquals(listOf("subsonic:40", "subsonic:41", "local:1"), listOf(aside, "subsonic:41", "local:1").map(restored::foundAgain))
        assertEquals(listOf(true, false), listOf(aside, "subsonic:41").map(restored::isSetAside))
        // Back on the server it came from, only its title and artist are left to find it by.
        val gone = match.newId("subsonic:900")
        assertEquals("subsonic:900", serverMatch(listOf(serverSong(7, "Found")), old).newId(gone))
        assertEquals("local:1", match.newId("local:1"))
        assertEquals("jellyfin:1", match.newId("jellyfin:1"))
        // An unnamed song isn't lost or given to the song with its id.
        assertFalse(match.isInLibrary(serverMatch(emptyList(), listOf(serverSong(5, "Other"))).newId("subsonic:5")))
    }

    @Test
    fun aSharedTitleGoesByAlbumAndThenLength() {
        val old = listOf(serverSong(1, "Intro", "Second", 90_000L), serverSong(2, "Live", "Gone", 300_000L))
        val new = listOf(
            serverSong(11, "Intro", "First", 90_000L), serverSong(12, "Intro", "Second", 95_000L),
            serverSong(13, "Live", "A", 180_000L), serverSong(14, "Live", "B", 300_500L)
        )
        assertEquals("subsonic:12", serverMatch(old, new).newId("subsonic:1"))
        assertEquals("subsonic:14", serverMatch(old, new).newId("subsonic:2"))
    }

    @Test
    fun theSameServerAtANewAddressChangesNothing() {
        val old = (1..20).map { serverSong(it, "Song $it") }
        // One renamed, one deleted, one added.
        val match = serverMatch(old, old.drop(2) + serverSong(2, "Renamed") + serverSong(30, "New"))
        assertTrue(match.sameSongs)
        (old.map { it.id }).forEach { assertEquals(it, match.newId(it)) }
        // Only a download that's still the same song is kept.
        assertEquals(listOf(true, false, false), listOf("subsonic:3", "subsonic:2", "subsonic:1").map(match::isSameSong))
        // A song the saved names never had is checked by the title its download kept.
        val titles = mapOf("subsonic:30" to "New")
        assertFalse(match.leavingDownloads(titles::get)("subsonic:30"))
        assertTrue(match.leavingDownloads(mapOf("subsonic:30" to "Other")::get)("subsonic:30"))
        assertTrue(match.leavingDownloads { null }("subsonic:30"))
        assertTrue(serverMatch(old, (21..40).map { serverSong(it, "Other $it") }).leavingDownloads(titles::get)("subsonic:3"))
        val aside = serverMatch(listOf(serverSong(50, "New")), listOf(serverSong(50, "Other"))).newId("subsonic:50")
        assertEquals("subsonic:30", match.newId(aside))
        val home = StreamingServerConfig(serverUrl = "http://192.168.1.5:4533", username = "Sam", awayUrl = "https://music.example.com/")
        assertTrue(home.isSameAccountAs(StreamingServerConfig(serverUrl = "https://music.example.com", username = "sam")))
        assertFalse(home.isSameAccountAs(home.copy(username = "Alex")))
        assertFalse(home.copy(serverId = "a").isSameAccountAs(home.copy(serverId = "b")))
        assertTrue(home.copy(serverId = "a").isSameAccountAs(home))
        assertTrue(home.isSameAccountAs(StreamingServerConfig(serverUrl = "HTTPS://Music.example.com/", username = "Sam")))
        assertFalse(home.copy(serverUrl = "https://example.com/Music").isSameAccountAs(StreamingServerConfig(serverUrl = "https://example.com/music", username = "Sam")))
        assertFalse(home.isSameAccountAs(StreamingServerConfig(serverUrl = "http://192.168.1.6:4533", username = "Sam")))
    }

    @Test
    fun theCarOnlyUsesSavedSongsOfTheAccountSignedInNow() {
        val noAddress = org.mockito.Mockito.mock(Uri::class.java)
        val home = StreamingServerConfig(serverUrl = "http://192.168.1.5:4533", username = "Sam", connected = true)
        val saved = ServerSongs(home, listOf(BackupSong("subsonic:7", "Song", "Artist", "Album", 1_000L)))
        val songs = saved.ofAccount(home, MusicSource.Subsonic, noAddress)
        assertEquals(listOf("subsonic:7"), songs.map { it.id })
        assertEquals(MusicSource.Subsonic, songs.single().source)
        assertTrue(saved.ofAccount(home.copy(connected = false), MusicSource.Subsonic, noAddress).isEmpty())
        assertTrue(saved.ofAccount(home.copy(username = "Alex"), MusicSource.Subsonic, noAddress).isEmpty())
        assertTrue(null.ofAccount(home, MusicSource.Subsonic, noAddress).isEmpty())
    }

    @Test
    fun autoplayWithTheAppClosedKnowsASavedSongsGenreYearAndLike() {
        val home = StreamingServerConfig(serverUrl = "http://192.168.1.5:4533", username = "Sam", connected = true)
        val uri = org.mockito.Mockito.mock(Uri::class.java)
        val song = localSong("subsonic:7", "Song", 1_000).copy(source = MusicSource.Subsonic, genres = listOf("Jazz"), releaseYear = 1999, isFavorite = true)
        val saved = ServerSongs(home, emptyList(), listOf(song.saved()))
        val restored = saved.libraryOf(home).single().toSong(MusicSource.Subsonic, uri, uri)
        assertEquals(listOf("Jazz"), restored.genres)
        assertEquals(1999, restored.releaseYear)
        assertTrue(restored.isFavorite)
        assertEquals(uri, restored.artUri)
        assertTrue(saved.libraryOf(home.copy(connected = false)).isEmpty())
        assertTrue(saved.libraryOf(home.copy(username = "Alex")).isEmpty())
        assertTrue(null.libraryOf(home).isEmpty())
    }

    @Test
    fun playCountsSurviveASwitchOfServer() {
        val match = serverMatch(
            listOf(serverSong(1, "Same"), serverSong(2, "Same"), serverSong(3, "Gone")),
            listOf(serverSong(3, "Other"), serverSong(9, "Same"))
        )
        val month = MonthlyStats(
            songPlayCounts = mapOf("subsonic:1" to 2, "subsonic:2" to 3, "subsonic:3" to 4, "local:1" to 5), listeningMs = 10
        ).withSongIds(match::newId)
        assertEquals(14, month.songPlayCounts.values.sum())
        assertEquals(5, month.songPlayCounts["subsonic:9"])
        assertNull(month.songPlayCounts["subsonic:3"])
        // A play goes by its own title, as its id can be from an older server.
        assertEquals("subsonic:9", match.newId("subsonic:3", "Same", "Artist", ""))
    }

    @Test
    fun pairingShowsWhatTheDesktopAppShows() {
        // Same values as the desktop app's test.
        val fingerprint = sha256("example certificate".toByteArray()).joinToString(":") { "%02X".format(it) }
        assertEquals("B2JT", codeCheck("ABC234", fingerprint))
        val phone = "000102030405060708090a0b0c0d0e0f".nonceBytes()!!
        val computer = "101112131415161718191a1b1c1d1e1f".nonceBytes()!!
        assertEquals("be45cb2605bf36bebde684841a28f0fd43c69850a3dce5fedba69928ee3a8991", sha256(phone).toHex())
        assertEquals("179 574", pairingNumber(fingerprint, phone, computer))
        assertNull("10111213".nonceBytes())
        assertNull("zz1112131415161718191a1b1c1d1e1f".nonceBytes())
        listOf("abc234-b2jt", "ABC234B2JT", " ABC234 - B2JT ").forEach { assertEquals(TypedCode("ABC234", "B2JT"), TypedCode.of(it)) }
        assertEquals(TypedCode("ABC234", null), TypedCode.of("ABC234"))
    }

    @Test
    fun aRoomGuestWhoTricklesInTheirCodeIsCutOff() = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
        java.net.ServerSocket(0).use { server ->
            java.net.Socket("127.0.0.1", server.localPort).use { client ->
                val accepted = server.accept()
                val trickle = launch {
                    runCatching {
                        while (true) {
                            client.getOutputStream().write('A'.code)
                            delay(50)
                        }
                    }
                }
                val reader = accepted.getInputStream().bufferedReader()
                assertTrue(runCatching { closingAfter(300, accepted) { reader.readLineBounded(64_000) } }.isFailure)
                trickle.cancel()
            }
        }
    }

    @Test
    fun guestsTrustTheQuickestRecentPingForTheHostClock() {
        val clock = HostClock()
        assertNull(clock.offsetMs())
        // Host 5000 ms ahead: a 40 ms round trip, then a slow 300 ms one.
        clock.addSample(sentAtMs = 1_000, hostAtMs = 6_020, receivedAtMs = 1_040)
        clock.addSample(sentAtMs = 2_000, hostAtMs = 7_250, receivedAtMs = 2_300)
        assertEquals(5_000L, clock.offsetMs())
        // The quick ping ages out.
        repeat(8) { clock.addSample(sentAtMs = 10_000L + it, hostAtMs = 15_100L + it, receivedAtMs = 10_100L + it) }
        assertEquals(5_050L, clock.offsetMs())
    }

    @Test
    fun guestsCatchUpGentlyAndSeekOnlyWhenFarOutOrPaused() {
        assertEquals(0f, roomCatchUp(15, playing = true)!!, 0f)
        assertEquals(0.02f, roomCatchUp(-100, playing = true)!!, 1e-4f)
        assertEquals(-0.02f, roomCatchUp(100, playing = true)!!, 1e-4f)
        // The fastest catch-up closes the largest gap within ten seconds.
        assertEquals(0.04f, roomCatchUp(-400, playing = true)!!, 1e-4f)
        assertNull(roomCatchUp(-450, playing = true))
        assertNull(roomCatchUp(100, playing = false))
        assertEquals(0f, roomCatchUp(10, playing = false)!!, 0f)
    }

    @Test
    fun boundsProtocolLines() {
        assertEquals("room-code", BufferedReader(StringReader("room-code\r\n")).readLineBounded(16))
        assertThrows(IOException::class.java) {
            BufferedReader(StringReader("too-long")).readLineBounded(3)
        }
    }

    @Test
    fun validatesRelayOffsetsAndCredentialMigration() {
        assertFalse(isInvalidLocalRange(0, null))
        assertTrue(isInvalidLocalRange(1, null))
        assertFalse(isInvalidLocalRange(2, 3))
        assertTrue(isInvalidLocalRange(3, 3))
        assertTrue(ByteArrayInputStream(byteArrayOf(1, 2, 3)).skipFully(3))
        assertFalse(ByteArrayInputStream(byteArrayOf(1, 2, 3)).skipFully(4))
        assertEquals("legacy", credentialToMigrate("legacy", null))
        assertNull(credentialToMigrate("legacy", "encrypted"))
    }

    @Test
    fun restoresPersistedCustomizationOrderAndArtworkAccent() {
        assertEquals(
            listOf(
                DefaultLibraryTab.ALBUMS, DefaultLibraryTab.GENRES, DefaultLibraryTab.PLAYLISTS,
                DefaultLibraryTab.FOLDERS, DefaultLibraryTab.SONGS, DefaultLibraryTab.ARTISTS
            ),
            orderedEnumValues("ALBUMS,SONGS,ALBUMS,REMOVED", DefaultLibraryTab.entries)
        )
        // A section added later goes where it belongs in an older saved order.
        assertEquals(
            listOf(HomeSection.FORGOTTEN_FAVORITES, HomeSection.RECENTLY_PLAYED, HomeSection.ON_THIS_DAY, HomeSection.HEAVY_ROTATION, HomeSection.RECENTLY_ADDED),
            orderedEnumValues("FORGOTTEN_FAVORITES,RECENTLY_PLAYED,HEAVY_ROTATION,RECENTLY_ADDED", HomeSection.entries)
        )

        val accent = artworkAccentFromPixels(IntArray(16) { 0xFFFF3020.toInt() })
        assertTrue(accent != null && (accent shr 16 and 0xFF) > (accent and 0xFF))
        assertNull(artworkAccentFromPixels(IntArray(16) { 0xFF777777.toInt() }))
        assertEquals(ThemeAccent.RECORD_RED.colorValue, normalizeArtworkAccent(0.5, 0.5, 0.5))
        assertFalse(isSeekablePlayback(0L))
        assertTrue(isSeekablePlayback(1L))
    }

    @Test
    fun systemThemeFollowsTheDeviceWithTheLastDarkThemePicked() {
        val system = AppPreferences(appTheme = AppTheme.SYSTEM, systemDarkTheme = AppTheme.PURE_BLACK)
        assertEquals(AppTheme.PURE_BLACK, system.shownTheme(systemDark = true))
        assertEquals(AppTheme.LIGHT, system.shownTheme(systemDark = false))
        assertEquals(AppTheme.DARK, AppPreferences(appTheme = AppTheme.DARK).shownTheme(systemDark = false))
    }

    @Test
    fun appKeySignInSendsOnlyTheKey() {
        val keyed = SubsonicApiClient("https://music.example.com/", SubsonicSignIn.AppKey("k3y")).urlBuilder("ping.view").build()
        val client = SubsonicApiClient("https://music.example.com/", SubsonicSignIn.AppKey("k3y"))
        for (id in listOf("al-12_0", "a b&c=d/é+%")) {
            assertEquals(client.urlBuilder("stream.view").build().queryParameterNames + "id", client.streamUrl(id).toHttpUrl().queryParameterNames)
            assertEquals(id, client.streamUrl(id).toHttpUrl().queryParameter("id"))
            assertEquals(id, coverId(client.coverArtUrl(id)))
        }
        assertEquals("k3y", keyed.queryParameter("apiKey"))
        assertTrue(listOf("u", "t", "s", "p").none { keyed.queryParameter(it) != null })
        val password = SubsonicApiClient("https://music.example.com", SubsonicSignIn.Password("ann", "pw")).urlBuilder("ping.view").build()
        assertEquals("ann", password.queryParameter("u"))
        assertEquals(null, password.queryParameter("apiKey"))
    }

    @Test
    fun readsSoundsAlikeMatches() {
        val body = """{"subsonic-response":{"status":"ok","sonicMatch":[{"entry":{"id":"7","title":"Smoke","artist":"Ann","bitDepth":16},"similarity":0.95}]}}"""
        val matches = sharedJson.decodeFromString(SubsonicEnvelope.serializer(), body).response.sonicMatch
        assertEquals(listOf("7" to 0.95), matches.map { it.entry.id to it.similarity })
    }

    @Test
    fun findsTheHostsSongsInTheGuestsLibrary() {
        val library = List(500) { testSong("$it", artist = "Artist", title = "Song $it") }
        val tracks = library.takeLast(100).map { RoomTrack(" ${it.title.uppercase()}", it.artist, it.album, it.durationMs + 1_000) }
        val matched = matchRoomTracks(tracks + RoomTrack("Song 1", "Somebody else", "", 0), library)
        assertEquals(library.takeLast(100).map { it.id }, matched.values.map { it.id })
    }

    @Test
    fun spreadsTwoSongsAwayFromThePreviousArtist() {
        val spread = SmartShuffle.spreadArtists(
            mutableListOf(testSong("1", artist = "Ann"), testSong("2", artist = "Bo")),
            previousSong = testSong("0", artist = "Ann")
        )
        assertEquals(listOf("2", "1"), spread.map { it.id })
    }

    @Test
    fun countsSongsPlayedWithinHalfAnHourOfTheSeed() {
        val seed = testSong("seed", artist = "A", title = "Seed")
        fun listen(minute: Long, title: String, artist: String = "B") = Listen(at = minute * 60_000L, title = title, artist = artist, ms = 1L)
        val hints = listeningAround(
            listOf(seed),
            listOf(
                listen(0, "Before"),
                listen(20, "Seed", "A"),
                listen(45, "After"),
                listen(60, "Too late"),
                listen(100, "Seed", "A"),
                listen(110, "After"),
                listen(115, "Total", "B").copy(plays = 3),
                listen(118, "After").copy(counted = false)
            ),
            now = 24 * 60 * 60_000L + 50 * 60_000L
        )
        assertEquals(mapOf(songMatchKey("Before", "B") to 1, songMatchKey("After", "B") to 2), hints.playedTogether.single())
        assertEquals(setOf(songMatchKey("Too late", "B"), songMatchKey("Seed", "A"), songMatchKey("After", "B")), hints.playedRecently)
        assertEquals(mapOf(songMatchKey("After", "B") to 1 / 7.0), hints.skipRates)
    }

    @Test
    fun musicCarriesOnAfterClosingOnlyWhenAskedToAndPlaying() {
        val ready = Player.STATE_READY
        assertTrue(carriesOnWhenClosed(true, true, ready, "local:1"))
        assertTrue(carriesOnWhenClosed(true, true, Player.STATE_BUFFERING, "local:1"))
        assertFalse(carriesOnWhenClosed(false, true, ready, "local:1"))
        assertFalse(carriesOnWhenClosed(true, false, ready, "local:1"))
        assertFalse(carriesOnWhenClosed(true, true, Player.STATE_IDLE, "local:1"))
        assertFalse(carriesOnWhenClosed(true, true, Player.STATE_ENDED, "local:1"))
        assertFalse(carriesOnWhenClosed(true, true, ready, ROOM_SONG_PREFIX + "song"))
        assertFalse(carriesOnWhenClosed(true, true, ready, null))
    }

    @Test
    fun autoplayPicksEverySongOnceAndNoneAlreadyInTheQueue(): Unit = runBlocking {
        val stats = org.mockito.Mockito.mock(ListeningStatsRepository::class.java)
        org.mockito.Mockito.`when`(stats.listens).thenReturn(flowOf(emptyList()))
        org.mockito.Mockito.`when`(stats.monthlyStats).thenReturn(flowOf(emptyMap()))
        val songs = (1..5).map { testSong("$it", title = "Song $it") }
        val picker = AutoplayPicker(stats)
        assertEquals(listOf("3", "4", "5"), picker.pick(songs, listOf(songs[1]), setOf("1"), emptySet(), songs[1]).map { it.id }.sorted())
        assertEquals(emptyList<Song>(), picker.pick(songs, listOf(songs[1]), songs.map { it.id }.toSet(), emptySet(), songs[1]))
        assertEquals(listOf("5"), picker.pick(songs, listOf(songs[1]), setOf("1"), setOf("3", "4"), songs[1]).map { it.id })
        assertEquals(listOf("3", "4", "5"), picker.pick(songs, listOf(songs[1]), setOf("1"), setOf("3", "4", "5"), songs[1]).map { it.id }.sorted())
        val copies = songs.map { it.copy(id = "server${it.id}") }
        assertEquals(
            listOf("Song 3", "Song 4", "Song 5"),
            picker.pick(songs + copies, listOf(songs[1]), setOf("1"), emptySet(), songs[1]).map { it.title }.sorted()
        )
        // From one source only, a copy of a queued song in another still counts.
        assertEquals(
            listOf("3", "4", "5"),
            picker.pick(songs + copies, listOf(songs[1]), setOf("server1"), emptySet(), songs[1], from = songs).map { it.id }.sorted()
        )
        val ann = (100..139).map { testSong("$it", title = "Song $it", artist = "Ann") }
        val related = (200..229).map { testSong("$it", title = "Song $it", artist = "Artist $it").copy(genres = listOf("Jazz")) }
        val far = (300..499).map { testSong("$it", title = "Song $it", artist = "Artist $it") }
        val seed = testSong("seed", artist = "Ann").copy(genres = listOf("Jazz"))
        val mix = picker.pick(far + ann + related, listOf(seed), emptySet(), emptySet(), null)
        assertEquals(20, mix.size)
        assertTrue(mix.none { it in far })
        assertTrue(mix.count { it in ann } <= 6)
        val soundsAlike = ann.associate { it.id to 0.9 }
        assertTrue(picker.pick(far + ann + related, listOf(seed), emptySet(), emptySet(), null, soundsAlike).count { it in ann } <= 6)
    }

    @Test
    fun songOnThePhoneAndAServerPlaysOnceFromTheChosenSource() {
        val phone = listOf("One", "Two").map { testSong("local:$it", title = it) }
        val server = phone.map { it.copy(id = "jellyfin:${it.title}", source = MusicSource.Jellyfin) }
        val otherAlbum = server[0].copy(id = "jellyfin:live", album = "Live")
        val mixed = listOf(phone[0], server[0], otherAlbum, phone[1], server[1], phone[1])
        assertEquals(listOf(phone[0], otherAlbum, phone[1], phone[1]) to 2, mixed.withoutCopies(3))
        assertEquals(listOf(server[0], otherAlbum, server[1]) to 2, mixed.withoutCopies(4))
        assertEquals(listOf(phone[0], otherAlbum, phone[1], phone[1]) to 4, mixed.withoutCopies(mixed.size))
        assertEquals(server to 1, server.withoutCopies(1))
    }

    @Test
    fun songsAddedByHandGoAheadOfAutoplayPicks() {
        val queue = ('a'..'e').map { testSong("$it") }
        assertEquals(3, endOfChosen(queue, 0, setOf("d", "e")))
        assertEquals(5, endOfChosen(queue, 0, emptySet()))
        assertEquals(5, endOfChosen(queue, 4, setOf("d", "e")))
        assertEquals(5, endOfChosen(queue, 0, setOf("c")))
    }

    @Test
    fun classifiesExtendedCutsAtFiveMinuteBoundary() {
        assertFalse(isExtendedCut(4 * 60_000L + 59_000L))
        assertFalse(isExtendedCut(5 * 60_000L))
        assertTrue(isExtendedCut(5 * 60_000L + 1_000L))
    }

    @Test
    fun retainsArtworkThumbnailsWhenUiIsHiddenButNotUnderMemoryPressure() {
        for (level in listOf(0, 5, 9, 20, 39)) {
            assertFalse("trim level $level", shouldClearArtworkThumbnails(level))
        }
        for (level in listOf(10, 15, 19, 40, 60, 80)) {
            assertTrue("trim level $level", shouldClearArtworkThumbnails(level))
        }
    }

    @Test
    fun tracksSessionSkipsWithCooldown() {
        var simulatedTime = 10_000L
        val tracker = SessionSkipTracker(clock = { simulatedTime }, cooldownMs = 30_000L)

        tracker.recordSkip("song-skip", elapsedMs = 5_000L, durationMs = 180_000L)
        tracker.recordSkip("song-normal", elapsedMs = 60_000L, durationMs = 180_000L)
        assertEquals(setOf("song-skip"), tracker.skippedSongIds())

        simulatedTime += 35_000L
        assertEquals(emptySet<String>(), tracker.skippedSongIds())
    }

    @Test
    fun smartShuffleDefersSkippedAndAvoidsArtistClusters() {
        val s1 = testSong("1", artist = "Artist A")
        val s2 = testSong("2", artist = "Artist A")
        val s3 = testSong("3", artist = "Artist B")
        val s4 = testSong("4", artist = "Artist C")

        val shuffledUpcoming = SmartShuffle.shuffleUpcoming(
            upcoming = listOf(s1, s2, s3, s4),
            skippedIds = setOf("1")
        )
        assertEquals("1", shuffledUpcoming.last().id)

        val (shuffledAll, _) = SmartShuffle.shuffleAll(
            songs = listOf(s1, s2, s3, s4),
            recentHistory = listOf(s1)
        )
        assertFalse(shuffledAll.first().id == "1")

        val multiSongs = listOf(
            testSong("1", artist = "Beatles"),
            testSong("2", artist = "Beatles"),
            testSong("3", artist = "Beatles"),
            testSong("4", artist = "Pink Floyd"),
            testSong("5", artist = "Queen"),
            testSong("6", artist = "Radiohead")
        )
        val (antiClustered, _) = SmartShuffle.shuffleAll(multiSongs)
        for (i in 0 until antiClustered.size - 1) {
            if (antiClustered[i].artist == "Beatles") {
                assertFalse(antiClustered[i + 1].artist == "Beatles")
            }
        }
    }

    @Test
    fun duplicatesMatchTitleAndArtistIgnoringCaseWhenDurationsAreClose() {
        val groups = findDuplicateGroups(listOf(
            testSong("a", artist = "Ann", title = "One", durationMs = 200_000L),
            testSong("b", artist = "ann ", title = "ONE", durationMs = 201_500L),
            testSong("c", artist = "Ann", title = "One (Live)", durationMs = 200_000L),
            testSong("d", artist = "Bo", title = "Two", durationMs = 180_000L),
            testSong("e", artist = "Bo", title = "Two", durationMs = 240_000L),
            testSong("f", artist = "Ann", title = "One", durationMs = 300_000L),
            testSong("g", artist = "Cy", title = "One", durationMs = 100_500L),
            testSong("h", artist = "Cy", title = "One", durationMs = 100_000L),
            testSong("i", artist = "Dee", title = "Three", durationMs = 200_000L),
            testSong("j", artist = "Dee", title = "Three", durationMs = 202_900L),
            testSong("k", artist = "Dee", title = "Three", durationMs = 205_800L)
        ))
        assertEquals(listOf(listOf("a", "b"), listOf("h", "g"), listOf("i", "j")), groups.map { group -> group.map { it.id } })
    }

    @Test
    fun aComputerListenFetchedAgainUnderANewSongIdIsTheSameListen() {
        val first = Listen(1_790_371_833_778L, "Show Me Love", "Tyla", ms = 180_000L, songId = "local:1000335839")
        val again = first.copy(songId = "local:1000343687")
        assertEquals(first.identity, again.identity)
        val unique = listOf(first, again).distinctBy { it.identity }
        assertEquals(1, monthlyStatsOf(unique, emptyMap()).values.sumOf { it.songPlayCounts.values.sum() })
    }

    @Test
    fun lyricMatchesRankWordsInOrderFirst() {
        val songs = listOfNotNull(
            songLyrics(testSong("a"), "[ar:Queen]\n[00:01.00]Don't stop me now\n[00:04.00]Having a time"),
            songLyrics(testSong("b"), "Now stop, me don't"),
            songLyrics(testSong("c"), "Stopping by")
        )
        val hits = lyricMatches(songs, "DONT stop me")
        assertEquals(listOf("a", "b"), hits.map { it.song.id })
        assertEquals("Don't stop me now", hits.first().line)
        assertEquals(listOf("c"), lyricMatches(songs, "stopp").map { it.song.id })
        assertTrue(lyricMatches(songs, "me").isEmpty())
        assertEquals("cafe", foldedForSearch("Café!"))
    }

    @Test
    fun milestonesAreDatedByTheListenThatReachedThem() {
        val minute = 60_000L
        val listens = (1..120).map { Listen(at = it * 1000L, title = "Song $it", artist = "Artist", ms = minute, counted = it % 2 == 0) }
        val reached = milestonesReached(listens.shuffled())
        assertEquals(listOf(Milestone(MilestoneType.MINUTES_PLAYED, 100L, 100_000L)), reached.filter { it.type == MilestoneType.MINUTES_PLAYED })
        assertEquals(emptyList<Milestone>(), reached.filter { it.type == MilestoneType.SONGS_PLAYED })
        // A kept month counts at its start, in order with the listens.
        val month = MonthlyStats(listeningMs = 50 * minute)
        val carried = milestonesReached(listens.map { it.copy(at = it.at + 2_000_000_000_000L) }, mapOf("1970-01" to month))
        assertEquals(2_000_000_050_000L, carried.first { it.type == MilestoneType.MINUTES_PLAYED }.reachedAtMs)
        val older = milestonesReached(listens, mapOf("2040-01" to month)).filter { it.type == MilestoneType.MINUTES_PLAYED }
        assertEquals(listOf(100L), older.map { it.thresholdValue })
        assertEquals(100_000L, older.single().reachedAtMs)
        // A year known only from kept totals still reaches milestones.
        val keptOnly = milestonesReached(emptyList(), mapOf("2025-03" to MonthlyStats(listeningMs = 100 * minute)))
        assertEquals(listOf(100L), keptOnly.filter { it.type == MilestoneType.MINUTES_PLAYED }.map { it.thresholdValue })
    }

    @Test
    fun historyImportReadsEachServicesDownload() {
        val library = testSong("s1", artist = "Daft Punk & Pharrell", title = "Get Lucky", durationMs = 200_000)
        fun read(vararg files: Pair<String, String>) = HistoryImport(librarySongFinder(listOf(library)))
            .apply { files.forEach { (name, text) -> add(name, text.byteInputStream()) } }.listens()
        fun read(name: String, text: String) = read(name to text)

        // Timed at the end; a play once most is heard; podcasts skipped.
        val streams = read("Streaming_History_Audio_2024.json", """[
            {"ts":"2024-03-01T10:03:20Z","ms_played":200000,"master_metadata_track_name":"Get Lucky","master_metadata_album_artist_name":"Daft Punk","master_metadata_album_album_name":"RAM"},
            {"ts":"2024-03-01T10:05:00Z","ms_played":20000,"master_metadata_track_name":"Other","master_metadata_album_artist_name":"Someone"},
            {"ts":"2024-03-01T11:00:00Z","ms_played":900000,"master_metadata_track_name":null,"episode_name":"A podcast"}
        ]""")
        assertEquals(2, streams.size)
        assertEquals(Instant.parse("2024-03-01T10:00:00Z").toEpochMilli(), streams[0].at)
        assertEquals("s1", streams[0].songId)
        assertTrue(streams[0].counted)
        assertFalse(streams[1].counted)

        // Timed to the minute.
        val year = read("StreamingHistory_music_0.json", """[{"endTime":"2024-03-01 10:05","artistName":"Someone","trackName":"Other","msPlayed":45000}]""")
        assertEquals(Instant.parse("2024-03-01T10:04:15Z").toEpochMilli(), year.single().at)
        assertTrue(year.single().counted)

        // One a line in some exports.
        val scrobbles = read("listens.jsonl", """{"listened_at":1709287200,"track_metadata":{"artist_name":"Someone","track_name":"Other","additional_info":{"duration_ms":180000}}}""")
        assertEquals(1_709_287_200_000L, scrobbles.single().at)
        assertEquals(180_000L, scrobbles.single().ms)
        // A truncated file stops the import.
        val scrobble = """{"listened_at":1709287200,"track_metadata":{"artist_name":"Someone","track_name":"Other"}}"""
        assertEquals(2, read("listens.jsonl", "$scrobble\n$scrobble").size)
        assertThrows(Exception::class.java) { read("listens.jsonl", "$scrobble\n{\"listened_at\":17092") }

        // Only music app plays, by the artist's channel.
        val watched = read("watch-history.json", """[
            {"header":"YouTube Music","title":"Watched Get Lucky","titleUrl":"https://music.youtube.com/watch?v=x","subtitles":[{"name":"Daft Punk - Topic"}],"time":"2024-03-01T12:00:00.000Z"},
            {"header":"YouTube","title":"Watched a video","titleUrl":"https://www.youtube.com/watch?v=y","subtitles":[{"name":"Channel"}],"time":"2024-03-01T12:10:00Z"}
        ]""")
        assertEquals("Daft Punk", watched.single().artist)
        assertEquals(200_000L, watched.single().ms)

        // A quoted title and an artist left for the library.
        val plays = read("Play Activity.csv", "Song Name,Event Start Timestamp,Play Duration Milliseconds,Media Duration In Milliseconds\n" +
            "Get Lucky,2024-03-01T09:00:00Z,190000,200000\n" +
            "\"Hello, World\",2024-03-01T09:10:00Z,1000,200000\n")
        assertEquals("Daft Punk & Pharrell", plays.single().artist)
        assertTrue(plays.single().counted)

        // Hours in UTC; a skip keeps only its time.
        val dailyCsv = "Track Description,Date Played,Hours,Play Duration Milliseconds,Play Count\n" +
            "Someone - Other,20240301,9,360000,2\n" +
            "Someone - Other,20240301,9,20000,0\n"
        val daily = read("Play History Daily Tracks.csv", dailyCsv)
        assertEquals(listOf(true, true, false), daily.map { it.counted })
        assertEquals(180_000L, daily[0].ms)
        assertEquals(Instant.parse("2024-03-01T09:00:00Z").toEpochMilli(), daily[0].at)
        assertEquals(3, daily.map { it.at }.toSet().size)
        // The same day in two downloads counts once.
        assertEquals(3, read("Play History Daily Tracks.csv" to dailyCsv, "Play History Daily Tracks.csv" to dailyCsv).size)

        // Daily plays take exact times from the play-by-play file.
        val both = read(
            "Play Activity.csv" to "Song Name,Event Start Timestamp,Play Duration Milliseconds\n" +
                "Other,2024-03-01T09:12:30Z,180000\nOther,2024-03-01T09:40:00Z,180000\n",
            "Play History Daily Tracks.csv" to dailyCsv
        )
        assertEquals(3, both.size)
        assertEquals(Instant.parse("2024-03-01T09:12:30Z").toEpochMilli(), both[0].at)
        assertEquals(Instant.parse("2024-03-01T09:40:00Z").toEpochMilli(), both[1].at)

        // The same plays timed slightly differently are kept once.
        val again = read(
            "Streaming_History_Audio_2024.json",
            """[{"ts":"2024-03-01T10:04:52Z","ms_played":45000,"master_metadata_track_name":"Other","master_metadata_album_artist_name":"Someone"}]"""
        )
        assertEquals(1, HistoryImport.withoutRepeats(year + again, emptyList()).size)
        // A short interlude played twice is two plays.
        val interlude = Listen(at = 0L, title = "Interlude", artist = "Someone", ms = 40_000L)
        assertEquals(2, HistoryImport.withoutRepeats(listOf(interlude, interlude.copy(at = 40_000L)), emptyList()).size)
        // A skip then the whole song: both kept.
        val skip = Listen(at = 0L, title = "Other", artist = "Someone", ms = 10_000L, counted = false)
        val full = skip.copy(at = 10_000L, ms = 200_000L, counted = true)
        assertEquals(listOf(false, true), HistoryImport.withoutRepeats(listOf(skip, full), emptyList()).map { it.counted })
        // A close skip and play from two downloads are one play.
        val longSkip = skip.copy(ms = 30_000L)
        assertEquals(listOf(full), HistoryImport.withoutRepeats(listOf(longSkip, full), emptyList()))
        // Same time exactly is the same play, even with no length.
        val noLength = Listen(at = 5_000L, title = "Other", artist = "Someone", ms = 0L, imported = true)
        assertEquals(0, HistoryImport.withoutRepeats(listOf(noLength), listOf(noLength)).size)
        // Two minutes apart on a five-minute play is one play.
        val fiveMinutes = Listen(at = 0L, title = "Long", artist = "Someone", ms = 300_000L, imported = true)
        assertEquals(1, HistoryImport.withoutRepeats(listOf(fiveMinutes, fiveMinutes.copy(at = 120_000L)), emptyList()).size)
        // The lowest number is as broken as the highest.
        assertEquals(0, read("Play History Daily Tracks.csv", "Track Description,Date Played,Hours,Play Duration Milliseconds,Play Count\nSomeone - Other,20240305,9,-9223372036854775808,1\n").sumOf { it.ms })
        // Beside both a logged skip and play, it is that play.
        val loggedPlay = full.copy(imported = true)
        val skipLogged = longSkip.copy(at = full.at - 2_000L, imported = true)
        assertEquals(0, HistoryImport.withoutRepeats(listOf(full.copy(at = full.at + 1_000L)), listOf(skipLogged, loggedPlay)).size)
        // Matched however the download credits artists.
        val loggedHere = Listen(at = 300_000L, title = "Other", artist = "Someone", ms = 200_000L, songId = "s2")
        val credited = loggedHere.copy(at = 200_000L, artist = "Someone & Friend", imported = true)
        assertEquals(0, HistoryImport.withoutRepeats(listOf(credited), listOf(loggedHere)).size)
        // A stream skipped at once isn't listening.
        assertEquals(0, read("Streaming_History_Audio_2024.json", """[{"ts":"2024-03-01T10:00:00Z","ms_played":500,"master_metadata_track_name":"Other","master_metadata_album_artist_name":"Someone"}]""").size)

        // The other play doesn't land on the exact start.
        val oneExact = read(
            "Play Activity.csv" to "Song Name,Event Start Timestamp,Play Duration Milliseconds\nOther,2024-03-01T09:00:00Z,180000\n",
            "Play History Daily Tracks.csv" to
                "Track Description,Date Played,Hours,Play Duration Milliseconds,Play Count\nSomeone - Other,20240301,9,360000,2\n"
        )
        assertEquals(2, oneExact.map { it.at }.toSet().size)
        assertEquals(2, HistoryImport.withoutRepeats(oneExact, emptyList()).size)

        // Uncovered days come from the play-by-play file.
        val spaced = read(
            "Play History Daily Tracks.csv" to "Track Description,Date Played,Hours,Play Duration Milliseconds,Play Count\n" +
                "Someone - Other,20240305,9,400000,2\n",
            "Play Activity.csv" to "Song Name,Artist Name,Event Start Timestamp,Play Duration Milliseconds\n" +
                "Other,Someone,2024-03-05T09:00:00Z,200000\nOther,Someone,2024-03-06T08:00:00Z,200000\n"
        )
        assertEquals(3, spaced.size)
        assertEquals(3, HistoryImport.withoutRepeats(spaced, emptyList()).size)
        // Spread over hours before doubling up; a broken length is 0.
        val twoHours = read(
            "Play History Daily Tracks.csv",
            "Track Description,Date Played,Hours,Play Duration Milliseconds,Play Count\nSomeone - Other,20240305,\"9,10\",450000,3\n"
        )
        val nine = Instant.parse("2024-03-05T09:00:00Z").toEpochMilli()
        assertEquals(listOf(nine, nine + 3_600_000L, nine + 180_000L), twoHours.map { it.at })
        // Two eight-minute plays in an hour stay two.
        val longPlays = read(
            "Play History Daily Tracks.csv",
            "Track Description,Date Played,Hours,Play Duration Milliseconds,Play Count\nSomeone - Other,20240305,9,960000,2\n"
        )
        assertEquals(listOf(nine, nine + 480_000L), longPlays.map { it.at })
        assertEquals(2, HistoryImport.withoutRepeats(longPlays, emptyList()).size)
        // Already imported from its scrobble, so not added again.
        val scrobbleImported = Listen(at = nine + 150_000L, title = "Other", artist = "Someone", ms = 300_000L, imported = true)
        val playedThere = Listen(at = nine + 300_000L, title = "Other", artist = "Someone", ms = 300_000L)
        val playedLater = playedThere.copy(at = nine + 900_000L)
        assertEquals(listOf(playedLater), HistoryImport.withoutImportedCopies(listOf(playedThere, playedLater), listOf(scrobbleImported)))
        assertEquals(0, read("Play History Daily Tracks.csv", "Track Description,Date Played,Hours,Play Duration Milliseconds,Play Count\nSomeone - Other,20240305,9,9999999999999999,0\n").size)

        // A logged listen covers the whole song before its end time.
        val ended = Instant.parse("2024-06-01T12:05:00Z").toEpochMilli()
        val logged = Listen(at = ended, title = "Long", artist = "Someone", ms = 300_000L)
        val scrobbled = logged.copy(at = ended - 150_000L)
        val later = logged.copy(at = ended + 300_000L)
        assertEquals(listOf(later), HistoryImport.withoutRepeats(listOf(scrobbled, later), listOf(logged)))
        // An earlier import is timed at its start, so plays just before and right after are kept.
        val playBefore = logged.copy(at = ended - 300_000L)
        assertEquals(listOf(playBefore), HistoryImport.withoutRepeats(listOf(playBefore), listOf(logged)))
        val short = Listen(at = 40_000L, title = "Interlude", artist = "Someone", ms = 40_000L)
        assertEquals(1, HistoryImport.withoutRepeats(listOf(short.copy(at = 80_000L)), listOf(short)).size)
        assertEquals(1, HistoryImport.withoutRepeats(listOf(short.copy(at = 42_000L)), listOf(short)).size)
        // The same import read again is the same play.
        val importedShort = short.copy(imported = true)
        assertEquals(0, HistoryImport.withoutRepeats(listOf(importedShort.copy(at = 45_000L)), listOf(importedShort)).size)
        // An imported listen covers time after its start.
        val importedPlay = logged.copy(imported = true)
        assertEquals(listOf(playBefore), HistoryImport.withoutRepeats(listOf(playBefore, logged.copy(at = ended + 150_000L)), listOf(importedPlay)))
        // The next play, starting as it ends, is its own.
        val playAfter = logged.copy(at = ended + 300_000L)
        assertEquals(listOf(playAfter), HistoryImport.withoutRepeats(listOf(playAfter), listOf(importedPlay)))
        // A play inside a logged skip is kept; a skip inside a play isn't.
        val loggedSkip = logged.copy(counted = false)
        assertEquals(listOf(scrobbled), HistoryImport.withoutRepeats(listOf(scrobbled), listOf(loggedSkip)))
        assertEquals(0, HistoryImport.withoutRepeats(listOf(scrobbled.copy(counted = false)), listOf(logged)).size)
        assertTrue(spaced.all { it.imported })
        // One artist's day doesn't hide another's same-titled song.
        val twoArtists = read(
            "Play History Daily Tracks.csv" to "Track Description,Date Played,Hours,Play Duration Milliseconds,Play Count\n" +
                "Someone - Other,20240305,9,200000,1\nSomeone Else - Other,20240305,9,200000,1\n",
            "Play Activity.csv" to "Song Name,Artist Name,Event Start Timestamp,Play Duration Milliseconds\n" +
                "Other,Third,2024-03-05T14:00:00Z,200000\nOther,Someone,2024-03-05T09:00:00Z,200000\n"
        )
        assertEquals(listOf("Someone", "Someone Else", "Third"), twoArtists.map { it.artist })
        // A broken length isn't counted.
        assertTrue(read("listens.jsonl", """{"listened_at":1709287200,"track_metadata":{"artist_name":"Someone","track_name":"Other","additional_info":{"duration_ms":1e300}}}""").single().ms < 1_000_000_000L)
        // A kept month's total doesn't cover the time before it.
        val monthTotal = logged.copy(at = ended + 3_600_000L, ms = 36_000_000L, plays = 120)
        assertEquals(2, HistoryImport.withoutRepeats(listOf(scrobbled, later), listOf(monthTotal)).size)

        // Two artists' same title in an hour: neither takes the exact start.
        val sameTitle = read(
            "Play Activity.csv" to "Song Name,Event Start Timestamp,Play Duration Milliseconds\nOther,2024-03-01T09:30:00Z,180000\n",
            "Play History Daily Tracks.csv" to "Track Description,Date Played,Hours,Play Duration Milliseconds,Play Count\n" +
                "Someone - Other,20240301,9,180000,1\nSomeone Else - Other,20240301,9,180000,1\n"
        )
        assertEquals(2, sameTitle.size)
        assertTrue(sameTitle.none { it.at == Instant.parse("2024-03-01T09:30:00Z").toEpochMilli() })

        assertEquals(
            listOf(listOf("a", "b,c", "d\"e"), listOf("f", "", "g")),
            csvRows(java.io.StringReader("a,\"b,c\",\"d\"\"e\"\r\nf,,g")).toList()
        )
    }

    @Test
    fun restoringABackupKeepsPlaylistsMadeSince() {
        val inBoth = Playlist(id = "a", name = "Now", songIds = listOf("s2"))
        val madeSince = Playlist(id = "b", name = "New")
        val onlyInBackup = Playlist(id = "c", name = "Old")
        val restored = withRestored(listOf(inBoth, madeSince), listOf(inBoth.copy(name = "Then"), onlyInBackup))
        assertEquals(listOf("Then", "New", "Old"), restored.map { it.name })
    }

    @Test
    fun importedPlaylistsAddToSameNamedOnesWithoutLosingSongs() {
        val mine = Playlist(id = "a", name = "Mix", songIds = listOf("s1", "s9"))
        val smart = Playlist(id = "b", name = "Recent", isSmart = true)
        val imported = listOf(
            Playlist(name = "Mix", songIds = listOf("s2", "s1")),
            Playlist(name = "Mix", songIds = listOf("s3")),
            Playlist(name = "Recent", songIds = listOf("s4")),
            Playlist(name = "Empty")
        )
        val merged = withImported(listOf(mine, smart), imported)
        assertEquals(listOf("Mix", "Recent", "Mix", "Recent"), merged.map { it.name })
        assertEquals(listOf("s1", "s9", "s2"), merged[0].songIds)
        assertEquals(listOf("s3"), merged[2].songIds)
        assertEquals(merged.map { it.songIds }, withImported(merged, imported).map { it.songIds })
    }

    @Test
    fun exportedRecordGivesStartTimesAndReadsBack() {
        val logged = Listen(at = 1_700_000_200_000L, title = "Hey, \"You\"", artist = "Someone", album = "A", ms = 200_000L)
        val imported = Listen(at = 1_600_000_000_000L, title = "Old", artist = "Someone", ms = 180_000L, imported = true)
        val skip = logged.copy(at = 1_700_000_300_000L, ms = 5_000L, counted = false)
        val monthTotal = logged.copy(plays = 4)
        val all = listOf(logged, imported, skip, monthTotal)

        val csv = java.io.StringWriter().also { writeListensCsv(all, it) }.toString().lines()
        assertEquals("played_at,title,artist,album,duration_listened_ms,counted,imported", csv[0])
        assertEquals("2020-09-13T12:26:40Z,Old,Someone,,180000,true,true", csv[1])
        assertEquals("2023-11-14T22:13:20Z,\"Hey, \"\"You\"\"\",Someone,A,200000,true,false", csv[2])
        assertEquals(5, csv.size)

        val formula = Listen(at = 1_000_000L, title = "=1+1", artist = "@me", album = "-ish, ok", ms = 1_000_000L, imported = true)
        val formulaRow = java.io.StringWriter().also { writeListensCsv(listOf(formula), it) }.toString().lines()[1]
        assertEquals("1970-01-01T00:16:40Z,'=1+1,'@me,\"'-ish, ok\",1000000,true,true", formulaRow)

        val jsonl = java.io.StringWriter().also { writeListensJsonl(all, it) }.toString()
        val back = HistoryImport { _, _ -> null }.apply { add("listens.jsonl", jsonl.byteInputStream()) }.listens()
        assertEquals(listOf(imported.at, logged.at - logged.ms), back.map { it.at })
        assertEquals(listOf(180_000L, 200_000L), back.map { it.ms })
        // Reimporting the export adds nothing.
        assertEquals(0, HistoryImport.withoutRepeats(back, all).size)
        val loggedMidSecond = logged.copy(at = logged.at + 400L)
        assertEquals(0, HistoryImport.withoutRepeats(back, listOf(imported, loggedMidSecond)).size)
        // The computer's later copy is the one already read from the export.
        val playedThere = logged.copy(at = logged.at + 400L)
        assertEquals(0, HistoryImport.withoutImportedCopies(listOf(playedThere), back).size)
        assertEquals(1, HistoryImport.withoutImportedCopies(listOf(playedThere.copy(ms = playedThere.ms - 1_000L)), back).size)
        // Another app's scrobble at the same start is its own play.
        val elsewhere = back.map { it.copy(ownExport = false) }
        assertEquals(1, HistoryImport.withoutRepeats(elsewhere, listOf(imported, logged)).size)
        // Plays without an artist survive the export.
        val noArtist = java.io.StringWriter().also { writeListensJsonl(listOf(logged.copy(artist = "")), it) }.toString()
        assertEquals(1, HistoryImport { _, _ -> null }.apply { add("listens.jsonl", noArtist.byteInputStream()) }.listens().size)
    }

    @Test
    fun historyImportReadsPlaylists() {
        val import = HistoryImport { _, _ -> null }
        import.add("Apple Music Library Tracks.json", """[
            {"Track Identifier": 1, "Title": "Get Lucky", "Artist": "Daft Punk"},
            {"Track Identifier": 2, "Title": "Instant Crush", "Artist": "Daft Punk"}]""".byteInputStream())
        import.add("Apple Music Library Playlists.json", """[
            {"Container Type": "Favorites Playlist", "Title": "Favorite Songs", "Playlist Item Identifiers": [1]},
            {"Container Type": "Playlist", "Title": "RAM", "Playlist Item Identifiers": [2, 1, 99]}]""".byteInputStream())
        import.add("Playlist1.json", """{"playlists": [{"name": "Road", "items": [
            {"track": {"trackName": "Get Lucky", "artistName": "Daft Punk"}},
            {"track": null, "episode": {"episodeName": "A podcast"}}]}]}""".byteInputStream())
        assertEquals(
            listOf(
                ImportedPlaylist("Road", listOf("Get Lucky" to "Daft Punk")),
                // The third song isn't in the library but still counts as listed.
                ImportedPlaylist("RAM", listOf("Instant Crush" to "Daft Punk", "Get Lucky" to "Daft Punk"), listed = 3)
            ),
            import.playlists()
        )
        assertTrue(import.listens().isEmpty())
    }

    @Test
    fun restoringABackupKeepsWhatWasPlayedSince() {
        val inBackup = Listen(at = 1_000L, title = "Old", artist = "Someone", ms = 200_000L)
        val importedSince = Listen(at = 2_000L, title = "Imported", artist = "Someone", ms = 200_000L, imported = true)
        val merged = withListens(listOf(inBackup, importedSince), listOf(inBackup, inBackup.copy(at = 3_000L)))
        assertEquals(listOf(1_000L, 2_000L, 3_000L), merged.map { it.at })

        val reachedHere = Milestone(MilestoneType.SONGS_PLAYED, 100L, reachedAtMs = 5_000L)
        val reachedInBackup = reachedHere.copy(reachedAtMs = 4_000L)
        val artistOne = reachedHere.copy(artist = "Someone")
        assertEquals(
            listOf(reachedInBackup, artistOne),
            withMilestones(listOf(reachedHere, artistOne), listOf(reachedInBackup)).sortedBy { it.artist.orEmpty() }
        )
    }

    @Test
    fun genresSpeltDifferentlyCountAsOne() {
        assertEquals(1, listOf("Hip-Hop/Rap", "Hip Hop", "Rap", "hip-hop").map(::genreKey).toSet().size)
        assertEquals(genreKey("R&B/Soul"), genreKey("RnB"))
        assertNotEquals(genreKey("Soul"), genreKey("R&B"))
        assertNotEquals(genreKey("Pop"), genreKey("Rap"))
    }

    @Test
    fun replayGainNeverAsksThePlayerForMoreThanFullVolume() {
        assertEquals(1f, null.volumeMultiplier(replayGainEnabled = false, preAmpDb = 6), 0f)
        assertEquals(1f, ReplayGain(trackGainDb = 4f, trackPeak = 0.5f, albumGainDb = null).volumeMultiplier(preAmpDb = 6), 0f)
        assertEquals(0.5f, ReplayGain(trackGainDb = -12f, trackPeak = null, albumGainDb = null).volumeMultiplier(preAmpDb = 6), 0.01f)
    }

    @Test
    fun backupsKeepSmartPlaylistsSmartAndOlderBackupsStillRead() {
        val smart = BackupPlaylist(
            id = "p", name = "Recent", songIds = emptyList(), coverType = PlaylistCoverType.NONE, coverValue = null,
            isSmart = true, smartCriteria = SmartPlaylistCriteria(listOf(SmartRuleType.RECENTLY_ADDED), maxSongs = 50)
        )
        assertEquals(smart, sharedJson.decodeFromString<BackupPlaylist>(sharedJson.encodeToString(smart)))

        val older = sharedJson.decodeFromString<BackupPlaylist>(
            """{"id":"p","name":"Mix","songIds":["a"],"coverType":"NONE","coverValue":null}"""
        )
        assertFalse(older.isSmart)
        assertNull(older.smartCriteria)
    }

    @Test
    fun syncPathsStayInsideTheirFoldersOnTheDevice() {
        assertEquals("Queen/Jazz/01 Mustapha.mp3", remoteSyncPath(testSong("0", artist = "Queen").copy(album = "Jazz"), "01 Mustapha.mp3"))
        val acdc = remoteSyncPath(testSong("1", artist = "AC/DC").copy(album = "Back in Black"), "01 Hells Bells.mp3")
        assertTrue(acdc, Regex("AC_DC~[0-9a-f]+/Back in Black/01 Hells Bells.mp3").matches(acdc))
        assertNotEquals(acdc, remoteSyncPath(testSong("1", artist = "AC_DC").copy(album = "Back in Black"), "01 Hells Bells.mp3"))
        val odd = remoteSyncPath(testSong("2", artist = "..").copy(album = "What? Why."), "a:b.flac")
        assertTrue(odd, Regex("_~[0-9a-f]+/What_ Why~[0-9a-f]+/a_b~[0-9a-f]+[.]flac").matches(odd))
    }

    @Test
    fun onlyServerStreamsShareTheirSongsCacheKey() {
        assertEquals("subsonic:42", streamCacheKey("https://music.example/navidrome/rest/stream.view?id=42&u=me&t=abc&s=salt"))
        assertEquals("jellyfin:abc", streamCacheKey("https://jf.example/Audio/abc/universal?api_key=k"))
        val computer = "http://192.168.1.5:8080/stream?id=42&code=123456"
        assertEquals(computer, streamCacheKey(computer))
        val station = "https://radio.example/listen?id=42"
        assertEquals(station, streamCacheKey(station))
    }

    @Test
    fun serverAddressesMatchHowRequestsWriteThem() {
        assertEquals("http://music.lan", ServerAddresses.normalizedBase("http://Music.LAN:80/"))
        assertEquals("https://music.example.com/navidrome", ServerAddresses.normalizedBase("https://music.example.com:443/navidrome/"))
        assertEquals("http://192.168.1.5:4533", ServerAddresses.normalizedBase("http://192.168.1.5:4533"))
        assertEquals("", ServerAddresses.normalizedBase(""))
        assertTrue(ServerAddresses.startsWithBase("http://music.lan/rest/stream.view?id=1", ServerAddresses.normalizedBase("HTTP://Music.lan")))
        assertFalse(ServerAddresses.startsWithBase("https://music.example.com/Navidrome/rest", "https://music.example.com/navidrome"))
    }

    @Test
    fun folderFiltersStopAtTheFoldersEdge() {
        val onlyMusic = FolderFilterConfig(FolderFilterMode.WHITELIST, setOf("/storage/emulated/0/Music"))
        assertTrue("/storage/emulated/0/Music/a.mp3".matchesFolderFilter(onlyMusic))
        assertFalse("/storage/emulated/0/Music_Podcasts/a.mp3".matchesFolderFilter(onlyMusic))
        val noPodcasts = FolderFilterConfig(FolderFilterMode.BLACKLIST, setOf("/storage/emulated/0/Podcasts/"))
        assertFalse("/storage/emulated/0/Podcasts/b.mp3".matchesFolderFilter(noPodcasts))
        assertTrue("/storage/emulated/0/Podcasts Old/b.mp3".matchesFolderFilter(noPodcasts))
        assertFalse("/storage/emulated/0/Music/a.mp3".matchesFolderFilter(FolderFilterConfig(FolderFilterMode.OFF)))
    }

    @Test
    fun m3uPlaylistsFromWindowsAndTitleOnlyLinesStillMatch() {
        val entries = parseM3u("#EXTM3U\n#EXTINF:200,Only Title\nC:\\Music\\Someone\\track.mp3\n#EXTINF:180,Someone - Named\n/sdcard/x.mp3\n")
        assertEquals(listOf(null, "Someone"), entries.map { it.artist })
        assertEquals(listOf("Only Title", "Named"), entries.map { it.title })
        val song = testSong("s1").copy(filePath = "/storage/emulated/0/Music/track.mp3")
        assertEquals(listOf("s1"), listOf(song).matchM3uEntries(entries.take(1)))
        // A full path picks between two files of one name.
        val other = testSong("s2").copy(filePath = "/storage/emulated/0/Other/track.mp3")
        assertEquals(listOf("s2"), listOf(song, other).matchM3uEntries(parseM3u("/storage/emulated/0/Other/track.mp3\n")))
    }

    @Test
    fun enhancedLrcTimesEachWordAndShowsNoTags() {
        val line = parseLrc("[00:12.00]<00:12.30>Hello <00:12.80>world<00:13.50>").single()
        assertEquals("Hello world", line.text)
        assertEquals(listOf(TimedWord(0..4, 300L), TimedWord(6..10, 800L)), line.words)
        assertEquals(1_500L, line.wordsEndOffsetMs)
        // Without a closing time the last word runs to the line's end.
        val open = parseLrc("[00:01.00] <00:01.00>One <00:01.40>two").single()
        assertEquals("One two", open.text)
        assertEquals(listOf(TimedWord(0..2, 0L), TimedWord(4..6, 400L)), open.words)
        assertEquals(null, open.wordsEndOffsetMs)
        assertEquals(null, parseLrc("[00:02.00]Plain line").single().words)
        // A line of only times has nothing to show.
        assertEquals(emptyList<Any>(), parseLrc("[00:03.00]<00:03.00><00:04.00>"))
        // Saved lyrics keep their word times.
        val saved = listOf(open, parseLrc("[00:02.00]Plain line").single(), line)
        assertEquals(saved, parseLrc(lrcText(saved)))
    }

    @Test
    fun aFullScaleToneFillsItsBandAndLeavesTheEndsLow() {
        val sampleRate = 44_100
        val tone = FloatArray(2048) { kotlin.math.sin(2 * Math.PI * 1000 * it / sampleRate).toFloat() }
        val bands = spectrumBands(tone, sampleRate)
        val toneBand = (0 until 32).first { 40.0 * 400.0.pow((it + 1) / 32.0) > 1000 }
        assertTrue("1 kHz band at ${bands[toneBand]}", bands[toneBand] > 0.95f)
        assertTrue("ends at ${bands.first()} and ${bands.last()}", bands.first() < 0.2f && bands.last() < 0.2f)
    }

    @Test
    fun onThisDayFindsEarlierYearsOfTodayMostPlayedFirst() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 12)
        fun at(date: LocalDate) = date.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val once = testSong("a", artist = "Ann", title = "Once")
        val twice = testSong("b", artist = "Bo", title = "Twice")
        val alsoOnce = testSong("c", artist = "Cy", title = "Also")
        val listens = listOf(
            Listen(at(LocalDate.of(2024, 12, 12)), "Once", "Ann", ms = 200_000, songId = "a"),
            // Matched by title and artist without a song id.
            Listen(at(LocalDate.of(2023, 12, 12)), "Twice", "Bo", ms = 200_000),
            Listen(at(LocalDate.of(2025, 12, 12)), "Twice", "Bo", ms = 200_000, songId = "b"),
            Listen(at(LocalDate.of(2025, 12, 12)), "Also", "Cy", ms = 200_000, songId = "c"),
            Listen(at(today), "Also", "Cy", ms = 200_000, songId = "c"),
            Listen(at(today), "Also", "Cy", ms = 200_000, songId = "c"),
            Listen(at(LocalDate.of(2025, 12, 13)), "Also", "Cy", ms = 200_000, songId = "c"),
            Listen(at(LocalDate.of(2025, 12, 12)), "Also", "Cy", ms = 10_000, songId = "c", counted = false),
            Listen(at(LocalDate.of(2025, 12, 12)), "Also", "Cy", ms = 900_000, songId = "c", plays = 5),
            Listen(at(LocalDate.of(2025, 12, 12)), "Gone", "Dee", ms = 200_000, songId = "gone"),
            // Another server's song with the same id is different.
            Listen(at(LocalDate.of(2025, 12, 12)), "Elsewhere", "Eve", ms = 200_000, songId = "a")
        )
        assertEquals(listOf(twice, once, alsoOnce), onThisDay(listens, listOf(once, twice, alsoOnce), today, zone))
        // Imports match by main artist, so the saved id counts.
        val duet = testSong("d", artist = "Ann & Bob", title = "One")
        val imported = Listen(at(LocalDate.of(2024, 12, 12)), "One", "Ann", ms = 200_000, songId = "d", imported = true)
        assertEquals(listOf(duet), onThisDay(listOf(imported), listOf(duet), today, zone))
        // Not when the main artist fits two songs.
        val twoDuets = listOf(testSong("d", artist = "Ann & Cy", title = "One"), testSong("x", artist = "Ann & Bob", title = "One"))
        assertEquals(emptyList<Song>(), onThisDay(listOf(imported), twoDuets, today, zone))
    }

    @Test
    fun miniPlayerButtonsKeepTheirSavedOrderAndLoadOlderSaves() {
        val (next, previous, favorite, queue, repeat) = MiniPlayerAction.entries
        // Before the list existed, only the picked button shows.
        assertEquals(
            listOf(MiniPlayerButton(queue, true), MiniPlayerButton(next, false), MiniPlayerButton(previous, false),
                MiniPlayerButton(favorite, false), MiniPlayerButton(repeat, false)),
            miniPlayerButtons(null, queue)
        )
        val saved = Json.parseToJsonElement(
            """[{"id":"REPEAT","shown":true},{"id":"CAST","shown":true},{"id":"NEXT","shown":false},{"id":"REPEAT","shown":false}]"""
        ).jsonArray
        assertEquals(
            listOf(MiniPlayerButton(repeat, true), MiniPlayerButton(next, false), MiniPlayerButton(previous, false),
                MiniPlayerButton(favorite, false), MiniPlayerButton(queue, false)),
            miniPlayerButtons(saved, queue)
        )
    }

    @Test
    fun theNewerLookWinsAndOnlySharedValuesTravel() {
        val custom = AppPreferences(appTheme = AppTheme.PURE_BLACK, themeAccent = ThemeAccent.CUSTOM, customAccentColor = 0xFF12AB34, lookChangedAt = 500L)
        assertEquals(SharedLook("black", "custom", "#12AB34", 500L), custom.sharedLook())
        // The wallpaper accent has no match on the computer.
        assertEquals(SharedLook("light", null, null, 0L), AppPreferences(appTheme = AppTheme.LIGHT, themeAccent = ThemeAccent.WALLPAPER).sharedLook())

        assertEquals(null, SharedLook("dark", "amber", null, 500L).newerThan(500L))
        assertEquals(ComputerLook(AppTheme.DARK, ThemeAccent.CASSETTE_AMBER, null, 900L), SharedLook("dark", "amber", null, 900L).newerThan(500L))
        assertEquals(ComputerLook(AppTheme.SYSTEM, ThemeAccent.CUSTOM, 0xFF00FF00, 900L), SharedLook("system", "custom", "#00ff00", 900L).newerThan(500L))
        // Unknown values and unusable custom accents are left alone.
        assertEquals(ComputerLook(null, null, null, 900L), SharedLook("sepia", "custom", "green", 900L).newerThan(500L))
        assertEquals(ComputerLook(AppTheme.LIGHT, null, null, 900L), SharedLook("light", "plaid", null, 900L).newerThan(500L))
    }

    @Test
    fun longTracksKeepTheirPlaceOnlyBetweenTheFirstAndLastMinute() {
        val hour = 60 * 60_000L
        assertEquals(mapOf("mix" to 30 * 60_000L), updateResumePositions(emptyMap(), "mix", 30 * 60_000L, hour))
        // Ordinary-length songs never get a place.
        assertEquals(emptyMap<String, Long>(), updateResumePositions(emptyMap(), "song", 2 * 60_000L, 4 * 60_000L))
        val saved = mapOf("mix" to 30 * 60_000L, "other" to 5 * 60_000L)
        assertEquals(mapOf("other" to 5 * 60_000L), updateResumePositions(saved, "mix", 30_000L, hour))
        assertEquals(mapOf("other" to 5 * 60_000L), updateResumePositions(saved, "mix", hour - 30_000L, hour))
        assertEquals(saved + ("mix" to 40 * 60_000L), updateResumePositions(saved, "mix", 40 * 60_000L, hour))
    }

    private fun testSong(
        id: String,
        artist: String = "Artist",
        title: String = "Title",
        genres: List<String> = emptyList(),
        releaseYear: Int? = null,
        durationMs: Long = 180_000L
    ): Song = Song(
        id = id,
        title = title,
        artist = artist,
        album = "Album",
        albumId = "album-$id",
        durationMs = durationMs,
        contentUri = org.mockito.Mockito.mock(Uri::class.java),
        source = MusicSource.Local,
        genres = genres,
        releaseYear = releaseYear
    )

    @Test
    fun peakAndShelfFiltersGiveTheirGainWhereTheyShould() {
        assertEquals(6.0, responseDb(listOf(EqFilter(EqFilterType.PEAK, 1000f, 6f, 1f)), 1000.0), 0.05)
        val shelves = listOf(EqFilter(EqFilterType.LOW_SHELF, 100f, 5f, 0.71f), EqFilter(EqFilterType.HIGH_SHELF, 8000f, -4f, 0.71f))
        assertEquals(5.0, responseDb(shelves, 20.0), 0.2)
        assertEquals(-4.0, responseDb(shelves, 20_000.0), 0.5)
        assertEquals(0.0, responseDb(shelves, 1000.0), 0.5)
    }

    @Test
    fun phoneBandsMoveToTheNearestOfTheTenBands() {
        assertEquals(listOf(100, 100, 200, 200, 300, 300, 400, 400, 1200, 1200), toTenBands(listOf(100, 200, 300, 400, 1500)))
        assertEquals(emptyList<Int>(), toTenBands(emptyList()))
        assertEquals(10, toTenBands(listOf(-300)).size)
    }

    @Test
    fun theEqualizerBoostsAToneAndPassesItThroughWhenOff() {
        val processor = EqualizerProcessor()
        processor.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_FLOAT))
        processor.flush()
        fun peakOut(curve: EqualizerCurve): Float {
            EqualizerEngine.curve = curve
            val input = ByteBuffer.allocateDirect(48_000 * 4).order(ByteOrder.nativeOrder())
            repeat(48_000) { input.putFloat(0.25f * kotlin.math.sin(2 * Math.PI * 1000 * it / 48_000).toFloat()) }
            input.flip()
            processor.queueInput(input)
            val output = processor.output
            // Skips the first half second while the filter settles.
            output.position(24_000 * 4)
            var peak = 0f
            while (output.hasRemaining()) peak = maxOf(peak, abs(output.float))
            return peak
        }
        val boost = EqualizerCurve(enabled = true, filters = listOf(EqFilter(EqFilterType.PEAK, 1000f, 6f, 1f)), preampDb = 0f)
        assertEquals(0.5f, peakOut(boost), 0.01f)
        assertEquals(0.25f, peakOut(boost.copy(enabled = false)), 0.001f)
        assertEquals(0.125f, peakOut(boost.copy(filters = emptyList(), preampDb = -6f)), 0.002f)
        assertFalse(boost.copy(filters = listOf(EqFilter(EqFilterType.PEAK, 1000f, 0f, 1f))).changesSound)
    }


    @Test
    fun aHeadphoneProfileReadsItsPreampAndTheFiltersThatAreOn() {
        val imported = checkNotNull(equalizerFromText(
            "Preamp: -6.4 dB\n" +
                "Filter 1: ON LSC Fc 105 Hz Gain 5.5 dB Q 0.70\n" +
                "Filter 2: OFF PK Fc 200 Hz Gain 3.0 dB Q 1.00\n" +
                "Filter 3: ON PK Fc 3000 Hz Gain -40 dB Q 2.00\n" +
                "Filter 4: ON BP Fc 500 Hz\n" +
                "Filter 5: ON HSC Fc 9000 Hz Gain 2.0 dB\n"
        ))
        assertEquals(-6.4f, imported.preampDb, 0.001f)
        assertEquals(
            listOf(
                EqFilter(EqFilterType.LOW_SHELF, 105f, 5.5f, 0.7f),
                EqFilter(EqFilterType.PEAK, 3000f, -20f, 2f),
                EqFilter(EqFilterType.HIGH_SHELF, 9000f, 2f, 0.71f)
            ),
            imported.filters
        )
        assertEquals(imported, equalizerFromText(equalizerText(imported.preampDb, imported.filters)))
        assertEquals(null, equalizerFromText("not a profile"))
    }


    @Test
    fun anEditForAnOutputNoLongerInUseLandsOnThatOutputAndLeavesTheOnePlayingAlone() {
        val headphones = EqualizerLevels(bandLevelsMb = List(10) { 300 }, perOutput = true, output = "headphones")
        val peak = EqFilter(EqFilterType.PEAK, 1000f, 3f, 1f)
        val edited = headphones.changedFor("speaker") { copy(advanced = true, filters = listOf(peak)) }
        assertEquals(headphones.curve(), edited.curve())
        assertEquals(listOf(peak), edited.onOutput("speaker").curve().filters)
        assertEquals(listOf(peak), headphones.changedFor("headphones") { copy(filters = listOf(peak)) }.filters)
        assertEquals(listOf(peak), headphones.copy(perOutput = false).changedFor("speaker") { copy(filters = listOf(peak)) }.filters)
    }

    @Test
    fun importedPlusSignsAreReadAndAFileWithNothingUsableIsRefused() {
        val curve = equalizerFromText("Preamp: +1.5 dB\nFilter 1: ON PK Fc 1000 Hz Gain +2.0 dB Q 2.00")!!
        assertEquals(1.5f, curve.preampDb)
        assertEquals(EqFilter(EqFilterType.PEAK, 1000f, 2f, 2f), curve.filters.single())
        assertNull(equalizerFromText("Filter 1: ON PK Fc 1${"9".repeat(400)} Hz Gain 2.0 dB"))
        // An unreadable gain or Q drops the filter.
        assertNull(equalizerFromText("Filter 1: ON PK Fc 1000 Hz Gain abc"))
        assertNull(equalizerFromText("Filter 1: ON PK Fc 1000 Hz Gain abc Q 1"))
        assertNull(equalizerFromText("Filter 1: ON PK Fc 1000 Hz Gain 2 dB Q abc"))
        assertEquals(EqFilter(EqFilterType.PEAK, 1000f, 2f, 1f), equalizerFromText("Filter 1: ON PK Fc 1000 Hz Gain 2dB Q 1")!!.filters.single())
        assertNull(equalizerFromText("Filter 1: ON PK Fc 1000 Hz Gain 2 Q"))
        assertNull(equalizerFromText("Filter 1: ON PK Fc 1000 Hz Gain"))
        assertNull(equalizerFromText("Filter 1: ON PK Fc 1000 Hz Gainx"))
        assertEquals(EqFilter(EqFilterType.PEAK, 1000f, 2f, 1.41f), equalizerFromText("Filter 1: ON PK Fc 1000 Hz Gain2.0 dB Q1.41")!!.filters.single())
        assertEquals(EqFilter(EqFilterType.PEAK, 1000f, 2f, EQ_BAND_Q), equalizerFromText("Filter 1: ON PK Fc 1000 Hz Gain 2")!!.filters.single())
        assertEquals(EqFilter(EqFilterType.PEAK, 1000f, 0f, EQ_BAND_Q), equalizerFromText("Filter 1: ON PK Fc 1000 Hz")!!.filters.single())
    }

    @Test
    fun aPlaceSavedBeforePerServerKeysMovesToItsServerKeyOnce() {
        val old = mapOf("subsonic:1" to 30 * 60_000L)
        val moved = movedResumePosition(old, "subsonic:1", "home me subsonic:1")
        assertEquals(mapOf("home me subsonic:1" to 30 * 60_000L), moved)
        assertEquals(moved, movedResumePosition(moved, "subsonic:1", "home me subsonic:1"))
        val both = mapOf("subsonic:1" to 1L, "home me subsonic:1" to 2L)
        assertEquals(both, movedResumePosition(both, "subsonic:1", "home me subsonic:1"))
    }

    @Test
    fun resetFlattensOnlyTheCurveInUseAndTurnsTheEffectsOff() {
        val peak = EqFilter(EqFilterType.PEAK, 1000f, 3f, 1f)
        val advanced = EqualizerLevels(bandLevelsMb = List(10) { 200 }, advanced = true, filters = listOf(peak), advancedPreampDb = -3f, bassBoostStrength = 500)
        val resetAdvanced = advanced.reset()
        assertEquals(emptyList<EqFilter>(), resetAdvanced.filters)
        assertEquals(0f, resetAdvanced.advancedPreampDb)
        assertEquals(List(10) { 200 }, resetAdvanced.bandLevelsMb)
        assertEquals(0, resetAdvanced.bassBoostStrength)
        val resetBands = advanced.copy(advanced = false).reset()
        assertEquals(List(10) { 0 }, resetBands.bandLevelsMb)
        assertEquals(listOf(peak), resetBands.filters)
    }

    @Test
    fun aFilterAboveWhatLowRateAudioHoldsIsLeftOutAndALowShelfThereBecomesItsGain() {
        val passThrough = listOf(1.0, 0.0, 0.0, 0.0, 0.0)
        assertEquals(passThrough, biquadFor(EqFilter(EqFilterType.PEAK, 4000f, 6f, 1f), 8000).toList())
        assertEquals(passThrough, biquadFor(EqFilter(EqFilterType.HIGH_SHELF, 8000f, 6f, 0.7f), 8000).toList())
        assertEquals(listOf(2.0, 0.0, 0.0, 0.0, 0.0), biquadFor(EqFilter(EqFilterType.LOW_SHELF, 4000f, 20 * log10(2f), 0.7f), 8000).map { (it * 1e6).roundToInt() / 1e6 })
        assertNotEquals(passThrough, biquadFor(EqFilter(EqFilterType.PEAK, 16000f, 6f, 1f), 48_000).toList())
    }

    @Test
    fun eachOutputGetsBackItsOwnEqualizerAndANewOneKeepsTheCurrent() {
        val headphones = OutputEqualizer(true, List(10) { 300 }, -300, -1, null, false, 0f, emptyList(), bassBoostStrength = 500, loudnessNormalization = true)
        val onSpeaker = EqualizerLevels(bandLevelsMb = List(10) { 0 }, perOutput = true, output = "speaker", outputProfiles = mapOf("4:Buds" to headphones))
        assertEquals(List(10) { 300 }, onSpeaker.onOutput("4:Buds").bandLevelsMb)
        assertEquals(500, onSpeaker.onOutput("4:Buds").bassBoostStrength)
        assertEquals(true, onSpeaker.onOutput("4:Buds").loudnessNormalization)
        assertEquals(List(10) { 0 }, onSpeaker.onOutput("8:Car").bandLevelsMb)
        assertEquals("8:Car", onSpeaker.onOutput("8:Car").output)
        assertEquals(List(10) { 0 }, onSpeaker.copy(perOutput = false).onOutput("4:Buds").bandLevelsMb)
        // An omitted effect next to a saved one was off.
        val omitted = onSpeaker.copy(virtualizerStrength = 400, outputProfiles = mapOf("4:Buds" to headphones.copy(virtualizerStrength = null)))
        assertEquals(0, omitted.onOutput("4:Buds").virtualizerStrength)
        val older = omitted.copy(
            loudnessNormalization = true,
            outputProfiles = mapOf("4:Buds" to headphones.copy(bassBoostStrength = null, loudnessNormalization = null))
        )
        assertEquals(400, older.onOutput("4:Buds").virtualizerStrength)
        assertEquals(true, older.onOutput("4:Buds").loudnessNormalization)
    }


    @Test
    fun downloadRulesKeepLikedThenMostPlayedThenRecentWithinTheSpace() {
        val songs = listOf("liked", "top", "second", "recent", "huge").map { testSong("subsonic:$it") }
            .map { if (it.id == "subsonic:liked") it.copy(isFavorite = true) else it }
        fun heard(id: String, at: Long, plays: Int? = null) = Listen(at = at, title = id, artist = "", ms = 1, songId = "subsonic:$id", plays = plays)
        val listens = listOf(
            heard("second", 1), heard("second", 2), heard("top", 3, plays = 5), heard("recent", 9), heard("huge", 8), heard("gone", 10)
        )
        val size = { song: Song -> if (song.id == "subsonic:huge") 1_000L else 10L }
        val rules = DownloadRules(liked = true, mostPlayed = 2, recentlyPlayed = 2, limitBytes = 100)
        assertEquals(
            listOf("liked", "top", "second", "recent"),
            plannedDownloads(rules, songs, listens, byHand = emptyMap(), sizeOf = size).map { it.id.removePrefix("subsonic:") }
        )
        // Hand downloads use space first; the lowest priority goes.
        assertEquals(
            listOf("liked", "top"),
            plannedDownloads(rules, songs, listens, byHand = mapOf("other" to 75L), sizeOf = size).map { it.id.removePrefix("subsonic:") }
        )
        // Counted once, not again as liked.
        assertEquals(
            listOf("liked", "top", "second", "recent"),
            plannedDownloads(rules, songs, listens, byHand = mapOf("subsonic:liked" to 70L), sizeOf = size).map { it.id.removePrefix("subsonic:") }
        )
        assertEquals(emptyList<Song>(), plannedDownloads(DownloadRules(), songs, listens, emptyMap(), size))
        assertEquals(1024L * 1024 * 1024, DownloadRules(limitBytes = 512L * 1024 * 1024, mostPlayed = 30).validated().limitBytes)
        assertEquals(25, DownloadRules(mostPlayed = 30).validated().mostPlayed)
    }


    @Test
    fun aSavedYearOpensAgainAndAnythingElseIsTurnedAway() {
        val year = FriendYear(2026, 36_000_000, 812, 14, listOf("Ann", "Bo"))
        assertEquals(year, friendYearFromJson(year.toJson()))
        fun file(body: String) = """{"kind":"cassettecat-year","version":1,$body}"""
        val good = """"year":2026,"listenedMs":1,"plays":2,"longestStreak":3,"topArtists":[{"name":"Ann"}]"""
        assertEquals(2026, friendYearFromJson(file(good))?.year)
        listOf(
            """{"kind":"playlist","year":2026,"listenedMs":1,"plays":2,"longestStreak":3,"topArtists":[]}""",
            file(good.replace("2026", "\"2026\"")),
            file(good.replace("2026", "2026.5")),
            file(good.replace("\"plays\":2", "\"plays\":-2")),
            file(good.replace("\"plays\":2", "\"plays\":1e400")),
            file(good.replace("\"plays\":2", "\"plays\":2.5")),
            file(good.replace("\"plays\":2", "\"plays\":1e30")),
            file(good.replace("\"longestStreak\":3", "\"longestStreak\":2147483648")),
            file(good.replace("\"longestStreak\":3", "\"longestStreak\":366")),
            file(good.replace("{\"name\":\"Ann\"}", List(6) { "{\"name\":\"Ann\"}" }.joinToString(","))),
            file(good.replace("\"Ann\"", "7")),
            file(good).replace("\"version\":1", "\"version\":2"),
            "not json"
        ).forEach { assertEquals(it, null, friendYearFromJson(it)) }
    }

    @Test
    fun artistTextIsOnlyTakenForMusicians() {
        assertTrue(isAboutMusic("Boston is an American rock band formed in 1975."))
        assertTrue(isAboutMusic("Prince Rogers Nelson was an American singer-songwriter."))
        assertTrue(isAboutMusic("Ben Webster was an American tenor saxophonist."))
        assertTrue(isAboutMusic("Seventeen is a South Korean boy group."))
        assertTrue(isAboutMusic("Marie-Claire Alain was a French organist."))
        assertFalse(isAboutMusic("State and Main is a 2000 comedy film with an ensemble cast."))
        assertFalse(isAboutMusic("Boston is the capital and most populous city of Massachusetts."))
        assertFalse(isAboutMusic("Journey is the act of travelling, and its husband word is travel."))
        assertTrue("AC/DC".isSameArtistAs("ac dc"))
        assertFalse("Nirvana UK".isSameArtistAs("Nirvana"))
    }

    @Test
    fun embeddedLyricsAreReadFromEveryKindOfTag() {
        // Flags, size, encoding, "eng", empty description, then the words.
        fun frame(body: ByteArray, flags: Int = 0) = "USLT".toByteArray() + byteArrayOf(0, 0, 0, body.size.toByte(), 0, flags.toByte()) + body
        val body = byteArrayOf(0) + "eng".toByteArray() + byteArrayOf(0) + "La la".toByteArray()
        assertEquals("La la", lyricsFromId3(frame(body), version = 3, flags = 0))
        assertEquals("La la", lyricsFromId3(byteArrayOf(0, 0, 0, 6) + ByteArray(6) + frame(body), version = 3, flags = 0x40))
        assertEquals("La la", lyricsFromId3(byteArrayOf(0, 0, 0, 6) + ByteArray(2) + frame(body), version = 4, flags = 0x40))
        assertEquals("La la", lyricsFromId3(frame(byteArrayOf(0, 0, 0, 10) + body, flags = 0x01), version = 4, flags = 0))
        assertEquals("La la", lyricsFromId3(frame(byteArrayOf(0x80.toByte()) + body, flags = 0x20), version = 3, flags = 0))
        assertEquals("La la", lyricsFromId3(frame(byteArrayOf(0x80.toByte(), 0, 0, 0, 10) + body, flags = 0x41), version = 4, flags = 0))
        val marked = byteArrayOf(0) + "eng".toByteArray() + byteArrayOf(0, 0xFF.toByte(), 0, 'a'.code.toByte())
        assertEquals("\u00ffa", lyricsFromId3(frame(marked, flags = 0x02), version = 4, flags = 0))
        assertEquals(null, lyricsFromId3(frame(body, flags = 0x08), version = 4, flags = 0))
    }

    @Test
    fun picturesCutShortAreNotKept() {
        fun picture(length: Long) = okio.Buffer().writeUtf8("abc").asResponseBody(null, length).pictureBytes()?.size
        assertEquals(3, picture(3))
        assertEquals(3, picture(-1))
        assertEquals(null, picture(5))
    }

    @Test
    fun firmwareComesFromTheNewestReleaseThatHasIt() {
        fun release(tag: String, file: String, prerelease: Boolean = false) =
            """{"tag_name":"$tag","prerelease":$prerelease,"assets":[{"name":"$file","browser_download_url":"https://example.com/$file"}]}"""
        val releases = listOf(release("v3.0", "app.apk"), release("v2.1", "beta.bin", true), release("v2.0", "new.bin"), release("v1.0", "old.bin"))
        assertEquals(FirmwareUpdateInfo("2.0", "https://example.com/new.bin"), newestFirmware(releases.joinToString(",", "[", "]")))
        assertEquals(null, newestFirmware("[${release("v3.0", "app.apk")}]"))
    }

    @Test
    fun leavingAServerForgetsOnlyItsOwnCertificates() {
        val pins = setOf("home.example.com aa", "home.example.com bb", "home.example.com.au cc", "other.example.com dd")
        assertEquals(setOf("home.example.com.au cc", "other.example.com dd"), pinsWithout(pins, listOf("Home.example.com")))
        assertEquals(pins, pinsWithout(pins, emptyList()))
    }

    @Test
    fun aSavedCertificateIsTrustedOnlyAtItsServer() {
        val pins = setOf("home.example.com AA", "BB")
        assertTrue(isPinnedAt("Home.example.com", "AA", pins))
        assertFalse(isPinnedAt("other.example.com", "AA", pins))
        assertFalse(isPinnedAt("home.example.com", "BB", pins))
    }

    @Test
    fun otherServerSoftwareIsNotTheSubsonicServerSignedInTo() {
        val home = "http://192.168.1.5:4533"
        val away = "https://music.example.com"
        fun tag(kind: String) = "<subsonic-response status=\"failed\" type=\"$kind\">"
        fun pick(vararg answers: Pair<String, String>) =
            ServerAddresses.pickSubsonicAddress(listOf(home, away), "navidrome", answers.toMap()::get)
        assertEquals(ServerAddresses.Picked(home, true), pick(home to tag("navidrome")))
        assertEquals(ServerAddresses.Picked(away, true), pick(home to tag("gonic"), away to tag("navidrome")))
        assertEquals(ServerAddresses.Picked(away, false), pick(home to tag("gonic")))
        assertEquals(ServerAddresses.Picked(home, false), pick(away to tag("gonic")))
        assertEquals(ServerAddresses.Picked(home, true), pick(home to "<subsonic-response status=\"failed\">"))
        assertEquals(ServerAddresses.Picked(null, false), pick(home to tag("gonic"), away to tag("gonic")))
        assertEquals(ServerAddresses.Picked(away, false), pick(home to "<subsonic-response status='failed' type = 'gonic'>"))
        assertNull(pick())
        assertEquals(ServerAddresses.Picked(null, false), ServerAddresses.pickSubsonicAddress(listOf(home), "navidrome", mapOf(home to tag("gonic"))::get))
    }

    @Test
    fun aServerSongWaitsOutADroppedConnection() {
        fun waits(dropped: Boolean, started: Boolean, offline: Boolean) =
            generateSequence(1) { it + 1 }.map { serverRetryDelayMs(it, dropped, started, offline) }.takeWhile { it != null }.map { it!! }.toList()
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L), waits(dropped = true, started = true, offline = true).take(6))
        assertTrue(waits(dropped = true, started = true, offline = true).sum() in 120_000L..180_000L)
        assertEquals(12, waits(dropped = true, started = false, offline = false).size)
        assertEquals(3, waits(dropped = true, started = false, offline = true).size)
        assertEquals(3, waits(dropped = false, started = true, offline = false).size)
    }

    @Test
    fun oddFilesAndVersionsAreRead() {
        assertEquals(listOf("/a.mp3"), parseM3u("\uFEFF#EXTM3U\n/a.mp3").map { it.path })
        assertEquals(null, parseGainDb("NaN dB"))
        assertEquals(-7.5f, parseGainDb("-7.5 dB"))
        assertFalse(isNewer("2.1.0", "2.1.0-debug"))
        assertTrue(isNewer("2.1.1", "2.1.0-debug"))
    }

    @Test
    fun aHomeAddressIsUsedOnlyWhenItIsTheSameServer() {
        val home = "http://192.168.1.5:4533"
        val away = "https://music.example.com"
        fun pick(known: String? = null, vararg ids: Pair<String, String>) =
            ServerAddresses.pickAddress(listOf(home, away), known, ids.toMap()::get)
        assertEquals(ServerAddresses.Picked(home, true), pick(null, home to "a", away to "a"))
        assertEquals(ServerAddresses.Picked(away, true), pick(null, home to "b", away to "a"))
        assertEquals(ServerAddresses.Picked(away, true), pick(null, away to "a"))
        // With away unreachable, the server signed in to counts.
        assertEquals(ServerAddresses.Picked(home, true), pick("a", home to "a"))
        assertEquals(ServerAddresses.Picked(away, false), pick("a", home to "b"))
        assertEquals(ServerAddresses.Picked(home, true), pick(null, home to "a"))
        assertNull(pick("a"))
        // The server signed in to wins over whatever the other address calls itself.
        assertEquals(ServerAddresses.Picked(home, true), pick("a", home to "a", away to "b"))
        assertEquals(ServerAddresses.Picked(null, false), pick("a", home to "c", away to "b"))
        assertEquals(ServerAddresses.Picked(away, true), pick("a", home to "c", away to "a"))
        assertEquals(ServerAddresses.Picked("http://10.0.0.2:4533", false), ServerAddresses.pickAddress(listOf("http://10.0.0.2:4533", home), "a", mapOf(home to "b")::get))
        assertEquals(ServerAddresses.Picked(null, false), ServerAddresses.pickAddress(listOf(away), "a", mapOf(away to "b")::get))
        // With no server known yet, HTTPS already says whose address it is, and one address has nothing to compare.
        assertEquals(ServerAddresses.Picked(away, true), ServerAddresses.pickAddress(listOf(away, home), null, mapOf(away to "a", home to "b")::get))
        assertEquals(ServerAddresses.Picked(null, false), ServerAddresses.pickAddress(listOf(home), "a", mapOf(home to "b")::get))
        assertEquals(ServerAddresses.Picked(home, true), ServerAddresses.pickAddress(listOf(home), null, mapOf(home to "b")::get))
        // Once turned away, only an address answering as the right server is used again.
        assertNull(ServerAddresses.nextActive(ServerAddresses.Picked(away, false), true, null, home))
        assertNull(ServerAddresses.nextActive(null, true, null, home))
        assertEquals(away, ServerAddresses.nextActive(ServerAddresses.Picked(away, true), true, null, home))
        assertEquals(away, ServerAddresses.nextActive(ServerAddresses.Picked(away, false), true, home, home))
        assertEquals(home, ServerAddresses.nextActive(null, false, null, home))
    }

    @Test
    fun aServerIsToldByWhatItCallsItself() {
        val jellyfin = StreamingProtocol.JELLYFIN
        assertEquals("abc", ServerAddresses.serverIdentity(jellyfin, """{"LocalAddress":"x","ServerName":"Home","Id": "abc"}"""))
        assertNull(ServerAddresses.serverIdentity(jellyfin, "<html>Router</html>"))
        val ping = """<subsonic-response xmlns="x" status="failed" type="navidrome" serverVersion="0.5">"""
        assertEquals(ping, ServerAddresses.serverIdentity(StreamingProtocol.SUBSONIC, "$ping<error code=\"10\"/></subsonic-response>"))
        assertNull(ServerAddresses.serverIdentity(StreamingProtocol.SUBSONIC, "<html>Router</html>"))
        assertNull(ServerAddresses.serverIdentity(StreamingProtocol.SUBSONIC, "<html>What subsonic-response means</html>"))
    }

    @Test
    fun theOldestSavedCoversGoFirst() {
        val dir = java.nio.file.Files.createTempDirectory("covers").toFile()
        listOf("old" to 1_000L, "middle" to 2_000L, "new" to 3_000L).forEach { (name, time) ->
            java.io.File(dir, name).apply { writeBytes(ByteArray(10)); setLastModified(time) }
        }
        trimOldest(dir, 20)
        assertEquals(setOf("middle", "new"), dir.list()!!.toSet())
        trimOldest(dir, 20)
        assertEquals(2, dir.list()!!.size)
        dir.deleteRecursively()
    }

    @Test
    fun theSessionKeyIsReadHoweverTheAnswerIsSpaced() {
        assertEquals("k1", AudioscrobblerClient.sessionKey("""{"session":{"name":"me","key":"k1"}}"""))
        assertEquals("k1", AudioscrobblerClient.sessionKey("{ \"session\" : {\n \"key\" : \"k1\" } }"))
        assertEquals("k1", AudioscrobblerClient.sessionKey("<lfm><session><key>k1</key></session></lfm>"))
        assertNull(AudioscrobblerClient.sessionKey("<html>"))
    }

    @Test
    fun waitingPlaysAreLimitedAndOnlyWhatAnAccountStillNeedsIsRenewed() {
        fun item(id: Long, kind: OutboxItem.Kind = OutboxItem.Kind.SCROBBLE, delivered: Set<String> = emptySet()) =
            OutboxItem(id, kind, "A", "T$id", "", delivered = delivered, addedAtMs = 1L, nextTryAtMs = 9L)
        val items = listOf(item(3), item(1), item(0, OutboxItem.Kind.LOVE), item(2))
        assertEquals(listOf(3L, 0L, 2L), withinPlayLimit(items, 2).map { it.id })
        assertEquals(items, withinPlayLimit(items, 3))
        val account = ScrobbleAccount.entries.first()
        val renewed = renewedFor(listOf(item(1), item(2, delivered = setOf(account.id))), setOf(account), now = 50L)
        assertEquals(listOf(50L, 1L), renewed.map { it.addedAtMs })
        assertEquals(listOf(0L, 9L), renewed.map { it.nextTryAtMs })
    }

    @Test
    fun aRestoreThatFailsPartwayPutsThePreviousDataBack() = runBlocking {
        var first = "old"
        var second = "old"
        suspend fun apply(value: String, fails: Boolean) = applyOrPutBack(
            apply = {
                first = value
                if (fails) throw IOException("full")
                second = value
            },
            putBack = { first = "old"; second = "old" }
        )
        assertTrue(runCatching { apply("new", fails = true) }.exceptionOrNull() is RestorePutBackException)
        assertEquals("old" to "old", first to second)
        val notPutBack = runCatching { applyOrPutBack(apply = { throw IOException("full") }, putBack = { throw IOException("still full") }) }
        assertFalse((notPutBack.exceptionOrNull() as RestorePutBackException).complete)
        apply("new", fails = false)
        assertEquals("new" to "new", first to second)
    }

    @Test
    fun aBackupFromAnotherInstallSetsAsideSongsItCannotFind() {
        val backup = BackupBundle(
            createdAt = 0, serviceSettings = ServiceSettings(), equalizer = EqualizerLevels(),
            favoriteIds = setOf("local:1", "local:2", "local:3", "subsonic:1"), folderFilter = FolderFilterConfig(), playlists = emptyList(),
            listeningStatsMonthly = emptyMap(), listeningMilestones = emptyList(), streamingServers = emptyMap(),
            localSongs = listOf(BackupSong("local:1", "Here", "A"), BackupSong("local:2", "Gone", "A"))
        )
        val library = listOf(testSong("local:9", artist = "A", title = "Here"), testSong("local:3", artist = "B", title = "Someone else's"))
        assertEquals(setOf("local:9", "local:2", "local:3", "subsonic:1"), backup.withSongIdsOf(library).favoriteIds)
        val moved = backup.withSongIdsOf(library, anotherInstall = true).favoriteIds
        assertEquals(setOf("local:9", "subsonic:1"), moved.filterTo(mutableSetOf()) { !it.startsWith("song:") })
        assertEquals(4, moved.size)
    }

    @Test
    fun checkInsWithTheComputerSlowDownAfterALongPause() {
        assertEquals(1_500L, checkInDelayMs(pausedForMs = 0, inFront = true))
        // The computer stops showing the phone after six seconds.
        assertTrue(checkInDelayMs(pausedForMs = 0, inFront = false) < 6_000)
        assertEquals(30_000L, checkInDelayMs(pausedForMs = 10 * 60 * 1000L, inFront = true))
    }

    @Test
    fun theSleepTimerFadesOverTheEndOfTheSong() {
        assertEquals(1f, sleepFade(leftMs = 30_000, fadeMs = 10_000))
        assertEquals(0.5f, sleepFade(leftMs = 5_000, fadeMs = 10_000))
        assertEquals(0f, sleepFade(leftMs = 0, fadeMs = 10_000))
        assertEquals(1f, sleepFade(leftMs = 0, fadeMs = 0))
        assertEquals(1f, sleepFade(leftMs = null, fadeMs = 10_000))
    }

    @Test
    fun aPairingSavedByAnOlderVersionKeepsItsComputerWithTheCodeEncrypted() = runBlocking {
        val old = preferencesOf(
            DESKTOP_ADDRESS to "192.168.1.20:47800#ABC234", DESKTOP_HISTORY_SENT_TO to "ABC234",
            DESKTOP_IMPORTS_FETCHED to "ABC234:7", DESKTOP_TOTALS_SENT_TO to "OLDER2"
        )
        // Nothing changes while the phone can't encrypt, and it's tried again.
        assertEquals(old, EncryptPairingCode { null }.migrate(old))
        assertTrue(EncryptPairingCode { null }.shouldMigrate(old))
        val kept = old.toMutablePreferences().apply {
            this[DESKTOP_ADDRESS] = "192.168.1.20:47800"
            this[DESKTOP_CODE] = "ABC234"
        }
        val migration = EncryptPairingCode { "iv:" + it.reversed() }
        for (saved in listOf(old, kept)) {
            assertTrue(migration.shouldMigrate(saved))
            val new = migration.migrate(saved)
            assertEquals("192.168.1.20:47800", new[DESKTOP_ADDRESS])
            assertEquals(listOf("iv:432CBA", "iv:432CBA", "iv:432CBA:7"), listOf(DESKTOP_CODE, DESKTOP_HISTORY_SENT_TO, DESKTOP_IMPORTS_FETCHED).map { new[it] })
            assertNull(new[DESKTOP_TOTALS_SENT_TO])
            assertFalse(migration.shouldMigrate(new))
        }
        assertFalse(migration.shouldMigrate(preferencesOf()))
    }

    @Test
    fun aPairedComputerIsFollowedOnlyWhenItIsTheSameOne() = runBlocking {
        val home = DesktopAddress("192.168.1.20", 47800, "ABC234")
        val namesake = DiscoveredDesktop("Desk", "192.168.1.30", 47800)
        val moved = DiscoveredDesktop("Desk", "192.168.1.31", 47800)
        assertEquals(moved, movedDesktop(listOf(namesake, moved), home) { it == moved })
        assertNull(movedDesktop(listOf(namesake), home) { false })
        assertNull(movedDesktop(listOf(moved, DiscoveredDesktop("Desk", home.host, home.port)), home) { true })
    }

    @Test
    fun onlyAProgramThatFitsThePlayerIsSentToIt() {
        fun copied(bytes: ByteArray) = ByteArrayOutputStream().let { bytes.inputStream().copyFirmwareTo(it) to it.toByteArray() }
        val program = ByteArray(20_000).also { it[0] = 0xE9.toByte(); it[19_999] = 7 }
        val (accepted, sent) = copied(program)
        assertTrue(accepted)
        assertTrue(program.contentEquals(sent))
        assertFalse(copied(byteArrayOf(0xFF.toByte(), 0xD8.toByte())).first)
        assertFalse(copied(ByteArray(0)).first)
        assertTrue(copied(program.copyOf(MAX_FIRMWARE_BYTES)).first)
        assertFalse(copied(program.copyOf(MAX_FIRMWARE_BYTES + 1)).first)
    }

    @Test
    fun aRoomOnThePhonesOwnHotspotShowsTheHotspotsAddress() {
        fun address(network: String, ip: String) = network to InetAddress.getByName(ip) as Inet4Address
        val mobile = listOf(address("rmnet_data0", "10.20.30.40"), address("v4-rmnet_data1", "192.0.0.4"), address("tun0", "10.8.0.2"))
        assertEquals("192.168.43.1", roomAddress(mobile + address("rndis0", "192.168.42.1") + address("ap0", "192.168.43.1"))?.hostAddress)
        assertEquals("192.168.42.1", roomAddress(mobile + address("rndis0", "192.168.42.1"))?.hostAddress)
        assertNull(roomAddress(mobile))
    }

    @Test
    fun anAddressThatKeepsGuessingRoomCodesIsTurnedAway() {
        val (guesser, guest) = listOf("192.168.1.8", "192.168.1.9").map(InetAddress::getByName)
        val wrongCodes = WrongRoomCodes()
        repeat(MAX_WRONG_ROOM_CODES - 1) { wrongCodes.add(guesser) }
        assertFalse(wrongCodes.tooManyFrom(guesser))
        wrongCodes.add(guesser)
        assertTrue(wrongCodes.tooManyFrom(guesser))
        assertFalse(wrongCodes.tooManyFrom(guest))
    }

    @Test
    fun aGuestKeepsToTheCertificateTheRoomFirstShowed() {
        fun certificate(encoded: String) = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(Base64.getDecoder().decode(encoded))) as X509Certificate
        val room = certificate("MIIBdTCCARugAwIBAgIUV0IVsL1uE8XCflE6LmdSP8rsqhwwCgYIKoZIzj0EAwIwDzENMAsGA1UEAwwEcm9vbTAgFw0yNjEyMjQxMTQ2MzFaGA8yMTI2MTEzMDExNDYzMVowDzENMAsGA1UEAwwEcm9vbTBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABPNQmVD/3xSKBUxWg+hgq0v8abW+GovOoE6yGKaZdMw+/AC5g656KCR7+FXhv12kMkFiWfgZgqPKx44uDXUGG4mjUzBRMB0GA1UdDgQWBBSsRHmqrwJIkC2tPx30m2MuIaf2cTAfBgNVHSMEGDAWgBSsRHmqrwJIkC2tPx30m2MuIaf2cTAPBgNVHRMBAf8EBTADAQH/MAoGCCqGSM49BAMCA0gAMEUCIFlYKJStw2KyhCT0IFvH8tcg34f0oOM6D5zkYALNXu6yAiEAuRibb/u9+C4A6qPG7HQeoc5sNF5FaMtJVhXLLw6S6y8=")
        val another = certificate("MIIBdTCCARugAwIBAgIUINhipS8IDEGuU/a/V6Xlpo/h2CMwCgYIKoZIzj0EAwIwDzENMAsGA1UEAwwEcm9vbTAgFw0yNjEyMjQxMTQ2MzJaGA8yMTI2MTEzMDExNDYzMlowDzENMAsGA1UEAwwEcm9vbTBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABJKraJ6i/wRn32YNPXJvUypGx/QInx+c/viArJUBiQJQG641BuRnURTyV8smWyBuHkJgQDyc7jVKWSuuqKvcaKWjUzBRMB0GA1UdDgQWBBRXDkK7h8b8zf+g6n2h40gGHCESSjAfBgNVHSMEGDAWgBRXDkK7h8b8zf+g6n2h40gGHCESSjAPBgNVHRMBAf8EBTADAQH/MAoGCCqGSM49BAMCA0gAMEUCIERFnsC/B5xtmomeEQ5RyivjkONrZcOrYJ4+XNS8u/1mAiEA80pWoDzHPVOqjqTp+cPjOrP56oX2IJeq1RZ+RYwYgBY=")
        RoomTrustManager(expectedFingerprint = null).checkServerTrusted(arrayOf(room), "ECDHE_ECDSA")
        val joined = RoomTrustManager(room.sha256Fingerprint())
        joined.checkServerTrusted(arrayOf(room), "ECDHE_ECDSA")
        assertThrows(CertificateException::class.java) { joined.checkServerTrusted(arrayOf(another), "ECDHE_ECDSA") }

        val everythingElse = TofuTrustManager(RoomTrustManager(expectedFingerprint = null))
        trustRoomHostCertificate(DesktopCertificate("192.168.1.9", room.sha256Fingerprint()))
        everythingElse.checkServerTrusted(arrayOf(room), "ECDHE_ECDSA", "192.168.1.9")
        everythingElse.checkServerTrusted(arrayOf(another), "ECDHE_ECDSA", "192.168.1.10")
        assertThrows(CertificateException::class.java) { everythingElse.checkServerTrusted(arrayOf(another), "ECDHE_ECDSA", "192.168.1.9") }
        trustRoomHostCertificate(null)
    }

    @Test
    fun aSettingsFileThatCantBeReadIsReadAgain(): Unit = runBlocking {
        val blackout = booleanPreferencesKey("offline_blackout_mode")
        class Store : DataStore<Preferences> {
            private var reads = 0
            override val data = flow { if (reads++ == 0) throw IOException("unreadable") else emit(preferencesOf(blackout to false)) }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = error("unused")
        }
        assertEquals(listOf(false), Store().readable().map { it[blackout] }.toList())
        assertEquals(listOf(true, false), Store().readable(meanwhile = preferencesOf(blackout to true)).map { it[blackout] }.toList())
    }

    @Test
    fun aDamagedSettingsFileStartsOverAndIsReported(): Unit = runBlocking {
        val noted = File.createTempFile("reset", null)
        try {
            ResetSettings.file = noted
            val blackout = booleanPreferencesKey("offline_blackout_mode")
            val damaged = CorruptionException("damaged")
            resetWhenDamaged.handleCorruption(damaged)
            assertEquals(emptySet<String>(), ResetSettings.read())
            val startedOver = resetWhenDamagedTo(ResetSettings.SERVICES, blackout to true).handleCorruption(damaged)
            assertEquals(true, startedOver[blackout])
            assertEquals(setOf(ResetSettings.SERVICES), ResetSettings.read())
            ResetSettings.clear()
            assertEquals(emptySet<String>(), ResetSettings.read())
        } finally {
            ResetSettings.file = null
            noted.delete()
        }
    }

    @Test
    fun aServerTurnedAwayStillTellsOfItsUntrustedCertificate() {
        val untrusted = UntrustedCertificateException("AA:BB", "nas", IOException())
        assertEquals(untrusted, DifferentServerException(untrusted).findUntrustedCertificateCause())
        assertNull(DifferentServerException().findUntrustedCertificateCause())
    }

    @Test
    fun oneAlbumThatFailsDoesNotCostTheRest(): Unit = runBlocking {
        val ids = (1..10).map { "album$it" }
        val (albums, missing) = loadEach(ids) { if (it == "album4") throw SocketTimeoutException("gone") else it }
        assertEquals(ids - "album4", albums)
        assertEquals(1, missing)
        assertThrows(IOException::class.java) { runBlocking { loadEach(ids) { throw SocketTimeoutException("gone") } } }
        assertThrows(CancellationException::class.java) { runBlocking { loadEach(ids) { throw CancellationException() } } }
        assertThrows(DifferentServerException::class.java) { runBlocking { loadEach(ids) { if (it == "album4") throw DifferentServerException() else it } } }
        var asked = 0
        val (first, rest) = loadEach((1..500).map { "$it" }) { if (++asked > 100) throw SocketTimeoutException("gone") else it }
        assertEquals(100, first.size)
        assertEquals(400, rest)
        assertTrue(asked < 130)
        assertEquals(emptyList<String>() to 0, loadEach(emptyList<String>()) { it })
    }

    @Test
    fun albumsAlreadyListedStayWhenTheRestFail(): Unit = runBlocking {
        val client = org.mockito.Mockito.mock(SubsonicApiClient::class.java)
        org.mockito.Mockito.`when`(client.getAllAlbums()).thenReturn(listOf(SubsonicAlbum("a", "A", songCount = 1), SubsonicAlbum("b", "B", songCount = 1)))
        org.mockito.Mockito.`when`(client.getAlbum("b")).thenAnswer { throw SocketTimeoutException("gone") }
        org.mockito.Mockito.`when`(client.getSongs(0)).thenReturn(listOf(SubsonicSong("a1", "One", "a")))
        val (albums, missing) = client.loadAlbums()
        assertEquals(listOf("a"), albums.map { it.id })
        assertEquals(1, missing)
        org.mockito.Mockito.`when`(client.getSongs(0)).thenReturn(emptyList())
        assertThrows(IOException::class.java) { runBlocking { client.loadAlbums() } }
    }

    @Test
    fun aLibraryListedByTheServerIsSortedIntoAlbums() {
        val albums = listOf(
            SubsonicAlbum("a", "A", songCount = 3), SubsonicAlbum("b", "B", songCount = 2), SubsonicAlbum("c", "C", songCount = 1), SubsonicAlbum("d", "D")
        )
        val songs = listOf(
            SubsonicSong("a3", "Three", "a", track = 1, discNumber = 2), SubsonicSong("a2", "Two", "a", track = 2),
            SubsonicSong("a1", "One", "a", track = 1), SubsonicSong("b1", "One", "b", track = 1), SubsonicSong("b1", "One", "b", track = 1),
            SubsonicSong("x", "Elsewhere", "gone")
        )
        val filled = withSongs(albums, songs)
        // The others are missing songs, so each is asked for by itself.
        assertEquals(setOf("a"), filled.keys)
        assertEquals(listOf("a1", "a2", "a3"), filled.getValue("a").song.map { it.id })
        assertEquals(emptyMap<String, SubsonicAlbum>(), withSongs(albums, emptyList()))
    }

    @Test
    fun aShortDropoutDoesNotLoseARequest(): Unit = runBlocking {
        var asked = 0
        assertEquals("ok", retryingDropouts { if (++asked == 1) throw UnknownHostException("gone") else "ok" })
        assertEquals(2, asked)
        asked = 0
        assertThrows(SocketTimeoutException::class.java) { runBlocking { retryingDropouts { asked++; throw SocketTimeoutException() } } }
        assertEquals(1, asked)
    }

    @Test
    fun musicAccessIsAskedForWhereverPhoneSongsShow() {
        assertTrue(LibrarySourceFilter.ALL.showsPhoneSongs())
        assertTrue(LibrarySourceFilter.LOCAL.showsPhoneSongs())
        assertFalse(LibrarySourceFilter.SUBSONIC.showsPhoneSongs())
        assertFalse(LibrarySourceFilter.JELLYFIN.showsPhoneSongs())
    }

    @Test
    fun autoplayKeepsToTheSourceOfTheSongPlaying() {
        val phone = localSong("p", "P", 1_000)
        val jellyfin = phone.copy(id = "j", source = MusicSource.Jellyfin)
        val subsonic = phone.copy(id = "s", source = MusicSource.Subsonic)
        val all = listOf(phone, jellyfin, subsonic)
        all.forEach { assertEquals(listOf(it), all.fromSameSource(it)) }
        assertEquals(all, all.fromSameSource(phone.copy(source = MusicSource.Computer)))
        assertEquals(all, all.fromSameSource(null))
    }

    @Test
    fun coversThatCannotBeReadAreSetAsideUntilTheyCan() {
        val covers = savedCovers("covers")
        val prefs = mutablePreferencesOf(stringPreferencesKey("covers") to "{not json")
        assertEquals(emptyMap<String, String>(), covers.read(prefs))
        covers.write(prefs, mapOf("a" to "new"))
        assertEquals("{not json", prefs[stringPreferencesKey("covers_unreadable")])
        covers.write(prefs, mapOf("a" to "newer"))
        assertEquals("{not json", prefs[stringPreferencesKey("covers_unreadable")])

        prefs[stringPreferencesKey("covers_unreadable")] = """{"a":"old","b":"old"}"""
        assertEquals(mapOf("a" to "newer", "b" to "old"), covers.read(prefs))
        covers.write(prefs, covers.read(prefs) - "b")
        assertEquals(mapOf("a" to "newer"), covers.read(prefs))
        covers.clear(prefs)
        assertEquals(emptyMap<String, String>(), covers.read(prefs))
    }

    @Test
    fun onlyOldCoversThatNoPlaylistUsesAreDeleted() {
        val hour = 60 * 60 * 1_000L
        fun cover(name: String, ageMs: Long) = object : File("/data/data/app/playlist_covers/$name") {
            override fun lastModified() = 100 * hour - ageMs
        }
        val files = listOf(cover("used.jpg", 9 * hour), cover("new.jpg", hour / 2), cover("old.jpg", 2 * hour))
        val unused = unusedCovers(files, setOf("/data/user/0/app/playlist_covers/used.jpg"), 100 * hour)
        assertEquals(listOf("old.jpg"), unused.map { it.name })
    }

    @Test
    fun searchPutsTheBestMatchesFirst() {
        val library = LibraryGroups(listOf(
            testSong("inside", artist = "Others", title = "Deep Blue Sea"),
            testSong("start", artist = "Others", title = "Blue Moon"),
            testSong("whole", artist = "Others", title = "Blue"),
            testSong("artist", artist = "Blue", title = "One Love"),
            testSong("none", artist = "Others", title = "Red")
        ))
        val found = searchLibrary(library, "blue")
        assertEquals(listOf("whole", "artist", "start", "inside"), found.songs.map { it.id })
        assertEquals(listOf("Blue"), found.artists.map { it.artist })
        assertEquals("blue", found.query)
        assertEquals(listOf("start"), searchLibrary(library, "moon others").songs.map { it.id })
        assertEquals(emptyList<Song>(), searchLibrary(library, "green").songs)
    }

    @Test
    fun historyImportReadsRecordsALineEachAndRefusesWhatIsTooLarge() {
        fun import(text: InputStream) = HistoryImport { _, _ -> null }.apply { add("plays.json", text) }.listens()
        fun play(title: String) =
            """{"listened_at":1700000000,"track_metadata":{"track_name":"$title","artist_name":"Artist"}}"""
        assertEquals(listOf("A", "B"), import((play("A") + "\n" + play("B") + "\n").byteInputStream()).map { it.title })
        assertEquals(listOf("A", "B"), import("\uFEFF [${play("A")},\n${play("B")}]".byteInputStream()).map { it.title })
        assertEquals(listOf("A"), import("""{"payload":{"listens":[${play("A")}]}}""".byteInputStream()).map { it.title })
        assertThrows(Exception::class.java) { import((play("A") + "\n{\"listened_at\":17").byteInputStream()) }
        assertThrows(Exception::class.java) { import((play("A") + "\n17\n" + play("B")).byteInputStream()) }
        assertThrows(HistoryTooLargeException::class.java) { csvRows(java.io.StringReader("\"" + "\"\"".repeat(70_000))).toList() }
        assertThrows(HistoryTooLargeException::class.java) { csvRows(java.io.StringReader("a".repeat(64 * 1024 + 1))).toList() }
        assertThrows(HistoryTooLargeException::class.java) { csvRows(java.io.StringReader("\"" + "\"\"".repeat(64 * 1024 + 1))).toList() }
        assertEquals(64 * 1024, csvRows(java.io.StringReader("a".repeat(64 * 1024))).single().single().length)

        // Like a zip bomb.
        fun endless(start: String) = SequenceInputStream(start.byteInputStream(), object : InputStream() {
            override fun read() = 'a'.code
            override fun read(b: ByteArray, off: Int, len: Int) = len.also { b.fill('a'.code.toByte(), off, off + len) }
        })
        assertThrows(HistoryTooLargeException::class.java) { import(endless("title,\"")) }
        assertThrows(HistoryTooLargeException::class.java) {
            import(SequenceInputStream("[".byteInputStream(), object : InputStream() {
                override fun read() = ' '.code
                override fun read(b: ByteArray, off: Int, len: Int) = len.also { b.fill(' '.code.toByte(), off, off + len) }
            }))
        }
    }

    @Test
    fun savedEqualizersAreBroughtIntoRangeForEveryOutput() {
        val peak = EqFilter(EqFilterType.PEAK, 1000f, 3f, 1f)
        val tooMuch = listOf(peak.copy(gainDb = 90f), peak.copy(hz = Float.NaN)) + List(12) { peak }
        val buds = OutputEqualizer(true, List(10) { 0 }, 0, -1, null, true, Float.NaN, tooMuch)
        val levels = EqualizerLevels(
            bandLevelsMb = List(10) { 0 }, advanced = true, advancedPreampDb = Float.NaN, filters = tooMuch,
            outputProfiles = mapOf("4:Buds" to buds, "8:Car" to buds.copy(advancedPreampDb = 99f))
        ).normalized()
        assertEquals(0f, levels.advancedPreampDb)
        val fixed = levels.outputProfiles.getValue("4:Buds")
        assertEquals(0f, fixed.advancedPreampDb)
        assertEquals(levels.filters, fixed.filters)
        assertEquals(10, fixed.filters.size)
        assertEquals(20f, fixed.filters.first().gainDb)
        assertEquals(12f, levels.outputProfiles.getValue("8:Car").advancedPreampDb)
    }

    @Test
    fun aVeryLowSampleRateDoesNotStopTheEqualizer() {
        listOf(1000, 2000, 2010, 2020, 2060).forEach { rate ->
            listOf(5f, 20f, 1000f).forEach { hz ->
                assertTrue(biquadFor(EqFilter(EqFilterType.PEAK, hz, 6f, 1f), rate).all(Double::isFinite))
            }
        }
    }

    @Test
    fun songsLeftOutOfAPartialLoadKeepTheirNames() {
        val known = listOf(BackupSong("subsonic:1", "Old title", "A"), BackupSong("subsonic:2", "Left out", "A"))
        val loaded = listOf(BackupSong("subsonic:1", "One", "A"), BackupSong("subsonic:3", "New", "A"))
        assertEquals(listOf("One", "New", "Left out"), withMissingNames(loaded, known).map { it.title })
    }
}
