package `in`.caffeinelabs.cassettecat.data.device

import android.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val POLL_INTERVAL_MS = 2000L
// Wi-Fi can nap when the screen locks, so a device is gone only after this many misses.
private const val MISSED_POLLS_BEFORE_GONE = 3

class DevicePlaybackRepository(private val apiClient: DeviceControlApiClient = DeviceControlApiClient()) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var pollJob: Job? = null
    private var polledAddress: String? = null

    private val _status = MutableStateFlow<DevicePlaybackStatus?>(null)
    val status: StateFlow<DevicePlaybackStatus?> = _status.asStateFlow()

    // One at a time, so a dragged slider ends where it was let go.
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var waitingCommands = 0
    private var sentSinceRefresh = false
    private var issuedCommands = 0L
    private val volumeLock = Any()
    private var pendingVolume: VolumeRequest? = null
    private var unsentVolume: Int? = null
    private var volumeChanges = 0

    private data class VolumeRequest(val destination: String, val percent: Int)

    init {
        scope.launch { for (command in commands) command() }
    }

    fun startPolling(host: String, port: Int, network: Network?, token: String? = null, intervalMs: Long = POLL_INTERVAL_MS) {
        if (pollJob?.isActive == true) return
        if (polledAddress != "$host:$port") synchronized(volumeLock) {
            unsentVolume = null
            _status.value = null
        }
        polledAddress = "$host:$port"
        pollJob = scope.launch {
            var missed = 0
            while (true) {
                val (changesBefore, issuedBefore) = synchronized(volumeLock) {
                    volumeChanges to issuedCommands.takeIf { waitingCommands == 0 }
                }
                val status = apiClient.getPlaybackStatus(host, port, network, token)
                if (status != null) {
                    missed = 0
                    synchronized(volumeLock) { if (issuedCommands == issuedBefore) publish(status, changesBefore) }
                } else if (++missed >= MISSED_POLLS_BEFORE_GONE) {
                    _status.value = null
                }
                delay(intervalMs)
            }
        }
    }

    private fun sendThenRefresh(host: String, port: Int, network: Network?, token: String?, send: suspend () -> Boolean) {
        synchronized(volumeLock) {
            waitingCommands++
            issuedCommands++
        }
        commands.trySend {
            val sent = send()
            val issuedBefore = synchronized(volumeLock) {
                if (sent) sentSinceRefresh = true
                if (--waitingCommands > 0 || !sentSinceRefresh) return@trySend
                sentSinceRefresh = false
                issuedCommands
            }
            if (pollJob?.isActive != true) return@trySend
            scope.launch {
                val changesBefore = synchronized(volumeLock) { volumeChanges }
                val status = apiClient.getPlaybackStatus(host, port, network, token) ?: return@launch
                synchronized(volumeLock) { if (issuedCommands == issuedBefore) publish(status, changesBefore) }
            }
        }
    }

    private fun publish(status: DevicePlaybackStatus, changesBefore: Int) = synchronized(volumeLock) {
        val volume = unsentVolume ?: _status.value?.volumePercent?.takeIf { volumeChanges != changesBefore }
        _status.value = volume?.let { status.copy(volumePercent = it) } ?: status
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    fun sendAction(host: String, port: Int, action: String, network: Network?, token: String? = null) {
        sendThenRefresh(host, port, network, token) { apiClient.sendPlaybackAction(host, port, action, network, token) }
    }

    fun setVolume(host: String, port: Int, percent: Int, network: Network?, token: String? = null) {
        val destination = "$host:$port:$token"
        val alreadyQueued = synchronized(volumeLock) {
            unsentVolume = percent
            volumeChanges++
            _status.update { it?.copy(volumePercent = percent) }
            val previous = pendingVolume
            pendingVolume = VolumeRequest(destination, percent)
            previous?.destination == destination
        }
        if (alreadyQueued) return
        sendThenRefresh(host, port, network, token) {
            val latest = synchronized(volumeLock) {
                pendingVolume?.takeIf { it.destination == destination }?.also { pendingVolume = null }
            } ?: return@sendThenRefresh false
            val sent = apiClient.setVolume(host, port, latest.percent, network, token)
            synchronized(volumeLock) { if (pendingVolume == null) unsentVolume = null }
            sent
        }
    }

    fun seek(host: String, port: Int, positionMs: Long, network: Network?, token: String? = null) {
        sendThenRefresh(host, port, network, token) { apiClient.seek(host, port, positionMs, network, token) }
    }

    fun release() {
        stopPolling()
        scope.cancel()
    }
}
