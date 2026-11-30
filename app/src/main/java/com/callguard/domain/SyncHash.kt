package com.callguard.domain

object SyncHash {
    fun of(entries: List<BlocklistEntry>): String = Digests.sha256(BlocklistTxt.renderSanitized(entries))

    /**
     * An empty list that has never been synced is clean.
     * Any later edit of the sanitized upload text becomes dirty. Private notes do not.
     */
    fun isDirty(entries: List<BlocklistEntry>, lastSyncedHash: String?): Boolean {
        if (lastSyncedHash == null) return entries.isNotEmpty()
        return of(entries) != lastSyncedHash
    }
}

object IsoTimes {
    fun format(millis: Long): String {
        val instant = java.time.Instant.ofEpochMilli(millis).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        return java.time.format.DateTimeFormatter.ISO_INSTANT.format(instant)
    }
}
