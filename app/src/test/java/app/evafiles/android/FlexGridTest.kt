package app.evafiles.android

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.*
import org.junit.Test

class FlexGridTest {
    @Test fun snapsToTwelveDpAndAvoidsOccupiedCell() {
        val target=Rect(23f,11f,71f,59f)
        assertEquals(Rect(24f,12f,72f,60f), nearestFlexSlot(target,200f,160f, emptyList()))
        val taken=Rect(24f,12f,72f,60f)
        val next=nearestFlexSlot(target,200f,160f,listOf(taken))
        assertNotNull(next)
        assertFalse(next!!.overlaps(taken))
        assertEquals(0f,next.left%12,0f)
        assertEquals(0f,next.top%12,0f)
    }
    @Test fun takesAnOversizedOrFullPanelIntoAccount() {
        val item=Rect(0f,0f,48f,48f)
        assertNull(nearestFlexSlot(item,48f,48f,listOf(item)))
        assertEquals(item,nearestFlexSlot(Rect(30f,90f,160f,180f),48f,48f,emptyList()))
    }
    @Test fun arrowsMoveFromDefaultFocusAndClampAtEnds() {
        val files=listOf("a","b","c")
        assertEquals("b",flexNextId(files,null,1))
        assertEquals("a",flexNextId(files,null,-1))
        assertEquals("c",flexNextId(files,"b",1))
        assertEquals("b",flexNextId(files,"c",-1))
        assertEquals("c",flexNextId(files,"c",1))
        assertNull(flexNextId(emptyList(),null,1))
    }
    @Test fun anIntentionallyEmptyToolbarDoesNotResetAfterLoading() {
        assertEquals(setOf("paneA","paneB","source","up","copy","paste"),flexPalette(null))
        assertTrue(flexPalette("").isEmpty())
        assertEquals(setOf("copy","folderB"),flexPalette("copy,folderB,copy"))
    }
}