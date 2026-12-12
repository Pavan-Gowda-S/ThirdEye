package ai.secondsense.app.perception

import org.junit.Assert.assertEquals
import org.junit.Test

/** "How many rupees?" reads every amount printed in view, not one guess. */
class RupeesReadTest {

    @Test
    fun severalNotesInView_eachAmountReadInOrder() {
        assertEquals(listOf(100, 500), IndianCurrencyAnalyzer.denominationsIn(listOf("₹100", "₹500")))
        assertEquals(listOf(200, 500), IndianCurrencyAnalyzer.denominationsIn(listOf("Rs. 200", "500 rupees")))
    }

    @Test
    fun bareNumbers_countOnlyWhenNoteAnchorVisible() {
        assertEquals(listOf(100), IndianCurrencyAnalyzer.denominationsIn(listOf("Reserve Bank of India", "100")))
        assertEquals(emptyList<Int>(), IndianCurrencyAnalyzer.denominationsIn(listOf("100", "200")))
    }

    @Test
    fun nonCurrencyText_isIgnored() {
        assertEquals(emptyList<Int>(), IndianCurrencyAnalyzer.denominationsIn(listOf("ROOM 100", "flat 200", "500 mg")))
        assertEquals(listOf(50), IndianCurrencyAnalyzer.denominationsIn(listOf("Room 300", "₹50")))
    }

    @Test
    fun duplicatePrintings_areNotDoubleCounted() {
        assertEquals(listOf(100), IndianCurrencyAnalyzer.denominationsIn(listOf("100", "₹100", "Reserve Bank 100")))
    }

    @Test
    fun spokenAnswer_matchesCount() {
        assertEquals("I can read 100 rupees.", IndianCurrencyAnalyzer.spokenForDenominations(listOf(100)))
        assertEquals("I can read 100, 200 and 500 rupees.", IndianCurrencyAnalyzer.spokenForDenominations(listOf(100, 200, 500)))
        assertEquals(
            "I can't read a rupee amount. Hold the note flat, closer to the camera, in good light.",
            IndianCurrencyAnalyzer.spokenForDenominations(emptyList()),
        )
    }
}
