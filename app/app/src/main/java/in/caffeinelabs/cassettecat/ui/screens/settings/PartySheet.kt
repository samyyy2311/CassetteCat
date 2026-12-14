package `in`.caffeinelabs.cassettecat.ui.screens.settings

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.device.DesktopLibraryTrack
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.device.PartyGuest
import `in`.caffeinelabs.cassettecat.data.device.PartyGuestState
import `in`.caffeinelabs.cassettecat.data.device.PartyNotice
import `in`.caffeinelabs.cassettecat.data.device.deviceName
import `in`.caffeinelabs.cassettecat.data.library.MusicSource
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.screens.library.SongListRowContent
import `in`.caffeinelabs.cassettecat.ui.screens.library.SongRow
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.FullOpenBottomSheet
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.SongActionRow
import `in`.caffeinelabs.cassettecat.ui.screens.search.SearchSectionHeader
import `in`.caffeinelabs.cassettecat.ui.theme.SpaceGroteskFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import kotlinx.coroutines.delay

private const val PARTY_SEARCH_DELAY_MS = 300L

@Composable
fun PartySheet(desktop: DesktopRemoteRepository, onDismiss: () -> Unit) {
    val state by PartyGuest.state.collectAsStateWithLifecycle()
    FullOpenBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Text(
                state.desktop?.name?.takeIf { state.code != null } ?: stringResource(AppR.string.party_join),
                style = MaterialTheme.typography.titleLarge,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
            when {
                state.code != null -> JoinedParty(state)
                state.waiting -> PartyText(stringResource(AppR.string.party_waiting, state.desktop?.name.orEmpty()))
                else -> PickComputer(desktop, state)
            }
        }
    }
}

@Composable
private fun PickComputer(desktop: DesktopRemoteRepository, state: PartyGuestState) {
    val found by desktop.found.collectAsStateWithLifecycle()
    LaunchedEffect(desktop) { desktop.discover() }
    PartyText(stringResource(AppR.string.party_pick_computer))
    state.notice?.let { PartyNoticeText(it, state.desktop?.name.orEmpty()) }
    if (found.isEmpty()) PartyText(stringResource(AppR.string.party_looking))
    Spacer(Modifier.height(8.dp))
    found.forEach { computer ->
        SongActionRow(
            iconRes = R.drawable.lucide_ic_monitor,
            label = computer.name,
            subtitle = stringResource(AppR.string.party_ask_to_join),
            onClick = { PartyGuest.join(computer) }
        )
    }
}

@Composable
private fun JoinedParty(state: PartyGuestState) {
    LaunchedEffect(Unit) { PartyGuest.follow() }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<DesktopLibraryTrack>?>(null) }
    // Restarts on every keystroke, so only the search typed last is sent.
    LaunchedEffect(query) {
        // The last search's songs go at once, so none can be added for a search no longer typed.
        results = null
        if (query.isBlank()) return@LaunchedEffect
        delay(PARTY_SEARCH_DELAY_MS)
        results = PartyGuest.search(query)
    }
    val view = state.view
    val me = deviceName.trim()

    if (view != null && view.title.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        SearchSectionHeader(stringResource(AppR.string.pairing_now_playing_title))
        Spacer(Modifier.height(8.dp))
        SongRow(song = partySong("now", view.title, view.artist), onClick = {})
    }
    Spacer(Modifier.height(16.dp))
    PartySearchField(query) { query = it }
    if (view != null) PartyText(stringResource(AppR.string.party_waiting_count, view.waiting, view.limit))
    state.notice?.let { PartyNoticeText(it, state.desktop?.name.orEmpty(), view?.limit ?: 0) }
    Spacer(Modifier.height(12.dp))

    val found = results
    if (found != null) {
        SearchSectionHeader(stringResource(AppR.string.search_section_songs))
        Spacer(Modifier.height(8.dp))
        if (found.isEmpty()) PartyText(stringResource(AppR.string.computer_library_no_match))
        found.forEach { track ->
            val added = track.id in state.added
            val add = { if (!added) PartyGuest.add(track) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .tapScale(add)
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SongListRowContent(song = partySong(track.id, track.title, track.artist, durationMs = track.durationMs))
                PressDepthIconButton(
                    iconRes = if (added) R.drawable.lucide_ic_check else R.drawable.lucide_ic_plus,
                    contentDescription = stringResource(if (added) AppR.string.party_added else AppR.string.party_add, track.title),
                    onClick = add,
                    tint = if (added) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    enabled = !added
                )
            }
        }
    } else if (view != null) {
        SearchSectionHeader(stringResource(AppR.string.now_playing_up_next))
        Spacer(Modifier.height(8.dp))
        if (view.upNext.isEmpty()) PartyText(stringResource(AppR.string.party_up_next_empty))
        view.upNext.forEachIndexed { index, song ->
            val addedBy = when {
                song.guest.isEmpty() -> ""
                song.guest.trim() == me -> stringResource(AppR.string.stats_you)
                else -> stringResource(AppR.string.party_added_by, song.guest)
            }
            SongRow(song = partySong("next$index", song.title, song.artist, addedBy), onClick = {})
        }
    }
    Spacer(Modifier.height(12.dp))
    SongActionRow(
        iconRes = R.drawable.lucide_ic_x,
        label = stringResource(AppR.string.party_leave),
        subtitle = stringResource(AppR.string.party_leave_description),
        onClick = PartyGuest::leave
    )
}

// Who added a song is shown where the library row shows a song's album. The computer's covers aren't open to guests.
private fun partySong(id: String, title: String, artist: String, addedBy: String = "", durationMs: Long = 0) = Song(
    id = "party:$id",
    title = title,
    artist = artist,
    album = addedBy,
    albumId = "",
    durationMs = durationMs,
    contentUri = Uri.EMPTY,
    source = MusicSource.Computer
)

@Composable
private fun PartySearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = {
            Text(
                stringResource(AppR.string.computer_library_search),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_search),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_x,
                    contentDescription = stringResource(AppR.string.action_clear),
                    onClick = { onQueryChange("") }
                )
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
    )
}

@Composable
private fun PartyText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
    )
}

@Composable
private fun PartyNoticeText(notice: PartyNotice, computer: String, limit: Int = 0) {
    val text = when (notice) {
        PartyNotice.NOT_LET_IN -> stringResource(AppR.string.party_not_let_in, computer)
        PartyNotice.PARTY_OFF -> stringResource(AppR.string.party_off, computer)
        PartyNotice.BUSY -> stringResource(AppR.string.party_busy, computer)
        PartyNotice.UNREACHABLE -> stringResource(AppR.string.party_unreachable, computer)
        PartyNotice.ENDED -> stringResource(AppR.string.party_ended)
        PartyNotice.QUEUED -> stringResource(AppR.string.party_already_queued)
        PartyNotice.LIMIT -> pluralStringResource(AppR.plurals.party_limit, limit, limit)
        PartyNotice.GONE -> stringResource(AppR.string.party_song_gone)
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
    )
}
