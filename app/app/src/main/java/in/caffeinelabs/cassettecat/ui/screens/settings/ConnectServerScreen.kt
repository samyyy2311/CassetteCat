package `in`.caffeinelabs.cassettecat.ui.screens.settings

import androidx.annotation.DrawableRes
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.ui.components.PasswordVisibilityToggle
import `in`.caffeinelabs.cassettecat.ui.components.rememberLocalNetworkAccess
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.completeServerUrl
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun ConnectServerScreen(
    protocol: StreamingProtocol,
    onDone: () -> Unit,
    onCancel: () -> Unit = onDone,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp,
    viewModel: ConnectServerViewModel = viewModel()
) {
    val state by viewModel.connectionState.collectAsStateWithLifecycle()
    val quickConnectState by viewModel.quickConnectState.collectAsStateWithLifecycle()
    val savedConfig by viewModel.savedConfig(protocol).collectAsStateWithLifecycle(initialValue = StreamingServerConfig())

    var serverUrl by rememberSaveable { mutableStateOf("") }
    var awayUrl by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var showHttpWarning by rememberSaveable { mutableStateOf(false) }
    var pendingQuickConnect by rememberSaveable { mutableStateOf(false) }
    var signedInWithPassword by rememberSaveable { mutableStateOf(false) }
    var useAppKey by rememberSaveable { mutableStateOf(false) }
    var appKey by rememberSaveable { mutableStateOf("") }

    fun normalizedServerUrl(): String = completeServerUrl(serverUrl)
    fun normalizedAwayUrl(): String = if (awayUrl.isBlank()) "" else completeServerUrl(awayUrl)
    fun usesHttp(): Boolean =
        listOf(normalizedServerUrl(), normalizedAwayUrl()).any { it.toUri().scheme.equals("http", ignoreCase = true) }
    val localNetwork = rememberLocalNetworkAccess()
    val scope = rememberCoroutineScope()
    var connecting by remember { mutableStateOf<Job?>(null) }
    // Connects with the addresses as they were, as they can be edited while Android asks. Only the latest try counts.
    fun withLocalNetwork(connect: (server: String, away: String) -> Unit) {
        val server = normalizedServerUrl()
        val away = normalizedAwayUrl()
        connecting?.cancel()
        connecting = scope.launch {
            localNetwork.askFor(listOf(server, away), orSettings = true)
            connect(server, away)
        }
    }
    fun signIn() {
        val withAppKey = useAppKey
        val key = appKey.trim()
        val user = username.trim()
        val secret = password
        withLocalNetwork { server, away ->
            signedInWithPassword = !withAppKey
            if (withAppKey) viewModel.connectWithAppKey(server, away, key)
            else viewModel.connect(protocol, server, away, user, secret)
        }
    }

    val autofill = LocalAutofillManager.current
    // Lets the password manager offer to save. Quick Connect has no password.
    LaunchedEffect(state) {
        if (state is ConnectionState.Connected && signedInWithPassword) autofill?.commit()
    }

    LaunchedEffect(savedConfig) {
        if (serverUrl.isBlank() && savedConfig.serverUrl.isNotBlank()) {
            serverUrl = savedConfig.serverUrl
        }
        if (awayUrl.isBlank() && savedConfig.awayUrl.isNotBlank()) {
            awayUrl = savedConfig.awayUrl
        }
        if (username.isBlank() && savedConfig.username.isNotBlank()) {
            username = savedConfig.username
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp)
            .padding(bottom = listBottomPadding)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(
                        if (protocol == StreamingProtocol.SUBSONIC) AppR.drawable.ic_logo_subsonic
                        else AppR.drawable.ic_logo_jellyfin
                    ),
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(stringResource(protocolTitleRes(protocol)), style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(protocolSubtitleRes(protocol)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        when (val current = state) {
            is ConnectionState.Connected -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .padding(24.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_circle_check_big),
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        stringResource(AppR.string.server_connected_as, current.displayName),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(AppR.string.server_connected_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = hapticClick(onDone), modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(AppR.string.action_done))
                    }
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ServerTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = stringResource(AppR.string.server_url),
                        placeholder = "https://music.example.com",
                        icon = R.drawable.lucide_ic_globe
                    )

                    ServerTextField(
                        value = awayUrl,
                        onValueChange = { awayUrl = it },
                        label = stringResource(AppR.string.server_away_url),
                        placeholder = stringResource(AppR.string.server_away_url_placeholder),
                        icon = R.drawable.lucide_ic_globe
                    )
                    Text(
                        stringResource(AppR.string.server_away_url_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (useAppKey) {
                        ServerTextField(
                            value = appKey,
                            onValueChange = { appKey = it },
                            label = stringResource(AppR.string.server_app_key),
                            placeholder = "••••••••",
                            icon = R.drawable.lucide_ic_lock,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = { PasswordVisibilityToggle(passwordVisible) { passwordVisible = !passwordVisible } }
                        )
                        Text(
                            stringResource(AppR.string.server_app_key_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        ServerTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = stringResource(AppR.string.server_username),
                            placeholder = stringResource(AppR.string.server_username_placeholder),
                            icon = R.drawable.lucide_ic_user,
                            modifier = Modifier.semantics { contentType = ContentType.Username }
                        )

                        ServerTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = stringResource(AppR.string.server_password),
                            placeholder = "••••••••",
                            icon = R.drawable.lucide_ic_lock,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = { PasswordVisibilityToggle(passwordVisible) { passwordVisible = !passwordVisible } },
                            modifier = Modifier.semantics { contentType = ContentType.Password }
                        )
                    }

                    if (current is ConnectionState.Failed) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                        ) {
                            Text(
                                current.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_shield_check),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(AppR.string.server_credentials_encrypted),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(24.dp))

                Button(
                    onClick = hapticClick {
                        if (usesHttp()) showHttpWarning = true else signIn()
                    },
                    enabled = current != ConnectionState.Connecting && serverUrl.isNotBlank() &&
                        if (useAppKey) appKey.isNotBlank() else username.isNotBlank() && password.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (current is ConnectionState.Connecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(stringResource(AppR.string.action_connect))
                    }
                }

                if (protocol == StreamingProtocol.JELLYFIN) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = hapticClick {
                            if (usesHttp()) {
                                pendingQuickConnect = true
                                showHttpWarning = true
                            } else {
                                signedInWithPassword = false
                                withLocalNetwork { server, away -> viewModel.startQuickConnect(server, away) }
                            }
                        },
                        enabled = current != ConnectionState.Connecting && serverUrl.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(AppR.string.server_quick_connect_sign_in))
                    }
                } else {
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = hapticClick { useAppKey = !useAppKey },
                        enabled = current != ConnectionState.Connecting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(if (useAppKey) AppR.string.server_use_password else AppR.string.server_use_app_key))
                    }
                }

                Spacer(Modifier.height(4.dp))
                TextButton(onClick = hapticClick(onCancel), modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(AppR.string.action_cancel))
                }
            }
        }
    }

    val untrustedCertificateState = state as? ConnectionState.UntrustedCertificate
    if (untrustedCertificateState != null) {
        AppDialog(
            title = stringResource(AppR.string.server_untrusted_certificate_title),
            message = stringResource(AppR.string.server_untrusted_certificate_message, untrustedCertificateState.fingerprint),
            onDismiss = { viewModel.cancelPendingConnection() },
            dismissLabel = stringResource(AppR.string.action_cancel),
            confirmLabel = stringResource(AppR.string.server_trust_and_connect),
            onConfirm = { viewModel.trustCertificateAndRetry() }
        )
    }

    (state as? ConnectionState.DifferentServer)?.let { switch ->
        AppDialog(
            title = stringResource(AppR.string.server_switch_title),
            message = listOfNotNull(
                stringResource(AppR.string.server_switch_message),
                if (switch.total > 0) stringResource(AppR.string.server_switch_found, switch.found, switch.total) else null,
                if (switch.downloads > 0) pluralStringResource(AppR.plurals.server_switch_downloads, switch.downloads, switch.downloads) else null,
                stringResource(AppR.string.server_switch_cancel)
            ).joinToString("\n\n"),
            onDismiss = viewModel::declineSwitch,
            dismissLabel = stringResource(AppR.string.action_cancel),
            confirmLabel = stringResource(AppR.string.server_switch_confirm),
            onConfirm = viewModel::acceptSwitch
        )
    }

    val awaitingApproval = quickConnectState as? QuickConnectState.AwaitingApproval
    if (awaitingApproval != null) {
        AppDialog(
            title = stringResource(AppR.string.server_quick_connect_title),
            message = stringResource(AppR.string.server_quick_connect_instructions),
            onDismiss = { viewModel.cancelQuickConnect() },
            dismissLabel = stringResource(AppR.string.action_cancel),
            confirmLabel = null
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(awaitingApproval.code, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(16.dp))
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
    }

    if (showHttpWarning) {
        AppDialog(
            title = stringResource(AppR.string.server_http_warning_title),
            message = stringResource(AppR.string.server_http_warning_message),
            onDismiss = { showHttpWarning = false; pendingQuickConnect = false },
            dismissLabel = stringResource(AppR.string.action_cancel),
            confirmLabel = stringResource(AppR.string.action_connect),
            onConfirm = {
                showHttpWarning = false
                if (pendingQuickConnect) {
                    pendingQuickConnect = false
                    signedInWithPassword = false
                    withLocalNetwork { server, away -> viewModel.startQuickConnect(server, away) }
                } else {
                    signIn()
                }
            }
        )
    }
}

@Composable
private fun ServerTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        },
        trailingIcon = trailingIcon,
        visualTransformation = visualTransformation,
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        ),
        modifier = modifier.fillMaxWidth()
    )
}

private fun protocolTitleRes(protocol: StreamingProtocol): Int = when (protocol) {
    StreamingProtocol.SUBSONIC -> AppR.string.server_connect_subsonic
    StreamingProtocol.JELLYFIN -> AppR.string.server_connect_jellyfin
}

private fun protocolSubtitleRes(protocol: StreamingProtocol): Int = when (protocol) {
    StreamingProtocol.SUBSONIC -> AppR.string.server_subsonic_subtitle
    StreamingProtocol.JELLYFIN -> AppR.string.server_jellyfin_subtitle
}
