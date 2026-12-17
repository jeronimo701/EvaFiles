package app.evafiles.android

import org.junit.Assert.assertEquals
import org.junit.Test

class FileDockTest {
    @Test fun portraitDockAlwaysKeepsBothPanesAndSourceReachable() {
        assertEquals(listOf(DockGlyph.STACK,DockGlyph.A,DockGlyph.B,DockGlyph.SOURCE,DockGlyph.MORE),
            dockOrder(compact=true,staged=false,showStackToggle=true))
    }
    @Test fun portraitClipboardDoesNotHideBothPanes() {
        assertEquals(listOf(DockGlyph.STACK,DockGlyph.A,DockGlyph.B,DockGlyph.PASTE,DockGlyph.MORE),
            dockOrder(compact=true,staged=true,showStackToggle=true))
    }
    @Test fun wideDockBringsMenuActionsOutAsDirectIcons() {
        assertEquals(listOf(DockGlyph.SOURCE_A,DockGlyph.SOURCE_B,DockGlyph.FLEX,DockGlyph.COLORS,
            DockGlyph.SORT,DockGlyph.TUNE,DockGlyph.FEEDBACK),
            dockOrder(compact=false,staged=false,showStackToggle=false,wide=true))
    }
    @Test fun wideClipboardRetainsSourcesAndShowsBothClipboardActions() {
        assertEquals(listOf(DockGlyph.SOURCE_A,DockGlyph.SOURCE_B,DockGlyph.PASTE,DockGlyph.CLEAR,
            DockGlyph.FLEX,DockGlyph.COLORS,DockGlyph.SORT,DockGlyph.TUNE,DockGlyph.FEEDBACK),
            dockOrder(compact=false,staged=true,showStackToggle=false,wide=true))
    }
}
