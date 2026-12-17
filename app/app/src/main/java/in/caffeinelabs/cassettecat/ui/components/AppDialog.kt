package `in`.caffeinelabs.cassettecat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import `in`.caffeinelabs.cassettecat.ui.theme.SpaceGroteskFontFamily
import `in`.caffeinelabs.cassettecat.ui.theme.AppShapes
import androidx.compose.foundation.layout.FlowRow

/**
 * The app's dialog. Cancelling and tapping outside both call [onDismiss]; without a [dismissLabel] the dialog has its
 * one button, and without a [confirmLabel] only the cancel one, for a dialog waiting on something else.
 */
@Composable
fun AppDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String?,
    onConfirm: () -> Unit = onDismiss,
    dismissLabel: String? = null,
    message: String? = null,
    confirmStyle: PillStyle = PillStyle.ACCENT,
    confirmEnabled: Boolean = true,
    confirmLoading: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {}
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(AppShapes.dialog)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), AppShapes.dialog)
                .verticalScroll(rememberScrollState())
                .padding(24.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.SemiBold
            )
            if (message != null) {
                Spacer(Modifier.height(12.dp))
                Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            content()
            Spacer(Modifier.height(12.dp))
            // Buttons too wide for one row, with large text on a narrow screen, wrap onto the next.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (dismissLabel != null) PillButton(dismissLabel, onDismiss, style = PillStyle.PLAIN)
                if (confirmLabel != null) {
                    PillButton(confirmLabel, onConfirm, style = confirmStyle, enabled = confirmEnabled, loading = confirmLoading)
                }
            }
        }
    }
}
