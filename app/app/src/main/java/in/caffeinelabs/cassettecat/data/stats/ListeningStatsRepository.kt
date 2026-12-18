package `in`.caffeinelabs.cassettecat.data.stats

import android.app.backup.BackupManager
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import java.io.File
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

private val Context.statsDataStore by preferencesDataStore(name = "listening_stats", corruptionHandler = resetWhenDamaged)
private val STATS_KEY = stringPreferencesKey("stats_json")

private const val PLAY_COUNT_SHARE = 0.9
private const val UNKNOWN_LENGTH_PLAY_MS = 30_000L

/** Whether [listenedMs] of a song [durationMs] long counts as a play: most of it, or half a minute when its length is unknown. */
internal fun countsAsPlay(listenedMs: Long, durationMs: Long): Boolean =
    listenedMs >= if (durationMs > 0) (durationMs * PLAY_COUNT_SHARE).toLong() else UNKNOWN_LENGTH_PLAY_MS

/** The totals a milestone is reached at, smallest first, in minutes or plays. */
val MILESTONE_THRESHOLDS = listOf(100L, 500L, 1_000L, 2_500L, 5_000L, 10_000L, 25_000L, 50_000L, 100_000L)


private fun MilestoneType.units(amount: Long): Long = if (this == MilestoneType.MINUTES_PLAYED) amount / 60_000 else amount

// Listening at a moment: a single listen, or a month known only by its totals, counted at its start.
private class Heard(val at: Long, val ms: Long, val plays: Long) {
    fun amount(type: MilestoneType) = if (type == MilestoneType.MINUTES_PLAYED) ms else plays
}

/**
 * Every milestone [listens] and the [monthTotals] kept from before the listening log reach, each dated by when it was
 * reached, everything taken in the order it happened, as imported history can be older than those months.
 */
fun milestonesReached(listens: List<Listen>, monthTotals: Map<String, MonthlyStats> = emptyMap()): List<Milestone> {
    val zone = ZoneId.systemDefault()
    val ordered = (listens.map { Heard(it.at, it.ms, if (it.counted) 1L else 0L) } +
        monthTotals.mapNotNull { (month, stats) ->
            runCatching { YearMonth.parse(month) }.getOrNull()?.let {
                Heard(it.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(), stats.listeningMs, stats.songPlayCounts.values.sum().toLong())
            }
        }).sortedBy { it.at }
    return MilestoneType.entries.flatMap { type ->
        var heard = 0L
        var next = 0
        buildList {
            for (moment in ordered) {
                if (next == MILESTONE_THRESHOLDS.size) break
                heard += moment.amount(type)
                while (next < MILESTONE_THRESHOLDS.size && MILESTONE_THRESHOLDS[next] <= type.units(heard)) {
                    add(Milestone(type, MILESTONE_THRESHOLDS[next++], moment.at))
                }
            }
        }
    }
}

@Serializable
data class MonthlyStats(
    val songPlayCounts: Map<String, Int> = emptyMap(),
    val listeningMs: Long = 0L,
    val songListeningMs: Map<String, Long> = emptyMap()
)

/** The month with each song under the id [newId] gives it, songs that end up under one added together. */
internal fun MonthlyStats.withSongIds(newId: (String) -> String): MonthlyStats {
    fun <T> Map<String, T>.renamed(sum: (T, T) -> T): Map<String, T> =
        entries.groupBy({ newId(it.key) }, { it.value }).mapValues { (_, values) -> values.reduce(sum) }
    return copy(songPlayCounts = songPlayCounts.renamed(Int::plus), songListeningMs = songListeningMs.renamed(Long::plus))
}

enum class MilestoneType { MINUTES_PLAYED, SONGS_PLAYED }

@Serializable
data class Milestone(
    val type: MilestoneType,
    val thresholdValue: Long,
    val reachedAtMs: Long,
    /** Set on an artist's own milestone, counted from plays of their songs. */
    val artist: String? = null
)

@Serializable
data class Listen(
    val at: Long,
    val title: String,
    val artist: String,
    val album: String = "",
    val genre: String = "",
    val ms: Long,
    val songId: String? = null,
    val counted: Boolean = true,
    /** Set only on a month's total for a song from before single listens were kept, sent to the computer. */
    val plays: Int? = null,
    /** Set on a listen read from a download, which is timed when it began rather than when it ended. */
    val imported: Boolean = false,
    /** Set, while importing, on a play read back from this app's own export, which starts when the logged play did. */
    @Transient val ownExport: Boolean = false
)

val Listen.statsSongId: String get() = songId ?: "song:" + songMatchKey(title, artist)

// The same listen on both devices: song ids differ between devices and change when the phone rescans, but when a
// listen ended and what played don't.
internal val Listen.identity: Pair<Long, String> get() = at to songMatchKey(title, artist)

val Listen.monthKey: String get() = YearMonth.from(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())).toString()

internal fun monthlyStatsOf(listens: List<Listen>, earlier: Map<String, MonthlyStats>): Map<String, MonthlyStats> {
    val monthly = earlier.toMutableMap()
    // Each month is summed into maps of its own, as adding a listen to a read-only map copies all of it, which on a
    // record of tens of thousands of listens took seconds.
    listens.groupBy { it.monthKey }.forEach { (key, inMonth) ->
        val month = monthly[key] ?: MonthlyStats()
        val plays = LinkedHashMap(month.songPlayCounts)
        val songMs = LinkedHashMap(month.songListeningMs)
        var ms = month.listeningMs
        inMonth.forEach { listen ->
            val id = listen.statsSongId
            // A play counts once most of a song is heard, but listening time counts every minute, skips included.
            if (listen.counted) plays.merge(id, 1, Int::plus)
            ms += listen.ms
            songMs.merge(id, listen.ms, Long::plus)
        }
        monthly[key] = month.copy(songPlayCounts = plays, listeningMs = ms, songListeningMs = songMs)
    }
    return monthly
}

/** [current] with the listens of [added] it doesn't already have. */
internal fun withListens(current: List<Listen>, added: List<Listen>): List<Listen> {
    val known = current.mapTo(HashSet()) { it.identity }
    return current + added.distinctBy { it.identity }.filterNot { it.identity in known }
}

/** Each milestone in either list once, dated by whichever reached it first. */
internal fun withMilestones(current: List<Milestone>, added: List<Milestone>): List<Milestone> =
    (current + added).groupBy { Triple(it.type, it.thresholdValue, it.artist) }.map { (_, same) -> same.minBy { it.reachedAtMs } }

// Monthly totals from before the listening log existed are kept as they were, since their single listens are unknown.
@Serializable
private data class StatsData(
    val monthly: Map<String, MonthlyStats> = emptyMap(),
    val milestones: List<Milestone> = emptyList()
)

private object ListeningLog {
    val listens = MutableStateFlow<List<Listen>?>(null)
    val lock = Mutex()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

class ListeningStatsRepository(private val context: Context) {
    private val logFile = File(context.filesDir, "listening_log.jsonl")
    private val stored = context.statsDataStore.data.map { it.decode() }

    val listens: Flow<List<Listen>> = ListeningLog.listens.onStart { load() }.filterNotNull()
    val earlierMonthlyStats: Flow<Map<String, MonthlyStats>> = stored.map { it.monthly }
    val monthlyStats: Flow<Map<String, MonthlyStats>> =
        combine(listens, earlierMonthlyStats, ::monthlyStatsOf).flowOn(Dispatchers.Default)
    val milestones: Flow<List<Milestone>> = combine(listens, stored) { all, data ->
        // The ones saved at the time stand in for any the log and the months kept can't place.
        val earlier = data.milestones.filter { it.thresholdValue in MILESTONE_THRESHOLDS }
        (milestonesReached(all, data.monthly) + earlier).distinctBy { it.type to it.thresholdValue }
    }.flowOn(Dispatchers.Default)

    fun record(listen: Listen) {
        ListeningLog.scope.launch { addListens(listOf(listen)) }
    }

    /** Adds the listens not already in the log, and returns how many that was. */
    suspend fun addListens(listens: List<Listen>): Int = add(listens) { new, _ -> new }

    /**
     * Adds imported listens, leaving out plays the log already has under a slightly different time, checked against
     * the log as it is when they're written, so a song finishing during the import isn't counted twice.
     */
    suspend fun addImported(listens: List<Listen>): Int = add(listens) { new, current -> HistoryImport.withoutRepeats(new, current) }

    /** Adds listens another device played, leaving out ones the log already has as an import, timed differently. */
    suspend fun addPlayedElsewhere(listens: List<Listen>): Int =
        add(listens) { new, current -> HistoryImport.withoutImportedCopies(new, current) }

    private suspend fun add(listens: List<Listen>, keep: (List<Listen>, List<Listen>) -> List<Listen>): Int {
        if (listens.isEmpty()) return 0
        val added = ListeningLog.lock.withLock {
            val current = loaded()
            val known = current.mapTo(HashSet()) { it.identity }
            val new = withContext(Dispatchers.Default) { keep(listens.distinctBy { it.identity }.filterNot { it.identity in known }, current) }
            if (new.isEmpty()) return 0
            // Written and published together, so leaving the screen can't leave the file ahead of what's shown.
            withContext(Dispatchers.IO + NonCancellable) {
                logFile.appendText(new.joinToString("") { sharedJson.encodeToString(it) + "\n" })
                ListeningLog.listens.value = current + new
            }
            new.size
        }
        BackupManager(context).dataChanged()
        return added
    }

    suspend fun clearAll() = replaceAll(emptyList(), emptyMap(), emptyList())

    /**
     * Deletes the record, and the listens still waiting to reach the computer, outside any screen, so leaving the screen
     * that asked can't stop it halfway. [onFailed] runs on the main thread when it couldn't all be deleted.
     */
    fun deleteRecord(onFailed: () -> Unit) {
        ListeningLog.scope.launch {
            val deleted = runCatching {
                clearAll()
                DesktopRemoteRepository.getInstance(context).dropPendingListens()
            }.isSuccess
            if (!deleted) withContext(Dispatchers.Main) { onFailed() }
        }
    }

    /**
     * Adds a backup's record to this one rather than replacing it, as what was played or imported since the backup was
     * made still happened: its listens not already here, its months kept as totals that aren't, and its milestones.
     */
    suspend fun restore(listens: List<Listen>, earlierMonthly: Map<String, MonthlyStats>, milestones: List<Milestone>) {
        ListeningLog.lock.withLock {
            val merged = withListens(loaded(), listens)
            withContext(Dispatchers.IO + NonCancellable) {
                writeLog(merged)
                ListeningLog.listens.value = merged
                context.statsDataStore.edit { prefs ->
                    val current = prefs.decode()
                    prefs[STATS_KEY] = sharedJson.encodeToString(
                        StatsData(earlierMonthly + current.monthly, withMilestones(current.milestones, milestones))
                    )
                }
            }
        }
        BackupManager(context).dataChanged()
    }

    suspend fun changeSongIds(ofListen: (Listen) -> String?, ofTotal: (String) -> String) {
        ListeningLog.lock.withLock {
            val changed = loaded().map { it.copy(songId = ofListen(it)) }
            withContext(Dispatchers.IO + NonCancellable) {
                writeLog(changed)
                ListeningLog.listens.value = changed
                context.statsDataStore.edit { prefs ->
                    val current = prefs.decode()
                    prefs[STATS_KEY] = sharedJson.encodeToString(current.copy(monthly = current.monthly.mapValues { (_, month) -> month.withSongIds(ofTotal) }))
                }
            }
        }
        BackupManager(context).dataChanged()
    }

    /** Listens made from [keepSince] on stay, as playback goes on meanwhile, except those that came from [notKept]. */
    suspend fun replaceAll(
        listens: List<Listen>,
        earlierMonthly: Map<String, MonthlyStats>,
        milestones: List<Milestone>,
        keepSince: Long? = null,
        notKept: List<Listen> = emptyList()
    ) {
        ListeningLog.lock.withLock {
            val restored = notKept.mapTo(HashSet()) { it.identity }
            val newer = keepSince?.let { since -> loaded().filter { it.at >= since && it.identity !in restored } }.orEmpty()
            val unique = (listens + newer).distinctBy { it.identity }
            withContext(Dispatchers.IO + NonCancellable) {
                writeLog(unique)
                ListeningLog.listens.value = unique
                context.statsDataStore.edit { it[STATS_KEY] = sharedJson.encodeToString(StatsData(earlierMonthly, milestones)) }
            }
        }
        BackupManager(context).dataChanged()
    }

    // Written whole to another file and swapped in, so the app closing partway keeps the earlier log.
    private fun writeLog(listens: List<Listen>) {
        val next = File(logFile.path + ".new")
        next.writeText(listens.joinToString("") { sharedJson.encodeToString(it) + "\n" })
        if (!next.renameTo(logFile)) throw java.io.IOException("Couldn't replace the listening log")
    }

    private suspend fun load() = ListeningLog.lock.withLock { loaded() }

    private suspend fun loaded(): List<Listen> = ListeningLog.listens.value ?: withContext(Dispatchers.IO) {
        if (!logFile.exists()) return@withContext emptyList()
        val all = logFile.readLines().mapNotNull { line -> runCatching { sharedJson.decodeFromString<Listen>(line) }.getOrNull() }
        // Earlier versions could save a computer's listen twice, so a log holding repeats is written back without them.
        all.distinctBy { it.identity }.also { unique ->
            if (unique.size != all.size) writeLog(unique)
        }
    }.also { ListeningLog.listens.value = it }

    private fun Preferences.decode(): StatsData =
        this[STATS_KEY]?.let { runCatching { sharedJson.decodeFromString<StatsData>(it) }.getOrNull() } ?: StatsData()
}
