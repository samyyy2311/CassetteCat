@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.data.download

import kotlinx.coroutines.withContext
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.core.net.toUri
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.ServerAddresses
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.blackoutActive
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinLibraryRepository
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicLibraryRepository
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.StreamQuality
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger

@OptIn(FlowPreview::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SongDownloadRepository private constructor(private val context: Context) {
    private val serverLibraries by lazy {
        val servers = StreamingServerRepository(context)
        val credentials = CredentialStore(context)
        mapOf(
            "subsonic:" to SubsonicLibraryRepository(servers, credentials),
            "jellyfin:" to JellyfinLibraryRepository(servers, credentials)
        )
    }

    val downloadManager = DownloadManager(
        context,
        DownloadCache.database(context),
        DownloadCache.get(context),
        ResolvingDataSource.Factory(DefaultHttpDataSource.Factory(), object : ResolvingDataSource.Resolver {
            // Downloads keep no sign-in, so the current account's is added here.
            override fun resolveDataSpec(spec: DataSpec): DataSpec {
                if (blackoutActive) throw IOException("Blackout mode is on")
                val songId = spec.key.orEmpty()
                val requested = spec.uri.buildUpon().fragment(null).build()
                val signed = serverLibraries.entries.firstOrNull { songId.startsWith(it.key) }
                    ?.let { runBlocking { it.value.streamUrl(songId) } }
                val url = signed ?: requested.toString()
                // A resumed download keeps its original quality, so its bytes are one file.
                val kbps = spec.uri.fragment?.removePrefix(KBPS_FRAGMENT)?.toIntOrNull() ?: downloadKbps
                val rewritten = StreamQuality.limit(ServerAddresses.rewrite(url), kbps)
                return if (rewritten == requested.toString()) spec else spec.withUri(rewritten.toUri())
            }

            // Otherwise the cache records the signed-in address.
            override fun resolveReportedUri(uri: Uri): Uri = uri.withoutQuery().buildUpon().fragment(null).build()
        }),
        Executor(Runnable::run)
    ).apply { maxParallelDownloads = 1 }

    private val _downloads = MutableStateFlow<Map<String, Download>>(emptyMap())
    val downloads: StateFlow<Map<String, Download>> = _downloads.asStateFlow()
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serviceSettingsRepository = ServiceSettingsRepository(context)
    private val downloadSettings = DownloadSettingsRepository(context)
    private val serverSongs = MutableStateFlow<List<Song>>(emptyList())
    // Kept after removal, so a song bigger than its estimate isn't downloaded again.
    private val knownBytes = ConcurrentHashMap<String, Long>()
    private val removals = AtomicInteger()
    @Volatile private var downloadKbps = 0

    private val _plan = MutableStateFlow(DownloadPlan())
    val plan: StateFlow<DownloadPlan> = _plan.asStateFlow()

    init {
        refreshFromIndex()
        repositoryScope.launch {
            combine(
                serverSongs,
                ListeningStatsRepository(context).listens,
                downloadSettings.rules,
                serviceSettingsRepository.settings.map { it.offlineBlackoutMode }.distinctUntilChanged(),
                combine(meteredNetwork(), _downloads.map { all -> all.values.count { it.state == Download.STATE_COMPLETED } }) { metered, _ ->
                    metered
                }
            ) { songs, listens, rules, offline, metered ->
                downloadKbps = rules.kbps
                PlanInput(songs, listens, rules, offline, metered)
            }
                .debounce(5_000)
                .collectLatest(::plan)
        }
        downloadManager.addListener(object : DownloadManager.Listener {
            override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                refreshFromIndex()
            }

            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                refreshFromIndex()
            }
        })
        repositoryScope.launch {
            var offlineSince = Long.MAX_VALUE
            serviceSettingsRepository.settings
                .map { it.offlineBlackoutMode }
                .distinctUntilChanged()
                .collect { offline ->
                    if (offline) {
                        offlineSince = System.currentTimeMillis()
                        // The service can't start in the background, so pause directly.
                        withContext(Dispatchers.Main) { downloadManager.pauseDownloads() }
                    } else {
                        // Starting the service is refused in the background.
                        runCatching { DownloadService.sendResumeDownloads(context, SongDownloadService::class.java, false) }
                        _downloads.value.values.filter { it.state == Download.STATE_FAILED && it.updateTimeMs >= offlineSince }
                            .forEach { runCatching { DownloadService.sendAddDownload(context, SongDownloadService::class.java, it.request, false) } }
                        offlineSince = Long.MAX_VALUE
                    }
                }
        }
    }

    fun isDownloaded(songId: String): Boolean = _downloads.value[songId]?.state == Download.STATE_COMPLETED

    fun useLibrary(songs: List<Song>) {
        serverSongs.value = songs.filter { it.source == MusicSource.Subsonic || it.source == MusicSource.Jellyfin }
    }

    private suspend fun plan(input: PlanInput) {
        // Taken before any wait, so a Remove all sent meanwhile cancels what this adds.
        val removalsBefore = removals.get()
        val (songs, listens, rules, offline, metered) = input
        // Empty means the server hasn't loaded, not that its songs are gone.
        if (songs.isEmpty()) return
        val current = _downloads.value
        // Downloads from before the rules can't be told apart, so they count as by hand.
        val ruleIds = downloadSettings.ruleDownloads.first() ?: emptySet()
        current.values.filter { it.state == Download.STATE_COMPLETED }
            .forEach { knownBytes["${it.request.id}#${it.request.uri.fragment}"] = it.bytesDownloaded }
        // A server that didn't load keeps its rule downloads and their space until it does.
        val loaded = songs.mapTo(HashSet()) { it.id.substringBefore(':') }
        val unloaded = ruleIds.filterTo(HashSet()) { it.substringBefore(':') !in loaded }
        // An unfinished hand download holds its full size, so the rules don't fill its space.
        val byId = songs.associateBy { it.id }
        val taken = current.values
            .filter { it.state != Download.STATE_FAILED && (it.request.id !in ruleIds || it.request.id in unloaded) }
            .associate { download ->
                val id = download.request.id
                val whole = download.contentLength.takeIf { it > 0 }
                    ?: knownBytes["$id#${download.request.uri.fragment}"]
                    ?: byId[id]?.let { estimatedBytes(it, download.request.uri.fragment?.removePrefix(KBPS_FRAGMENT)?.toIntOrNull() ?: rules.kbps) }
                val unfinishedByHand = download.state != Download.STATE_COMPLETED && id !in ruleIds
                id to if (unfinishedByHand && whole != null) maxOf(download.bytesDownloaded, whole) else download.bytesDownloaded
            }
        val wanted = plannedDownloads(rules, songs, listens, taken) { song ->
            current[song.id]?.takeIf { it.state == Download.STATE_COMPLETED }?.bytesDownloaded
                ?: knownBytes["${song.id}#$KBPS_FRAGMENT${rules.kbps}"] ?: estimatedBytes(song, rules.kbps)
        }
        val wantedIds = wanted.mapTo(HashSet()) { it.id }
        // One the service refused to remove stays, so a later plan tries again.
        val notRemoved = (ruleIds - wantedIds - unloaded).filterNot(::remove)
        // Failures don't start a plan, so a failing song can't loop.
        val missing = wanted.filter { current[it.id].let { download -> download == null || download.state == Download.STATE_FAILED } }
        val held = when {
            wanted.all { current[it.id]?.state == Download.STATE_COMPLETED } -> null
            offline -> DownloadPlan.Held.OFFLINE
            metered -> DownloadPlan.Held.METERED
            else -> null
        }
        // Wi-Fi only covers the whole service, so rule downloads are held off mobile data one by one.
        (ruleIds intersect wantedIds).filter { current[it]?.state != Download.STATE_COMPLETED }.forEach { id ->
            runCatching {
                DownloadService.sendSetStopReason(
                    context, SongDownloadService::class.java, id, if (metered) STOPPED_FOR_WIFI else Download.STOP_REASON_NONE, false
                )
            }
        }
        val queued = if (held == null) missing else emptyList()
        // A failed hand download stays by hand, so turning a rule off can't remove it.
        val claimed = queued.filter { current[it.id] == null || it.id in ruleIds }.map { it.id }
        downloadSettings.setRuleDownloads((ruleIds intersect wantedIds) + unloaded + notRemoved + claimed)
        queued.forEach { download(it, removalsBefore) }
        _plan.value = DownloadPlan(wantedIds, held)
    }

    fun download(song: Song, removalsBefore: Int = removals.get()) {
        val current = _downloads.value[song.id]
        val underWay = current?.state == Download.STATE_DOWNLOADING || current?.state == Download.STATE_QUEUED
        if (current?.state == Download.STATE_COMPLETED || (underWay && current?.request?.uri?.fragment == "$KBPS_FRAGMENT$downloadKbps")) {
            return
        }
        repositoryScope.launch {
            if (serviceSettingsRepository.settings.first().offlineBlackoutMode) {
                return@launch
            }
            runCatching {
                val wifiOnly = AppPreferencesRepository(context).preferences.first().wifiOnlyDownloads
                val requirements = Requirements(
                    if (wifiOnly) Requirements.NETWORK_UNMETERED else Requirements.NETWORK
                )
                DownloadService.sendSetRequirements(context, SongDownloadService::class.java, requirements, false)
                val uri = if (serverLibraries.keys.any { song.id.startsWith(it) }) {
                    song.contentUri.withoutQuery()
                } else {
                    song.contentUri
                }
                val kbps = downloadKbps
                val request = DownloadRequest.Builder(song.id, uri.buildUpon().fragment("$KBPS_FRAGMENT$kbps").build())
                    .setCustomCacheKey(song.id)
                    .setData(song.title.toByteArray())
                    .build()
                synchronized(removals) {
                    if (removals.get() != removalsBefore) return@synchronized
                    // Bytes at another quality can't be resumed, so start afresh.
                    if (current != null && current.request.uri.fragment != "$KBPS_FRAGMENT$kbps") {
                        DownloadService.sendRemoveDownload(context, SongDownloadService::class.java, song.id, false)
                    }
                    DownloadService.sendAddDownload(context, SongDownloadService::class.java, request, false)
                }
            }
        }
    }

    fun remove(songId: String): Boolean = runCatching {
        DownloadService.sendRemoveDownload(context, SongDownloadService::class.java, songId, false)
    }.isSuccess

    /** Its songs' ids can belong to other songs on the new server, which would then play these files. */
    fun savedTitle(songId: String): String? = _downloads.value[songId]?.request?.data?.takeIf { it.isNotEmpty() }?.decodeToString()

    suspend fun removeFromOldServer(isFrom: (String) -> Boolean) {
        useLibrary(emptyList())
        val songIds = downloads.value.keys.filterTo(HashSet(), isFrom)
        if (!songIds.all(::remove)) throw IOException("Couldn't remove the last server's downloads")
        downloadSettings.ruleDownloads.first()?.let { downloadSettings.setRuleDownloads(it - songIds) }
    }

    suspend fun removeAll() {
        // Rules first, so if this stops partway the songs stay rather than coming back.
        val rules = downloadSettings.rules.first()
        downloadSettings.setRules(rules.copy(liked = false, mostPlayed = 0, recentlyPlayed = 0))
        synchronized(removals) {
            removals.incrementAndGet()
            runCatching { DownloadService.sendRemoveAllDownloads(context, SongDownloadService::class.java, false) }
        }
    }

    private fun meteredNetwork() = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        trySend(connectivity.isActiveNetworkMetered)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    private fun refreshFromIndex() {
        _downloads.value = runCatching {
            downloadManager.downloadIndex.getDownloads().use { cursor ->
                val map = mutableMapOf<String, Download>()
                while (cursor.moveToNext()) {
                    val download = cursor.download
                    map[download.request.id] = download
                }
                map
            }
        }.getOrDefault(emptyMap())
    }

    companion object {
        @android.annotation.SuppressLint("StaticFieldLeak")
        @Volatile private var instance: SongDownloadRepository? = null

        fun getInstance(context: Context): SongDownloadRepository =
            instance ?: synchronized(this) {
                instance ?: SongDownloadRepository(context.applicationContext).also { instance = it }
            }
    }
}

private fun Uri.withoutQuery(): Uri = buildUpon().clearQuery().build()

private data class PlanInput(val songs: List<Song>, val listens: List<Listen>, val rules: DownloadRules, val offline: Boolean, val metered: Boolean)

private const val KBPS_FRAGMENT = "kbps="
private const val STOPPED_FOR_WIFI = 1

data class DownloadPlan(val wanted: Set<String> = emptySet(), val held: Held? = null) {
    enum class Held { OFFLINE, METERED }
}

internal fun estimatedBytes(song: Song, kbps: Int): Long {
    val own = song.bitrateKbps.takeIf { it > 0 }
    val rate = if (kbps > 0) minOf(kbps, own ?: kbps) else own ?: 320
    return rate * 125L * song.durationMs / 1000
}

/** A song bigger than all the space is skipped rather than ending the list. */
internal fun plannedDownloads(
    rules: DownloadRules,
    serverSongs: List<Song>,
    listens: List<Listen>,
    byHand: Map<String, Long>,
    sizeOf: (Song) -> Long
): List<Song> {
    val byId = serverSongs.associateBy { it.id }
    // History may have no song id, so match by name as stats do.
    val byName = HashMap<String, Song>().apply { serverSongs.forEach { putIfAbsent(songMatchKey(it.title, it.artist), it) } }
    val heard = listens.mapNotNull { listen ->
        (listen.songId?.let(byId::get) ?: byName[songMatchKey(listen.title, listen.artist)])?.let { it to listen }
    }
    val liked = if (rules.liked) serverSongs.filter { it.isFavorite } else emptyList()
    val mostPlayed = heard.filter { it.second.counted }
        .groupingBy { it.first }
        .fold(0) { plays, (_, listen) -> plays + (listen.plays ?: 1) }
        .entries.sortedByDescending { it.value }
        .take(rules.mostPlayed)
        .map { it.key }
    val recent = heard.sortedByDescending { it.second.at }.map { it.first }.distinct().take(rules.recentlyPlayed)
    var room = rules.limitBytes - byHand.values.sum()
    val planned = mutableListOf<Song>()
    for (song in (liked + mostPlayed + recent).distinctBy { it.id }) {
        val size = if (song.id in byHand) 0L else sizeOf(song)
        if (size > room) continue
        room -= size
        planned += song
    }
    return planned
}
