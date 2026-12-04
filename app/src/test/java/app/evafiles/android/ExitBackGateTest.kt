package app.evafiles.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExitBackGateTest {
    @Test fun exitsOnlyOnSecondBackWithinTwoSeconds() {
        val gate=ExitBackGate()
        assertFalse(gate.press(0))
        assertTrue(gate.press(2_000))
        assertFalse(gate.press(2_001))
    }

    @Test fun stalePressRearmsWithoutExiting() {
        val gate=ExitBackGate()
        assertFalse(gate.press(50))
        assertFalse(gate.press(2_051))
        assertTrue(gate.press(2_140))
    }

    @Test fun resetWhenNavigatingOrLosingFocusCancelsConfirmation() {
        val gate=ExitBackGate()
        assertFalse(gate.press(10))
        gate.reset()
        assertFalse(gate.press(20))
        assertTrue(gate.press(30))
    }
}
