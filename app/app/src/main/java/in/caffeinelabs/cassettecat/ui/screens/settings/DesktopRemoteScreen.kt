package `in`.caffeinelabs.cassettecat.ui.screens.settings

import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.ui.components.PillStyle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.device.ApprovalResult
import `in`.caffeinelabs.cassettecat.data.device.DesktopRemoteRepository
import `in`.caffeinelabs.cassettecat.data.device.DiscoveredDesktop
import `in`.caffeinelabs.cassettecat.data.device.PairingResult
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.ui.components.EmptyState
import `in`.caffeinelabs.cassettecat.ui.components.PageHeader
import `in`.caffeinelabs.cassettecat.ui.components.rememberLocalNetworkAccess
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.FullOpenBottomSheet
import `in`.caffeinelabs.cassettecat.ui.theme.SpaceGroteskFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun DesktopRemoteScreen(
    desktop: DesktopRemoteRepository,
    onBack: () -> Unit,
    onBrowseComputer: () -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp
) {
    val state by desktop.state.collectAsStateWithLifecycle()
    val title = stringResource(AppR.string.desktop_remote_title)

    when {
        !state.loaded -> Unit
        state.offlineBlackout -> Column(modifier.fillMaxSize()) {
            RemoteScreenHeader(title, onBack)
            EmptyState(
                iconRes = R.drawable.lucide_ic_monitor,
                title = title,
                message = stringResource(AppR.string.desktop_remote_offline),
                modifier = Modifier.weight(1f)
            )
        }
        state.address != null -> Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            RemoteScreenHeader(title, onBack)
            SettingsSection {
                ActionRow(
                    title = state.name ?: stringResource(AppR.string.desktop_remote_your_computer),
                    subtitle = stringResource(
                        when {
                            state.controlling -> AppR.string.desktop_remote_controlling
                            state.disconnected -> AppR.string.desktop_remote_disconnected
                            else -> AppR.string.desktop_remote_paired
                        }
                    ),
                    iconRes = R.drawable.lucide_ic_monitor,
                    iconTint = if (state.controlling) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                    onClick = { desktop.setControlling(!state.controlling) }
                )
                SettingsDivider()
                ActionRow(
                    title = stringResource(AppR.string.library_browse_computer),
                    subtitle = stringResource(
                        if (state.controlling) AppR.string.computer_library_plays_on_computer else AppR.string.computer_library_plays_here
                    ),
                    iconRes = R.drawable.lucide_ic_library,
                    onClick = onBrowseComputer
                )
            }
            Spacer(Modifier.height(20.dp))
            var confirmingForget by remember { mutableStateOf(false) }
            if (confirmingForget) {
                AppDialog(
                    title = stringResource(AppR.string.desktop_remote_forget_title),
                    message = stringResource(AppR.string.desktop_remote_forget_message),
                    onDismiss = { confirmingForget = false },
                    dismissLabel = stringResource(AppR.string.action_cancel),
                    confirmLabel = stringResource(AppR.string.desktop_remote_forget_confirm),
                    confirmStyle = PillStyle.DESTRUCTIVE,
                    onConfirm = {
                        confirmingForget = false
                        desktop.forget()
                    }
                )
            }
            SettingsSection {
                if (!state.disconnected) {
                    ActionRow(
                        title = stringResource(AppR.string.desktop_remote_disconnect),
                        subtitle = stringResource(AppR.string.desktop_remote_disconnect_description),
                        iconRes = R.drawable.lucide_ic_unplug,
                        onClick = desktop::disconnect
                    )
                    SettingsDivider()
                }
                ActionRow(
                    title = stringResource(AppR.string.desktop_remote_forget),
                    subtitle = stringResource(AppR.string.desktop_remote_forget_description),
                    iconRes = R.drawable.lucide_ic_x,
                    onClick = { confirmingForget = true }
                )
            }
            Spacer(Modifier.height(listBottomPadding))
        }
        else -> DesktopPairingForm(title, onBack, desktop, state.name, modifier, listBottomPadding)
    }
}

@Composable
private fun RemoteScreenHeader(title: String, onBack: () -> Unit) {
    PageHeader(title, onBack)
}

@Composable
private fun DesktopPairingForm(
    title: String,
    onBack: () -> Unit,
    desktop: DesktopRemoteRepository,
    previousName: String?,
    modifier: Modifier,
    listBottomPadding: Dp
) {
    val found by desktop.found.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<DiscoveredDesktop?>(null) }
    var input by rememberSaveable { mutableStateOf("") }
    var result by rememberSaveable { mutableStateOf<PairingResult?>(null) }
    var connecting by remember { mutableStateOf(false) }
    var waitingForAllow by remember { mutableStateOf(false) }
    var approval by remember { mutableStateOf<ApprovalResult?>(null) }
    var approvalJob by remember { mutableStateOf<Job?>(null) }
    var approvalNumber by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val localNetwork = rememberLocalNetworkAccess()
    LaunchedEffect(Unit) {
        localNetwork.ask()
        desktop.discover()
    }
    LaunchedEffect(found) {
        if (selected == null) selected = found.firstOrNull { it.name == previousName }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        RemoteScreenHeader(title, onBack)
        SettingsSection(title = stringResource(AppR.string.desktop_remote_found)) {
            found.forEach { computer ->
                ActionRow(
                    title = computer.name,
                    subtitle = computer.host,
                    iconRes = R.drawable.lucide_ic_monitor,
                    iconTint = if (computer == selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                    onClick = {
                        selected = computer
                        input = ""
                        result = null
                        approval = null
                        approvalJob?.cancel()
                        approvalJob = scope.launch {
                            waitingForAllow = true
                            approval = try {
                                approvalNumber = null
                                desktop.pairWithApproval(computer) { approvalNumber = it }
                            } finally {
                                if (approvalJob === coroutineContext[Job]) waitingForAllow = false
                            }
                        }
                    }
                )
                SettingsDivider()
            }
            ActionRow(
                title = stringResource(AppR.string.desktop_remote_search_again),
                subtitle = stringResource(AppR.string.desktop_remote_search_hint),
                iconRes = R.drawable.lucide_ic_refresh_cw,
                onClick = {
                    scope.launch {
                        localNetwork.ask(orSettings = true)
                        desktop.discover()
                    }
                }
            )
        }
        Spacer(Modifier.height(20.dp))
        SettingsSection {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val target = selected
                Text(
                    when {
                        target != null && waitingForAllow -> approvalPrompt(target.name, approvalNumber)
                        target != null && approval == ApprovalResult.NOT_ALLOWED ->
                            stringResource(AppR.string.desktop_remote_not_allowed, target.name)
                        target != null && approval == ApprovalResult.UNREACHABLE -> stringResource(AppR.string.desktop_remote_unreachable)
                        target != null && approval == ApprovalResult.NOT_SAVED -> stringResource(AppR.string.desktop_remote_not_saved)
                        target != null && target.name == previousName ->
                            stringResource(AppR.string.desktop_remote_code_changed, target.name)
                        target != null -> stringResource(AppR.string.desktop_remote_code_hint, target.name)
                        else -> stringResource(AppR.string.desktop_remote_pair_hint)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        result = null
                    },
                    label = {
                        Text(stringResource(if (target != null) AppR.string.desktop_remote_code else AppR.string.desktop_remote_address))
                    },
                    placeholder = { Text(if (target != null) "ABC234-B2JT" else "192.168.1.20:47800#ABC234-B2JT", maxLines = 1) },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(if (target != null) R.drawable.lucide_ic_key_round else R.drawable.lucide_ic_monitor),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    isError = pairingError(result) != null,
                    supportingText = pairingError(result)?.let { message -> { Text(stringResource(message)) } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = if (target != null) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
                        keyboardType = if (target != null) KeyboardType.Ascii else KeyboardType.Uri,
                        imeAction = ImeAction.Done
                    ),
                    shape = RoundedCornerShape(12.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                fun connect(unchecked: Boolean) {
                    connecting = true
                    scope.launch {
                        localNetwork.ask(orSettings = true)
                        val outcome = if (target != null) desktop.pair(target, input, unchecked) else desktop.pair(input, unchecked)
                        result = outcome.takeUnless { it == PairingResult.PAIRED }
                        connecting = false
                    }
                }
                if (result == PairingResult.UNCHECKED) {
                    AppDialog(
                        title = stringResource(AppR.string.desktop_remote_unchecked_title),
                        message = stringResource(AppR.string.desktop_remote_unchecked_message),
                        onDismiss = { result = null },
                        dismissLabel = stringResource(AppR.string.action_cancel),
                        confirmLabel = stringResource(AppR.string.desktop_remote_unchecked_confirm),
                        onConfirm = {
                            result = null
                            connect(unchecked = true)
                        }
                    )
                }
                Button(
                    onClick = hapticClick { connect(unchecked = false) },
                    enabled = input.isNotBlank() && !connecting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(AppR.string.action_connect))
                }
            }
        }
        Spacer(Modifier.height(listBottomPadding))
    }
}

private fun pairingError(result: PairingResult?): Int? = when (result) {
    PairingResult.INVALID_ADDRESS -> AppR.string.desktop_remote_address_invalid
    PairingResult.WRONG_CODE -> AppR.string.desktop_remote_wrong_code
    PairingResult.UNREACHABLE -> AppR.string.desktop_remote_unreachable
    PairingResult.OTHER_COMPUTER -> AppR.string.desktop_remote_other_computer
    PairingResult.NOT_SAVED -> AppR.string.desktop_remote_not_saved
    PairingResult.PAIRED, PairingResult.UNCHECKED, null -> null
}

/** [number] is null until answered, empty when too old to show. */
@Composable
private fun approvalPrompt(computer: String, number: String?): String = when (number) {
    null -> stringResource(AppR.string.desktop_remote_waiting)
    "" -> stringResource(AppR.string.desktop_remote_waiting_without_number, computer)
    else -> stringResource(AppR.string.desktop_remote_waiting_with_number, computer, number)
}

@Composable
fun DeviceConnectSheet(
    desktop: DesktopRemoteRepository,
    phoneSong: Song?,
    onSelectPhone: () -> Unit,
    onSelectDesktop: () -> Unit,
    onSetUpDesktop: () -> Unit,
    onDismiss: () -> Unit
) {
    val state by desktop.state.collectAsStateWithLifecycle()
    val status by desktop.status.collectAsStateWithLifecycle()
    val nearby by desktop.found.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf<DiscoveredDesktop?>(null) }
    var approvalNumber by remember { mutableStateOf<String?>(null) }
    var notAllowed by remember { mutableStateOf<DiscoveredDesktop?>(null) }
    var unreachable by remember { mutableStateOf<DiscoveredDesktop?>(null) }
    DisposableEffect(desktop) {
        desktop.startPolling()
        onDispose { desktop.stopPolling() }
    }
    val localNetwork = rememberLocalNetworkAccess()
    LaunchedEffect(Unit) {
        localNetwork.ask()
        desktop.discover()
    }
    var joiningParty by remember { mutableStateOf(false) }
    if (joiningParty) {
        PartySheet(onDismiss)
        return
    }
    val notPlaying = stringResource(AppR.string.widget_not_playing)
    val selectedTint = MaterialTheme.colorScheme.tertiary
    val idleTint = MaterialTheme.colorScheme.secondary

    FullOpenBottomSheet(onDismiss = onDismiss) {
        Text(
            stringResource(AppR.string.desktop_remote_connect_title),
            style = MaterialTheme.typography.titleLarge,
            fontFamily = SpaceGroteskFontFamily,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )
        SettingsSection {
            ActionRow(
                title = stringResource(AppR.string.desktop_remote_this_phone),
                subtitle = phoneSong?.let { "${it.title} · ${it.artist}" } ?: notPlaying,
                iconRes = R.drawable.lucide_ic_smartphone,
                iconTint = if (state.controlling) idleTint else selectedTint,
                onClick = onSelectPhone
            )
            SettingsDivider()
            if (state.address != null) {
                ActionRow(
                    title = state.name ?: stringResource(AppR.string.desktop_remote_your_computer),
                    subtitle = if (state.disconnected) stringResource(AppR.string.desktop_remote_tap_to_connect)
                    else status?.takeIf { it.trackTitle.isNotEmpty() }?.let { "${it.trackTitle} · ${it.trackArtist}" } ?: notPlaying,
                    iconRes = R.drawable.lucide_ic_monitor,
                    iconTint = if (state.controlling) selectedTint else idleTint,
                    onClick = onSelectDesktop
                )
                if (!state.disconnected) {
                    SettingsDivider()
                    ActionRow(
                        title = stringResource(AppR.string.desktop_remote_disconnect),
                        subtitle = stringResource(AppR.string.desktop_remote_disconnect_description),
                        iconRes = R.drawable.lucide_ic_unplug,
                        onClick = {
                            desktop.disconnect()
                            onDismiss()
                        }
                    )
                }
            } else {
                nearby.forEach { computer ->
                    ActionRow(
                        title = computer.name,
                        subtitle = when (computer) {
                            asking -> approvalPrompt(computer.name, approvalNumber)
                            notAllowed -> stringResource(AppR.string.desktop_remote_not_allowed_short)
                            unreachable -> stringResource(AppR.string.desktop_remote_unreachable)
                            else -> stringResource(AppR.string.desktop_remote_tap_to_connect)
                        },
                        iconRes = R.drawable.lucide_ic_monitor,
                        iconTint = if (computer == asking) selectedTint else idleTint,
                        onClick = {
                            if (asking != null) return@ActionRow
                            asking = computer
                            approvalNumber = null
                            notAllowed = null
                            unreachable = null
                            scope.launch {
                                val result = try {
                                    desktop.pairWithApproval(computer) { approvalNumber = it }
                                } finally {
                                    asking = null
                                }
                                if (result == ApprovalResult.NOT_ALLOWED) notAllowed = computer
                                if (result == ApprovalResult.UNREACHABLE) unreachable = computer
                                if (result == ApprovalResult.UNSUPPORTED) onSetUpDesktop()
                            }
                        }
                    )
                    SettingsDivider()
                }
                ActionRow(
                    title = stringResource(AppR.string.desktop_remote_set_up),
                    subtitle = stringResource(AppR.string.desktop_remote_description),
                    iconRes = R.drawable.lucide_ic_monitor,
                    onClick = onSetUpDesktop
                )
            }
            SettingsDivider()
            ActionRow(
                title = stringResource(AppR.string.party_join),
                subtitle = stringResource(AppR.string.party_join_description),
                iconRes = R.drawable.lucide_ic_users,
                onClick = { joiningParty = true }
            )
        }
        Spacer(Modifier.height(28.dp))
    }
}
