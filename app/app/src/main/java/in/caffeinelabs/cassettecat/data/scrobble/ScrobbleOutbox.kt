package `in`.caffeinelabs.cassettecat.data.scrobble

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.songMatchKey
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

private const val OUTBOX_FILE = "scrobble_outbox.json"
private const val LOVED_FILE = "scrobble_loved.json"
private const val LISTENBRAINZ = "listenbrainz"

// One a second keeps a long Sync Likes within the services' rate limits.
private const val SEND_INTERVAL_MS = 1_000L

// A failing service is retried after a minute, then twice as long each time, up to six hours apart.
private const val FIRST_RETRY_MS = 60_000L
private const val LONGEST_RETRY_MS = 6 * 60 * 60_000L

// Last.fm refuses scrobbles older than two weeks, so nothing is worth keeping longer.
private const val KEEP_FOR_MS = 14 * 24 * 60 * 60_000L

// The queue is saved every so many sends rather than after each, so a long Sync Likes doesn't rewrite it
// every second. A crash then resends at most that many, which the services take as the same love again. A play is saved
// at once, as sending one again can count it twice.
private const val SAVE_EVERY_SENDS = 20

// Plays only pile up while an account waits to be signed in to. Loves are one a song, so they aren't counted.
private const val MOST_PLAYS_WAITING = 5_000

/** Nothing an account still has to get is dropped while it's [waiting] to be signed in to again, or was just signed in to. */
internal fun itemsStillWanted(items: List<OutboxItem>, now: Long, waiting: Set<ScrobbleAccount>): List<OutboxItem> =
    items.filter { item -> now - item.addedAtMs <= KEEP_FOR_MS || waiting.any { it.id !in item.delivered } }

/** The plays added longest ago go first when too many wait. */
internal fun withinPlayLimit(items: List<OutboxItem>, limit: Int = MOST_PLAYS_WAITING): List<OutboxItem> {
    val plays = items.filter { it.kind == OutboxItem.Kind.SCROBBLE }
    if (plays.size <= limit) return items
    val dropped = plays.sortedBy { it.id }.take(plays.size - limit).mapTo(HashSet()) { it.id }
    return items.filterNot { it.id in dropped }
}

/** What waited for [accounts] goes out now rather than at its next try, hours away, and isn't too old for having waited. */
internal fun renewedFor(items: List<OutboxItem>, accounts: Set<ScrobbleAccount>, now: Long): List<OutboxItem> =
    items.map { item -> if (accounts.any { it.id !in item.delivered }) item.copy(nextTryAtMs = 0L, addedAtMs = now) else item }

@Serializable
internal data class OutboxItem(
    val id: Long,
    val kind: Kind,
    val artist: String,
    val title: String,
    val album: String,
    val listenedAtSec: Long = 0L,
    val loved: Boolean = false,
    // The services that already have it: ListenBrainz and the ids of the Audioscrobbler accounts. It goes to
    // whichever are connected when it's sent, so plays and likes from before an account was connected reach it too.
    val delivered: Set<String> = emptySet(),
    val attempts: Int = 0,
    val addedAtMs: Long = 0L,
    val nextTryAtMs: Long = 0L
) {
    enum class Kind { SCROBBLE, LOVE }

    fun asSong() = Song(
        id = "",
        title = title,
        artist = artist,
        album = album,
        albumId = "",
        durationMs = 0L,
        contentUri = Uri.EMPTY,
        source = MusicSource.Local
    )
}

@Serializable
internal data class LovedSong(val artist: String, val title: String, val album: String)

// Scrobbles and loves wait here until each service has them, so none are lost to blackout mode, a
// missing connection or a service being down. Kept in a file, so they also survive the app closing.
internal object ScrobbleOutbox {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val items = MutableStateFlow<List<OutboxItem>>(emptyList())
    private val loaded = CompletableDeferred<Unit>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var started = false
    private var nextId = 0L
    // Songs liked or unliked while Sync Likes reads the accounts. Their choice is newer than the sync's, so it
    // leaves them alone.
    private val editedDuringSync = mutableSetOf<String>()
    private var syncsRunning = 0
    private var sendsSinceSave = 0
    private var lovedChanged = false
    private var signInsRenewed = 0
    // Emptied only along with the renewal of what waited, so the sender can't find an item too old in between.
    private var signInNeeded = emptySet<ScrobbleAccount>()
    private lateinit var file: AtomicFile
    private lateinit var lovedFile: AtomicFile
    // The songs each signed-in account has loved through the app, by service and username, so Sync Likes only
    // sends what an account lacks, and a different account on the same service starts afresh.
    private var lovedOn: Map<String, Map<String, LovedSong>> = emptyMap()

    fun start(context: Context) {
        synchronized(this) {
            if (started) return
            started = true
        }
        val app = context.applicationContext
        file = AtomicFile(File(app.filesDir, OUTBOX_FILE))
        lovedFile = AtomicFile(File(app.filesDir, LOVED_FILE))
        scope.launch {
            items.value = runCatching { sharedJson.decodeFromString<List<OutboxItem>>(file.readFully().decodeToString()) }
                .getOrDefault(emptyList())
            // New ids follow both the clock and anything restored, so no two items ever share one.
            nextId = maxOf(System.currentTimeMillis(), (items.value.maxOfOrNull { it.id } ?: 0L) + 1)
            lovedOn = runCatching {
                sharedJson.decodeFromString<Map<String, Map<String, LovedSong>>>(lovedFile.readFully().decodeToString())
            }.getOrDefault(emptyMap())
            loaded.complete(Unit)
            send(app)
        }
        // The sender waits while offline or in blackout, and carries on when either changes, including when
        // a network that stayed connected gets its internet back.
        app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) wake.trySend(Unit)
                }
            }
        )
        scope.launch {
            ServiceSettingsRepository(app).settings.map { it.offlineBlackoutMode }.distinctUntilChanged().collect {
                wake.trySend(Unit)
            }
        }
        // A newly connected account picks up what's waiting. Signing out forgets what that account loved, as
        // the next sign-in may be someone else, and a love waiting for other services is sent to that one again.
        scope.launch {
            var previous: Map<String, String>? = null
            ScrobbleSettingsRepository(app).settings.distinctUntilChanged().collect { settings ->
                loaded.await()
                val records = accountRecords(settings)
                val signedIn = records.values
                val changed = previous?.keys.orEmpty().filter { records[it] != previous?.get(it) }.toSet()
                previous = records
                val stillNeeded = ScrobbleAccount.entries.filterTo(mutableSetOf()) { settings.account(it).needsSignIn }
                mutex.withLock {
                    val signedInAgain = signInNeeded - stillNeeded
                    signInNeeded = stillNeeded
                    if (!signedIn.containsAll(lovedOn.keys)) {
                        lovedOn = lovedOn.filterKeys { it in signedIn }
                        saveLoved()
                    }
                    if (items.value.any { item -> item.delivered.any(changed::contains) }) {
                        items.value = items.value.map { it.copy(delivered = it.delivered - changed) }
                        save()
                    }
                    if (signedInAgain.isNotEmpty()) {
                        signInsRenewed++
                        items.value = renewedFor(items.value, signedInAgain, System.currentTimeMillis())
                        save()
                    }
                }
                wake.trySend(Unit)
            }
        }
    }

    // Queued in the outbox's own scope, so it outlives the screen or service that asked. A love replaces one
    // still waiting for the same song, so only the latest choice is sent, and a love skips the services that
    // already have it: by what the account itself says when Sync Likes has read it, else by the app's record.
    fun add(
        context: Context,
        kind: OutboxItem.Kind,
        songs: List<Song>,
        loved: Boolean = false,
        listenedAtSec: Long = 0L
    ) {
        start(context)
        if (kind == OutboxItem.Kind.LOVE) synchronized(editedDuringSync) {
            if (syncsRunning > 0) songs.mapTo(editedDuringSync) { songMatchKey(it.title, it.artist) }
        }
        scope.launch { enqueue(context, kind, songs, loved, listenedAtSec, emptyMap(), fromSync = false) }
    }

    // [onAccounts] is keyed by account record, so a list read before someone else signed in isn't used for them.
    private suspend fun enqueue(
        context: Context,
        kind: OutboxItem.Kind,
        requested: List<Song>,
        loved: Boolean,
        listenedAtSec: Long,
        onAccounts: Map<String, Set<String>>,
        fromSync: Boolean
    ) {
        loaded.await()
        val settings = ScrobbleSettingsRepository(context).settings.first()
        val services = connectedServices(settings)
        val records = accountRecords(settings)
        mutex.withLock {
            val songs = if (!fromSync) requested else synchronized(editedDuringSync) {
                requested.filterNot { songMatchKey(it.title, it.artist) in editedDuringSync }
            }
            if (songs.isEmpty()) return
            val keys = songs.map { songMatchKey(it.title, it.artist) }.toSet()
            val kept = if (kind == OutboxItem.Kind.LOVE) {
                items.value.filterNot { it.kind == OutboxItem.Kind.LOVE && songMatchKey(it.title, it.artist) in keys }
            } else {
                items.value
            }
            val now = System.currentTimeMillis()
            val waiting = items.value.filter { it.kind == OutboxItem.Kind.LOVE }.associateBy {
                songMatchKey(it.title, it.artist)
            }
            items.value = withinPlayLimit(kept + songs.mapNotNull { song ->
                val key = songMatchKey(song.title, song.artist)
                val earlier = waiting[key]
                val alreadyLoved = when {
                    kind != OutboxItem.Kind.LOVE -> emptySet()
                    // The same choice keeps the accounts that already took it.
                    earlier != null && earlier.loved == loved -> earlier.delivered
                    // The opposite choice may be mid-send and about to change the record, so it isn't trusted.
                    earlier != null || !loved -> emptySet()
                    else -> services.filterTo(mutableSetOf()) {
                        onAccounts[records[it]]?.contains(key) ?: (lovedOn[records[it]]?.containsKey(key) == true)
                    }
                }
                // Every connected service has it already; a service connected later still gets it from Sync Likes.
                if (services.isNotEmpty() && alreadyLoved.containsAll(services)) return@mapNotNull null
                OutboxItem(nextId++, kind, song.artist, song.title, song.album, listenedAtSec, loved, alreadyLoved, addedAtMs = now)
            })
            save()
        }
        wake.trySend(Unit)
    }

    // Loves every liked song in the library, and takes back loves the app sent for library songs no longer liked,
    // such as ones unliked while an account was signed out. Songs outside the library are left alone, as a missing
    // server doesn't mean they were unliked.
    fun syncLikes(context: Context, library: List<Song>, likedIds: Set<String>) {
        start(context)
        synchronized(editedDuringSync) { syncsRunning++ }
        scope.launch {
            try {
                loaded.await()
                val (liked, notLiked) = library.partition { it.id in likedIds }
                // Accounts know songs by title and artist, so another copy of a liked one isn't taken back.
                val likedKeys = liked.mapTo(mutableSetOf()) { songMatchKey(it.title, it.artist) }
                val lovedKeys = mutex.withLock { lovedOn.values.flatMapTo(mutableSetOf()) { it.keys } } - likedKeys
                val onAccounts = lovedOnAccounts(context)
                enqueue(context, OutboxItem.Kind.LOVE, liked, loved = true, 0L, onAccounts, fromSync = true)
                enqueue(
                    context, OutboxItem.Kind.LOVE, notLiked.filter { songMatchKey(it.title, it.artist) in lovedKeys },
                    loved = false, 0L, emptyMap(), fromSync = true
                )
            } finally {
                synchronized(editedDuringSync) { if (--syncsRunning == 0) editedDuringSync.clear() }
            }
        }
    }

    private suspend fun send(context: Context) {
        val settingsRepository = ScrobbleSettingsRepository(context)
        val serviceSettings = ServiceSettingsRepository(context)
        val listenBrainz = ListenBrainzClient()
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        while (true) {
            val now = System.currentTimeMillis()
            // Read before the settings, so signing in again just after they're read counts as new.
            val renewedBefore = signInsRenewed
            val settings = settingsRepository.settings.first()
            val needsSignIn = ScrobbleAccount.entries.filterTo(mutableSetOf()) { settings.account(it).needsSignIn }
            mutex.withLock {
                val fresh = itemsStillWanted(items.value, now, needsSignIn + signInNeeded)
                if (fresh.size != items.value.size) {
                    items.value = fresh
                    save()
                }
            }
            val services = connectedServices(settings)
            val next = if (services.isEmpty()) null else items.value.firstOrNull { it.nextTryAtMs <= now }
            val online = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            if (next == null || !online || serviceSettings.settings.first().offlineBlackoutMode) {
                val due = items.value.minOfOrNull { it.nextTryAtMs }?.takeIf { next == null && services.isNotEmpty() && it > now }
                withTimeoutOrNull(due?.minus(now) ?: Long.MAX_VALUE) { wake.receive() }
                continue
            }
            val taken = (services - next.delivered).filterTo(mutableSetOf()) { service ->
                deliver(service, next, settings, settingsRepository, listenBrainz)
            }
            mutex.withLock {
                // An account signed out of or swapped while this was being sent: what the old one took, the new one hasn't.
                val current = settingsRepository.settings.first()
                val sentTo = accountRecords(settings)
                val accepted = accountRecords(current).let { records -> taken.filterTo(mutableSetOf()) { records[it] == sentTo[it] } }
                if (next.kind == OutboxItem.Kind.LOVE && accepted.isNotEmpty()) {
                    val key = songMatchKey(next.title, next.artist)
                    val acceptedRecords = sentTo.filterKeys { it in accepted }.values
                    lovedOn = (lovedOn.keys + acceptedRecords).associateWith { record ->
                        val songs = lovedOn[record].orEmpty()
                        when {
                            record !in acceptedRecords -> songs
                            next.loved -> songs + (key to LovedSong(next.artist, next.title, next.album))
                            else -> songs - key
                        }
                    }
                    lovedChanged = true
                }
                // A newer love for the same song may have replaced this one while it was being sent.
                items.value.firstOrNull { it.id == next.id }?.let { waiting ->
                    val rest = items.value.filterNot { it.id == next.id }
                    val delivered = waiting.delivered + accepted
                    // Signed out of everything meanwhile, it's only done with if it was taken.
                    items.value = if (delivered.containsAll(connectedServices(current).ifEmpty { services - taken })) {
                        rest
                    } else {
                        val wait = (FIRST_RETRY_MS shl next.attempts.coerceAtMost(10)).coerceAtMost(LONGEST_RETRY_MS)
                        // An account signed in to again while this was being sent is tried straight away.
                        val nextTry = if (signInsRenewed == renewedBefore) now + wait else 0L
                        rest + waiting.copy(delivered = delivered, attempts = next.attempts + 1, nextTryAtMs = nextTry)
                    }
                    if (next.kind == OutboxItem.Kind.SCROBBLE || ++sendsSinceSave >= SAVE_EVERY_SENDS || items.value.none { it.nextTryAtMs <= now }) {
                        save()
                        if (lovedChanged) saveLoved()
                        lovedChanged = false
                        sendsSinceSave = 0
                    }
                }
            }
            delay(SEND_INTERVAL_MS)
        }
    }

    // True once the service has it, or when it can never take it, as when ListenBrainz refuses the listen.
    private suspend fun deliver(
        target: String,
        item: OutboxItem,
        settings: ScrobbleSettings,
        settingsRepository: ScrobbleSettingsRepository,
        listenBrainz: ListenBrainzClient
    ): Boolean {
        val song = item.asSong()
        if (target == LISTENBRAINZ) {
            val token = settings.listenBrainz.userToken.takeIf { settings.listenBrainz.enabled && it.isNotBlank() } ?: return true
            if (item.kind == OutboxItem.Kind.LOVE) return listenBrainz.sendFeedback(token, song, item.loved)
            val answer = listenBrainz.submitListen(token, song, item.listenedAtSec) ?: return false
            if (answer.problem != settings.listenBrainz.problem) settingsRepository.setListenBrainzProblem(answer.problem)
            return !answer.retry
        }
        val account = ScrobbleAccount.entries.firstOrNull { it.id == target } ?: return true
        val config = settings.account(account)
        val client = account.client ?: return true
        if (!config.enabled || config.sessionKey.isBlank()) return true
        val outcome = when (item.kind) {
            OutboxItem.Kind.SCROBBLE -> client.scrobble(config.sessionKey, song, item.listenedAtSec)
            OutboxItem.Kind.LOVE -> client.love(config.sessionKey, song, item.loved)
        }
        val needsSignIn = outcome == AudioscrobblerClient.Outcome.SIGN_IN_AGAIN
        if (outcome != AudioscrobblerClient.Outcome.TRY_LATER && needsSignIn != config.needsSignIn) {
            settingsRepository.setAccountNeedsSignIn(account, config.sessionKey, needsSignIn)
        }
        return outcome == AudioscrobblerClient.Outcome.DONE
    }

    // What each connected account already has loved, whether from this app, another device or the website, so
    // Sync Likes sends only what's missing. An account whose list can't be read is left to the app's own record,
    // and nothing is asked in blackout mode.
    private suspend fun lovedOnAccounts(context: Context): Map<String, Set<String>> {
        if (ServiceSettingsRepository(context).settings.first().offlineBlackoutMode) return emptyMap()
        val settings = ScrobbleSettingsRepository(context).settings.first()
        val records = accountRecords(settings)
        return connectedServices(settings).mapNotNull { service ->
            val songs = if (service == LISTENBRAINZ) {
                ListenBrainzClient().lovedSongs(settings.listenBrainz.userName)
            } else {
                val account = ScrobbleAccount.entries.first { it.id == service }
                account.client?.lovedSongs(settings.account(account).username)
            }
            val record = records[service]
            if (songs != null && record != null) record to songs else null
        }.toMap()
    }

    private fun accountRecords(settings: ScrobbleSettings): Map<String, String> =
        buildMap {
            if (settings.listenBrainz.userToken.isNotBlank()) put(LISTENBRAINZ, "$LISTENBRAINZ/${settings.listenBrainz.userName}")
            ScrobbleAccount.entries.forEach { account ->
                val config = settings.account(account)
                if (config.sessionKey.isNotBlank()) put(account.id, "${account.id}/${config.username}")
            }
        }

    private fun connectedServices(settings: ScrobbleSettings): Set<String> =
        buildSet {
            if (settings.listenBrainz.enabled && settings.listenBrainz.userToken.isNotBlank()) add(LISTENBRAINZ)
            ScrobbleAccount.entries.forEach { account ->
                val config = settings.account(account)
                if (account.client != null && config.enabled && config.sessionKey.isNotBlank()) add(account.id)
            }
        }

    private fun saveLoved() = write(lovedFile, sharedJson.encodeToString(lovedOn))

    private fun save() = write(file, sharedJson.encodeToString(items.value))

    // Written whole to a new file and swapped in, so a crash mid-write keeps the previous copy.
    private fun write(target: AtomicFile, text: String) {
        val stream = runCatching { target.startWrite() }
            .onFailure { Log.w("ScrobbleOutbox", "Couldn't save the waiting scrobbles and loves", it) }
            .getOrNull() ?: return
        runCatching { stream.write(text.encodeToByteArray()) }
            .onSuccess { target.finishWrite(stream) }
            .onFailure {
                target.failWrite(stream)
                Log.w("ScrobbleOutbox", "Couldn't save the waiting scrobbles and loves", it)
            }
    }
}
