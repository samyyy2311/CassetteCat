@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package `in`.caffeinelabs.cassettecat.data.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.core.net.toUri
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.ServerAddresses
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinLibraryRepository
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicLibraryRepository
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.StreamQuality
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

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
        StandaloneDatabaseProvider(context),
        DownloadCache.get(context),
        ResolvingDataSource.Factory(DefaultHttpDataSource.Factory(), object : ResolvingDataSource.Resolver {
            // Saved downloads keep no sign-in, so it's added here from the account as it is now, and only for the
            // server the download was queued from.
            override fun resolveDataSpec(spec: DataSpec): DataSpec {
                val songId = spec.key.orEmpty()
                val signed = serverLibraries.entries.firstOrNull { songId.startsWith(it.key) }
                    ?.let { runBlocking { it.value.streamUrl(songId) } }
                    ?.takeIf { it.toUri().withoutQuery() == spec.uri.withoutQuery() }
                val url = signed ?: spec.uri.toString()
                val rewritten = StreamQuality.limit(ServerAddresses.rewrite(url), downloadKbps)
                return if (rewritten == spec.uri.toString()) spec else spec.withUri(rewritten.toUri())
            }

            // The cache records the address it read from, which would otherwise keep the sign-in.
            override fun resolveReportedUri(uri: Uri): Uri = uri.withoutQuery()
        }),
        Executor(Runnable::run)
    ).apply { maxParallelDownloads = 1 }

    private val _downloads = MutableStateFlow<Map<String, Download>>(emptyMap())
    val downloads: StateFlow<Map<String, Download>> = _downloads.asStateFlow()
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serviceSettingsRepository = ServiceSettingsRepository(context)
    private val downloadSettings = DownloadSettingsRepository(context)
    private val serverSongs = MutableStateFlow<List<Song>>(emptyList())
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
                serviceSettingsRepository.settings.map { it.offlineBlackoutMode }.distinctUntilChanged()
            ) { songs, listens, rules, offline ->
                downloadKbps = rules.kbps
                PlanInput(songs, listens, rules, offline)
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
            serviceSettingsRepository.settings
                .map { it.offlineBlackoutMode }
                .distinctUntilChanged()
                .collect { offline ->
                    // Starting the service is refused while the app is in the background, as in download() and remove().
                    runCatching {
                        if (offline) {
                            DownloadService.sendPauseDownloads(context, SongDownloadService::class.java, false)
                        } else {
                            DownloadService.sendResumeDownloads(context, SongDownloadService::class.java, false)
                        }
                    }
                }
        }
    }

    /** The library as last loaded; the rules plan from its server songs. */
    fun useLibrary(songs: List<Song>) {
        serverSongs.value = songs.filter { it.source != MusicSource.Local }
    }

    private suspend fun plan(input: PlanInput) {
        val (songs, listens, rules, offline) = input
        // An empty list is a server that hasn't loaded, not one whose songs are all gone.
        if (songs.isEmpty()) return
        val current = _downloads.value
        // Liked songs used to be downloaded one by one, so on the first plan those downloads become the rules' own.
        val ruleIds = downloadSettings.ruleDownloads.first() ?: if (rules.liked) {
            songs.filter { it.isFavorite && current[it.id]?.state == Download.STATE_COMPLETED }.mapTo(HashSet()) { it.id }
        } else {
            emptySet()
        }
        val byHand = current.values.filter { it.request.id !in ruleIds }.associate { it.request.id to it.bytesDownloaded }
        val wanted = plannedDownloads(rules, songs, listens, byHand) { song ->
            current[song.id]?.takeIf { it.state == Download.STATE_COMPLETED }?.bytesDownloaded ?: estimatedBytes(song, rules.kbps)
        }
        val wantedIds = wanted.mapTo(HashSet()) { it.id }
        (ruleIds - wantedIds).forEach(::remove)
        // A failed song is tried again on the next plan, which a failure doesn't start, so one can't fail in a loop.
        val missing = wanted.filter { current[it.id].let { download -> download == null || download.state == Download.STATE_FAILED } }
        val held = when {
            missing.isEmpty() -> null
            offline -> DownloadPlan.Held.OFFLINE
            context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered -> DownloadPlan.Held.METERED
            else -> null
        }
        val queued = if (held == null) missing else emptyList()
        downloadSettings.setRuleDownloads((ruleIds intersect wantedIds) + queued.map { it.id })
        queued.forEach(::download)
        _plan.value = DownloadPlan(wantedIds, held)
    }

    fun download(song: Song) {
        val current = _downloads.value[song.id]
        if (current != null && (current.state == Download.STATE_COMPLETED || current.state == Download.STATE_DOWNLOADING || current.state == Download.STATE_QUEUED)) {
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
                val request = DownloadRequest.Builder(song.id, uri)
                    .setCustomCacheKey(song.id)
                    .setData(song.title.toByteArray())
                    .build()
                DownloadService.sendAddDownload(context, SongDownloadService::class.java, request, false)
            }
        }
    }

    fun remove(songId: String) {
        runCatching {
            DownloadService.sendRemoveDownload(context, SongDownloadService::class.java, songId, false)
        }
    }

    fun removeAll() {
        runCatching { DownloadService.sendRemoveAllDownloads(context, SongDownloadService::class.java, false) }
    }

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

private data class PlanInput(val songs: List<Song>, val listens: List<Listen>, val rules: DownloadRules, val offline: Boolean)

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
    val heard = listens.mapNotNull { listen -> listen.songId?.let(byId::get)?.let { it to listen } }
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
        if (size > rules.limitBytes) continue
        if (size > room) break
        room -= size
        planned += song
    }
    return planned
}
