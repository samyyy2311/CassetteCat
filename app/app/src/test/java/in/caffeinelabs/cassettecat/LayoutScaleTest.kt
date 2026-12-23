package `in`.caffeinelabs.cassettecat

import `in`.caffeinelabs.cassettecat.ui.util.layoutScale
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutScaleTest {
    @Test
    fun onlyNarrowPhonesAreScaledAndNeverTooFar() {
        assertEquals(1f, layoutScale(432f))
        assertEquals(1f, layoutScale(400f))
        assertEquals(1f, layoutScale(800f))
        assertEquals(384f / 432f, layoutScale(384f))
        assertEquals(0.85f, layoutScale(360f))
        assertEquals(0.85f, layoutScale(320f))
    }
}
