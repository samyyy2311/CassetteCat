package `in`.caffeinelabs.cassettecat.data.device

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.Uri
import androidx.core.net.toUri
import android.os.SystemClock
import android.util.Log
import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.media3.common.Player
import `in`.caffeinelabs.cassettecat.data.readable
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import `in`.caffeinelabs.cassettecat.data.library.FavoritesRepository
import `in`.caffeinelabs.cassettecat.data.library.LibraryRepository
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.serverLikes
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.library.local.LocalLibraryRepository
import `in`.caffeinelabs.cassettecat.data.playback.PlaybackUiState
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferences
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.AppTheme
import `in`.caffeinelabs.cassettecat.data.settings.ComputerLook
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.settings.ThemeAccent
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.stats.ListeningStatsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.DesktopCertificate
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinLibraryRepository
import `in`.caffeinelabs.cassettecat.data.streaming.savedServerSongs
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicLibraryRepository
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleManager
import `in`.caffeinelabs.cassettecat.data.streaming.pairingCertificateAt
import `in`.caffeinelabs.cassettecat.data.streaming.trustDesktopCertificate
import `in`.caffeinelabs.cassettecat.data.streaming.trustPairingCertificate
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.SecureRandom
import java.time.YearMonth
import java.time.ZoneId

private val Context.desktopRemoteDataStore by preferencesDataStore(
    name = "desktop_remote",
    corruptionHandler = resetWhenDamaged,
    produceMigrations = { context -> listOf(EncryptPairingCode(CredentialStore(context)::encryptOrNull)) }
)
internal val DESKTOP_ADDRESS = stringPreferencesKey("address")
// Encrypted and unique per pairing, so it also marks which pairing data was sent to.
internal val DESKTOP_CODE = stringPreferencesKey("code")
private val DESKTOP_NAME = stringPreferencesKey("name")
private val DESKTOP_ACTIVE = booleanPreferencesKey("active")
private val DESKTOP_DISCONNECTED = booleanPreferencesKey("disconnected")
private val DESKTOP_CERTIFICATE = stringPreferencesKey("certificate")
private val DESKTOP_LAST_BACKUP = longPreferencesKey("last_backup_at")
private val DESKTOP_AGREED_LIKES = stringSetPreferencesKey("agreed_likes")
// Each is a song id and, on the next line, the title and artist it was agreed under.
private val DESKTOP_AGREED_LIKE_COPIES = stringSetPreferencesKey("agreed_like_copies")
private val DESKTOP_PENDING_LISTENS = stringPreferencesKey("pending_listens")
private val DESKTOP_LISTENS_SINCE = longPreferencesKey("listens_since")
internal val DESKTOP_IMPORTS_FETCHED = stringPreferencesKey("listen_imports_fetched")
internal val DESKTOP_HISTORY_SENT_TO = stringPreferencesKey("listen_history_sent_to")
// Before 1.11.0 only played totals were sent; the second key covers unplayed time.
internal val DESKTOP_PLAYED_TOTALS_SENT_TO = stringPreferencesKey("listen_totals_sent_to")
internal val DESKTOP_TOTALS_SENT_TO = stringPreferencesKey("listen_totals_all_time_sent_to")
internal const val COMPUTER_SONG_PREFIX = "computer:"
private const val MAX_PENDING_LISTENS = 2_000
private const val LISTENS_PER_REQUEST = 5_000
// The computer takes at most 64 KB a request here.
private const val OLDER_COMPUTER_QUEUE_LIMIT = 100
private const val QUEUE_PAGE = 30
private const val WHOLE_QUEUE = 1000
private const val QUEUE_SONG_PREFIX = "desktop:queue:"
private const val BACKUP_INTERVAL_MS = 24 * 60 * 60 * 1000L
private const val LIKES_SYNC_DELAY_MS = 2_000L
private const val LIKES_RETRY_MS = 5 * 60_000L
private const val LIKES_CHECK_MS = 15_000L
private const val COMPUTER_LIBRARY_PAGE = 100
private const val REFIND_INTERVAL_MS = 30_000L
private const val NETWORK_SETTLE_MS = 1_000L
private const val APPROVAL_WAIT_MS = 65_000L
private const val APPROVAL_POLL_MS = 1_000L
private const val APPROVAL_MAX_MISSED_CHECKS = 5

/** "allowed", "denied", or null when the computer stops answering. */
internal suspend fun DeviceControlApiClient.awaitPairingAnswer(desktop: DiscoveredDesktop, id: String): PairingStatus? {
    val deadline = SystemClock.elapsedRealtime() + APPROVAL_WAIT_MS
    var missedChecks = 0
    while (SystemClock.elapsedRealtime() < deadline) {
        delay(APPROVAL_POLL_MS)
        val status = pairingStatus(desktop.host, desktop.port, id)
        if (status == null) {
            if (++missedChecks >= APPROVAL_MAX_MISSED_CHECKS) return null
            continue
        }
        missedChecks = 0
        if (status.status == "allowed" || status.status == "denied") return status
    }
    return PairingStatus("denied")
}

data class DesktopAddress(val host: String, val port: Int, val code: String)

internal fun parseDesktopAddress(text: String): DesktopAddress? {
    val parts = text.trim().split("#", limit = 2)
    if (parts.size != 2) return null
    val host = parts[0].substringBeforeLast(':', "")
    val port = parts[0].substringAfterLast(':').toIntOrNull()
    val code = parts[1].trim().uppercase()
    if (host.isBlank() || port == null || port !in 1..65535 || code.isEmpty()) return null
    return DesktopAddress(host, port, code)
}

internal suspend fun movedDesktop(
    sameName: List<DiscoveredDesktop>,
    address: DesktopAddress,
    isPaired: suspend (DiscoveredDesktop) -> Boolean
): DiscoveredDesktop? {
    if (sameName.any { it.host == address.host && it.port == address.port }) return null
    return sameName.firstOrNull { isPaired(it) }
}

private fun CredentialStore.encryptOrNull(code: String): String? = runCatching { encrypt(code) }.getOrNull()

/** Up to 1.12.0 the pairing code was saved as it is, at the end of the address and as the mark of what was sent to it. */
internal class EncryptPairingCode(private val encrypt: (String) -> String?) : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[DESKTOP_ADDRESS]?.contains('#') == true || currentData[DESKTOP_CODE]?.contains(':') == false

    override suspend fun migrate(currentData: Preferences): Preferences {
        val address = currentData[DESKTOP_ADDRESS] ?: return currentData
        val code = currentData[DESKTOP_CODE] ?: parseDesktopAddress(address)?.code ?: return currentData
        val encrypted = encrypt(code) ?: return currentData
        return currentData.toMutablePreferences().also { prefs ->
            prefs[DESKTOP_ADDRESS] = address.substringBefore('#')
            prefs[DESKTOP_CODE] = encrypted
            prefs.moveSentMarks(code, encrypted)
        }
    }

    override suspend fun cleanUp() = Unit
}

private fun MutablePreferences.moveSentMarks(code: String, encrypted: String) {
    for (mark in listOf(DESKTOP_HISTORY_SENT_TO, DESKTOP_PLAYED_TOTALS_SENT_TO, DESKTOP_TOTALS_SENT_TO, DESKTOP_IMPORTS_FETCHED)) {
        val sentTo = this[mark] ?: continue
        if (sentTo.substringBefore(':') == code) this[mark] = encrypted + sentTo.removePrefix(code) else remove(mark)
    }
}

/** Finds [wanted] in [library] by title and artist, in order; empty when the first song is not there. */
internal fun matchInLibrary(wanted: List<Song>, library: List<Song>): List<Song> {
    fun key(song: Song) = songMatchKey(song.title, song.artist)
    val byKey = library.asReversed().associateBy(::key)
    if (wanted.firstOrNull()?.let { byKey[key(it)] } == null) return emptyList()
    return wanted.mapNotNull { byKey[key(it)] }
}

internal data class LikesSyncPlan(
    val likeOnPhone: Set<String>,
    val unlikeOnPhone: Set<String>,
    val likeOnDesktop: Set<String>,
    val unlikeOnDesktop: Set<String>,
    val agreed: Set<String>
)

internal fun planLikesSync(phoneLiked: Set<String>, desktopLiked: Set<String>, shared: Set<String>, lastAgreed: Set<String>?): LikesSyncPlan {
    val phone = phoneLiked intersect shared
    val desktop = desktopLiked intersect shared
    val agreed = if (lastAgreed == null) phone + desktop
    else (phone intersect desktop) + ((phone + desktop) - lastAgreed) + (lastAgreed - shared)
    return LikesSyncPlan((agreed - phone) intersect shared, phone - agreed, (agreed - desktop) intersect shared, desktop - agreed, agreed)
}

// The revision starts again when the computer restarts, so its likes are compared too whenever they were fetched.
internal fun likesSyncWanted(revision: Int, synced: Int?, retryDue: Boolean, liked: Set<String>? = null, syncedLiked: Set<String>? = null) =
    revision != synced || retryDue || (liked != null && liked != syncedLiked)

internal fun likesRetryAt(finished: Boolean, quietServer: Boolean, nowMs: Long): Long? = when {
    !finished -> nowMs + LIKES_CHECK_MS
    quietServer -> nowMs + LIKES_RETRY_MS
    else -> null
}

internal fun phoneCopiesOf(title: String, artist: String, songs: List<Song>): List<Song> {
    val key = songMatchKey(title, artist)
    return songs.filter { songMatchKey(it.title, it.artist) == key }
}

data class PhoneCopies(val songs: List<Song>, val accounts: Map<MusicSource, StreamingServerConfig>)

internal data class LikesSync(val plan: LikesSyncPlan, val toLike: List<Song>, val toUnlike: List<Song>, val agreedCopies: Map<String, String>, val settledIds: Set<String>)

/**
 * An agreed song stays liked until a copy liked at that agreement is unliked, and copies seen since are brought in line.
 * A copy unliked by hand, so in [edited], counts as an unlike even if it wasn't one of those.
 * [agreedCopies] holds the key each copy was agreed under. One that was hidden while its song was unliked comes back
 * unliked, unless liked by hand since; under another key it was retagged, and keeps its like.
 * Songs left out of [songsByKey], or in [unsent], keep their last agreed like.
 */
internal fun likesSyncFor(
    songsByKey: Map<String, List<Song>>,
    likedIds: Set<String>,
    desktopLibrary: Set<String>,
    desktopLiked: Set<String>,
    lastAgreed: Set<String>?,
    agreedCopies: Map<String, String>?,
    edited: Set<String> = emptySet(),
    unsent: Set<String> = emptySet()
): LikesSync {
    val phoneLiked = songsByKey.filter { (key, songs) ->
        when {
            lastAgreed == null -> songs.any { it.id in likedIds }
            key !in lastAgreed -> songs.any { it.id in likedIds && (agreedCopies?.get(it.id) != key || it.id in edited) }
            songs.any { it.id in edited && it.id !in likedIds } -> false
            // Agreed before copies were remembered, when only the phone's own files took part.
            agreedCopies == null -> songs.filter { it.source == MusicSource.Local }.ifEmpty { songs }.any { it.id in likedIds }
            // Under another key, the id was another song's, as on the server before this one.
            else -> songs.filter { agreedCopies[it.id] == key }.all { it.id in likedIds }
        }
    }.keys
    val shared = (songsByKey.keys intersect desktopLibrary) - unsent
    val plan = planLikesSync(phoneLiked, desktopLiked, shared, lastAgreed)
    val copies = shared.flatMap(songsByKey::getValue)
    fun agreed(song: Song) = songMatchKey(song.title, song.artist) in plan.agreed
    val (toLike, toUnlike) = copies.filter { (it.id in likedIds) != agreed(it) }.partition(::agreed)
    val sharedIds = copies.mapTo(HashSet()) { it.id }
    val nextCopies = agreedCopies.orEmpty() - sharedIds + copies.filter(::agreed).associate { it.id to songMatchKey(it.title, it.artist) }
    return LikesSync(plan, toLike, toUnlike, nextCopies, sharedIds)
}

private val SHARED_THEMES = mapOf(
    AppTheme.SYSTEM to "system", AppTheme.PURE_BLACK to "black", AppTheme.DARK to "dark", AppTheme.LIGHT to "light"
)
private val SHARED_ACCENTS = mapOf(
    ThemeAccent.RECORD_RED to "recordRed", ThemeAccent.CASSETTE_AMBER to "amber", ThemeAccent.ELECTRIC_CYAN to "cyan",
    ThemeAccent.NEON_EMERALD to "emerald", ThemeAccent.TAPE_MAGENTA to "magenta", ThemeAccent.MONOCHROME_SILVER to "silver",
    ThemeAccent.CUSTOM to "custom"
)
private val SHARED_COLOR = Regex("#[0-9a-fA-F]{6}")

internal fun AppPreferences.sharedLook(): SharedLook {
    val accent = SHARED_ACCENTS[themeAccent]
    val customColor = if (themeAccent == ThemeAccent.CUSTOM) "#%06X".format(customAccentColor and 0xFFFFFF) else null
    return SharedLook(SHARED_THEMES.getValue(appTheme), accent, customColor, lookChangedAt)
}

internal fun SharedLook.newerThan(phoneChangedAt: Long): ComputerLook? {
    if (changedAt <= phoneChangedAt) return null
    var accent = SHARED_ACCENTS.entries.firstOrNull { it.value == this.accent }?.key
    val color = customColor?.takeIf { SHARED_COLOR.matches(it) }?.let { 0xFF000000 or it.drop(1).toLong(16) }
    if (accent == ThemeAccent.CUSTOM && color == null) accent = null
    return ComputerLook(
        SHARED_THEMES.entries.firstOrNull { it.value == theme }?.key,
        accent,
        color.takeIf { accent == ThemeAccent.CUSTOM },
        changedAt
    )
}

internal fun findAllInLibrary(tracks: List<HandoffTrack>, library: List<Song>): List<Song> {
    val byKey = library.asReversed().associateBy { songMatchKey(it.title, it.artist) }
    return tracks.mapNotNull { byKey[songMatchKey(it.title, it.artist)] }.distinct()
}

/**
 * [OTHER_COMPUTER] when the code doesn't go with the computer that answered. [UNCHECKED] when the code has no check,
 * as an older computer's doesn't, so nothing was sent and the person has to agree to go without.
 */
enum class PairingResult { PAIRED, INVALID_ADDRESS, WRONG_CODE, OTHER_COMPUTER, UNCHECKED, UNREACHABLE, NOT_SAVED }

enum class ApprovalResult { PAIRED, NOT_ALLOWED, UNREACHABLE, UNSUPPORTED, NOT_SAVED }

data class DesktopRemoteState(
    val loaded: Boolean = false,
    val address: DesktopAddress? = null,
    val name: String? = null,
    val active: Boolean = false,
    val disconnected: Boolean = false,
    val offlineBlackout: Boolean = false,
    val lastBackupAtMs: Long? = null
) {
    val controlling: Boolean get() = active && address != null && !offlineBlackout
}

class DesktopRemoteRepository private constructor(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dataStore = context.desktopRemoteDataStore
    private val stored = dataStore.readable()
    private val credentials = CredentialStore(context)
    @Volatile private var decrypted: Pair<String, String>? = null
    private val apiClient = DeviceControlApiClient(
        onCodeRejected = ::codeRejected,
        onCertificateUntrusted = ::certificateUntrusted,
        onUnreachable = ::refindSoon,
        trustPairingCertificate = ::trustPairingCertificate
    )
    private var lastRefindAtMs = 0L
    private val localLibrary = LocalLibraryRepository(context)
    private val servers = StreamingServerRepository(context)
    private val serverLibraries: Map<MusicSource, LibraryRepository> = mapOf(
        MusicSource.Subsonic to SubsonicLibraryRepository(servers, credentials),
        MusicSource.Jellyfin to JellyfinLibraryRepository(servers, credentials)
    )
    private val serverSongs: suspend () -> List<Song> = { savedServerSongs(context, servers) }
    private val scrobbleManager by lazy { ScrobbleManager(context) }
    private val favoritesRepository = FavoritesRepository(context)
    private val likesSync = Mutex()
    private val listensSync = Mutex()
    private val appPreferences = AppPreferencesRepository(context)
    private val statsRepository = ListeningStatsRepository(context)
    private var syncedLikesRevision: Int? = null
    private var syncedLiked: Set<String>? = null
    @Volatile private var likesRetryAtMs: Long? = null
    @Volatile private var likesRevisionSeenAtMs = 0L
    private val playbackRepository = DevicePlaybackRepository(apiClient)

    val state: StateFlow<DesktopRemoteState> = combine(
        stored,
        ServiceSettingsRepository(context).settings
    ) { prefs, services ->
        DesktopRemoteState(
            loaded = true,
            address = prefs.desktopAddress(),
            name = prefs[DESKTOP_NAME],
            active = prefs[DESKTOP_ACTIVE] ?: false,
            disconnected = prefs[DESKTOP_DISCONNECTED] ?: false,
            offlineBlackout = services.offlineBlackoutMode,
            lastBackupAtMs = prefs[DESKTOP_LAST_BACKUP]
        )
    }.flowOn(Dispatchers.IO).stateIn(scope, SharingStarted.Eagerly, DesktopRemoteState())

    val status: StateFlow<DevicePlaybackStatus?> = playbackRepository.status

    private val upNext = MutableStateFlow<List<DesktopQueueTrack>>(emptyList())
    @Volatile private var queueCount = QUEUE_PAGE
    private val queueRefresh = Mutex()
    private val _transferRequest = MutableStateFlow<Boolean?>(null)
    /** true for the computer, false for this phone, null once done. A newer request replaces a waiting one. */
    val transferRequest: StateFlow<Boolean?> = _transferRequest.asStateFlow()
    private val _found = MutableStateFlow<List<DiscoveredDesktop>>(emptyList())
    val found: StateFlow<List<DiscoveredDesktop>> = _found.asStateFlow()

    // Built only when the queue changes, as the status arrives every moment.
    private val upNextSongs = combine(state.map { it.address to it.offlineBlackout }.distinctUntilChanged(), upNext) { _, queue ->
        queue.map { it.toSong() }
    }

    val controlledState: StateFlow<PlaybackUiState?> = combine(state, status, upNextSongs) { state, status, queue ->
        status?.takeIf { state.controlling && it.trackTitle.isNotEmpty() }?.let { current ->
            PlaybackUiState(
                currentSong = songFor(current),
                isPlaying = current.isPlaying,
                playWhenReady = current.isPlaying,
                durationMs = current.durationMs,
                isShuffleEnabled = current.shuffleEnabled,
                repeatMode = when (current.repeatMode) {
                    1 -> Player.REPEAT_MODE_ALL
                    2 -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                },
                upNext = queue
            )
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private var pollers = 0

    private val _inFront = MutableStateFlow(false)
    val isInFront: Boolean get() = _inFront.value

    fun setInFront(inFront: Boolean) {
        _inFront.value = inFront
        if (inFront) refindSoon()
    }

    private val networkChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val likesSyncRequests = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch { likesSyncRequests.consumeEach { syncLikes(onlyIfChanged = true) } }
        scope.launch {
            _inFront.collectLatest { inFront ->
                while (inFront) {
                    if (SystemClock.elapsedRealtime() - likesRevisionSeenAtMs >= LIKES_CHECK_MS) likesSyncRequests.trySend(Unit)
                    delay(LIKES_CHECK_MS)
                }
            }
        }
        scope.launch { status.filterNotNull().collect { it.likesRevision?.let(::likesRevisionSeen) } }
        scope.launch {
            stored.map { prefs ->
                val host = prefs[DESKTOP_ADDRESS]?.substringBeforeLast(':')
                val fingerprint = prefs[DESKTOP_CERTIFICATE]
                if (host != null && fingerprint != null) DesktopCertificate(host, fingerprint) else null
            }.distinctUntilChanged().collect(::trustDesktopCertificate)
        }
        scope.launch {
            @OptIn(FlowPreview::class)
            favoritesRepository.favoriteIds.drop(1).debounce(LIKES_SYNC_DELAY_MS).collect { syncLikes() }
        }
        context.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    networkChanges.tryEmit(Unit)
                }
            }
        )
        scope.launch {
            @OptIn(FlowPreview::class)
            networkChanges.debounce(NETWORK_SETTLE_MS).collect { if (state.value.address != null) refind() }
        }
        scope.launch {
            combine(state.map { it.address }, _inFront) { address, inFront -> address to inFront }.distinctUntilChanged().collect {
                if (pollers > 0) {
                    playbackRepository.stopPolling()
                    pollCurrentDesktop()
                }
            }
        }
        scope.launch {
            status.filterNotNull().map { it.trackTitle to it.queueRevision }.distinctUntilChanged().collect { refreshQueue() }
        }
        scope.launch {
            status.filterNotNull().collect { if (it.handoffRequested && state.value.controlling) requestTransfer(toDesktop = false) }
        }
        scope.launch {
            status.filterNotNull().collect { if (it.disconnectRequested && !state.value.disconnected) disconnect() }
        }
        scope.launch {
            status.filterNotNull().collect { if (it.syncRequested) syncWithDesktop() }
        }
        scope.launch {
            status.filterNotNull().map { it.deviceName }.distinctUntilChanged().collect { name ->
                if (!name.isNullOrBlank() && name != state.value.name) dataStore.edit { it[DESKTOP_NAME] = name }
            }
        }
        scope.launch {
            status.distinctUntilChanged { old, new ->
                old?.positionMs == new?.positionMs && old?.isPlaying == new?.isPlaying && old?.durationMs == new?.durationMs
            }.collectLatest { current ->
                current ?: return@collectLatest
                val receivedAt = SystemClock.elapsedRealtime()
                do {
                    val elapsed = if (current.isPlaying) SystemClock.elapsedRealtime() - receivedAt else 0L
                    _positionMs.value = (current.positionMs + elapsed).coerceAtMost(current.durationMs)
                    delay(250)
                } while (current.isPlaying)
            }
        }
    }

    private fun Preferences.desktopAddress(): DesktopAddress? {
        val saved = this[DESKTOP_CODE] ?: return this[DESKTOP_ADDRESS]?.let(::parseDesktopAddress)
        val code = decrypted?.takeIf { it.first == saved }?.second
            ?: (if (':' in saved) credentials.decrypt(saved) else saved)?.also { decrypted = saved to it }
        return parseDesktopAddress("${this[DESKTOP_ADDRESS]}#${code ?: return null}")
    }

    // Image loaders can't send headers, so the URL carries the code.
    private fun artworkUri(key: String?): Uri? {
        val desktop = connectedDesktop() ?: return null
        if (key.isNullOrEmpty()) return null
        return Uri.parse("https://${desktop.host}:${desktop.port}/api/artwork?key=$key&code=${desktop.code}")
    }

    private fun songFor(status: DevicePlaybackStatus): Song {
        return Song(
            id = "desktop:${status.trackTitle}",
            title = status.trackTitle,
            artist = status.trackArtist,
            album = "",
            albumId = "",
            durationMs = status.durationMs,
            contentUri = Uri.EMPTY,
            source = MusicSource.Desktop,
            artUri = artworkUri(status.artworkKey)
        )
    }

    private fun DesktopQueueTrack.toSong() = Song(
        id = "$QUEUE_SONG_PREFIX$index",
        title = title,
        artist = artist,
        album = "",
        albumId = "",
        durationMs = durationMs,
        contentUri = Uri.EMPTY,
        source = MusicSource.Desktop,
        artUri = artworkUri(artworkKey)
    )

    // One at a time, so an older reply can't replace a newer one.
    private suspend fun refreshQueue(extra: Int = 0) = queueRefresh.withLock {
        val desktop = connectedDesktop() ?: return@withLock
        val count = queueCount + extra
        apiClient.getQueue(desktop.host, desktop.port, desktop.code, count)?.let {
            upNext.value = it
            queueCount = count
        }
    }

    fun loadMoreQueue() {
        if (upNext.value.size < queueCount || queueCount >= WHOLE_QUEUE) return
        scope.launch { refreshQueue(extra = QUEUE_PAGE) }
    }

    /** Every upcoming song, or null when the computer couldn't be reached. */
    suspend fun wholeQueue(): List<Song>? {
        val desktop = connectedDesktop() ?: return null
        return apiClient.getQueue(desktop.host, desktop.port, desktop.code, WHOLE_QUEUE)?.map { it.toSong() }
    }

    fun discover() {
        scope.launch { refind() }
    }

    suspend fun refind() {
        if (state.value.offlineBlackout) return
        lastRefindAtMs = SystemClock.elapsedRealtime()
        val desktops = discoverDesktops()
        _found.value = desktops
        val current = state.value
        val address = current.address ?: return
        val fingerprint = stored.first()[DESKTOP_CERTIFICATE]
        val moved = movedDesktop(desktops.filter { it.name == current.name }, address) { desktop ->
            fingerprint == null || apiClient.hasCertificate(desktop.host, desktop.port, fingerprint)
        } ?: return
        // It could be forgotten, or another one paired, while this one was looked for.
        scope.launch {
            dataStore.edit {
                if (it.desktopAddress() == address && it[DESKTOP_CERTIFICATE] == fingerprint) {
                    it[DESKTOP_ADDRESS] = "${moved.host}:${moved.port}" + if (it[DESKTOP_CODE] == null) "#${address.code}" else ""
                    it[DESKTOP_NAME] = moved.name
                }
            }
        }.join()
    }

    private fun refindSoon() {
        scope.launch {
            if (state.value.address != null && SystemClock.elapsedRealtime() - lastRefindAtMs >= REFIND_INTERVAL_MS) refind()
        }
    }

    suspend fun pair(text: String, unchecked: Boolean = false): PairingResult =
        pairing { pairTyped(text.trim(), name = null, unchecked) }

    suspend fun pairWithApproval(desktop: DiscoveredDesktop, onNumber: (String) -> Unit): ApprovalResult = pairing {
        val random = ByteArray(16).also(SecureRandom()::nextBytes)
        val ask = apiClient.requestPairing(desktop.host, desktop.port, commit = sha256(random).toHex()) as? PairingAsk.Sent
            ?: return@pairing ApprovalResult.UNSUPPORTED
        val fingerprint = ask.fingerprint ?: return@pairing ApprovalResult.UNREACHABLE
        if (ask.nonce != null) {
            val computerRandom = ask.nonce.nonceBytes() ?: return@pairing ApprovalResult.UNREACHABLE
            if (!apiClient.revealPairing(desktop.host, desktop.port, ask.id, random.toHex(), fingerprint)) {
                return@pairing ApprovalResult.UNREACHABLE
            }
            onNumber(pairingNumber(fingerprint, random, computerRandom))
        } else {
            onNumber("")
        }
        val status = apiClient.awaitPairingAnswer(desktop, ask.id) ?: return@pairing ApprovalResult.UNREACHABLE
        if (status.status != "allowed") return@pairing ApprovalResult.NOT_ALLOWED
        // Only the computer that showed the number gets the code.
        when (pairAddress("${desktop.host}:${desktop.port}#${status.code.orEmpty()}", desktop.name) { it == fingerprint }) {
            PairingResult.PAIRED -> ApprovalResult.PAIRED
            PairingResult.UNREACHABLE -> ApprovalResult.UNREACHABLE
            PairingResult.NOT_SAVED -> ApprovalResult.NOT_SAVED
            else -> ApprovalResult.NOT_ALLOWED
        }
    }

    suspend fun pair(desktop: DiscoveredDesktop, code: String, unchecked: Boolean = false): PairingResult = pairing {
        pairTyped("${desktop.host}:${desktop.port}#${code.substringAfterLast('#').trim()}", desktop.name, unchecked)
    }

    private suspend fun pairTyped(text: String, name: String?, unchecked: Boolean): PairingResult {
        val address = parseDesktopAddress(text) ?: return PairingResult.INVALID_ADDRESS
        val typed = TypedCode.of(address.code)
        if (typed.check == null && !unchecked) return PairingResult.UNCHECKED
        return pairAddress("${address.host}:${address.port}#${typed.code}", name) { fingerprint ->
            typed.check == null || typed.check == codeCheck(typed.code, fingerprint)
        }
    }

    private inline fun <T> pairing(block: () -> T): T {
        val attempt = ++pairingAttempt
        return try {
            block()
        } finally {
            if (attempt == pairingAttempt) trustPairingCertificate(null)
        }
    }

    private var pairingAttempt = 0

    private suspend fun pairAddress(text: String, name: String?, isRightComputer: (String) -> Boolean): PairingResult {
        val address = parseDesktopAddress(text) ?: return PairingResult.INVALID_ADDRESS
        return when (val answer = apiClient.acceptsPairingCode(address.host, address.port, address.code, isRightComputer)) {
            is CodeAnswer.Accepted ->
                if (save(text, name, controlling = true, certificate = pairingCertificateAt(address.host, answer.fingerprint))) PairingResult.PAIRED
                else PairingResult.NOT_SAVED
            CodeAnswer.Refused -> PairingResult.WRONG_CODE
            CodeAnswer.OtherComputer -> PairingResult.OTHER_COMPUTER
            null -> PairingResult.UNREACHABLE
        }
    }

    // A computer with a new code refuses the old one; dropping it stops retries that would lock everyone out.
    private fun codeRejected(code: String) {
        scope.launch {
            dataStore.edit {
                if (it.desktopAddress()?.code == code) {
                    it.remove(DESKTOP_ADDRESS)
                    it.remove(DESKTOP_CODE)
                    it.remove(DESKTOP_CERTIFICATE)
                    it[DESKTOP_ACTIVE] = false
                }
            }
        }
    }

    private fun certificateUntrusted(code: String) {
        scope.launch {
            if (stored.first()[DESKTOP_CERTIFICATE] == null) codeRejected(code) else refindSoon()
        }
    }

    // Waited for, so the certificate met while pairing isn't forgotten before the saved one takes over.
    private suspend fun save(address: String, name: String?, controlling: Boolean? = null, certificate: DesktopCertificate? = null): Boolean {
        val (host, port, code) = parseDesktopAddress(address) ?: return false
        val encrypted = withContext(Dispatchers.IO) { credentials.encryptOrNull(code) } ?: return false
        scope.launch {
            dataStore.edit {
                if (it.desktopAddress()?.code != code) {
                    it[DESKTOP_CODE] = encrypted
                    it.remove(DESKTOP_LAST_BACKUP)
                    it.remove(DESKTOP_AGREED_LIKES)
                    it.remove(DESKTOP_AGREED_LIKE_COPIES)
                    syncedLikesRevision = null
                    syncedLiked = null
                } else if (it[DESKTOP_CODE] == null) {
                    it[DESKTOP_CODE] = encrypted
                    it.moveSentMarks(code, encrypted)
                }
                it[DESKTOP_ADDRESS] = "$host:$port"
                if (name != null) it[DESKTOP_NAME] = name else it.remove(DESKTOP_NAME)
                if (controlling != null) {
                    it[DESKTOP_ACTIVE] = controlling
                    it.remove(DESKTOP_DISCONNECTED)
                }
                if (certificate != null) it[DESKTOP_CERTIFICATE] = certificate.fingerprint
            }
        }.join()
        return true
    }

    val handlesTransfers: Boolean get() = _transferRequest.subscriptionCount.value > 0

    fun requestTransfer(toDesktop: Boolean) {
        _transferRequest.value = toDesktop
    }

    fun transferDone(toDesktop: Boolean) {
        _transferRequest.compareAndSet(toDesktop, null)
    }

    fun setControlling(controlling: Boolean) {
        queueCount = QUEUE_PAGE
        scope.launch {
            dataStore.edit {
                it[DESKTOP_ACTIVE] = controlling
                it.remove(DESKTOP_DISCONNECTED)
            }
        }
    }

    fun disconnect() {
        val desktop = connectedDesktop()
        scope.launch {
            dataStore.edit {
                it[DESKTOP_ACTIVE] = false
                it[DESKTOP_DISCONNECTED] = true
            }
            if (desktop != null) apiClient.checkIn(desktop.host, desktop.port, desktop.code, PhoneCheckIn("", "", isPlaying = false))
        }
    }

    fun forget() {
        playbackRepository.stopPolling()
        scope.launch { dataStore.edit { it.clear() } }
    }

    private fun connectedDesktop(): DesktopAddress? = state.value.takeUnless { it.offlineBlackout }?.address

    fun startPolling() {
        if (pollers++ == 0) pollCurrentDesktop()
    }

    fun stopPolling() {
        if (pollers > 0 && --pollers == 0) playbackRepository.stopPolling()
    }

    private fun pollCurrentDesktop() {
        val desktop = connectedDesktop() ?: return
        val intervalMs = if (isInFront) 1_000L else 3_000L
        playbackRepository.startPolling(desktop.host, desktop.port, null, desktop.code, intervalMs)
    }

    fun sendAction(action: String) {
        val desktop = connectedDesktop() ?: return
        playbackRepository.sendAction(desktop.host, desktop.port, action, null, desktop.code)
    }

    fun setVolume(percent: Int) {
        val desktop = connectedDesktop() ?: return
        playbackRepository.setVolume(desktop.host, desktop.port, percent, null, desktop.code)
    }

    fun seek(positionMs: Long) {
        val desktop = connectedDesktop() ?: return
        _positionMs.value = positionMs
        playbackRepository.seek(desktop.host, desktop.port, positionMs, null, desktop.code)
    }

    suspend fun checkIn(song: Song, isPlaying: Boolean, positionMs: Long, volumePercent: Int, artwork: String?): PhoneCheckInReply {
        val desktop = connectedDesktop() ?: return PhoneCheckInReply()
        val preferences = appPreferences.preferences.first()
        val look = preferences.sharedLook().takeIf { preferences.matchComputerLook }
        val state = PhoneCheckIn(song.title, song.artist, isPlaying, positionMs, song.durationMs, volumePercent, artwork, look)
        val reply = apiClient.checkIn(desktop.host, desktop.port, desktop.code, state)
        if (look != null) reply.look?.newerThan(look.changedAt)?.let { appPreferences.applyComputerLook(it) }
        reply.likesRevision?.let(::likesRevisionSeen)
        return reply
    }

    suspend fun phoneCopies(title: String, artist: String): PhoneCopies {
        val accounts = serverAccounts()
        return PhoneCopies(phoneCopiesOf(title, artist, localLibrary.getSongs() + serverSongs()), accounts)
    }

    // Read before the songs, so their likes never go to an account switched to meanwhile.
    private suspend fun serverAccounts() = mapOf(
        MusicSource.Subsonic to servers.config(StreamingProtocol.SUBSONIC).first(),
        MusicSource.Jellyfin to servers.config(StreamingProtocol.JELLYFIN).first()
    )

    private fun likesRevisionSeen(revision: Int) {
        likesRevisionSeenAtMs = SystemClock.elapsedRealtime()
        if (likesSyncWanted(revision, syncedLikesRevision, likesRetryDue())) likesSyncRequests.trySend(Unit)
    }

    private fun likesRetryDue() = likesRetryAtMs?.let { SystemClock.elapsedRealtime() >= it } == true

    suspend fun syncLikes(onlyIfChanged: Boolean = false) = likesSync.withLock {
        val finished = runCatching { syncLikesNow(onlyIfChanged) }.onFailure {
            if (it is CancellationException) throw it
            Log.w("DesktopRemote", "Couldn't sync likes", it)
        }.getOrDefault(false)
        if (!finished) likesRetryAtMs = likesRetryAt(finished = false, quietServer = false, SystemClock.elapsedRealtime())
    }

    private suspend fun syncLikesNow(onlyIfChanged: Boolean): Boolean {
        val desktop = connectedDesktop() ?: return false
        val remote = apiClient.getLikes(desktop.host, desktop.port, desktop.code) ?: return false
        val desktopLiked = remote.liked.toSet()
        if (onlyIfChanged && !likesSyncWanted(remote.revision, syncedLikesRevision, likesRetryDue(), desktopLiked, syncedLiked)) return true
        // Together, so a switch can't leave one server's likes beside another's songs.
        val (saved, accounts, onServers) = serverLikes.withLock { Triple(favoritesRepository.likesForDesktopSync(), serverAccounts(), serverSongs()) }
        val songsByKey = (localLibrary.getSongs() + onServers).groupBy { songMatchKey(it.title, it.artist) }
        val desktopLibrary = remote.library.toSet()
        val prefs = stored.first()
        val lastAgreed = if (saved.lostForDesktop) null else prefs[DESKTOP_AGREED_LIKES]
        val agreedCopies = if (saved.lostForDesktop) null else prefs[DESKTOP_AGREED_LIKE_COPIES]?.associate { it.substringBefore('\n') to it.substringAfter('\n') }
        val planned = likesSyncFor(songsByKey, saved.ids, desktopLibrary, desktopLiked, lastAgreed, agreedCopies, saved.edited)
        if (planned.plan.likeOnDesktop.isNotEmpty() || planned.plan.unlikeOnDesktop.isNotEmpty()) {
            val sent = serverLikes.withLock {
                serverAccounts() == accounts &&
                    apiClient.changeLikes(desktop.host, desktop.port, desktop.code, planned.plan.likeOnDesktop, planned.plan.unlikeOnDesktop)
            }
            if (!sent) return false
        }
        // The server's likes replace the phone's on refresh, so it's told first; songs it didn't take wait for the next sync.
        val quiet = HashSet<MusicSource>()
        val unsent = (planned.toLike + planned.toUnlike).filterNot { song ->
            val server = serverLibraries[song.source] ?: return@filterNot true
            if (song.source in quiet) return@filterNot false
            runCatching {
                serverLikes.withLock {
                    if (favoritesRepository.editedSinceSyncStarted(song.id)) return@withLock true
                    val like = song in planned.toLike
                    val sent = server.setFavorite(song.id, like, accounts[song.source])
                    // An earlier like still waiting to be sent would undo this.
                    if (sent && !like) favoritesRepository.likeAddedOnServer(song.id)
                    sent
                }.also { sent -> if (!sent) quiet += song.source }
            }
                .onFailure { if (it is CancellationException) throw it else if (it is IOException) quiet += song.source }
                .getOrDefault(false)
        }.mapTo(HashSet()) { songMatchKey(it.title, it.artist) }
        val sync = if (unsent.isEmpty()) planned else likesSyncFor(songsByKey, saved.ids, desktopLibrary, desktopLiked, lastAgreed, agreedCopies, saved.edited, unsent)
        val plan = sync.plan
        return serverLikes.withLock {
            // Switched meanwhile: the likes are on the new server's songs now, and the next sync starts from those.
            if (serverAccounts() != accounts) return@withLock false
            if (sync.toLike.isNotEmpty() || sync.toUnlike.isNotEmpty()) {
                val editedSince = favoritesRepository.mirrorDesktop(sync.toLike.mapTo(HashSet()) { it.id }, sync.toUnlike.mapTo(HashSet()) { it.id })
                fun changed(keys: Set<String>) = keys.map(songsByKey::getValue).filter { songs -> songs.none { it.id in editedSince } }.map { it.first() }
                scrobbleManager.love(changed(plan.likeOnPhone), loved = true)
                scrobbleManager.love(changed(plan.unlikeOnPhone), loved = false)
            }
            var agreed = false
            dataStore.edit {
                if (it.desktopAddress()?.code != desktop.code) return@edit
                it[DESKTOP_AGREED_LIKES] = plan.agreed
                it[DESKTOP_AGREED_LIKE_COPIES] = sync.agreedCopies.mapTo(HashSet()) { (id, key) -> "$id\n$key" }
                syncedLikesRevision = remote.revision
                syncedLiked = desktopLiked
                likesRetryAtMs = likesRetryAt(finished = true, quietServer = quiet.isNotEmpty(), SystemClock.elapsedRealtime())
                agreed = true
            }
            if (agreed) favoritesRepository.agreedWithDesktop(saved.edited intersect sync.settledIds)
            if (saved.lostForDesktop) favoritesRepository.likesRecoveredFromDesktop()
            agreed
        }
    }

    /** How many of [songs] the computer took, 0 when it kept playing its own. */
    suspend fun handOff(songs: List<Song>, positionMs: Long, playing: Boolean): Int {
        val desktop = connectedDesktop() ?: return 0
        val tracks = songs.map { HandoffTrack(it.title, it.artist) }
        suspend fun send(tracks: List<HandoffTrack>) = apiClient.handOff(desktop.host, desktop.port, desktop.code, tracks, positionMs, playing)
        send(tracks)?.let { played -> return if (played) tracks.size else 0 }
        // Older computers refuse a long queue.
        val shortened = tracks.take(OLDER_COMPUTER_QUEUE_LIMIT)
        return if (shortened.size < tracks.size && send(shortened) == true) shortened.size else 0
    }

    suspend fun backUp(createBackup: suspend () -> String): Boolean {
        val desktop = connectedDesktop() ?: return false
        if (!apiClient.uploadBackup(desktop.host, desktop.port, desktop.code, createBackup())) return false
        runCatching {
            dataStore.edit {
                if (it.desktopAddress()?.code == desktop.code) it[DESKTOP_LAST_BACKUP] = System.currentTimeMillis()
            }
        }
            .onFailure {
                if (it is CancellationException) throw it
                Log.w("DesktopRemote", "Backed up, but couldn't record when", it)
            }
        return true
    }

    suspend fun backUpIfDue(createBackup: suspend () -> String) {
        val lastBackupAtMs = state.first { it.loaded }.lastBackupAtMs ?: 0L
        if (connectedDesktop() == null || System.currentTimeMillis() - lastBackupAtMs < BACKUP_INTERVAL_MS) return
        runCatching { backUp(createBackup) }.onFailure {
            if (it is CancellationException) throw it
            Log.w("DesktopRemote", "Couldn't back up", it)
        }
    }

    /** How many of [songs] the computer queued, or null when it couldn't be reached. */
    suspend fun addToQueue(songs: List<Song>, last: Boolean): Int? {
        val desktop = connectedDesktop() ?: return null
        val tracks = songs.map { HandoffTrack(it.title, it.artist) }
        return apiClient.queueOnDesktop(desktop.host, desktop.port, desktop.code, tracks, last).also { refreshQueue() }
    }

    fun queueListen(listen: Listen) {
        if (state.value.address == null) return
        scope.launch {
            dataStore.edit { it[DESKTOP_PENDING_LISTENS] = sharedJson.encodeToString((pendingListens(it[DESKTOP_PENDING_LISTENS]) + listen).takeLast(MAX_PENDING_LISTENS)) }
            syncListens()
        }
    }

    fun resendHistory() {
        if (state.value.address == null) return
        scope.launch {
            dataStore.edit { it.remove(DESKTOP_HISTORY_SENT_TO) }
            syncListens()
        }
    }

    fun syncSoon() {
        scope.launch { syncWithDesktop() }
    }

    suspend fun syncWithDesktop(): Boolean {
        val reached = syncListens()
        syncLikes()
        return reached
    }

    suspend fun syncListens(): Boolean = listensSync.withLock {
        runCatching { syncListensNow() }.getOrElse {
            if (it is CancellationException) throw it
            Log.w("DesktopRemote", "Couldn't sync listens", it)
            false
        }
    }

    private suspend fun syncListensNow(): Boolean {
        val desktop = connectedDesktop() ?: return false
        val pairing = stored.first().takeIf { it.desktopAddress()?.code == desktop.code }?.get(DESKTOP_CODE) ?: return false
        var uploaded = true
        // Listens from before pairing were never queued, so a new computer gets the whole history once.
        if (stored.first()[DESKTOP_HISTORY_SENT_TO] != pairing) {
            if (sendListens(desktop, statsRepository.listens.first())) {
                dataStore.edit { it[DESKTOP_HISTORY_SENT_TO] = pairing }
            } else {
                uploaded = false
            }
        }
        if (stored.first()[DESKTOP_TOTALS_SENT_TO] != pairing) {
            // The computer keeps the first copy of a total, so played totals aren't sent again.
            val playedSent = stored.first()[DESKTOP_PLAYED_TOTALS_SENT_TO] == pairing
            val totals = earlierTotals().filter { !playedSent || !it.counted }
            if (totals.isEmpty() || sendListens(desktop, totals)) {
                dataStore.edit { it[DESKTOP_TOTALS_SENT_TO] = pairing }
            } else {
                uploaded = false
            }
        }
        val pending = pendingListens(stored.first()[DESKTOP_PENDING_LISTENS])
        if (pending.isNotEmpty()) {
            if (sendListens(desktop, pending)) {
                val sent = pending.toSet()
                dataStore.edit { it[DESKTOP_PENDING_LISTENS] = sharedJson.encodeToString(pendingListens(it[DESKTOP_PENDING_LISTENS]).filterNot { listen -> listen in sent }) }
            } else {
                uploaded = false
            }
        }
        if (!appPreferences.preferences.first().listeningStatsEnabled) return uploaded
        val since = stored.first()[DESKTOP_LISTENS_SINCE] ?: 0L
        val reply = apiClient.getListens(desktop.host, desktop.port, desktop.code, since) ?: return false
        val imports = reply.imports?.let { "$pairing:$it" }
        val fetched = if (imports != null && imports != stored.first()[DESKTOP_IMPORTS_FETCHED]) {
            apiClient.getListens(desktop.host, desktop.port, desktop.code, since = 0L)?.listens ?: return false
        } else {
            reply.listens
        }
        val listens = fetched.filter { it.plays == null }
        if (listens.isNotEmpty()) {
            val songsByKey = localLibrary.getSongs().associateBy { songMatchKey(it.title, it.artist) }
            val matched = listens.map { it.copy(songId = songsByKey[songMatchKey(it.title, it.artist)]?.id) }
            val (fromImports, played) = matched.partition { it.imported }
            statsRepository.addPlayedElsewhere(played)
            statsRepository.addImported(fromImports)
        }
        dataStore.edit { prefs ->
            listens.filterNot { it.imported }.maxOfOrNull { it.at }?.let { latest -> prefs[DESKTOP_LISTENS_SINCE] = maxOf(since, latest) }
            if (imports != null) prefs[DESKTOP_IMPORTS_FETCHED] = imports
        }
        return uploaded
    }

    // Batched, as the computer takes at most 16 MB a request.
    private suspend fun sendListens(desktop: DesktopAddress, listens: List<Listen>): Boolean =
        listens.chunked(LISTENS_PER_REQUEST).all { apiClient.sendListens(desktop.host, desktop.port, desktop.code, it) }

    private suspend fun earlierTotals(): List<Listen> {
        val songsById = localLibrary.getSongs().associateBy { it.id }
        return statsRepository.earlierMonthlyStats.first().flatMap { (month, stats) ->
            val at = runCatching {
                YearMonth.parse(month).atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull() ?: return@flatMap emptyList()
            val heard = (stats.songPlayCounts.keys + stats.songListeningMs.keys)
                .associateWith { stats.songPlayCounts[it] ?: 0 }
                .filter { (id, plays) -> plays > 0 || (stats.songListeningMs[id] ?: 0L) > 0 }
            val (known, removed) = heard.entries.partition { (id, _) -> id in songsById || id.startsWith("song:") }
            val songs = known.map { (id, plays) ->
                val song = songsById[id]
                val named = id.removePrefix("song:").split('\u001f')
                Listen(
                    at = at,
                    title = song?.title ?: named.getOrNull(0).orEmpty(),
                    artist = song?.artist ?: named.getOrNull(1).orEmpty(),
                    album = song?.album.orEmpty(),
                    genre = song?.genres?.firstOrNull().orEmpty(),
                    ms = (stats.songListeningMs[id] ?: 0L).coerceAtLeast(1L),
                    songId = id,
                    counted = plays > 0,
                    plays = plays
                )
            }
            // A millisecond apart, as the computer tells listens apart by time and title.
            val (played, unplayed) = removed.partition { it.value > 0 }
            fun total(entries: List<Map.Entry<String, Int>>, at: Long, counted: Boolean) =
                entries.takeIf { it.isNotEmpty() }?.let {
                    Listen(
                        at = at,
                        title = "",
                        artist = "",
                        ms = it.sumOf { entry -> stats.songListeningMs[entry.key] ?: 0L }.coerceAtLeast(1L),
                        counted = counted,
                        plays = it.sumOf { entry -> entry.value }
                    )
                }
            songs + listOfNotNull(total(played, at, counted = true), total(unplayed, at + 1, counted = false))
        }
    }

    suspend fun dropPendingListens() {
        dataStore.edit { it.remove(DESKTOP_PENDING_LISTENS) }
    }

    private fun pendingListens(json: String?): List<Listen> =
        json?.let { runCatching { sharedJson.decodeFromString<List<Listen>>(it) }.getOrNull() }.orEmpty()

    fun sendPlaylist(name: String, songs: List<Song>, onResult: (PlaylistCopyResult?) -> Unit) {
        val desktop = connectedDesktop() ?: return onResult(null)
        val playlist = DesktopPlaylist(name, songs.map { HandoffTrack(it.title, it.artist) })
        scope.launch { onResult(apiClient.sendPlaylist(desktop.host, desktop.port, desktop.code, playlist)) }
    }

    suspend fun computerLibrary(query: String, offset: Int, limit: Int = COMPUTER_LIBRARY_PAGE): ComputerLibraryResult {
        val desktop = connectedDesktop() ?: return ComputerLibraryResult.Unreachable
        return apiClient.getLibrary(desktop.host, desktop.port, desktop.code, query, offset, limit)
    }

    fun playOnComputer(tracks: List<DesktopLibraryTrack>, index: Int, onResult: (Boolean) -> Unit) {
        val desktop = connectedDesktop() ?: return onResult(false)
        scope.launch { onResult(apiClient.playLibrary(desktop.host, desktop.port, desktop.code, tracks.map { it.id }, index)) }
    }

    fun computerSongs(tracks: List<DesktopLibraryTrack>): List<Song> {
        val desktop = connectedDesktop() ?: return emptyList()
        val base = "https://${desktop.host}:${desktop.port}/api"
        return tracks.map { track ->
            Song(
                id = "$COMPUTER_SONG_PREFIX${track.id}",
                title = track.title,
                artist = track.artist,
                album = track.album,
                albumId = "computer:${track.album}",
                durationMs = track.durationMs,
                contentUri = "$base/stream?id=${track.id}&code=${desktop.code}".toUri(),
                source = MusicSource.Computer,
                artUri = "$base/artwork?id=${track.id}&code=${desktop.code}".toUri()
            )
        }
    }

    suspend fun computerPlaylists(): List<DesktopPlaylist>? {
        val desktop = connectedDesktop() ?: return null
        return apiClient.getPlaylists(desktop.host, desktop.port, desktop.code)
    }

    suspend fun downloadBackup(): String? {
        val desktop = connectedDesktop() ?: return null
        return apiClient.downloadBackup(desktop.host, desktop.port, desktop.code)
    }

    private fun queueIndex(song: Song): Int? = song.id.removePrefix(QUEUE_SONG_PREFIX).takeIf { it != song.id }?.toIntOrNull()

    fun playFromQueue(song: Song): Boolean {
        val index = queueIndex(song) ?: return false
        val desktop = connectedDesktop() ?: return true
        scope.launch { apiClient.playQueueTrack(desktop.host, desktop.port, index, desktop.code) }
        return true
    }

    fun moveInQueue(fromIndex: Int, toIndex: Int) {
        val queue = upNext.value
        val from = queue.getOrNull(fromIndex) ?: return
        val to = queue.getOrNull(toIndex) ?: return
        val desktop = connectedDesktop() ?: return
        upNext.value = queue.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        scope.launch {
            apiClient.moveQueueTrack(desktop.host, desktop.port, from.index, to.index, desktop.code)
            refreshQueue()
        }
    }

    fun removeFromQueue(song: Song): Boolean {
        val index = queueIndex(song) ?: return false
        val desktop = connectedDesktop() ?: return true
        upNext.value = upNext.value.filterNot { it.index == index }
        scope.launch {
            apiClient.removeQueueTrack(desktop.host, desktop.port, index, desktop.code)
            refreshQueue()
        }
        return true
    }

    companion object {
        @Volatile private var instance: DesktopRemoteRepository? = null

        fun getInstance(context: Context): DesktopRemoteRepository =
            instance ?: synchronized(this) {
                instance ?: DesktopRemoteRepository(context.applicationContext).also { instance = it }
            }
    }
}
