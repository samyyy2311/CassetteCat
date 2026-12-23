package `in`.caffeinelabs.cassettecat.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class AutoBackupEvery { OFF, DAILY, WEEKLY, MONTHLY, CUSTOM }

enum class AutoBackupProblem { FAILED, PLACE_GONE, NO_MUSIC, OFFLINE, NOTHING_YET }

data class AutoBackupSettings(
    val every: AutoBackupEvery = AutoBackupEvery.OFF,
    val everyDays: Int = DEFAULT_EVERY_DAYS,
    val place: String? = null,
    val lastAtMs: Long? = null,
    val problem: AutoBackupProblem? = null,
    val hasPhoneCopy: Boolean = false
)

const val DEFAULT_EVERY_DAYS = 14
private const val WORK = "auto_backup"
// Writing here stays on the phone, so Offline Blackout Mode doesn't hold it back.
private val ON_PHONE = setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents")

private val Context.autoBackupDataStore by preferencesDataStore(name = "auto_backup", corruptionHandler = resetWhenDamaged)
private val EVERY = stringPreferencesKey("every")
private val EVERY_DAYS = intPreferencesKey("every_days")
private val PLACE = stringPreferencesKey("place")
private val LAST_AT = longPreferencesKey("last_at")
private val PROBLEM = stringPreferencesKey("problem")
// Only so the settings are read again once a copy is made.
private val PHONE_COPY = booleanPreferencesKey("phone_copy")
private val backingUp = Mutex()

internal fun autoBackupDue(lastAtMs: Long?, every: AutoBackupEvery, everyDays: Int, today: LocalDate, zone: ZoneId): Boolean {
    if (every == AutoBackupEvery.OFF) return false
    val last = lastAtMs?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: return true
    val next = when (every) {
        AutoBackupEvery.OFF -> return false
        AutoBackupEvery.DAILY -> last.plusDays(1)
        AutoBackupEvery.WEEKLY -> last.plusWeeks(1)
        AutoBackupEvery.MONTHLY -> last.plusMonths(1)
        AutoBackupEvery.CUSTOM -> last.plusDays(everyDays.coerceAtLeast(1).toLong())
    }
    return !today.isBefore(next)
}

private fun BackupBundle.isEmpty() =
    favoriteIds.isEmpty() && likedArtists.isNullOrEmpty() && playlists.isEmpty() && listeningLog.isEmpty() && listeningStatsMonthly.isEmpty()

private fun backupIn(bytes: ByteArray?): BackupBundle? =
    bytes?.let { runCatching { sharedJson.decodeFromString<BackupBundle>(String(it)) }.getOrNull() }

private fun holdsBackup(bytes: ByteArray?): Boolean = backupIn(bytes)?.isEmpty() == false

private fun BackupBundle.undescribedSongIds() = localSongIds() - localSongs.mapTo(mutableSetOf()) { it.id }

/** Songs that can't be read now, as on a card that's out, stay described as they were in an [earlier] backup. */
private fun BackupBundle.withSongsDescribedIn(earlier: ByteArray?): BackupBundle {
    val missing = undescribedSongIds()
    if (missing.isEmpty()) return this
    // Another install's ids belong to other songs.
    val before = backupIn(earlier)?.takeIf { it.installId == installId } ?: return this
    return copy(localSongs = localSongs + before.localSongs.filter { it.id in missing })
}

/** The new backup is checked and kept on the phone, with the one before it, before the chosen file is overwritten. */
internal suspend fun saveAutoBackup(
    collected: String, copies: File, offline: suspend () -> Boolean, write: (ByteArray) -> Unit, read: () -> ByteArray?
): AutoBackupProblem? {
    val bundle = runCatching { sharedJson.decodeFromString<BackupBundle>(collected) }.getOrNull() ?: return AutoBackupProblem.FAILED
    if (bundle.localSongIds().isNotEmpty() && bundle.localSongs.isEmpty()) return AutoBackupProblem.NO_MUSIC
    val latest = File(copies, "latest.json")
    val phoneCopy = latest.takeIf { it.exists() }?.readBytes()
    val describedHere = bundle.withSongsDescribedIn(phoneCopy)
    // The chosen file can hold the only backup there is, as after a reinstall, or the only description of a song.
    val looksThere = bundle.isEmpty() || describedHere.undescribedSongIds().isNotEmpty()
    val unchecked = looksThere && offline()
    val there = if (looksThere && !unchecked) runCatching(read) else null
    if (bundle.isEmpty()) {
        if (there?.isFailure == true) return AutoBackupProblem.PLACE_GONE
        if (holdsBackup(there?.getOrNull()) || holdsBackup(phoneCopy)) return AutoBackupProblem.NOTHING_YET
    }
    val described = describedHere.withSongsDescribedIn(there?.getOrNull())
    val json = if (described == bundle) collected else sharedJson.encodeToString(described)
    copies.mkdirs()
    val next = File(copies, "latest.json.new")
    next.writeText(json)
    // Copied, so the latest is there even if the app is closed partway.
    if (latest.exists()) Files.copy(latest.toPath(), File(copies, "previous.json").toPath(), StandardCopyOption.REPLACE_EXISTING)
    Files.move(next.toPath(), latest.toPath(), StandardCopyOption.ATOMIC_MOVE)
    if (unchecked || offline()) return AutoBackupProblem.OFFLINE
    if (there?.isFailure == true) return AutoBackupProblem.PLACE_GONE
    val bytes = json.toByteArray()
    try {
        write(bytes)
    } catch (e: SecurityException) {
        return AutoBackupProblem.PLACE_GONE
    } catch (e: FileNotFoundException) {
        return AutoBackupProblem.PLACE_GONE
    } catch (e: IOException) {
        return AutoBackupProblem.FAILED
    }
    // Checking the file can download it.
    if (offline()) return AutoBackupProblem.OFFLINE
    return if (runCatching(read).getOrNull()?.contentEquals(bytes) == true) null else AutoBackupProblem.FAILED
}

/** Another place can be chosen during a backup, and the result only belongs to the one it was made for. */
internal fun MutablePreferences.saveResult(place: String, problem: AutoBackupProblem?, nowMs: Long, hasPhoneCopy: Boolean) {
    this[PHONE_COPY] = hasPhoneCopy
    if (this[PLACE] != place) return
    if (problem == null) this[LAST_AT] = nowMs
    if (problem == null) remove(PROBLEM) else this[PROBLEM] = problem.name
}

/** Kept apart from the backup itself, as a chosen file only works on the phone that chose it. */
class AutoBackupRepository(private val context: Context) {
    val settings: Flow<AutoBackupSettings> = context.autoBackupDataStore.data.map { prefs ->
        AutoBackupSettings(
            prefs[EVERY]?.let { name -> AutoBackupEvery.entries.firstOrNull { it.name == name } } ?: AutoBackupEvery.OFF,
            prefs[EVERY_DAYS] ?: DEFAULT_EVERY_DAYS,
            prefs[PLACE],
            prefs[LAST_AT],
            prefs[PROBLEM]?.let { name -> AutoBackupProblem.entries.firstOrNull { it.name == name } },
            phoneCopy.exists()
        )
    }.flowOn(Dispatchers.IO)

    val phoneCopy: File get() = File(copies, "latest.json")
    private val copies get() = File(context.filesDir, "auto_backup")

    suspend fun setEvery(every: AutoBackupEvery, everyDays: Int? = null) {
        context.autoBackupDataStore.edit {
            it[EVERY] = every.name
            if (everyDays != null) it[EVERY_DAYS] = everyDays
        }
        val work = WorkManager.getInstance(context)
        if (every == AutoBackupEvery.OFF) {
            work.cancelUniqueWork(WORK)
            return
        }
        // Daily, checking whether one is due; it stays booked across restarts and updates.
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    suspend fun setPlace(uri: Uri): AutoBackupProblem? {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(uri, flags)
        val old = settings.first().place
        context.autoBackupDataStore.edit {
            // The last backup was made elsewhere, so one is due here even if the app closes first.
            if (it[PLACE] != uri.toString()) {
                it.remove(LAST_AT)
                it.remove(PROBLEM)
            }
            it[PLACE] = uri.toString()
        }
        if (old != null && old != uri.toString()) runCatching { context.contentResolver.releasePersistableUriPermission(old.toUri(), flags) }
        return backUpNow()
    }

    suspend fun backUpNow(): AutoBackupProblem? = withContext(Dispatchers.IO + NonCancellable) {
        backingUp.withLock {
            val place = settings.first().place?.toUri() ?: return@withLock null
            val problem = try {
                val json = BackupRepository(context).createBackup()
                val resolver = context.contentResolver
                saveAutoBackup(
                    json, copies,
                    offline = { place.authority !in ON_PHONE && ServiceSettingsRepository(context).settings.first().offlineBlackoutMode },
                    write = { bytes -> resolver.openOutputStream(place, "wt")?.use { it.write(bytes) } ?: throw FileNotFoundException() },
                    read = { resolver.openInputStream(place)?.use { it.readBytes() } ?: throw FileNotFoundException() }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AutoBackupProblem.FAILED
            }
            context.autoBackupDataStore.edit { it.saveResult(place.toString(), problem, System.currentTimeMillis(), phoneCopy.exists()) }
            problem
        }
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repository = AutoBackupRepository(applicationContext)
        val settings = repository.settings.first()
        if (settings.place != null && autoBackupDue(settings.lastAtMs, settings.every, settings.everyDays, LocalDate.now(), ZoneId.systemDefault())) {
            repository.backUpNow()
        }
        return Result.success()
    }
}
