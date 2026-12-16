package `in`.caffeinelabs.cassettecat.ui.util

import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import `in`.caffeinelabs.cassettecat.ui.theme.AppShapes

fun Modifier.tapScale(onClick: () -> Unit): Modifier = pressScale(onClick = onClick)

/** Holding starts picking several; [selected] is null until then. */
fun Modifier.tapScaleSelectable(onClick: () -> Unit, onLongClick: () -> Unit, selected: Boolean? = null): Modifier =
    (if (selected == null) this else semantics { this.selected = selected }).pressScale(onClick = onClick, onLongClick = onLongClick)

/** For one of several choices, so a screen reader says what it is and whether it's the one picked. */
fun Modifier.tapScaleChoice(selected: Boolean, role: Role, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier =
    semantics { this.selected = selected }.pressScale(onClick, onLongClick, role)

/** For something on or off, so a screen reader says which. */
fun Modifier.tapScaleToggle(checked: Boolean, role: Role, enabled: Boolean = true, onClick: () -> Unit): Modifier =
    if (enabled) {
        semantics { toggleableState = ToggleableState(checked) }.pressScale(onClick, role = role)
    } else {
        semantics(mergeDescendants = true) {
            toggleableState = ToggleableState(checked)
            this.role = role
            disabled()
        }
    }

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.pressScale(onClick: () -> Unit, onLongClick: (() -> Unit)? = null, role: Role = Role.Button): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    // Only a keyboard, remote or switch moves the focus here; a touch doesn't.
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, tween(100), label = "tapScale")
    val haptics = LocalHapticFeedback.current
    val hapticEnabled = LocalAppPreferences.current.hapticFeedbackEnabled

    graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.tertiary, AppShapes.focus) else Modifier)
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            role = role,
            onLongClick = onLongClick?.let {
                {
                    if (hapticEnabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    it()
                }
            },
            onClick = {
                if (hapticEnabled) haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                onClick()
            }
        )
}
