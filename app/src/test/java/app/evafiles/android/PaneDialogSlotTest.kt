package app.evafiles.android

import org.junit.Assert.*
import org.junit.Test

class PaneDialogSlotTest {
    @Test fun eachPopupStaysInItsScreenHalfEvenWhenThereIsAnOffCenterHinge() {
        val left=fileMenuViewport(820f,405f,FileMenuRegion.LEFT,385f..401f)
        val right=fileMenuViewport(820f,405f,FileMenuRegion.RIGHT,385f..401f)
        assertEquals(379f,left.x+left.width,0f)
        assertEquals(407f,right.x,0f)
        assertEquals(820f,right.x+right.width,0f)
    }
    @Test fun portraitStackKeepsUpperAndLowerMenusApartAndSinglePaneIsBottomAligned() {
        val upper=fileMenuViewport(420f,800f,FileMenuRegion.UPPER_HALF)
        val lower=fileMenuViewport(420f,800f,FileMenuRegion.LOWER_HALF)
        assertTrue(upper.y+upper.height<400f)
        assertTrue(lower.y>400f)
        val single=fileMenuViewport(420f,800f,FileMenuRegion.LOWER)
        assertTrue(single.atBottom)
        assertEquals(800f,single.y+single.height,.01f)
    }
    @Test fun onlyIntentionalMovementTowardTheOtherPaneStartsDrag() {
        assertFalse(PaneDragAxis.RIGHT.begins(24f,8f,30f))
        assertFalse(PaneDragAxis.RIGHT.begins(-70f,0f,30f))
        assertFalse(PaneDragAxis.RIGHT.begins(32f,75f,30f))
        assertTrue(PaneDragAxis.RIGHT.begins(38f,16f,30f))
        assertTrue(PaneDragAxis.LEFT.begins(-38f,16f,30f))
        assertTrue(PaneDragAxis.DOWN.begins(-10f,38f,30f))
        assertFalse(PaneDragAxis.UP.begins(0f,38f,30f))
    }
}
