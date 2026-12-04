package app.evafiles.android

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntOffset
import org.junit.Assert.*
import org.junit.Test

class DragGhostTest {
    @Test fun ghostFollowsBothAxesAndStaysBelowFinger() {
        val host=Size(420f,600f)
        val card=Size(150f,40f)
        assertEquals(IntOffset(25,120),dragGhostOffset(Offset(100f,100f),host,card,20f))
        assertEquals(IntOffset(225,260),dragGhostOffset(Offset(300f,240f),host,card,20f))
    }

    @Test fun ghostStaysInBoundsAndFlipsAboveAtBottom() {
        val host=Size(420f,600f)
        val card=Size(150f,40f)
        assertEquals(IntOffset(0,0),dragGhostOffset(Offset(-20f,-50f),host,card,20f))
        assertEquals(IntOffset(270,515),dragGhostOffset(Offset(419f,575f),host,card,20f))
    }

    @Test fun foldersRequireLocalFolderTransferOnBothPanes() {
        val local=PaneUi("A","",emptyList(),writable=true,folderTransfers=true)
        val saf=local.copy(folderTransfers=false)
        val readOnly=local.copy(writable=false)
        val folder=PaneFile("dir","Folder",true)
        assertTrue(allowsFileDrop(local,local,folder))
        assertFalse(allowsFileDrop(saf,local,folder))
        assertFalse(allowsFileDrop(local,saf,folder))
        assertFalse(allowsFileDrop(local,readOnly,folder))
        assertTrue(allowsFileDrop(saf,saf,folder.copy(isDirectory=false)))
    }
}
