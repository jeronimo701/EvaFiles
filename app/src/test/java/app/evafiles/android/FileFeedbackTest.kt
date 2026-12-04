package app.evafiles.android

import org.junit.Assert.*
import org.junit.Test

class FileFeedbackTest {
    @Test fun defaultsAreTactileAndSilent() {
        val options=CueOptions()
        for(cue in FileCue.entries) {
            assertNotNull(options.vibration(cue))
            assertFalse(options.shouldClick(cue))
        }
    }

    @Test fun soundIsIndependentAndOnlyForConfirmation() {
        val options=CueOptions(haptics=false,sound=true)
        assertTrue(FileCue.entries.all { options.vibration(it)==null })
        assertFalse(options.shouldClick(FileCue.HOLD))
        assertFalse(options.shouldClick(FileCue.TARGET))
        assertTrue(options.shouldClick(FileCue.CONFIRM))
    }
}
