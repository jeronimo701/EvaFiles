package app.evafiles.android

import org.junit.Assert.*
import org.junit.Test

class EntryMetadataTest {
    @Test fun localCreationDoesNotUseMissingOrAmbiguousPlatformDefaults() {
        assertNull(trustedLocalCreation(0, 314, 271))
        assertNull(trustedLocalCreation(314, 314, 271))
        assertNull(trustedLocalCreation(271, 314, 271))
        assertEquals(123L, trustedLocalCreation(123, 314, 271))
    }
    @Test fun modificationIsNeverPresentedAsCreation() {
        assertTrue(entryDateLabel(1_600_000_000_000L, 1_700_000_000_000L).startsWith("Созд. "))
        assertTrue(entryDateLabel(null, 1_700_000_000_000L).startsWith("Изм. "))
        assertEquals("—", entryDateLabel(0, null))
    }
    @Test fun sizeSeparatesEmptyFromUnknown() {
        assertEquals("—", sizeLabel(null))
        assertEquals("0 Б", sizeLabel(0))
        assertEquals("1,5 КБ", sizeLabel(1536))
    }
}
