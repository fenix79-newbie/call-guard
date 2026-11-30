package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNormalizerTest {
    @Test
    fun malaysianMobileFormsCollapse() {
        val expected = "+60123456789"
        assertEquals(expected, e164("+60 12-345 6789"))
        assertEquals(expected, e164("60123456789"))
        assertEquals(expected, e164("0123456789"))
        assertEquals(expected, e164("012-345 6789"))
        assertEquals(expected, e164("tel:+60123456789"))
        assertEquals(expected, e164("+600123456789"))
        assertEquals(expected, e164("0060123456789"))
    }

    @Test
    fun malaysianLandlines() {
        assertEquals("+60321612345", e164("03-2161 2345"))
        assertEquals("+60321612345", e164("+60321612345"))
        assertEquals("+6041234567", e164("04-123 4567"))
        assertEquals("+6082123456", e164("082-123456"))
        assertEquals("+6088123456", e164("088-123456"))
        assertEquals("+6091234567", e164("09-123 4567"))
    }

    @Test
    fun longerMobilePrefix011() {
        assertEquals("+601112345678", e164("011-1234 5678"))
        assertEquals("+60141234567", e164("014-123 4567"))
    }

    @Test
    fun internationalNumbersStayInternational() {
        assertEquals("+14155552671", e164("+1 (415) 555-2671"))
        assertEquals("+14155552671", e164("0014155552671"))
        assertEquals("+441234567890", e164("+44 1234 567890"))
        assertTrue(PhoneNormalizer.isNonMalaysiaInternational(PhoneNormalizer.normalize("+14155552671")))
        assertTrue(!PhoneNormalizer.isNonMalaysiaInternational(PhoneNormalizer.normalize("0123456789")))
    }

    @Test
    fun hiddenAndPrivate() {
        assertTrue(PhoneNormalizer.normalize(null) is PhoneId.Hidden)
        assertTrue(PhoneNormalizer.normalize("") is PhoneId.Hidden)
        assertTrue(PhoneNormalizer.normalize("   ") is PhoneId.Hidden)
        assertTrue(PhoneNormalizer.normalize("Private") is PhoneId.Hidden)
        assertTrue(PhoneNormalizer.normalize("unknown") is PhoneId.Hidden)
        assertTrue(PhoneNormalizer.normalize("restricted") is PhoneId.Hidden)
        assertTrue(PhoneNormalizer.normalize("anonymous") is PhoneId.Hidden)
        assertTrue(PhoneNormalizer.normalize("-1") is PhoneId.Hidden)
    }

    @Test
    fun prefixesMatchNationalAndE164() {
        val number = "+601112345678"
        assertTrue(PrefixMatcher.matches(number, "011"))
        assertTrue(PrefixMatcher.matches(number, "+6011*"))
        assertTrue(PrefixMatcher.matches(number, "prefix:6011"))
        assertTrue(PrefixMatcher.matches("+60321612345", "03"))
        assertTrue(!PrefixMatcher.matches("+60123456789", "011"))
        assertNull(PrefixMatcher.digitsKey("regex:nope"))
    }

    private fun e164(raw: String): String {
        val phone = PhoneNormalizer.normalize(raw)
        assertTrue(phone is PhoneId.Number)
        return (phone as PhoneId.Number).e164
    }
}
