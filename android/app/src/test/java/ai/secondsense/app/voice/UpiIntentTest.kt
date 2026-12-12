package ai.secondsense.app.voice

import ai.secondsense.app.context.AppContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class UpiIntentTest {

    private fun intent(s: String) = IntentInterpreter.interpret(s, AppContext.WALKING)

    @Test fun payWithAmountParsesAmount() {
        assertEquals(VoiceIntent.PayUpi(50.0), intent("pay 50 rupees"))
        assertEquals(VoiceIntent.PayUpi(120.0), intent("pay 120"))
        assertEquals(VoiceIntent.PayUpi(50.0), intent("send 50 rupees to shop"))
    }

    @Test fun scanAndPayHasNoAmount() {
        assertEquals(VoiceIntent.PayUpi(null), intent("scan and pay"))
        assertEquals(VoiceIntent.PayUpi(null), intent("upi pay"))
        assertEquals(VoiceIntent.PayUpi(null), intent("pay with upi"))
    }

    @Test fun lastPaymentPhrases() {
        assertEquals(VoiceIntent.LastPayment, intent("what was my last payment"))
        assertEquals(VoiceIntent.LastPayment, intent("last payment"))
        assertEquals(VoiceIntent.LastPayment, intent("payment history"))
    }

    @Test fun payWithCurrencySymbolAndPhrasing() {
        assertEquals(VoiceIntent.PayUpi(50.0), intent("pay ₹50"))
        assertEquals(VoiceIntent.PayUpi(50.0), intent("pay rs 50"))
        assertEquals(VoiceIntent.PayUpi(50.0), intent("okay pay 50"))
        assertEquals(VoiceIntent.PayUpi(50.0), intent("pay rupees 50"))
    }

    @Test fun howToPayIsNotAPayment() {
        assertNotEquals(VoiceIntent.PayUpi(null), intent("how do I pay"))
    }

    @Test fun unrelatedPhrasesAreNotPayments() {
        assertNotEquals(VoiceIntent.PayUpi(null), intent("send my family a check-in"))
        assertNotEquals(VoiceIntent.PayUpi(null), intent("how many rupees"))
    }

    @Test fun anyPWordGoesToPayment() {
        assertEquals(VoiceIntent.PayUpi(50.0), intent("p 50"))
        assertEquals(VoiceIntent.PayUpi(20.0), intent("pe 20"))
        assertEquals(VoiceIntent.PayUpi(10.0), intent("pai 10"))
        assertEquals(VoiceIntent.PayUpi(50.0), intent("pay 50, 20, 10"))
        assertEquals(VoiceIntent.PayUpi(null), intent("p"))
    }

    @Test fun existingPCommandsAreNotPayment() {
        assertEquals(VoiceIntent.RepeatLast, intent("pardon"))
        assertEquals(VoiceIntent.CallContact("mom"), intent("phone mom"))
        assertEquals(VoiceIntent.PreviousParagraph, intent("previous paragraph"))
        assertNotEquals(VoiceIntent.PayUpi(null), intent("pause"))
    }

    @Test fun howMuchPhrasesAreCurrency() {
        assertEquals(VoiceIntent.CheckCurrency, intent("how much rupees"))
        assertEquals(VoiceIntent.CheckCurrency, intent("how much amount"))
        assertEquals(VoiceIntent.CheckCurrency, intent("how much money"))
    }
}
