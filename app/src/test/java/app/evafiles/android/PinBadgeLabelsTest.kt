package app.evafiles.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinBadgeLabelsTest {
    @Test fun shortLabelsKeepTheirCaseAndSupportCyrillic() {
        assertEquals(listOf("An", "Al", "Кн", "№"),
            pinBadgeLabels(listOf("Android", "AlReaderX", "Книги", "...")))
    }
    @Test fun collisionsUseExtraLetterThenAnIndex() {
        assertEquals(listOf("Do", "Doc", "Do2", "DO3"),
            pinBadgeLabels(listOf("Documents", "Docs", "Documentary", "DOCS")))
    }
    @Test fun maxPinsRemainUniqueAndFitWithoutCuttingUnicodeLetters() {
        val badges = pinBadgeLabels(List(40) { "\uD801\uDC00A folder" })
        assertEquals(40, badges.distinct().size)
        assertTrue(badges.all { it.codePointCount(0, it.length) <= 4 && it.startsWith("\uD801\uDC00") })
    }
}
