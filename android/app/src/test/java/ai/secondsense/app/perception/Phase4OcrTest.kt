package ai.secondsense.app.perception

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4OcrTest {

    @Test
    fun `orderBlocks sorts top-to-bottom and left-to-right within rows`() {
        val blocks = listOf(
            OcrBlock("World", left = 0.45f, top = 0.21f, right = 0.70f, bottom = 0.28f),
            OcrBlock("Second line", left = 0.10f, top = 0.50f, right = 0.60f, bottom = 0.58f),
            OcrBlock("Hello", left = 0.10f, top = 0.20f, right = 0.35f, bottom = 0.27f),
        )
        val ordered = ReadingSession.orderBlocks(blocks)
        assertEquals(listOf("Hello World", "Second line"), ordered)
    }

    @Test
    fun `ReadingSession navigates next and previous paragraphs cleanly`() {
        val session = ReadingSession()
        session.load(listOf("First paragraph", "Second paragraph"))
        assertEquals("First paragraph", session.current())
        assertEquals("Second paragraph", session.next())
        assertNull(session.next())
        assertEquals("First paragraph", session.previous())
        assertNull(session.previous())
    }

    @Test
    fun `ReadingHelper classifies medicine, currency, signboard, and Kannada script`() {
        val med = ReadingHelper.classifyAndFormat("Paracetamol 500 mg Tablet Exp 12/2027")
        assertEquals(ReadingCategory.MEDICINE_LABEL, med.category)
        assertTrue(med.spokenText.startsWith("Medicine label."))

        val curr = ReadingHelper.classifyAndFormat("RESERVE BANK OF INDIA ₹500")
        assertEquals(ReadingCategory.CURRENCY_TEXT, curr.category)

        val bus = ReadingHelper.classifyAndFormat("BMTC Route 500D Platform 3")
        assertEquals(ReadingCategory.BUS_OR_SIGNBOARD, bus.category)

        assertTrue(ReadingHelper.containsKannada("ಬಸ್ ನಿಲ್ದಾಣ"))
        assertFalse(ReadingHelper.containsKannada("Bus Stop"))
    }
}
