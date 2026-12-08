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
// A phone's Wi-Fi can nap for a moment, as when the screen locks; a device counts as gone after this many misses.
private const val MISSED_POLLS_BEFORE_GONE = 3

class DevicePlaybackRepository(private val apiClient: DeviceControlApiClient = DeviceControlApiClient()) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var pollJob: Job? = null
    private var polledAddress: String? = null

    private val _status = MutableStateFlow<DevicePlaybackStatus?>(null)
    val status: StateFlow<DevicePlaybackStatus?> = _status.asStateFlow()

    // Each command opens its own connection, so sent side by side they could land out of order; one at a time, a
    // dragged slider ends where it was let go.
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    // The status is fetched once a run of quick presses has gone out, so each skip doesn't wait for a round trip.
    // Changed under volumeLock, so a status asked for before a press is never shown after it.
    private var waitingCommands = 0
    private var sentSinceRefresh = false
    private var issuedCommands = 0L
    // A volume waiting to go out; newer values for the same computer replace it, so held volume keys don't queue up
    // every step.
    // Both are read and changed together under volumeLock, so a finished send can't clear a newer volume.
    private val volumeLock = Any()
    private var pendingVolume: VolumeRequest? = null
    // Shown over polled statuses until it has been sent, so the next volume key steps on from it.
    private var unsentVolume: Int? = null
    // Counts volume changes, so a status asked for before one isn't shown with the volume from before it.
    private var volumeChanges = 0

    private data class VolumeRequest(val destination: String, val percent: Int)

    init {
        scope.launch { for (command in commands) command() }
    }

    fun startPolling(host: String, port: Int, network: Network?, token: String? = null, intervalMs: Long = POLL_INTERVAL_MS) {
        if (pollJob?.isActive == true) return
        // Another device's last status must not show as this one's while its first poll is on the way.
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
                    // A poll that crossed a press could show the song from before it.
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
            // Fetched beside the queue, so a press made meanwhile goes out at once.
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
        // Shown at once, so the next volume key steps on from this one rather than the last poll's.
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
            // A request since made for another computer is left for its own send.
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
