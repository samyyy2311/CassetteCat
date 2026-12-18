package `in`.caffeinelabs.cassettecat.data.device

import `in`.caffeinelabs.cassettecat.data.streaming.trustPartyCertificate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

private const val PARTY_POLL_MS = 3_000L
private const val PARTY_SEARCH_LIMIT = 50

enum class PartyNotice { NOT_LET_IN, PARTY_OFF, BUSY, UNREACHABLE, ENDED, QUEUED, LIMIT, GONE }

data class PartyGuestState(
    val desktop: DiscoveredDesktop? = null,
    val waiting: Boolean = false,
    val code: String? = null,
    val view: PartyView? = null,
    val added: Set<String> = emptySet(),
    val notice: PartyNotice? = null
)

/** The guest code lives only in memory; a guest who leaves must be let in again. */
object PartyGuest {
    // Only the computer being joined is trusted, so a late reply from one the guest left can't replace it.
    private val apiClient = DeviceControlApiClient(trustPairingCertificate = { certificate ->
        if (_state.value.desktop?.host == certificate.host) trustPartyCertificate(certificate)
    })
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(PartyGuestState())
    val state: StateFlow<PartyGuestState> = _state.asStateFlow()
    private val _answers = MutableStateFlow(0)
    val answers: StateFlow<Int> = _answers.asStateFlow()
    private var joining: Job? = null
    // So a poll sent before an add can't bring back the older view.
    private val addedViews = AtomicInteger()
    // One at a time, so an earlier reply can't replace the queue a later one returned.
    private val adding = Mutex()

    fun join(desktop: DiscoveredDesktop) {
        if (joining?.isActive == true || _state.value.code != null) return
        _state.value = PartyGuestState(desktop = desktop, waiting = true)
        joining = scope.launch {
            val ask = apiClient.requestPairing(desktop.host, desktop.port, guest = true)
            if (ask !is PairingAsk.Sent) {
                return@launch stop(
                    desktop,
                    when (ask) {
                        PairingAsk.PartyOff -> PartyNotice.PARTY_OFF
                        PairingAsk.Busy -> PartyNotice.BUSY
                        PairingAsk.Unreachable -> PartyNotice.UNREACHABLE
                        else -> PartyNotice.NOT_LET_IN
                    }
                )
            }
            val status = apiClient.awaitPairingAnswer(desktop, ask.id) ?: return@launch stop(desktop, PartyNotice.UNREACHABLE)
            val code = status.code.takeIf { status.status == "allowed" } ?: return@launch stop(desktop, PartyNotice.NOT_LET_IN)
            // Leaving can race the answer, so it's only taken while still waiting at this computer.
            stillIn(desktop, null) { PartyGuestState(desktop = desktop, code = code) }
        }
    }

    suspend fun follow() {
        while (_state.value.code != null) {
            refresh()
            delay(PARTY_POLL_MS)
        }
    }

    private suspend fun refresh() {
        val (desktop, code) = joined() ?: return
        val sentAfter = addedViews.get()
        when (val reply = apiClient.getParty(desktop.host, desktop.port, code)) {
            is PartyReply.Shown -> if (stillIn(desktop, code) {
                if (addedViews.get() != sentAfter) return@stillIn it
                val view = reply.view
                val settled = it.notice in PASSING_NOTICES || (it.notice == PartyNotice.LIMIT && view.waiting < view.limit)
                it.copy(view = view, notice = it.notice.takeUnless { settled })
            }) _answers.update { answers -> answers + 1 }
            PartyReply.Ended -> stop(desktop, PartyNotice.ENDED, code)
            PartyReply.Unreachable -> stillIn(desktop, code) { it.copy(notice = PartyNotice.UNREACHABLE) }
            else -> Unit
        }
    }

    /** Null when the computer didn't answer, shown as a notice rather than no results. */
    suspend fun search(query: String): List<DesktopLibraryTrack>? {
        val (desktop, code) = joined() ?: return null
        val result = apiClient.getLibrary(desktop.host, desktop.port, code, query, offset = 0, limit = PARTY_SEARCH_LIMIT)
        if (result is ComputerLibraryResult.Loaded) return result.page.tracks
        stillIn(desktop, code) { it.copy(notice = PartyNotice.UNREACHABLE) }
        return null
    }

    fun add(track: DesktopLibraryTrack) {
        val (desktop, code) = joined() ?: return
        scope.launch {
            adding.withLock {
                val reply = if (joined() == desktop to code) apiClient.addToParty(desktop.host, desktop.port, code, track.id) else null
                when (reply) {
                    null -> Unit
                    is PartyReply.Shown -> {
                        addedViews.incrementAndGet()
                        stillIn(desktop, code) { it.copy(view = reply.view, added = it.added + track.id, notice = null) }
                    }
                    PartyReply.Queued -> stillIn(desktop, code) { it.copy(added = it.added + track.id, notice = PartyNotice.QUEUED) }
                    PartyReply.Limit -> stillIn(desktop, code) { it.copy(notice = PartyNotice.LIMIT) }
                    PartyReply.Gone -> stillIn(desktop, code) { it.copy(notice = PartyNotice.GONE) }
                    PartyReply.Unreachable -> stillIn(desktop, code) { it.copy(notice = PartyNotice.UNREACHABLE) }
                    PartyReply.Ended -> stop(desktop, PartyNotice.ENDED, code)
                }
            }
        }
    }

    fun leave() {
        joining?.cancel()
        _state.value = PartyGuestState()
    }

    private fun joined(): Pair<DiscoveredDesktop, String>? = _state.value.let { state ->
        state.desktop?.let { desktop -> state.code?.let { desktop to it } }
    }

    // A reply after the guest left or rejoined belongs to a party this phone has left.
    private fun stillIn(desktop: DiscoveredDesktop, code: String?, change: (PartyGuestState) -> PartyGuestState): Boolean {
        var applied = false
        _state.update {
            applied = it.desktop == desktop && it.code == code
            if (applied) change(it) else it
        }
        return applied
    }

    private fun stop(desktop: DiscoveredDesktop, notice: PartyNotice, code: String? = null) {
        stillIn(desktop, code) { PartyGuestState(desktop = desktop, notice = notice) }
    }
}

private val PASSING_NOTICES = setOf(PartyNotice.UNREACHABLE, PartyNotice.QUEUED, PartyNotice.GONE)
