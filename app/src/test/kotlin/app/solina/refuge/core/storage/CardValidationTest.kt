package app.solina.refuge.core.storage

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** اعتبارسنجی کارت و شبا + رفت‌وبرگشت payload برای ۴ فیلد بانکی جدید. */
class CardValidationTest {

    // ── Luhn برای کارت ۱۶رقمی ──
    @Test fun luhnAcceptsKnownValid16DigitCards() {
        assertTrue(isValidCardNumber16("4111111111111111"))
        assertTrue(isValidCardNumber16("4242424242424242"))
        assertTrue(isValidCardNumber16("5500005555555559"))
    }

    @Test fun luhnRejectsWrongCheckDigit() {
        assertFalse(isValidCardNumber16("4111111111111112"))
        assertFalse(isValidCardNumber16("4242424242424241"))
    }

    @Test fun luhnRejectsWrongLengthAndNonDigits() {
        assertFalse(isValidCardNumber16("378282246310005")) // ۱۵ رقم (Amex)
        assertFalse(isValidCardNumber16("411111111111111")) // ۱۵ رقم
        assertFalse(isValidCardNumber16("41111111111111111")) // ۱۷ رقم
        assertFalse(isValidCardNumber16("4111-1111-1111-1111"))
        assertFalse(isValidCardNumber16("411111111111111a"))
        assertFalse(isValidCardNumber16(""))
    }

    // ── شبای ایران ──
    // IR778201500000012345678901: شبای معتبر (mod-97 == 1)؛ با محاسبهٔ دستیِ check digit ساخته شده.
    @Test fun ibanAcceptsValidIranIban() {
        assertTrue(isValidIranIban("IR778201500000012345678901"))
    }

    @Test fun ibanAcceptsSpacedAndLowercaseForms() {
        assertTrue(isValidIranIban("IR77 8201 5000 0001 2345 6789 01"))
        assertTrue(isValidIranIban("ir778201500000012345678901"))
    }

    @Test fun ibanRejectsWrongCheckDigits() {
        assertFalse(isValidIranIban("IR778201500000012345678902"))
        assertFalse(isValidIranIban("IR008201500000012345678901"))
    }

    @Test fun ibanRejectsWrongCountryLengthOrLetters() {
        assertFalse(isValidIranIban("DE778201500000012345678901")) // کشور دیگر
        assertFalse(isValidIranIban("IR77820150000001234567890")) // ۲۵ کاراکتر
        assertFalse(isValidIranIban("IR7782015000000123456789012")) // ۲۷ کاراکتر
        assertFalse(isValidIranIban("IR77A201500000012345678901")) // حرف وسط رقم‌ها
        assertFalse(isValidIranIban(""))
    }

    @Test fun normalizeAndFormatIban() {
        assertEquals("IR778201500000012345678901", normalizeIban("IR77 8201 5000 0001 2345 6789 01"))
        assertEquals("IR778201500000012345678901", normalizeIban("778201500000012345678901"))
        assertEquals("", normalizeIban(""))
        assertEquals("IR77 8201 5000 0001 2345 6789 01", formatIban("IR778201500000012345678901"))
        assertEquals("", formatIban(""))
        // بیش از ۲۲ رقم بریده می‌شود.
        assertEquals("IR778201500000012345678901", normalizeIban("IR77820150000001234567890199"))
    }

    // ── انقضا MM/YY ──
    @Test fun expiryAcceptsCurrentAndFutureMonths() {
        assertTrue(isValidExpiryNotPast("12/26", 2026, 12))
        assertTrue(isValidExpiryNotPast("01/27", 2026, 12))
        assertTrue(isValidExpiryNotPast("06/30", 2026, 12))
    }

    @Test fun expiryRejectsPastMonths() {
        assertFalse(isValidExpiryNotPast("11/26", 2026, 12))
        assertFalse(isValidExpiryNotPast("01/26", 2026, 12))
        assertFalse(isValidExpiryNotPast("12/25", 2026, 12))
    }

    @Test fun expiryRejectsBadFormat() {
        assertFalse(isValidExpiryNotPast("13/27", 2026, 12))
        assertFalse(isValidExpiryNotPast("00/27", 2026, 12))
        assertFalse(isValidExpiryNotPast("1/27", 2026, 12))
        assertFalse(isValidExpiryNotPast("12/2026", 2026, 12))
        assertFalse(isValidExpiryNotPast("12-27", 2026, 12))
        assertFalse(isValidExpiryNotPast("", 2026, 12))
    }

    // ── ماسک ──
    @Test fun maskingShowsOnlyLastFour() {
        assertEquals("•••• 1111", maskCardNumber("4111111111111111"))
        assertEquals("•••• 1111", maskCardNumber("4111 1111 1111 1111"))
        assertEquals("••••", maskCardNumber("123"))
        assertEquals("IR•••• 8901", maskIban("IR778201500000012345678901"))
        assertEquals("••••", maskIban(""))
    }

    // ── رفت‌وبرگشت payload ──
    @Test fun payloadRoundTripKeepsBankFields() {
        val p = ItemPayload(
            kind = ItemKind.Card,
            title = "ملی",
            bankName = "بانک ملی",
            cardHolder = "ناصر سلیمانی",
            cardNumber = "4111111111111111",
            cardExpiry = "12/28",
            cardCvv = "123",
            cardPin = "1234",
            iban = "IR778201500000012345678901",
            accountNumber = "0123456789",
            mobileBank = "همراه‌بانک ملی — 09160000000",
            branch = "شعبهٔ کیانپارس اهواز",
        )
        val back = ItemPayload.fromBytes(p.toBytes())
        assertEquals(p.iban, back.iban)
        assertEquals(p.accountNumber, back.accountNumber)
        assertEquals(p.mobileBank, back.mobileBank)
        assertEquals(p.branch, back.branch)
        assertEquals(p, back)
    }

    @Test fun oldPayloadWithoutBankFieldsParsesWithEmptyDefaults() {
        val o = JSONObject()
            .put("kind", "card")
            .put("title", "Old")
            .put("cardNumber", "4111111111111111")
        val back = ItemPayload.fromBytes(o.toString().toByteArray(Charsets.UTF_8))
        assertEquals("", back.iban)
        assertEquals("", back.accountNumber)
        assertEquals("", back.mobileBank)
        assertEquals("", back.branch)
        assertEquals("4111111111111111", back.cardNumber)
    }

    @Test fun emptyBankFieldsAreOmittedFromJson() {
        val json = JSONObject(String(ItemPayload(kind = ItemKind.Card, title = "T").toBytes(), Charsets.UTF_8))
        assertFalse(json.has("iban"))
        assertFalse(json.has("accountNumber"))
        assertFalse(json.has("mobileBank"))
        assertFalse(json.has("branch"))
    }
}
