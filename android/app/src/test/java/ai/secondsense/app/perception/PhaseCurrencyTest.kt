package ai.secondsense.app.perception

import ai.secondsense.app.context.AppContext
import ai.secondsense.app.family.FamilyConnectStore
import ai.secondsense.app.perception.IndianCurrencyAnalyzer.HsvSample
import ai.secondsense.app.voice.IntentInterpreter
import ai.secondsense.app.voice.VoiceIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhaseCurrencyTest {

    @Test
    fun explicitRupeeSymbolsAndWordsDetected() {
        val gray = HsvSample(0f, 0.08f, 0.55f)
        assertEquals(500, IndianCurrencyAnalyzer.analyze("₹500", gray).denomination)
        assertEquals(200, IndianCurrencyAnalyzer.analyze("Rs. 200", HsvSample(35f, 0.7f, 0.8f)).denomination)
        assertEquals(100, IndianCurrencyAnalyzer.analyze("100 Rupees", HsvSample(270f, 0.3f, 0.7f)).denomination)
        assertEquals(50, IndianCurrencyAnalyzer.analyze("पचास रुपये", HsvSample(195f, 0.5f, 0.7f)).denomination)
    }

    @Test
    fun anchorPlusColorRecoversFoldedNote() {
        val blue50 = HsvSample(195f, 0.55f, 0.75f)
        val res50 = IndianCurrencyAnalyzer.analyze("RESERVE BANK OF INDIA", blue50)
        assertEquals(50, res50.denomination)
        assertTrue(res50.spokenText.contains("50 rupees"))

        val gray500 = HsvSample(0f, 0.09f, 0.52f)
        val res500 = IndianCurrencyAnalyzer.analyze("GUARANTEED BY THE CENTRAL GOVERNMENT", gray500)
        assertEquals(500, res500.denomination)
    }

    @Test
    fun nonCurrencySignsAreNotMistakenForMoney() {
        val gray = HsvSample(0f, 0.08f, 0.55f)
        assertNull(IndianCurrencyAnalyzer.analyze("Room 500", gray).denomination)
        assertNull(IndianCurrencyAnalyzer.analyze("Paracetamol 500 mg", gray).denomination)
        assertNull(IndianCurrencyAnalyzer.analyze("Bus 200 Platform 2", HsvSample(35f, 0.7f, 0.8f)).denomination)
    }

    @Test
    fun bareDenominationRequiresMatchingNoteColor() {
        val gray500 = HsvSample(0f, 0.08f, 0.55f)
        val blue50 = HsvSample(195f, 0.55f, 0.75f)

        assertEquals(500, IndianCurrencyAnalyzer.analyze("500", gray500).denomination)
        assertNull(IndianCurrencyAnalyzer.analyze("500", blue50).denomination)
    }

    /** Printed text lifted from the user's photographed notes (₹10, ₹20, ₹50, ₹100, ₹200). */
    @Test
    fun photographedNotesReadTheirPrintedDenomination() {
        val neutral = HsvSample(20f, 0.3f, 0.6f)
        assertEquals(10, IndianCurrencyAnalyzer.analyze(
            "₹10 RESERVE BANK OF INDIA GUARANTEED BY THE CENTRAL GOVERNMENT I PROMISE TO PAY THE BEARER THE SUM OF TEN RUPEES",
            neutral).denomination)
        assertEquals(20, IndianCurrencyAnalyzer.analyze(
            "RESERVE BANK OF INDIA GUARANTEED BY THE CENTRAL GOVERNMENT I PROMISE TO PAY THE BEARER THE SUM OF TWENTY RUPEES 20",
            neutral).denomination)
        assertEquals(50, IndianCurrencyAnalyzer.analyze(
            "भारतीय रिज़र्व बैंक पचास रुपये RESERVE BANK OF INDIA ₹50 MAHATMA GANDHI",
            neutral).denomination)
        assertEquals(100, IndianCurrencyAnalyzer.analyze(
            "भारतीय रिज़र्व बैंक एक सौ रुपये RESERVE BANK OF INDIA ₹100 MAHATMA GANDHI",
            neutral).denomination)
        assertEquals(200, IndianCurrencyAnalyzer.analyze(
            "भारतीय रिज़र्व बैंक दो सौ रुपये RESERVE BANK OF INDIA ₹200 MAHATMA GANDHI",
            neutral).denomination)
    }

    @Test
    fun defaultMomContactSeedsOnlyWhenEmpty() {
        val store = FamilyConnectStore(storageFile = null)
        store.ensureDefaultContactsIfEmpty(
            listOf(
                FamilyConnectStore.TrustedContact("Mom", "mother", "5550100", isEmergency = true),
            ),
        )
        assertEquals("5550100", store.findContact("mom")?.phoneNumber)
        assertEquals("Mom", store.emergencyContact()?.name)

        // Calling again with different defaults must not overwrite existing contacts.
        store.ensureDefaultContactsIfEmpty(
            listOf(
                FamilyConnectStore.TrustedContact("Alex", "friend", "1111111111", isEmergency = false),
            ),
        )
        assertNull(store.findContact("alex"))
        assertEquals("5550100", store.findContact("mom")?.phoneNumber)
    }

    @Test
    fun currencyVoiceIntentsMatch() {
        assertEquals(VoiceIntent.CheckCurrency, IntentInterpreter.interpret("check currency", AppContext.HOME))
        assertEquals(VoiceIntent.CheckCurrency, IntentInterpreter.interpret("what note is this", AppContext.WALKING))
        assertEquals(VoiceIntent.CheckCurrency, IntentInterpreter.interpret("count money", AppContext.STANDING))
    }
}
