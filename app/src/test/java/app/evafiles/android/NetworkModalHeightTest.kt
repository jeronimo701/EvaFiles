package app.evafiles.android
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkModalHeightTest {
    @Test fun regularRespectsAvailableAndCallerHeight() {
        assertEquals(540f,networkModalHeight(540f,false,null),.01f)
        assertEquals(260f,networkModalHeight(540f,false,260f),.01f)
        assertEquals(540f,networkModalHeight(540f,false,1000f),.01f)
    }
    @Test fun tabletopStaysBelowHalfEvenOnNarrowOrRequestedLarger() {
        assertEquals(294f,networkModalHeight(600f,true,null),.01f)
        assertEquals(294f,networkModalHeight(600f,true,450f),.01f)
        assertEquals(130f,networkModalHeight(300f,true,130f),.01f)
    }
    @Test fun malformedConstraintsNeverExpandDialog() {
        assertEquals(0f,networkModalHeight(Float.NaN,true,null),.01f)
        assertEquals(0f,networkModalHeight(-1f,false,null),.01f)
        assertEquals(98f,networkModalHeight(200f,true,Float.POSITIVE_INFINITY),.01f)
    }
}