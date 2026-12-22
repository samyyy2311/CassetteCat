package `in`.caffeinelabs.cassettecat.ui.util

import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display
import kotlin.math.roundToInt

private const val NARROW_BELOW_DP = 400f
private const val LAID_OUT_AS_DP = 432f
private const val SMALLEST_SCALE = 0.85f

internal fun layoutScale(defaultWidthDp: Float): Float =
    if (defaultWidthDp < NARROW_BELOW_DP) (defaultWidthDp / LAID_OUT_AS_DP).coerceAtLeast(SMALLEST_SCALE) else 1f

/** From the phone's default display size, so choosing a larger one still makes the app larger. */
internal fun Context.layoutScale(): Float {
    // An activity being created has no context of its own to ask yet.
    val display = applicationContext.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return 1f
    // The default density belongs to the sharpest mode, even when a lower resolution is chosen.
    val widthPx = display.supportedModes.maxOfOrNull { minOf(it.physicalWidth, it.physicalHeight) } ?: return 1f
    return layoutScale(widthPx * DisplayMetrics.DENSITY_DEFAULT.toFloat() / DisplayMetrics.DENSITY_DEVICE_STABLE)
}

/** Changing the density leaves these sizes as they were. */
internal fun Configuration.withSizeFor(scale: Float): Configuration = Configuration(this).also {
    it.screenWidthDp = (screenWidthDp / scale).roundToInt()
    it.screenHeightDp = (screenHeightDp / scale).roundToInt()
}
