package app.evafiles.android

import org.junit.Assert.*
import org.junit.Test

class SmbDiscoveryUiTest {
    @Test fun oldResultsCannotReappearAfterRestartOrWifiChange() {
        val first = SmbSearchRun(1, "home")
        val second = SmbSearchRun(2, "home")
        assertTrue(acceptsSmbResult(first, first, "home"))
        assertFalse(acceptsSmbResult(first, null, "home"))
        assertFalse(acceptsSmbResult(first, second, "home"))
        assertFalse(acceptsSmbResult(first, first, "office"))
        assertFalse(acceptsSmbResult(first, first, null))
    }

    @Test fun twoResultsStaySelectableAndDuplicatesAreIgnored() {
        val first = "192.0.2.10"
        val second = "192.0.2.11"
        val found = addSmbResult(addSmbResult(listOf(first), first), second)
        assertEquals(listOf(first, second), found)
        val max = (1..30).map(Int::toString)
        assertSame(max, addSmbResult(max, "31"))
    }
}
