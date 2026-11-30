package com.callguard.domain

/** Malaysian emergency short codes that must never be blocked or published. */
object EmergencyNumbers {
    val CODES = setOf("999", "112", "994", "991")

    fun matches(phone: PhoneId): Boolean = lookupKey(phone) in CODES

    fun isProtectedNumber(number: String): Boolean {
        if (lookupKey(PhoneNormalizer.normalize(number)) in CODES) return true
        val digits = number.filter { it.isDigit() }.trimStart('0')
        return digits in CODES
    }

    fun lookupKey(phone: PhoneId): String? = when (phone) {
        is PhoneId.Hidden -> null
        is PhoneId.Number -> nationalKey(phone.e164)
        is PhoneId.Unparsed -> digitsKey(phone.raw)
    }

    private fun nationalKey(e164: String): String? {
        if (!e164.startsWith("+60")) return null
        val nsn = e164.removePrefix("+60").trimStart('0')
        return nsn.takeIf { it in CODES }
    }

    private fun digitsKey(raw: String): String? {
        val digits = raw.filter { it.isDigit() }
        if (digits in CODES) return digits
        if (digits.startsWith("60")) {
            val nsn = digits.removePrefix("60").trimStart('0')
            if (nsn in CODES) return nsn
        }
        val trimmed = digits.trimStart('0')
        if (trimmed in CODES) return trimmed
        return null
    }
}

object Sources {
    const val USER = "user"
    const val PENIPU = "penipumy"
}

object ReportReasons {
    val ALLOWED = setOf("scam", "telemarketer", "spam", "other")

    fun normalize(raw: String): String {
        val slug = BlocklistCsv.slug(raw)
        return if (slug in ALLOWED) slug else "other"
    }
}

object UploadPolicy {
    fun forPrivateSync(entries: List<BlocklistEntry>, inContacts: (String) -> Boolean): List<BlocklistEntry> {
        return entries.filter { entry ->
            !inContacts(entry.number) && !EmergencyNumbers.isProtectedNumber(entry.number)
        }
    }

    fun forCommunity(entries: List<BlocklistEntry>, inContacts: (String) -> Boolean): List<BlocklistEntry> {
        return forPrivateSync(entries, inContacts).filter { it.source != Sources.PENIPU }
    }
}
