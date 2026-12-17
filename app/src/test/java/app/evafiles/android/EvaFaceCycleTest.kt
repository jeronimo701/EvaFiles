package app.evafiles.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EvaFaceCycleTest {
    @Test fun defaultThenSurpriseExactlyOnChosenLaunch() {
        for (gap in 10..20) {
            var remaining=0
            for (launch in 1..gap*3) {
                val move=EvaFaceCycle.advance(remaining, {gap}, {1})
                assertEquals(if(launch%gap==0) 2 else 3,move.face)
                remaining=move.launchesUntilNext
            }
        }
    }

    @Test fun eachOtherFaceIsSelectableAndTheMainOneIsNotInTheAlternatePool() {
        val actual=(0..4).map { i -> EvaFaceCycle.advance(1, {20}, {i}).face }
        assertEquals(listOf(1,2,4,5,6),actual)
        assertTrue(actual.toSet().size==5)
    }

    @Test fun aBadCounterResetsToNormalWithoutAnUnexpectedSwap() {
        val move=EvaFaceCycle.advance(-10, {10}, {0})
        assertEquals(3,move.face)
        assertEquals(9,move.launchesUntilNext)
    }
}

