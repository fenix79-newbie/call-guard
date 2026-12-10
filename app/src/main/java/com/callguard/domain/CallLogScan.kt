package com.callguard.domain

/** One row from the system call log. Outgoing calls are filtered out before this point or by [CallLogScan]. */
data class RawCall(val number: String?, val type: Int, val atMillis: Long)

data class RecentCaller(
    val number: String,
    val lastAtMillis: Long,
    val count: Int,
    val lastType: Int,
)

object CallLogTypes {
    const val INCOMING = 1
    const val OUTGOING = 2
    const val MISSED = 3
    const val REJECTED = 5
    const val BLOCKED = 6

    val INTERESTING = setOf(INCOMING, MISSED, REJECTED, BLOCKED)
}

object CallLogScan {
    const val DEFAULT_LIMIT = 30

    /**
     * Missed, rejected, blocked and answered incoming calls from numbers that are not contacts,
     * one row per number, newest first. Hidden numbers and emergency codes are left out.
     */
    fun recentUnknown(
        rows: List<RawCall>,
        isKnown: (String) -> Boolean,
        limit: Int = DEFAULT_LIMIT,
    ): List<RecentCaller> {
        val grouped = linkedMapOf<String, MutableList<RawCall>>()
        for (row in rows.sortedByDescending { it.atMillis }) {
            if (row.type !in CallLogTypes.INTERESTING) continue
            val raw = row.number?.takeIf { it.isNotBlank() } ?: continue
            if (EmergencyNumbers.isProtectedNumber(raw)) continue
            val number = PhoneNormalizer.normalize(raw).e164OrNull ?: continue
            if (EmergencyNumbers.isProtectedNumber(number)) continue
            grouped.getOrPut(number) { mutableListOf() }.add(row)
        }
        return grouped.entries
            .filterNot { isKnown(it.key) }
            .map { (number, calls) ->
                RecentCaller(number, calls.first().atMillis, calls.size, calls.first().type)
            }
            .sortedByDescending { it.lastAtMillis }
            .take(limit)
    }
}
