package app.evafiles.android

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class EvaSpeechTest {
    @Test fun requiresThreeNewTapsForEveryPhrase() {
        var taps = 0
        val seen = (1..20).filter {
            taps = nextEvaTap(taps)
            taps == 0
        }
        assertEquals(listOf(3,6,9,12,15,18),seen)
    }

    @Test fun everyBagIsShuffledAndCompleteAndNeverRepeatsAcrossBoundary() {
        val rng = Random(140)
        val first = shuffledEvaLines(null,rng)
        val sorted = evaLines.indices.toList()
        assertNotEquals(sorted, first)
        assertEquals(sorted,first.sorted())
        var previous = first
        repeat(50) {
            val next = shuffledEvaLines(previous.last(),rng)
            assertNotEquals(previous.last(),next.first())
            assertEquals(sorted,next.sorted())
            assertNotEquals(previous,next)
            previous=next
        }
    }

    @Test fun folderPaletteRestoresEachSideAndFallsBackSafely() {
        assertEquals(PaneTint.VIOLET,PaneTint.restore(0,null))
        assertEquals(PaneTint.JADE,PaneTint.restore(1,"old-key"))
        for (tint in PaneTint.entries) assertEquals(tint,PaneTint.restore(1,tint.name))
    }
}
