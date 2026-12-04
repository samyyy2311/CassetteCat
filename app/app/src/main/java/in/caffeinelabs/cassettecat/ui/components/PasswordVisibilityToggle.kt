package `in`.caffeinelabs.cassettecat.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick

/** The eye at the end of a password field, showing or hiding what's been typed. */
@Composable
fun PasswordVisibilityToggle(visible: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = hapticClick(onToggle)) {
        Icon(
            painter = painterResource(if (visible) R.drawable.lucide_ic_eye_off else R.drawable.lucide_ic_eye),
            contentDescription = stringResource(if (visible) AppR.string.server_hide_password else AppR.string.server_show_password),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}
