package `in`.caffeinelabs.cassettecat.ui.screens.settings

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.caffeinelabs.cassettecat.data.streaming.CertificatePinRepository
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.ServerAddresses
import androidx.compose.ui.semantics.Role
import `in`.caffeinelabs.cassettecat.ui.util.tapScaleToggle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.ui.components.PillStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick
import `in`.caffeinelabs.cassettecat.ui.util.tapScale

@Composable
internal fun SettingsSectionTitle(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
        color = MaterialTheme.colorScheme.tertiary,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
    )
}

@Composable
fun SettingsSection(
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (title != null) {
            SettingsSectionTitle(title)
            Spacer(Modifier.height(2.dp))
        }
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
            content = content
        )
    }
}

@Composable
fun SettingsDivider(
    modifier: Modifier = Modifier,
    startPadding: Dp = 20.dp,
    endPadding: Dp = 20.dp
) {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
        modifier = modifier.padding(start = startPadding, end = endPadding)
    )
}

@Composable
internal fun RowScope.SettingLabel(
    iconRes: Int,
    iconTint: Color,
    title: String,
    subtitle: String? = null,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Icon(
        painter = painterResource(iconRes),
        contentDescription = null,
        tint = iconTint,
        modifier = Modifier.size(20.dp)
    )
    Spacer(Modifier.width(18.dp))
    Column(modifier = Modifier.weight(1f).padding(vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = subtitleColor
            )
        }
    }
}

@Composable
fun NavigationRow(
    title: String,
    subtitle: String? = null,
    iconRes: Int,
    onClick: () -> Unit,
    iconTint: Color = MaterialTheme.colorScheme.secondary
) {
    ActionRow(title, subtitle, iconRes, onClick, iconTint) {
        Icon(
            painter = painterResource(R.drawable.lucide_ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
fun OfflineBlackoutRow(enabled: Boolean, onEnabledChange: (Boolean) -> Unit) {
    ToggleRow(
        title = stringResource(AppR.string.settings_offline_blackout),
        subtitle = stringResource(
            if (enabled) AppR.string.settings_offline_blackout_enabled else AppR.string.settings_offline_blackout_disabled
        ),
        checked = enabled,
        onCheckedChange = onEnabledChange,
        iconRes = R.drawable.lucide_ic_radio,
        iconTint = if (enabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary
    )
}

@Composable
fun ToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    iconRes: Int,
    iconTint: Color = MaterialTheme.colorScheme.secondary,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.38f)
            .tapScaleToggle(checked, Role.Switch, enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingLabel(iconRes, iconTint, title, subtitle)
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = appSwitchColors()
        )
    }
}

@Composable
fun appSwitchColors(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.tertiary,
    checkedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    checkedBorderColor = MaterialTheme.colorScheme.tertiary,
    uncheckedThumbColor = MaterialTheme.colorScheme.outline,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerLow,
    uncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
    // Locked-on switches should still read as on.
    disabledCheckedThumbColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f),
    disabledCheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    disabledCheckedBorderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
)

@Composable
fun ActionRow(
    title: String,
    subtitle: String? = null,
    iconRes: Int,
    onClick: () -> Unit,
    iconTint: Color = MaterialTheme.colorScheme.secondary,
    enabled: Boolean = true,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.38f)
            .then(if (enabled) Modifier.tapScale(onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingLabel(iconRes, iconTint, title, subtitle)
        trailing()
    }
}

@Composable
fun UntrustedServerRow(protocol: StreamingProtocol, config: StreamingServerConfig, onTrusted: () -> Unit) {
    val untrusted = ServerAddresses.untrusted.collectAsStateWithLifecycle().value[protocol] ?: return
    val host = untrusted.host ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    ActionRow(
        title = stringResource(if (config.serverUrl.toHttpUrlOrNull()?.host == host) AppR.string.server_untrusted_title else AppR.string.server_away_untrusted_title),
        subtitle = stringResource(AppR.string.server_away_untrusted_subtitle, host),
        iconRes = R.drawable.lucide_ic_shield_alert,
        onClick = { asking = true },
        iconTint = MaterialTheme.colorScheme.error
    )
    if (asking) {
        AppDialog(
            title = stringResource(AppR.string.server_untrusted_certificate_title),
            message = stringResource(AppR.string.server_untrusted_certificate_message, untrusted.fingerprint),
            onDismiss = { asking = false },
            dismissLabel = stringResource(AppR.string.action_cancel),
            confirmLabel = stringResource(AppR.string.server_trust),
            onConfirm = {
                asking = false
                scope.launch {
                    // Trusting it removes this row, which mustn't stop the rest.
                    withContext(NonCancellable) {
                        CertificatePinRepository(context).pin(host, untrusted.fingerprint)
                        ServerAddresses.certificateTrusted(protocol, StreamingServerRepository(context))
                        onTrusted()
                    }
                }
            }
        )
    }
}

@Composable
fun ServerRow(
    title: String,
    subtitle: String? = null,
    config: StreamingServerConfig,
    status: String? = null,
    isChecking: Boolean = false,
    onRetry: (() -> Unit)? = null,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    iconRes: Int = R.drawable.lucide_ic_server,
    iconTint: Color = MaterialTheme.colorScheme.secondary
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (!config.connected) Modifier.tapScale(onConnect) else Modifier)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingLabel(
            iconRes,
            iconTint,
            title,
            if (config.connected) status ?: stringResource(AppR.string.server_connected_as, config.username) else subtitle
        )
        if (config.connected) {
            if (onRetry != null) {
                IconButton(onClick = hapticClick(onRetry), enabled = !isChecking) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_refresh_cw),
                        contentDescription = stringResource(AppR.string.settings_server_retry, title),
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            var confirming by remember { mutableStateOf(false) }
            // The button pads its own text by 12.
            TextButton(onClick = hapticClick { confirming = true }, modifier = Modifier.offset(x = 12.dp)) {
                Text(stringResource(AppR.string.action_disconnect))
            }
            if (confirming) {
                AppDialog(
                    title = stringResource(AppR.string.server_disconnect_title, title),
                    message = stringResource(AppR.string.server_disconnect_message),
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
        } else {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
