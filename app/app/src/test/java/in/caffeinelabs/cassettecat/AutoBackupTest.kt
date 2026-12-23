package `in`.caffeinelabs.cassettecat

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import `in`.caffeinelabs.cassettecat.data.backup.AutoBackupEvery
import `in`.caffeinelabs.cassettecat.data.backup.AutoBackupProblem
import `in`.caffeinelabs.cassettecat.data.backup.BackupBundle
import `in`.caffeinelabs.cassettecat.data.backup.BackupSong
import `in`.caffeinelabs.cassettecat.data.backup.autoBackupDue
import `in`.caffeinelabs.cassettecat.data.backup.saveAutoBackup
import `in`.caffeinelabs.cassettecat.data.backup.saveResult
import `in`.caffeinelabs.cassettecat.data.library.FolderFilterConfig
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerLevels
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettings
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBackupTest {
    private val zone = ZoneOffset.UTC
    private fun at(date: String) = LocalDate.parse(date).atTime(23, 0).toInstant(zone).toEpochMilli()

    private fun backup(createdAt: Long, localSongs: List<BackupSong> = listOf(BackupSong("local:1", "One", "Artist")), likes: Set<String> = setOf("local:1")) = sharedJson.encodeToString(
        BackupBundle(
            createdAt = createdAt, serviceSettings = ServiceSettings(), equalizer = EqualizerLevels(), favoriteIds = likes,
            folderFilter = FolderFilterConfig(), playlists = emptyList(), listeningStatsMonthly = emptyMap(),
            listeningMilestones = emptyList(), streamingServers = emptyMap(), localSongs = localSongs
        )
    )

    @Test
    fun backupIsDueByCalendarDayWeekMonthOrCustomDays() {
        fun due(last: String?, every: AutoBackupEvery, today: String, days: Int = 3) =
            autoBackupDue(last?.let(::at), every, days, LocalDate.parse(today), zone)

        assertTrue(due(null, AutoBackupEvery.WEEKLY, "2026-12-01"))
        assertFalse(due(null, AutoBackupEvery.OFF, "2026-12-01"))
        assertFalse(due("2026-12-01", AutoBackupEvery.DAILY, "2026-12-01"))
        assertTrue(due("2026-12-01", AutoBackupEvery.DAILY, "2026-12-02"))
        assertFalse(due("2026-12-01", AutoBackupEvery.WEEKLY, "2026-12-07"))
        assertTrue(due("2026-12-01", AutoBackupEvery.WEEKLY, "2026-12-08"))
        assertFalse(due("2026-01-31", AutoBackupEvery.MONTHLY, "2026-02-27"))
        assertTrue(due("2026-01-31", AutoBackupEvery.MONTHLY, "2026-02-28"))
        assertFalse(due("2026-12-01", AutoBackupEvery.CUSTOM, "2026-12-03"))
        assertTrue(due("2026-12-01", AutoBackupEvery.CUSTOM, "2026-12-04"))
    }

    @Test
    fun newBackupReplacesTheFileOnlyOnceCheckedAndKeepsTheOneBefore() {
        val copies = Files.createTempDirectory("auto").toFile()
        var place = byteArrayOf()

        assertNull(saveAutoBackup(backup(1), copies, { place = it }, { place }))
        assertNull(saveAutoBackup(backup(2), copies, { place = it }, { place }))
        assertEquals(backup(2), String(place))
        assertEquals(backup(2), File(copies, "latest.json").readText())
        assertEquals(backup(1), File(copies, "previous.json").readText())

        assertEquals(AutoBackupProblem.NO_MUSIC, saveAutoBackup(backup(3, localSongs = emptyList()), copies, { place = it }, { place }))
        assertEquals(AutoBackupProblem.FAILED, saveAutoBackup("{", copies, { place = it }, { place }))
        assertEquals(backup(2), String(place))
        assertEquals(backup(2), File(copies, "latest.json").readText())
        copies.deleteRecursively()
    }

    @Test
    fun emptyLibraryDoesNotReplaceABackupAlreadyThere() {
        val copies = Files.createTempDirectory("auto").toFile()
        val empty = backup(2, likes = emptySet())
        var place = backup(1).toByteArray()

        assertEquals(AutoBackupProblem.NOTHING_YET, saveAutoBackup(empty, copies, { place = it }, { place }))
        assertEquals(backup(1), String(place))
        assertEquals(AutoBackupProblem.PLACE_GONE, saveAutoBackup(empty, copies, { place = it }, { throw IOException() }))
        assertEquals(backup(1), String(place))

        place = byteArrayOf()
        assertNull(saveAutoBackup(empty, copies, { place = it }, { place }))
        assertNull(saveAutoBackup(backup(3), copies, { place = it }, { place }))
        place = byteArrayOf()
        assertEquals(AutoBackupProblem.NOTHING_YET, saveAutoBackup(empty, copies, { place = it }, { place }))
        assertEquals(backup(3), File(copies, "latest.json").readText())
        copies.deleteRecursively()
    }

    @Test
    fun aResultIsOnlySavedForThePlaceItWasMadeFor() {
        val place = stringPreferencesKey("place")
        val lastAt = longPreferencesKey("last_at")
        val problem = stringPreferencesKey("problem")
        val phoneCopy = booleanPreferencesKey("phone_copy")
        val prefs = mutablePreferencesOf(place to "b")

        prefs.saveResult("a", null, 5, hasPhoneCopy = true)
        assertNull(prefs[lastAt])
        prefs.saveResult("a", AutoBackupProblem.FAILED, 5, hasPhoneCopy = true)
        assertNull(prefs[problem])
        assertEquals(true, prefs[phoneCopy])

        prefs.saveResult("b", AutoBackupProblem.FAILED, 6, hasPhoneCopy = true)
        assertEquals("FAILED", prefs[problem])
        assertNull(prefs[lastAt])
        prefs.saveResult("b", null, 7, hasPhoneCopy = true)
        assertEquals(7L, prefs[lastAt])
        assertNull(prefs[problem])
    }

    @Test
    fun failedOrUnreachableFileKeepsTheCopyOnThePhone() {
        val copies = Files.createTempDirectory("auto").toFile()

        assertEquals(AutoBackupProblem.PLACE_GONE, saveAutoBackup(backup(1), copies, { throw SecurityException() }, { null }))
        assertEquals(AutoBackupProblem.PLACE_GONE, saveAutoBackup(backup(2), copies, { throw FileNotFoundException() }, { null }))
        assertEquals(AutoBackupProblem.FAILED, saveAutoBackup(backup(3), copies, { throw IOException() }, { null }))
        assertEquals(AutoBackupProblem.FAILED, saveAutoBackup(backup(4), copies, {}, { "half".toByteArray() }))
        assertEquals(AutoBackupProblem.OFFLINE, saveAutoBackup(backup(5), copies, null, { null }))
        assertEquals(backup(5), File(copies, "latest.json").readText())
        assertEquals(backup(4), File(copies, "previous.json").readText())
        copies.deleteRecursively()
    }
}
