package app.evafiles.android
import org.junit.Assert.assertEquals
import org.junit.Test
class FoldLayoutTest {
 @Test fun compactClosedAndWideUnfolded() {
  assertEquals(FoldLayout.COMPACT, pickLayout(393, false, false))
  assertEquals(FoldLayout.SIDE_BY_SIDE, pickLayout(678, false, false))
 }
 @Test fun halfOpenTransitionsOverridePixelWidth() {
  assertEquals(FoldLayout.STACKED, pickLayout(680, true, false))
  assertEquals(FoldLayout.SIDE_BY_SIDE, pickLayout(520, false, true))
 }

    @Test fun savedNarrowModeNeverOverridesWideSideBySide() {
        for (mode in PaneDisplay.entries) assertEquals(FoldLayout.SIDE_BY_SIDE,mode.resolve(wide=true))
        assertEquals(FoldLayout.COMPACT,PaneDisplay.AUTO.resolve(wide=false))
        val stacked = PaneDisplay.AUTO.toggle()
        assertEquals(FoldLayout.STACKED,stacked.resolve(wide=false))
        assertEquals(FoldLayout.SIDE_BY_SIDE,stacked.resolve(wide=true))
        assertEquals(FoldLayout.STACKED,stacked.resolve(wide=false))
        assertEquals(FoldLayout.COMPACT,stacked.toggle().resolve(wide=false))
        assertEquals(PaneDisplay.STACKED,PaneDisplay.restore("STACKED"))
    }
    @Test fun wideCanBeMeasuredWhileTabletopFlexStaysEnabled() {
        assertEquals(false,isWidePaneLayout(599,false))
        assertEquals(true,isWidePaneLayout(600,false))
        assertEquals(true,isWidePaneLayout(520,true))
        assertEquals(FoldLayout.STACKED,pickLayout(680,true,false))
        assertEquals(FoldLayout.SIDE_BY_SIDE,PaneDisplay.STACKED.resolve(isWidePaneLayout(680,false)))
    }
}
