package app.evafiles.android

import org.junit.Assert.assertEquals
import org.junit.Test

class MeasuredPaneSplitTest {
    @Test fun splitsOddSpanWithoutLosingAPixel() {
        val a = firstPanePixels(547,.5f,.26f.. .74f)
        assertEquals(274,a)
        assertEquals(273,547-a)
    }
    @Test fun respectsMinimumForBothPanes() {
        assertEquals(104,firstPanePixels(400,.01f,.26f.. .74f))
        assertEquals(296,firstPanePixels(400,.99f,.26f.. .74f))
    }
    @Test fun staysBoundedWithMissingSizeOrInvalidRatio() {
        assertEquals(0,firstPanePixels(0,.5f,.45f.. .55f))
        assertEquals(100,firstPanePixels(200,Float.NaN,.45f.. .55f))
    }
}
