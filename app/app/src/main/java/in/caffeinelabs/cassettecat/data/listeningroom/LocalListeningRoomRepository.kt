package `in`.caffeinelabs.cassettecat.data.listeningroom

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import `in`.caffeinelabs.cassettecat.MainActivity
import `in`.caffeinelabs.cassettecat.R
import `in`.caffeinelabs.cassettecat.data.library.Song
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val SERVICE_TYPE = "_cassettecat-room._tcp."
private const val GUESTS_CHANNEL = "listening_room"
private const val GUESTS_NOTIFICATION = 12
// No look-alike characters (I, O, 0, 1), so codes are easy to read aloud and type.
private const val ROOM_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
private const val MAX_WIRE_LINE_LENGTH = 65536
private const val NO_JOIN_TIMEOUT_MS = 120_000L
private const val CONNECT_TIMEOUT_MS = 6_000
private const val GUEST_WRITE_TIMEOUT_MS = 10_000L
private const val MAX_RECONNECT_ATTEMPTS = 3
private const val RECONNECT_DELAY_MS = 2_000L
private const val CLOCK_PING_INTERVAL_MS = 2_000L
// The host answers every ping, so a longer silence means its Wi-Fi or app is gone.
private const val HOST_SILENCE_TIMEOUT_MS = 10_000
// Clocks drift a little, so only recent pings count.
private const val CLOCK_SAMPLES = 8
// Within this the guest plays at normal speed; beyond it a gentle speed change closes the gap.
private const val IN_SYNC_MS = 20L
// The fastest catch-up closes this within ten seconds; anything further out seeks.
private const val SEEK_DRIFT_MS = 400L
private const val MAX_CATCH_UP = 0.04f
private const val CATCH_UP_WINDOW_MS = 5_000f
private val UNREACHABLE_NETWORKS = listOf("rmnet", "ccmni", "tun", "ppp")
private val HOTSPOT_NETWORKS = listOf("ap", "swlan", "wlan")
internal const val MAX_LISTENING_ROOM_GUESTS = 8
internal const val MAX_WRONG_ROOM_CODES = 20

/** Who keeps guessing a room's code. After [MAX_WRONG_ROOM_CODES] an address is turned away for as long as the room is open. */
internal class WrongRoomCodes {
    private val from = ConcurrentHashMap<InetAddress, Int>()

    fun add(address: InetAddress) {
        from.merge(address, 1, Int::plus)
    }

    fun tooManyFrom(address: InetAddress): Boolean = (from[address] ?: 0) >= MAX_WRONG_ROOM_CODES
}

private class HostGuest(val socket: Socket) {
    @Volatile var writer: BufferedWriter? = null
}

@Serializable
data class RoomTrack(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long
)

@Serializable
data class RoomSnapshot(
    val tracks: List<RoomTrack>,
    val positionMs: Long,
    val isPlaying: Boolean,
    val audioPort: Int? = null,
    val roomToken: String? = null,
    // The host's elapsedRealtime when positionMs was read, and its playback speed; absent from older hosts.
    val capturedAtMs: Long? = null,
    val speed: Float? = null
)

data class NearbyListeningRoom(
    val id: String,
    val name: String,
    val host: String,
    val port: Int
)

enum class ListeningRoomRole { NONE, HOST, GUEST }

data class ListeningRoomState(
    val role: ListeningRoomRole = ListeningRoomRole.NONE,
    val roomName: String? = null,
    val roomCode: String? = null,
    val hostAddress: String? = null,
    val participantCount: Int = 0,
    val nearbyRooms: List<NearbyListeningRoom> = emptyList(),
    val notice: String? = null
)

@Serializable
private data class WireMessage(
    val type: String,
    val snapshot: RoomSnapshot? = null,
    val sentAtMs: Long? = null,
    val hostAtMs: Long? = null
)

/** Estimates how far the host's elapsedRealtime is ahead of this phone's, from timed pings, the way NTP does. */
internal class HostClock {
    private val samples = ArrayDeque<Pair<Long, Long>>()

    /** The offset from the quickest recent ping, since a quick round trip leaves the least room for error. */
    @Synchronized
    fun offsetMs(): Long? = samples.minByOrNull { it.first }?.second

    @Synchronized
    fun addSample(sentAtMs: Long, hostAtMs: Long, receivedAtMs: Long) {
        val roundTripMs = receivedAtMs - sentAtMs
        if (roundTripMs < 0) return
        samples.addLast(roundTripMs to hostAtMs - (sentAtMs + roundTripMs / 2))
        if (samples.size > CLOCK_SAMPLES) samples.removeFirst()
    }
}

/**
 * What a guest [driftMs] ahead of the host (behind when negative) adds to the host's speed to get back in step
 * within ten seconds, or null when it should seek instead. It is added rather than multiplied so the gap closes
 * as quickly at any host speed. A paused guest has nothing to catch up with, so it seeks.
 */
internal fun roomCatchUp(driftMs: Long, playing: Boolean): Float? = when {
    kotlin.math.abs(driftMs) <= IN_SYNC_MS -> 0f
    !playing || kotlin.math.abs(driftMs) > SEEK_DRIFT_MS -> null
    else -> (-driftMs / CATCH_UP_WINDOW_MS).coerceIn(-MAX_CATCH_UP, MAX_CATCH_UP)
}

class LocalListeningRoomRepository(context: Context) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(NsdManager::class.java)
    private val notifications = appContext.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val hostGuests = CopyOnWriteArrayList<HostGuest>()
    private val guestSlots = java.util.concurrent.Semaphore(MAX_LISTENING_ROOM_GUESTS)
    // Filled from NsdManager's callback threads, so every use holds its lock.
    private val discovered = linkedMapOf<String, NearbyListeningRoom>()
    private val rng = SecureRandom()

    private val _state = MutableStateFlow(ListeningRoomState())
    val state: StateFlow<ListeningRoomState> = _state.asStateFlow()
    // A guest that falls behind skips to the newest one, so a pause or a skip is never the one dropped.
    private val _snapshots = MutableSharedFlow<RoomSnapshot>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val snapshots: SharedFlow<RoomSnapshot> = _snapshots.asSharedFlow()

    private var serverSocket: ServerSocket? = null
    // Runs for as long as the room is open, so a second tap on Start can't open another room alongside it.
    private var hostJob: Job? = null
    private var noJoinTimeoutJob: Job? = null
    private var hostRegistration: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var discoveryJob: Job? = null
    private var joinJob: Job? = null
    private var guestSocket: Socket? = null
    @Volatile private var hostClock = HostClock()
    private var audioServer: RoomAudioServer? = null
    private var audioPort: Int? = null

    val guestHostAddress: String? get() = guestSocket?.inetAddress?.hostAddress

    fun hostElapsedRealtimeMs(): Long? = hostClock.offsetMs()?.let { SystemClock.elapsedRealtime() + it }

    init {
        scope.launch {
            ServiceSettingsRepository(appContext).settings
                .map { it.offlineBlackoutMode }
                .distinctUntilChanged()
                .collect { offline ->
                    if (offline) {
                        stopDiscovery()
                        if (_state.value.role != ListeningRoomRole.NONE) {
                            stopRoom(appContext.getString(R.string.listening_room_blackout_closed))
                        }
                    }
                }
        }
    }

    fun startRoom(queueProvider: () -> List<Song>) {
        if (_state.value.role != ListeningRoomRole.NONE || hostJob?.isActive == true) return
        stopDiscovery()
        hostJob = scope.launch {
            if (ServiceSettingsRepository(appContext).settings.first().offlineBlackoutMode) {
                _state.value = _state.value.copy(notice = appContext.getString(R.string.listening_room_blackout_disabled))
                return@launch
            }
            runCatching {
                val server = ServerSocket(0)
                serverSocket = server
                val code = buildRoomCode()
                // The name is announced to the whole network, so it can't hold the code.
                val name = appContext.getString(R.string.listening_room_default_name, (100 + rng.nextInt(900)).toString())
                registerHost(name, server.localPort)
                val ip = localIpAddress()
                val wrongCodes = WrongRoomCodes()
                val relay = RoomAudioServer(appContext, code, wrongCodes, queueProvider)
                audioServer = relay
                audioPort = relay.start()
                _state.value = ListeningRoomState(
                    role = ListeningRoomRole.HOST,
                    roomName = name,
                    roomCode = code,
                    hostAddress = ip?.let { "$it:${server.localPort}#$code" },
                    participantCount = 0
                )
                noJoinTimeoutJob = scope.launch {
                    delay(NO_JOIN_TIMEOUT_MS)
                    if (_state.value.role == ListeningRoomRole.HOST && _state.value.participantCount == 0) {
                        stopRoom(appContext.getString(R.string.listening_room_nobody_joined))
                    }
                }
                acceptGuests(server, code, wrongCodes)
            }.onFailure { error ->
                stopRoom(appContext.getString(R.string.listening_room_start_failed))
            }
        }
    }

    @Suppress("DEPRECATION")
    fun findNearbyRooms() {
        if (_state.value.role != ListeningRoomRole.NONE || discoveryListener != null || discoveryJob != null) return
        discoveryJob = scope.launch {
            if (ServiceSettingsRepository(appContext).settings.first().offlineBlackoutMode) {
                discoveryJob = null
                _state.value = _state.value.copy(notice = appContext.getString(R.string.listening_room_blackout_disabled))
                return@launch
            }
            val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType != SERVICE_TYPE) return
                nsdManager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val hostAddress = info.host?.hostAddress ?: return
                        val room = NearbyListeningRoom(
                            id = "$hostAddress:${info.port}:${info.serviceName}",
                            name = info.serviceName,
                            host = hostAddress,
                            port = info.port
                        )
                        val rooms = synchronized(discovered) {
                            discovered[room.id] = room
                            discovered.values.toList()
                        }
                        _state.value = _state.value.copy(nearbyRooms = rooms)
                    }
                })
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val rooms = synchronized(discovered) {
                    discovered.values.removeAll { it.name == serviceInfo.serviceName }
                    discovered.values.toList()
                }
                _state.value = _state.value.copy(nearbyRooms = rooms)
            }
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                discoveryListener = null
                _state.value = _state.value.copy(notice = appContext.getString(R.string.listening_room_discovery_unavailable))
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        discoveryListener = listener
        discoveryJob = null
        runCatching { nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure {
                discoveryListener = null
                _state.value = _state.value.copy(notice = appContext.getString(R.string.listening_room_discovery_unavailable))
            }
        }
    }

    fun stopFindingNearbyRooms() = stopDiscovery()

    fun joinRoom(room: NearbyListeningRoom, code: String) {
        if (_state.value.role != ListeningRoomRole.NONE) return
        stopDiscovery()
        connectToHost(room.host, room.port, room.name, code)
    }

    fun joinRoomManually(address: String) {
        if (_state.value.role != ListeningRoomRole.NONE) return
        val (endpoint, code) = address.trim().split("#", limit = 2).let {
            if (it.size == 2) it[0] to it[1] else return stopRoom(appContext.getString(R.string.listening_room_enter_address_code))
        }
        val (host, portText) = endpoint.split(":", limit = 2).let {
            if (it.size == 2) it[0] to it[1] else return stopRoom(appContext.getString(R.string.listening_room_enter_address))
        }
        val port = portText.toIntOrNull()
        if (host.isBlank() || port == null || code.isBlank()) {
            stopRoom(appContext.getString(R.string.listening_room_enter_address_code))
            return
        }
        stopDiscovery()
        connectToHost(host, port, appContext.getString(R.string.listening_room_name), code)
    }

    private fun connectToHost(host: String, port: Int, roomName: String, typedCode: String) {
        val roomCode = typedCode.trim().uppercase()
        joinJob?.cancel()
        joinJob = scope.launch {
            if (ServiceSettingsRepository(appContext).settings.first().offlineBlackoutMode) {
                stopRoom(appContext.getString(R.string.listening_room_blackout_disabled))
                return@launch
            }
            val connected = runCatching { openGuestSocket(host, port, roomName, roomCode) }
                .onFailure { if (isActive) stopRoom(appContext.getString(R.string.listening_room_join_failed)) }
                .isSuccess
            if (connected) maintainGuestConnection(host, port, roomName, roomCode)
        }
    }

    private suspend fun openGuestSocket(host: String, port: Int, roomName: String, roomCode: String) {
        val job = currentCoroutineContext().job
        val socket = Socket()
        var joined = false
        try {
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = HOST_SILENCE_TIMEOUT_MS
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
            writer.write(roomCode)
            writer.newLine()
            writer.flush()
            synchronized(this) {
                // Leaving can land while this was connecting, and mustn't put the guest back in the room.
                job.ensureActive()
                guestSocket = socket
                hostClock = HostClock()
                _state.value = ListeningRoomState(
                    role = ListeningRoomRole.GUEST,
                    roomName = roomName,
                    roomCode = roomCode,
                    participantCount = 1,
                    notice = appContext.getString(R.string.listening_room_following_notice)
                )
                joined = true
            }
            pingHost(socket, writer)
        } finally {
            if (!joined) runCatching { socket.close() }
        }
    }

    private suspend fun maintainGuestConnection(host: String, port: Int, roomName: String, roomCode: String) {
        var accepted = false
        while (true) {
            val socket = guestSocket ?: return
            val ended = runCatching { readGuestMessages(socket) { accepted = true } }
            currentCoroutineContext().ensureActive()
            // The host answers only once it takes the code, and hangs up without a word when it doesn't.
            if (!accepted && ended.exceptionOrNull() !is SocketTimeoutException) {
                stopRoom(appContext.getString(R.string.listening_room_code_refused))
                return
            }

            var reconnected = false
            for (attempt in 1..MAX_RECONNECT_ATTEMPTS) {
                _state.value = _state.value.copy(notice = appContext.getString(R.string.listening_room_reconnecting))
                delay(RECONNECT_DELAY_MS)
                if (runCatching { openGuestSocket(host, port, roomName, roomCode) }.isSuccess) {
                    reconnected = true
                    break
                }
            }
            currentCoroutineContext().ensureActive()
            if (!reconnected) {
                stopRoom(appContext.getString(R.string.listening_room_lost_host))
                return
            }
        }
    }

    private fun pingHost(socket: Socket, writer: BufferedWriter) {
        scope.launch {
            while (guestSocket === socket) {
                val line = json.encodeToString(WireMessage(type = "ping", sentAtMs = SystemClock.elapsedRealtime()))
                val sent = runCatching { synchronized(writer) { writer.write(line); writer.newLine(); writer.flush() } }
                if (sent.isFailure) return@launch
                delay(CLOCK_PING_INTERVAL_MS)
            }
        }
    }

    fun publish(snapshot: RoomSnapshot) {
        if (_state.value.role != ListeningRoomRole.HOST) return
        val line = json.encodeToString(
            WireMessage(type = "snapshot", snapshot = snapshot.copy(audioPort = audioPort, roomToken = _state.value.roomCode))
        ) + "\n"
        hostGuests.forEach { guest ->
            val writer = guest.writer ?: return@forEach
            scope.launch {
                runCatching { scope.closingAfter(GUEST_WRITE_TIMEOUT_MS, guest.socket) { synchronized(writer) { writer.write(line); writer.flush() } } }
                    .onFailure { removeHostGuest(guest) }
            }
        }
    }

    fun leaveRoom() = stopRoom(null)

    private fun registerHost(name: String, port: Int) {
        val service = NsdServiceInfo().apply {
            serviceName = name
            serviceType = SERVICE_TYPE
            this.port = port
            setAttribute("version", "1")
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        hostRegistration = listener
        nsdManager.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    private fun acceptGuests(server: ServerSocket, roomCode: String, wrongCodes: WrongRoomCodes) {
        while (!server.isClosed) {
            runCatching { server.accept() }.getOrNull()?.let { socket ->
                if (wrongCodes.tooManyFrom(socket.inetAddress) || !guestSlots.tryAcquire()) {
                    runCatching { socket.close() }
                    return@let
                }
                val guest = HostGuest(socket)
                hostGuests += guest
                scope.launch {
                    runCatching {
                        socket.soTimeout = CONNECT_TIMEOUT_MS
                        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                        val suppliedCode = scope.closingAfter(CONNECT_TIMEOUT_MS.toLong(), socket) { reader.readLineBounded(64) }
                        if (suppliedCode != roomCode) {
                            if (suppliedCode != null) wrongCodes.add(socket.inetAddress)
                            throw IOException("Invalid room code")
                        }
                        socket.soTimeout = 0
                        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
                        guest.writer = writer
                        updateParticipantCount()
                        // Reading until the socket closes also notices a guest that left at once.
                        while (true) {
                            val line = reader.readLineBounded(MAX_WIRE_LINE_LENGTH) ?: break
                            val ping = runCatching { json.decodeFromString<WireMessage>(line) }.getOrNull()
                                ?.takeIf { it.type == "ping" } ?: continue
                            val pong = json.encodeToString(
                                WireMessage(
                                    type = "pong",
                                    sentAtMs = ping.sentAtMs,
                                    hostAtMs = SystemClock.elapsedRealtime()
                                )
                            )
                            scope.closingAfter(GUEST_WRITE_TIMEOUT_MS, socket) {
                                synchronized(writer) { writer.write(pong); writer.newLine(); writer.flush() }
                            }
                        }
                    }
                    removeHostGuest(guest)
                }
            }
        }
    }

    private fun readGuestMessages(socket: Socket, onMessage: () -> Unit) {
        BufferedReader(InputStreamReader(socket.getInputStream())).use { reader ->
            while (true) {
                val line = reader.readLineBounded(MAX_WIRE_LINE_LENGTH) ?: return
                val message = runCatching { json.decodeFromString<WireMessage>(line) }.getOrNull() ?: continue
                onMessage()
                when (message.type) {
                    "snapshot" -> message.snapshot?.let(_snapshots::tryEmit)
                    "pong" -> {
                        val sentAtMs = message.sentAtMs ?: continue
                        val hostAtMs = message.hostAtMs ?: continue
                        hostClock.addSample(sentAtMs, hostAtMs, SystemClock.elapsedRealtime())
                    }
                }
            }
        }
    }

    @Synchronized
    private fun stopRoom(notice: String?) {
        // A room still being set up would otherwise finish after this and block the next Start.
        hostJob?.cancel()
        hostJob = null
        joinJob?.cancel()
        joinJob = null
        stopDiscovery()
        hostRegistration?.let { listener -> runCatching { nsdManager.unregisterService(listener) } }
        hostRegistration = null
        audioServer?.stop()
        audioServer = null
        audioPort = null
        hostGuests.toList().forEach(::removeHostGuest)
        guestSocket?.let { runCatching { it.close() } }
        guestSocket = null
        serverSocket?.let { runCatching { it.close() } }
        serverSocket = null
        noJoinTimeoutJob?.cancel()
        noJoinTimeoutJob = null
        _state.value = ListeningRoomState(notice = notice)
    }

    private fun stopDiscovery() {
        discoveryJob?.cancel()
        discoveryJob = null
        discoveryListener?.let { listener -> runCatching { nsdManager.stopServiceDiscovery(listener) } }
        discoveryListener = null
        synchronized(discovered) { discovered.clear() }
    }

    fun release() {
        stopRoom(null)
        scope.cancel()
    }

    private fun buildRoomCode(): String = (1..6).joinToString("") {
        ROOM_CODE_ALPHABET[rng.nextInt(ROOM_CODE_ALPHABET.length)].toString()
    }

    private fun localIpAddress(): String? = wifiAddress() ?: runCatching {
        roomAddress(
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { network -> network.inetAddresses.asSequence().filterIsInstance<Inet4Address>().map { network.name to it } }
                .toList()
        )?.hostAddress
    }.getOrNull()

    // Mobile data and VPN addresses can come first in the list of interfaces, and guests can't reach those.
    @Suppress("DEPRECATION")
    private fun wifiAddress(): String? = runCatching {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
        connectivity.allNetworks.firstNotNullOfOrNull { network ->
            val capabilities = connectivity.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@firstNotNullOfOrNull null
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                return@firstNotNullOfOrNull null
            }
            connectivity.getLinkProperties(network)?.linkAddresses?.firstNotNullOfOrNull { (it.address as? Inet4Address)?.hostAddress }
        }
    }.getOrNull()

    private fun removeHostGuest(guest: HostGuest) {
        if (!hostGuests.remove(guest)) return
        runCatching { guest.socket.close() }
        guestSlots.release()
        updateParticipantCount()
    }

    // Guests join and leave on different threads, so an older count can't be posted after a newer one.
    @Synchronized
    private fun updateParticipantCount() {
        if (_state.value.role != ListeningRoomRole.HOST) return
        val count = hostGuests.count { it.writer != null }
        if (count == _state.value.participantCount) return
        val joined = count > _state.value.participantCount
        if (joined) noJoinTimeoutJob?.cancel()
        _state.value = _state.value.copy(participantCount = count)
        when {
            count == 0 -> notifications.cancel(GUESTS_NOTIFICATION)
            // A leave only corrects one still showing, so a dismissed one doesn't come back.
            joined || notifications.activeNotifications.any { it.id == GUESTS_NOTIFICATION } -> notifyGuests(count)
        }
    }

    private fun notifyGuests(count: Int) {
        notifications.createNotificationChannel(
            NotificationChannel(GUESTS_CHANNEL, appContext.getString(R.string.settings_listening_room), NotificationManager.IMPORTANCE_LOW)
                .apply { description = appContext.getString(R.string.notification_channel_room_description) }
        )
        val open = PendingIntent.getActivity(appContext, GUESTS_NOTIFICATION, Intent(appContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(appContext, GUESTS_CHANNEL)
            .setSmallIcon(com.composables.icons.lucide.R.drawable.lucide_ic_users)
            .setContentTitle(appContext.getString(R.string.notification_room_joined))
            .setContentText(appContext.resources.getQuantityString(R.plurals.now_playing_listening_room_connected_count, count, count))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .build()
        notifications.notify(GUESTS_NOTIFICATION, notification)
    }
}

/**
 * Closes [socket] if [block] isn't done in [timeoutMs]. A socket's own timeout starts again with every byte read and
 * doesn't cover writing, so a slow guest could otherwise hold its place for good.
 */
internal inline fun <T> CoroutineScope.closingAfter(timeoutMs: Long, socket: Socket, block: () -> T): T {
    val deadline = launch {
        delay(timeoutMs)
        runCatching { socket.close() }
    }
    try {
        return block()
    } finally {
        deadline.cancel()
    }
}

internal fun BufferedReader.readLineBounded(maxLength: Int): String? {
    val result = StringBuilder()
    while (true) {
        when (val char = read()) {
            -1 -> return result.takeIf { it.isNotEmpty() }?.toString()
            '\n'.code -> return result.toString().removeSuffix("\r")
            else -> {
                if (result.length >= maxLength) throw IOException("Line exceeds $maxLength characters")
                result.append(char.toChar())
            }
        }
    }
}

/** The address guests can reach without Wi-Fi: this phone's own hotspot, else another network that isn't mobile data or a VPN. */
internal fun roomAddress(addresses: List<Pair<String, Inet4Address>>): Inet4Address? = addresses
    .filter { (network, address) -> address.isSiteLocalAddress && UNREACHABLE_NETWORKS.none { it in network } }
    .sortedByDescending { (network, _) -> HOTSPOT_NETWORKS.any(network::startsWith) }
    .firstOrNull()?.second
