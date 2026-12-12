package ai.secondsense.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpiPaymentParserTest {

    @Test fun parsesValidUpiQr() {
        val q = UpiPaymentParser.parseQr("upi://pay?pa=shop@upi&pn=Ramesh%20Kirana&am=50.00&cu=INR&tn=Milk")
        assertEquals("shop@upi", q?.payeeVpa)
        assertEquals("Ramesh Kirana", q?.merchantName)
        assertEquals(50.0, q?.qrAmount ?: -1.0, 0.001)
        assertEquals("Milk", q?.note)
    }

    @Test fun merchantNameDecodesPlusAndPercent() {
        val q = UpiPaymentParser.parseQr("upi://pay?pa=a@upi&pn=Sri+Lakshmi%27s%20Store")
        assertEquals("Sri Lakshmi's Store", q?.merchantName)
    }

    @Test fun missingNameFallsBackToPayee() {
        val q = UpiPaymentParser.parseQr("upi://pay?pa=kiosk@upi")
        assertEquals("kiosk@upi", q?.merchantName)
        assertNull(q?.qrAmount)
    }

    @Test fun rejectsNonUpiAndBadCodes() {
        assertNull(UpiPaymentParser.parseQr("https://example.com/pay"))
        assertNull(UpiPaymentParser.parseQr("upi://pay?pn=NoPayee"))          // no pa
        assertNull(UpiPaymentParser.parseQr("upi://pay?pa=a@upi&cu=USD"))     // not rupees
        assertNull(UpiPaymentParser.parseQr(null))
        assertNull(UpiPaymentParser.parseQr(""))
    }

    @Test fun zeroAmountIsIgnored() {
        assertNull(UpiPaymentParser.parseQr("upi://pay?pa=a@upi&am=0")?.qrAmount)
    }

    @Test fun amountMismatchIsDetected() {
        val qr = UpiPaymentParser.parseQr("upi://pay?pa=a@upi&pn=Shop&am=200")!!
        val r = UpiPaymentParser.resolvePayment(qr, 50.0)
        assertTrue(r is UpiResolution.AmountMismatch)
        r as UpiResolution.AmountMismatch
        assertEquals(200.0, r.qrAmount, 0.001)
        assertEquals(50.0, r.spokenAmount, 0.001)
    }

    @Test fun matchingAmountWithinOnePaisaIsReady() {
        val qr = UpiPaymentParser.parseQr("upi://pay?pa=a@upi&am=50.00")!!
        // The spoken amount is what gets paid when it is within a paisa of the QR amount.
        assertEquals(50.005, (UpiPaymentParser.resolvePayment(qr, 50.005) as UpiResolution.Ready).amountRupees, 0.0001)
    }

    @Test fun resolvesFromSpokenOrQrOrAsksForAmount() {
        val fixed = UpiPaymentParser.parseQr("upi://pay?pa=a@upi&am=30")!!
        val open = UpiPaymentParser.parseQr("upi://pay?pa=a@upi")!!
        assertEquals(30.0, (UpiPaymentParser.resolvePayment(fixed, null) as UpiResolution.Ready).amountRupees, 0.001)
        assertEquals(75.0, (UpiPaymentParser.resolvePayment(open, 75.0) as UpiResolution.Ready).amountRupees, 0.001)
        assertTrue(UpiPaymentParser.resolvePayment(open, null) is UpiResolution.NeedsAmount)
    }

    @Test fun buildsUpiUriWithTwoDecimals() {
        val qr = UpiPaymentParser.parseQr("upi://pay?pa=shop@upi&pn=Ramesh%20Kirana")!!
        assertEquals(
            "upi://pay?pa=shop%40upi&pn=Ramesh%20Kirana&am=50.00&cu=INR",
            UpiPaymentParser.buildUpiUri(qr, 50.0),
        )
    }

    @Test fun parsesUpiAppResult() {
        val ok = UpiPaymentParser.parseUpiResult("txnId=ABC123&responseCode=00&Status=SUCCESS&txnRef=R1")
        assertEquals(UpiStatus.SUCCESS, ok.status)
        assertEquals("ABC123", ok.txnId)
        assertEquals("00", ok.responseCode)
        assertEquals(UpiStatus.FAILURE, UpiPaymentParser.parseUpiResult("Status=FAILURE").status)
        assertEquals(UpiStatus.SUBMITTED, UpiPaymentParser.parseUpiResult("Status=SUBMITTED").status)
        assertEquals(UpiStatus.UNKNOWN, UpiPaymentParser.parseUpiResult(null).status)
        assertEquals(UpiStatus.UNKNOWN, UpiPaymentParser.parseUpiResult("").status)
    }

    @Test fun parsesSpokenAmounts() {
        assertEquals(50.0, UpiPaymentParser.parseSpokenAmount("pay 50 rupees")!!, 0.001)
        assertEquals(50.0, UpiPaymentParser.parseSpokenAmount("fifty rupees")!!, 0.001)
        assertEquals(55.0, UpiPaymentParser.parseSpokenAmount("fifty five")!!, 0.001)
        assertEquals(120.0, UpiPaymentParser.parseSpokenAmount("one hundred twenty")!!, 0.001)
        assertNull(UpiPaymentParser.parseSpokenAmount("scan and pay"))
        assertNull(UpiPaymentParser.parseSpokenAmount(null))
    }

    @Test fun formatsRupeesForSpeech() {
        assertEquals("50", UpiPaymentParser.formatRupees(50.0))
        assertEquals("50.50", UpiPaymentParser.formatRupees(50.5))
    }
}
