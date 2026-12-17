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
            // Saved downloads keep no sign-in, so it's added here from the account as it is now. The address is the
            // account's too, as it can have changed since; switching servers removes the last one's downloads.
            override fun resolveDataSpec(spec: DataSpec): DataSpec {
                if (blackoutActive) throw IOException("Blackout mode is on")
                val songId = spec.key.orEmpty()
                val requested = spec.uri.buildUpon().fragment(null).build()
                val signed = serverLibraries.entries.firstOrNull { songId.startsWith(it.key) }
                    ?.let { runBlocking { it.value.streamUrl(songId) } }
                val url = signed ?: requested.toString()
                // A download resumed later carries on at the quality it began with, so its bytes are all one file.
                val kbps = spec.uri.fragment?.removePrefix(KBPS_FRAGMENT)?.toIntOrNull() ?: downloadKbps
                val rewritten = StreamQuality.limit(ServerAddresses.rewrite(url), kbps)
                return if (rewritten == requested.toString()) spec else spec.withUri(rewritten.toUri())
            }

            // The cache records the address it read from, which would otherwise keep the sign-in.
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
    // Each finished song's real size, kept after it's removed, so one bigger than its estimate isn't downloaded again.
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
                // Wi-Fi coming back starts songs held for it, and a finished song's real size replaces its estimate.
                combine(meteredNetwork(), _downloads.map { all -> all.values.count { it.state == Download.STATE_COMPLETED } }) { metered, _ ->
                    metered
                }
            ) { songs, listens, rules, offline, metered ->
                downloadKbps = rules.kbps
                PlanInput(songs, listens, rules, offline, metered)
            }
                // Likes, plays and library loads come in bursts, so the plan waits for them to settle.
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
                        // Straight away rather than through the service, which can't be started in the background, so
                        // songs under way wait instead of failing.
                        withContext(Dispatchers.Main) { downloadManager.pauseDownloads() }
                    } else {
                        // Starting the service is refused while the app is in the background, as in download() and remove().
                        runCatching { DownloadService.sendResumeDownloads(context, SongDownloadService::class.java, false) }
                        // A song cut off by it before it could be paused starts again.
                        _downloads.value.values.filter { it.state == Download.STATE_FAILED && it.updateTimeMs >= offlineSince }
                            .forEach { runCatching { DownloadService.sendAddDownload(context, SongDownloadService::class.java, it.request, false) } }
                        offlineSince = Long.MAX_VALUE
                    }
                }
        }
    }

    /** The library as last loaded; the rules plan from its server songs. */
    fun useLibrary(songs: List<Song>) {
        serverSongs.value = songs.filter { it.source == MusicSource.Subsonic || it.source == MusicSource.Jellyfin }
    }

    private suspend fun plan(input: PlanInput) {
        // Taken before anything here waits, so a Remove all sent while this plan runs cancels the songs it adds.
        val removalsBefore = removals.get()
        val (songs, listens, rules, offline, metered) = input
        // An empty list is a server that hasn't loaded, not one whose songs are all gone.
        if (songs.isEmpty()) return
        val current = _downloads.value
        // Downloads from before the rules can't be told apart from ones made by hand, so they're all kept as by hand.
        val ruleIds = downloadSettings.ruleDownloads.first() ?: emptySet()
        // Kept by quality too, as a song saved at one quality says nothing of its size at another.
        current.values.filter { it.state == Download.STATE_COMPLETED }
            .forEach { knownBytes["${it.request.id}#${it.request.uri.fragment}"] = it.bytesDownloaded }
        // A server that didn't load this time leaves its songs out, so its rule downloads are kept, and their space
        // held, until it does.
        val loaded = songs.mapTo(HashSet()) { it.id.substringBefore(':') }
        val unloaded = ruleIds.filterTo(HashSet()) { it.substringBefore(':') !in loaded }
        // A failed download holds no song, so only the others take up space. One made by hand that hasn't finished
        // holds all it will take, so the rules don't fill the space it is still downloading into.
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
        // A song already saved stays as it is whatever the quality now, so it counts at its own size.
        val wanted = plannedDownloads(rules, songs, listens, taken) { song ->
            current[song.id]?.takeIf { it.state == Download.STATE_COMPLETED }?.bytesDownloaded
                ?: knownBytes["${song.id}#$KBPS_FRAGMENT${rules.kbps}"] ?: estimatedBytes(song, rules.kbps)
        }
        val wantedIds = wanted.mapTo(HashSet()) { it.id }
        // One the download service refused to remove stays a rule download, so a later plan tries again.
        val notRemoved = (ruleIds - wantedIds - unloaded).filterNot(::remove)
        // A failed song is tried again on the next plan, which a failure doesn't start, so one can't fail in a loop.
        val missing = wanted.filter { current[it.id].let { download -> download == null || download.state == Download.STATE_FAILED } }
        val held = when {
            wanted.all { current[it.id]?.state == Download.STATE_COMPLETED } -> null
            offline -> DownloadPlan.Held.OFFLINE
            metered -> DownloadPlan.Held.METERED
            else -> null
        }
        // The Wi-Fi only setting covers the whole download service, so rule downloads under way are held off mobile data
        // one by one, whatever that setting is for songs downloaded by hand.
        (ruleIds intersect wantedIds).filter { current[it]?.state != Download.STATE_COMPLETED }.forEach { id ->
            runCatching {
                DownloadService.sendSetStopReason(
                    context, SongDownloadService::class.java, id, if (metered) STOPPED_FOR_WIFI else Download.STOP_REASON_NONE, false
                )
            }
        }
        val queued = if (held == null) missing else emptyList()
        // A failed download made by hand is tried again but stays by hand, so turning a rule off can't remove it.
        val claimed = queued.filter { current[it.id] == null || it.id in ruleIds }.map { it.id }
        downloadSettings.setRuleDownloads((ruleIds intersect wantedIds) + unloaded + notRemoved + claimed)
        queued.forEach { download(it, removalsBefore) }
        _plan.value = DownloadPlan(wantedIds, held)
    }

    /** [removalsBefore] is the Remove all count when the download was asked for; one sent since then cancels it. */
    fun download(song: Song, removalsBefore: Int = removals.get()) {
        val current = _downloads.value[song.id]
        // One under way at another quality starts again at the one chosen now; a finished one is kept as it is.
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
                // A Remove all sent since this was asked for wins, so the song isn't queued again behind it.
                synchronized(removals) {
                    if (removals.get() != removalsBefore) return@synchronized
                    // Bytes already saved at another quality can't be carried on from, so that download starts afresh.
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
        // The rules plan again once the new library loads.
        useLibrary(emptyList())
        val songIds = downloads.value.keys.filterTo(HashSet(), isFrom)
        if (!songIds.all(::remove)) throw IOException("Couldn't remove the last server's downloads")
        downloadSettings.ruleDownloads.first()?.let { downloadSettings.setRuleDownloads(it - songIds) }
    }

    /** Removes every download and turns off the rules, so they don't download the songs again. */
    suspend fun removeAll() {
        // The rules go first: if leaving the screen stops this partway, the songs stay rather than coming back.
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
// A stop reason of this app's own, for a rule download waiting for Wi-Fi.
private const val STOPPED_FOR_WIFI = 1

/** The songs the rules want, and why the ones not yet here are waiting, if they are. */
data class DownloadPlan(val wanted: Set<String> = emptySet(), val held: Held? = null) {
    enum class Held { OFFLINE, METERED }
}

/** A song's size at the download quality, from its own bitrate where the server gave one. */
internal fun estimatedBytes(song: Song, kbps: Int): Long {
    val own = song.bitrateKbps.takeIf { it > 0 }
    val rate = if (kbps > 0) minOf(kbps, own ?: kbps) else own ?: 320
    return rate * 125L * song.durationMs / 1000
}

/**
 * The server songs the rules want on the phone: liked, then most played, then recently played, until the space left
 * beside the songs downloaded by hand runs out. A song bigger than all the space is passed over rather than ending the list.
 * [byHand] is each song downloaded by hand and its size; one the rules also want has its space counted there already.
 */
internal fun plannedDownloads(
    rules: DownloadRules,
    serverSongs: List<Song>,
    listens: List<Listen>,
    byHand: Map<String, Long>,
    sizeOf: (Song) -> Long
): List<Song> {
    val byId = serverSongs.associateBy { it.id }
    // History from a computer, or from before a rescan, may have no id for the song, so it's matched by name as in stats.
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
        // One too big for the space left is passed over, so smaller ones after it still fit.
        if (size > room) continue
        room -= size
        planned += song
    }
    return planned
}
