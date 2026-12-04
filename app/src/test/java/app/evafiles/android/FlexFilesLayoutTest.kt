package app.evafiles.android

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class FlexFilesLayoutTest {
    @Test fun oversizedControlAndOffscreenDragStayInsideLowerHalf() {
        assertEquals(Rect(0f,72f,300f,120f), fitFlexControl(-70f,130f,600f,48f,300f,120f))
    }

    @Test fun changingPositionsNeverShrinksFittingControl() {
        assertEquals(Rect(108f,0f,204f,48f), fitFlexControl(108f,-1f,96f,48f,300f,180f))
    }

    @Test fun invalidSavedModeFallsBackToAutomatic() {
        assertEquals(FlexMode.AUTO, FlexMode.load("unknown"))
        assertEquals(FlexMode.ON, FlexMode.load("ON"))
    }
}
