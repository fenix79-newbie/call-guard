package com.callguard.domain

/**
 * A phone identity after normalization.
 * Malaysian national, `60`, and `+60` forms collapse to the same E.164 value.
 */
sealed class PhoneId {
    data class Number(val e164: String) : PhoneId()
    data object Hidden : PhoneId()
    data class Unparsed(val raw: String) : PhoneId()

    val e164OrNull: String?
        get() = (this as? Number)?.e164
}

object PhoneNormalizer {
    private val hiddenTokens = setOf(
        "private",
        "unknown",
        "restricted",
        "anonymous",
        "unavailable",
        "withheld",
        "null",
        "none",
        "blocked",
        "hidden",
        "empty",
        "-1",
        "-2",
    )

    fun normalize(raw: String?): PhoneId {
        if (raw == null) return PhoneId.Hidden
        var trimmed = raw.trim().removePrefix("\uFEFF")
        if (trimmed.startsWith("tel:", ignoreCase = true)) {
            trimmed = trimmed.substring(4).trim()
        }
        if (trimmed.isEmpty()) return PhoneId.Hidden
        if (hiddenTokens.contains(trimmed.lowercase())) return PhoneId.Hidden

        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return PhoneId.Hidden
        val e164 = toE164(digits) ?: return PhoneId.Unparsed(trimmed)
        return PhoneId.Number(e164)
    }

    fun isMalaysia(e164: String): Boolean = e164.startsWith("+60")

    fun isNonMalaysiaInternational(phone: PhoneId): Boolean {
        val e164 = phone.e164OrNull ?: return false
        return !isMalaysia(e164)
    }

    /**
     * Digits only. Leading `00` is an international dial prefix.
     * A leading `0` is the Malaysian trunk prefix.
     * `600…` means the country code was combined with that trunk zero (`+60 0…`).
     */
    internal fun toE164(digits: String): String? {
        var d = digits
        if (d.startsWith("00") && d.length > 4) d = d.drop(2)
        if (d.startsWith("0")) d = "60" + d.drop(1)
        if (d.startsWith("600") && d.length > 3) d = "60" + d.drop(3)
        if (d.length < 8 || d.length > 15) return null
        return "+$d"
    }
}

object PrefixMatcher {
    /** Digit prefix comparable with an E.164 number, Malaysian trunk `0` rewritten to `60`. */
    fun digitsKey(raw: String): String? {
        var body = raw.trim()
        if (body.startsWith("prefix:", ignoreCase = true)) body = body.substring(7).trim()
        body = body.removeSuffix("*").trim()
        val digits = body.filter { it.isDigit() }
        if (digits.isEmpty()) return null
        var d = digits
        if (d.startsWith("00") && d.length > 2) d = d.drop(2)
        if (d.startsWith("0")) d = "60" + d.drop(1)
        if (d.startsWith("600") && d.length > 3) d = "60" + d.drop(3)
        return d.takeIf { it.isNotEmpty() }
    }

    fun matches(e164: String, prefixRaw: String): Boolean {
        val key = digitsKey(prefixRaw) ?: return false
        return e164.filter { it.isDigit() }.startsWith(key)
    }
}
