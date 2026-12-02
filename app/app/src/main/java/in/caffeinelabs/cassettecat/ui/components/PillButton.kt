package `in`.caffeinelabs.cassettecat.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import `in`.caffeinelabs.cassettecat.ui.util.hapticClick

enum class PillStyle { PLAIN, ACCENT, DESTRUCTIVE }

/** The app's outlined pill button. An accent or destructive one carries the heavier border, as the main action. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PillStyle = PillStyle.ACCENT,
    enabled: Boolean = true,
    loading: Boolean = false,
    iconRes: Int? = null
) {
    val color = when (style) {
        PillStyle.PLAIN -> MaterialTheme.colorScheme.onSurface
        PillStyle.ACCENT -> MaterialTheme.colorScheme.tertiary
        PillStyle.DESTRUCTIVE -> MaterialTheme.colorScheme.error
    }
    val shown = if (enabled) color else color.copy(alpha = 0.38f)
    OutlinedButton(
        onClick = hapticClick(onClick),
        enabled = enabled && !loading,
        shape = RoundedCornerShape(100.dp),
        border = if (style == PillStyle.PLAIN) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        } else {
            BorderStroke(1.5.dp, shown)
        },
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.Transparent, contentColor = shown),
        modifier = modifier.heightIn(min = 36.dp)
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), color = color, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        } else if (iconRes != null) {
            Icon(painter = painterResource(iconRes), contentDescription = null, modifier = Modifier.size(14.dp), tint = shown)
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = shown)
    }
}
