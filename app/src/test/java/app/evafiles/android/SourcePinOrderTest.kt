package app.evafiles.android

import org.junit.Assert.*
import org.junit.Test

class SourcePinOrderTest {
    private val a = EvaPlace("a","Alpha",uri="content://a")
    private val hidden = EvaPlace("t","Hidden",uri="content://telegram")
    private val b = EvaPlace("b","Beta",uri="content://b")
    @Test fun swapsOnlyShownNeighboursAndKeepsFilteredPin() {
        val saved = listOf(a,hidden,b)
        assertEquals(listOf(b,hidden,a),swapPinnedPlaces(saved,"b","a"))
        assertEquals(saved,swapPinnedPlaces(swapPinnedPlaces(saved,"b","a"),"b","a"))
    }
    @Test fun missingAndSameIdAreNoOps() {
        val saved = listOf(a,b)
        assertSame(saved,swapPinnedPlaces(saved,"a","b-removed"))
        assertSame(saved,swapPinnedPlaces(saved,"a","a"))
    }
}
