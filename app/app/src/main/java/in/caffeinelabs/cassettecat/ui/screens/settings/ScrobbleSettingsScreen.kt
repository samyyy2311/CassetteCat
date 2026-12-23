package `in`.caffeinelabs.cassettecat.ui.screens.settings

import `in`.caffeinelabs.cassettecat.ui.components.PillStyle
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import `in`.caffeinelabs.cassettecat.ui.components.PasswordVisibilityToggle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.scrobble.ListenBrainzClient
import `in`.caffeinelabs.cassettecat.data.scrobble.AudioscrobblerClient
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleAccount
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleAccountConfig
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleSettings
import `in`.caffeinelabs.cassettecat.data.scrobble.ScrobbleSettingsRepository
import `in`.caffeinelabs.cassettecat.ui.components.PageHeader
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import `in`.caffeinelabs.cassettecat.ui.util.hapticToggle
import `in`.caffeinelabs.cassettecat.ui.util.openLink
import java.io.IOException
import kotlinx.coroutines.launch

@Composable
fun ScrobbleSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { ScrobbleSettingsRepository(context) }
    val settings by repository.settings.collectAsStateWithLifecycle(initialValue = ScrobbleSettings())

    var showListenBrainzDialog by remember { mutableStateOf(false) }
    var signingInTo by remember { mutableStateOf<ScrobbleAccount?>(null) }

    val openUrl: (String) -> Unit = { url ->
        openLink(context, url)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        PageHeader(stringResource(AppR.string.scrobbling_title), onBack)

        Column(modifier = Modifier.padding(horizontal = 24.dp)) {
            Text(
                stringResource(AppR.string.scrobbling_services_label),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                color = MaterialTheme.colorScheme.tertiary
            )
            Text(
                stringResource(AppR.string.scrobbling_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        Spacer(Modifier.height(24.dp))

        SettingsSection(title = stringResource(AppR.string.scrobbling_listenbrainz_section)) {
            val isConnected = settings.listenBrainz.userToken.isNotBlank()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(AppR.drawable.ic_logo_listenbrainz),
                    contentDescription = null,
                    tint = androidx.compose.ui.graphics.Color.Unspecified,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(AppR.string.scrobbling_listenbrainz_name), style = MaterialTheme.typography.bodyLarge)
                    val problem = settings.listenBrainz.problem.takeIf { isConnected && it.isNotBlank() }
                    Text(
                        if (problem != null) {
                            problem
                        } else if (isConnected) {
                            if (settings.listenBrainz.userName.isNotBlank()) {
                                stringResource(AppR.string.scrobbling_connected_as, settings.listenBrainz.userName)
                            } else {
                                stringResource(AppR.string.scrobbling_connected)
                            }
                        } else {
                            stringResource(AppR.string.scrobbling_not_connected)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (problem != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                if (isConnected) {
                    Switch(
                        checked = settings.listenBrainz.enabled,
                        onCheckedChange = hapticToggle { enabled -> scope.launch { repository.setListenBrainzEnabled(enabled) } },
                        colors = appSwitchColors()
                    )
                }
            }

            SettingsDivider()

            if (isConnected) {
                DisconnectButton(
                    label = stringResource(AppR.string.scrobbling_disconnect_listenbrainz),
                    name = stringResource(AppR.string.scrobbling_listenbrainz_name),
                    onDisconnect = { scope.launch { repository.disconnectListenBrainz() } }
                )
            } else {
                NavigationRow(
                    title = stringResource(AppR.string.scrobbling_connect_account),
                    subtitle = stringResource(AppR.string.scrobbling_listenbrainz_connect_description),
                    iconRes = R.drawable.lucide_ic_link,
                    onClick = { showListenBrainzDialog = true }
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        ScrobbleAccount.entries.filter { it.client != null }.forEach { account ->
            val config = settings.account(account)
            ScrobbleAccountSection(
                account = account,
                config = config,
                onEnabledChange = { enabled -> scope.launch { repository.setAccountEnabled(account, enabled) } },
                onDisconnect = { scope.launch { repository.disconnectAccount(account) } },
                onConnect = { signingInTo = account }
            )
            if (account == ScrobbleAccount.LAST_FM) {
                Text(
                    stringResource(AppR.string.scrobbling_lastfm_no_likes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
            }
            Spacer(Modifier.height(24.dp))
        }
        // Builds without the Last.fm API key, like F-Droid's, leave it out.
        if (AudioscrobblerClient.lastFm == null) {
            Text(
                stringResource(AppR.string.scrobbling_lastfm_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Spacer(Modifier.height(24.dp))
        }

        Spacer(Modifier.height(listBottomPadding))
    }

    if (showListenBrainzDialog) {
        ListenBrainzConnectDialog(
            onDismiss = { showListenBrainzDialog = false },
            onConnect = { token, userName ->
                scope.launch {
                    repository.saveListenBrainz(token, userName, enabled = true)
                    showListenBrainzDialog = false
                }
            },
            onGetTokenClick = { openUrl("https://listenbrainz.org/profile/") }
        )
    }

    signingInTo?.let { account ->
        ScrobbleAccountDialog(
            account = account,
            onDismiss = { signingInTo = null },
            onConnect = { username, sessionKey ->
                scope.launch {
                    repository.saveAccount(account, username, sessionKey)
                    signingInTo = null
                }
            }
        )
    }
}

@Composable
internal fun ListenBrainzConnectDialog(
    onDismiss: () -> Unit,
    onConnect: (token: String, userName: String) -> Unit,
    onGetTokenClick: () -> Unit
) {
    var token by remember { mutableStateOf("") }
    var isValidating by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val client = remember { ListenBrainzClient() }
    val invalidTokenMessage = stringResource(AppR.string.scrobbling_token_invalid)
    val unreachableMessage = stringResource(AppR.string.scrobbling_unreachable)

    AppDialog(
        title = stringResource(AppR.string.scrobbling_listenbrainz_dialog_title),
        message = stringResource(AppR.string.scrobbling_listenbrainz_dialog_description),
        onDismiss = onDismiss,
        dismissLabel = stringResource(AppR.string.action_cancel),
        confirmLabel = stringResource(AppR.string.action_connect),
        confirmEnabled = token.isNotBlank(),
        confirmLoading = isValidating,
        onConfirm = {
            isValidating = true
            errorMessage = null
            scope.launch {
                try {
                    val userName = client.validateToken(token.trim())
                    if (userName != null) onConnect(token.trim(), userName) else errorMessage = invalidTokenMessage
                } catch (e: IOException) {
                    errorMessage = unreachableMessage
                }
                isValidating = false
            }
        }
    ) {
        OutlinedTextField(
            value = token,
            onValueChange = { token = it; errorMessage = null },
            label = { Text(stringResource(AppR.string.scrobbling_user_token)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (errorMessage != null) {
            Spacer(Modifier.height(6.dp))
            Text(errorMessage.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onGetTokenClick) {
            Text(stringResource(AppR.string.scrobbling_get_listenbrainz_token), color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

internal class ScrobbleAccountText(
    val name: Int,
    val section: Int,
    val icon: Int,
    val connectDescription: Int,
    val disconnect: Int,
    val dialogTitle: Int,
    val dialogDescription: Int
)

internal val ScrobbleAccount.text: ScrobbleAccountText
    get() = when (this) {
        ScrobbleAccount.LIBRE_FM -> ScrobbleAccountText(
            AppR.string.scrobbling_librefm_name, AppR.string.scrobbling_librefm_section, AppR.drawable.ic_logo_librefm,
            AppR.string.scrobbling_librefm_connect_description, AppR.string.scrobbling_disconnect_librefm,
            AppR.string.scrobbling_librefm_dialog_title, AppR.string.scrobbling_librefm_dialog_description
        )
        ScrobbleAccount.LAST_FM -> ScrobbleAccountText(
            AppR.string.scrobbling_lastfm_name, AppR.string.scrobbling_lastfm_section, AppR.drawable.ic_logo_lastfm,
            AppR.string.scrobbling_lastfm_connect_description, AppR.string.scrobbling_disconnect_lastfm,
            AppR.string.scrobbling_lastfm_dialog_title, AppR.string.scrobbling_lastfm_dialog_description
        )
    }

@Composable
private fun DisconnectButton(label: String, name: String, onDisconnect: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    TextButton(
        onClick = hapticClick { confirming = true },
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
    ) {
        Text(label, color = MaterialTheme.colorScheme.error)
    }
    if (confirming) {
        AppDialog(
            title = stringResource(AppR.string.server_disconnect_title, name),
            message = stringResource(AppR.string.scrobbling_disconnect_message),
            onDismiss = { confirming = false },
            dismissLabel = stringResource(AppR.string.action_cancel),
            confirmLabel = stringResource(AppR.string.action_disconnect),
            confirmStyle = PillStyle.DESTRUCTIVE,
            onConfirm = {
                confirming = false
                onDisconnect()
            }
        )
    }
}

@Composable
private fun ScrobbleAccountSection(
    account: ScrobbleAccount,
    config: ScrobbleAccountConfig,
    onEnabledChange: (Boolean) -> Unit,
    onDisconnect: () -> Unit,
    onConnect: () -> Unit
) {
    val text = account.text
    SettingsSection(title = stringResource(text.section)) {
        val isConnected = config.sessionKey.isNotBlank()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(text.icon),
                contentDescription = null,
                tint = androidx.compose.ui.graphics.Color.Unspecified,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(text.name), style = MaterialTheme.typography.bodyLarge)
                Text(
                    when {
                        !isConnected -> stringResource(AppR.string.scrobbling_not_connected)
                        config.needsSignIn -> stringResource(AppR.string.scrobbling_sign_in_again)
                        else -> stringResource(AppR.string.scrobbling_connected_as, config.username)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isConnected && config.needsSignIn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isConnected) {
                Switch(
                    checked = config.enabled,
                    onCheckedChange = hapticToggle(onEnabledChange),
                    colors = appSwitchColors()
                )
            }
        }

        SettingsDivider()

        if (isConnected) {
            if (config.needsSignIn) {
                TextButton(onClick = hapticClick(onConnect), modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text(stringResource(AppR.string.scrobbling_sign_in_again_action), color = MaterialTheme.colorScheme.tertiary)
                }
            }
            DisconnectButton(stringResource(text.disconnect), stringResource(text.name), onDisconnect)
        } else {
            NavigationRow(
                title = stringResource(AppR.string.scrobbling_connect_account),
                subtitle = stringResource(text.connectDescription),
                iconRes = R.drawable.lucide_ic_link,
                onClick = onConnect
            )
        }
    }
}

@Composable
internal fun ScrobbleAccountDialog(
    account: ScrobbleAccount,
    onDismiss: () -> Unit,
    onConnect: (username: String, sessionKey: String) -> Unit
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isAuthenticating by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val autofill = LocalAutofillManager.current
    val authFailedMessage = stringResource(AppR.string.scrobbling_auth_failed)
    val unreachableMessage = stringResource(AppR.string.scrobbling_unreachable)

    AppDialog(
        title = stringResource(account.text.dialogTitle),
        message = stringResource(account.text.dialogDescription),
        onDismiss = onDismiss,
        dismissLabel = stringResource(AppR.string.action_cancel),
        confirmLabel = stringResource(AppR.string.scrobbling_log_in),
        confirmEnabled = username.isNotBlank() && password.isNotBlank(),
        confirmLoading = isAuthenticating,
        onConfirm = {
            isAuthenticating = true
            errorMessage = null
            scope.launch {
                try {
                    val sessionKey = account.client?.authenticate(username.trim(), password)
                    if (sessionKey != null) {
                        autofill?.commit()
                        onConnect(username.trim(), sessionKey)
                    } else {
                        errorMessage = authFailedMessage
                    }
                } catch (e: IOException) {
                    errorMessage = unreachableMessage
                }
                isAuthenticating = false
            }
        }
    ) {
        OutlinedTextField(
            value = username,
            onValueChange = { username = it; errorMessage = null },
            label = { Text(stringResource(AppR.string.scrobbling_username)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Username }
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; errorMessage = null },
            label = { Text(stringResource(AppR.string.scrobbling_password)) },
            singleLine = true,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { PasswordVisibilityToggle(passwordVisible) { passwordVisible = !passwordVisible } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password }
        )
        if (errorMessage != null) {
            Spacer(Modifier.height(6.dp))
            Text(errorMessage.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}
