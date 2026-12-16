package `in`.caffeinelabs.cassettecat.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** Rounded shapes shared by the app's own components, so a change to one reaches every screen using it. */
object AppShapes {
    val pill = RoundedCornerShape(100.dp)
    val focus = RoundedCornerShape(8.dp)
    val dialog = RoundedCornerShape(14.dp)
    val hero = RoundedCornerShape(20.dp)
}
