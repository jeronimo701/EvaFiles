package app.evafiles.android

import org.junit.Assert.assertEquals
import org.junit.Test

class FileDockTest {
    @Test fun narrowDockKeepsBothPanesReachable() {
        assertEquals(listOf(DockGlyph.STACK,DockGlyph.A,DockGlyph.B,DockGlyph.SOURCE,DockGlyph.MORE,DockGlyph.DOWN),
            dockOrder(compact=true, staged=false, showStackToggle=true))
    }
    @Test fun readyClipboardReplacesSourceNotPaneSwitchingOrCollapse() {
        assertEquals(listOf(DockGlyph.STACK,DockGlyph.A,DockGlyph.B,DockGlyph.PASTE,DockGlyph.MORE,DockGlyph.DOWN),
            dockOrder(compact=true, staged=true, showStackToggle=true))
    }
    @Test fun wideDockHidesStackButtonButNarrowStackKeepsIt() {
        assertEquals(listOf(DockGlyph.SOURCE,DockGlyph.MORE,DockGlyph.DOWN),
            dockOrder(compact=false, staged=false, showStackToggle=false))
        assertEquals(listOf(DockGlyph.STACK,DockGlyph.SOURCE,DockGlyph.MORE,DockGlyph.DOWN),
            dockOrder(compact=false, staged=false, showStackToggle=true))
    }
}
