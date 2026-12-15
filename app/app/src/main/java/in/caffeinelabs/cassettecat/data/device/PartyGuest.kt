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

/**
 * This phone as a guest at a computer's party. The guest code is kept apart from the paired computer's code, and only
 * in memory: a guest who leaves, or whose party ends, has to be let in again.
 */
object PartyGuest {
    // Only the computer being joined is trusted, so a request still finishing for one the guest left can't replace it.
    private val apiClient = DeviceControlApiClient(trustPairingCertificate = { certificate ->
        if (_state.value.desktop?.host == certificate.host) trustPartyCertificate(certificate)
    })
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(PartyGuestState())
    val state: StateFlow<PartyGuestState> = _state.asStateFlow()
    private val _answers = MutableStateFlow(0)
    /** Counts the party's answers to a look, so a search that failed knows when to try again. */
    val answers: StateFlow<Int> = _answers.asStateFlow()
    private var joining: Job? = null
    // Counts views taken from an add, so a poll sent before one can't put back the view from before it.
    private val addedViews = AtomicInteger()
    // One add at a time, so an earlier add's reply can't replace the queue a later one returned.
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
            // Leaving can land just as the answer does, so it's only taken while still waiting at this computer.
            // The party sheet starts following the party once it's joined, so it takes the first view.
            stillIn(desktop, null) { PartyGuestState(desktop = desktop, code = code) }
        }
    }

    /** Keeps the party view current while the party screen is open. */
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
                // A queued or gone song's notice is news from the last add, which the next view moves past.
                val settled = it.notice in PASSING_NOTICES || (it.notice == PartyNotice.LIMIT && view.waiting < view.limit)
                it.copy(view = view, notice = it.notice.takeUnless { settled })
            }) _answers.update { answers -> answers + 1 }
            PartyReply.Ended -> stop(desktop, PartyNotice.ENDED, code)
            PartyReply.Unreachable -> stillIn(desktop, code) { it.copy(notice = PartyNotice.UNREACHABLE) }
            else -> Unit
        }
    }

    /** Null when the computer didn't answer, which is shown as a notice rather than as no songs found, or when not at a party. */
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
            // An add still waiting when the guest left isn't sent to that computer. Each reply is shown before the next
            // add goes, so an older queue can't replace a newer one.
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

    // A reply that arrives after the guest left, or joined again, belongs to a party this phone is no longer at.
    /** True when the change was made, so the phone is still at that party. */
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
