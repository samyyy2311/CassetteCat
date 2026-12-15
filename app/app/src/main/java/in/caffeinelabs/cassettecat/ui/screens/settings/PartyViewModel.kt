package `in`.caffeinelabs.cassettecat.ui.screens.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.caffeinelabs.cassettecat.data.device.DesktopLibraryTrack
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.device.DiscoveredDesktop
import `in`.caffeinelabs.cassettecat.data.device.PartyGuest
import `in`.caffeinelabs.cassettecat.data.device.PartyGuestState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

class PartyViewModel(app: Application) : AndroidViewModel(app) {
    private val desktop = DesktopRemoteRepository.getInstance(app)
    val state: StateFlow<PartyGuestState> = PartyGuest.state
    val found: StateFlow<List<DiscoveredDesktop>> = desktop.found

    // Snapshot state rather than a flow, so the search field updates in the same frame as the key press.
    var query by mutableStateOf("")
    private val _results = MutableStateFlow<List<DesktopLibraryTrack>?>(null)
    /** The last search's songs, kept while the next one waits, so the list doesn't flick to Up Next as each letter is typed. */
    val results: StateFlow<List<DesktopLibraryTrack>?> = _results.asStateFlow()
    private val failed = MutableStateFlow(false)
    private val retries = MutableStateFlow(0)

    init {
        viewModelScope.launch {
            // Restarts on every keystroke, so only the search typed last is sent.
            snapshotFlow { query }.combine(retries) { typed, _ -> typed }.collectLatest { typed ->
                failed.value = false
                if (typed.isBlank()) {
                    _results.value = null
                    return@collectLatest
                }
                delay(PARTY_SEARCH_DELAY_MS)
                val songs = PartyGuest.search(typed)
                _results.value = songs
                failed.value = songs == null
            }
        }
        // A failed search runs again once the computer answers, even if its notice came and went between looks.
        viewModelScope.launch {
            state.map { it.code != null && it.notice == null }
                .combine(failed) { answering, failed -> answering && failed }
                .distinctUntilChanged()
                .collect { if (it) retries.value++ }
        }
        // Another party starts with an empty search.
        viewModelScope.launch { state.map { it.code }.distinctUntilChanged().drop(1).collect { query = "" } }
    }

    fun join(computer: DiscoveredDesktop) = PartyGuest.join(computer)

    fun add(track: DesktopLibraryTrack) = PartyGuest.add(track)

    fun leave() = PartyGuest.leave()

    /** Keeps the party view current until cancelled. */
    suspend fun follow() = PartyGuest.follow()

    /** Looks for computers until cancelled, so one started after the picker opened still shows up. */
    suspend fun keepDiscovering() {
        while (true) {
            desktop.refind()
            delay(PARTY_DISCOVER_INTERVAL_MS)
        }
    }
}

private const val PARTY_SEARCH_DELAY_MS = 300L
private const val PARTY_DISCOVER_INTERVAL_MS = 5_000L
