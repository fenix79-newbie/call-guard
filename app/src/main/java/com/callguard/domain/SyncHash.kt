package com.callguard.domain

import java.security.MessageDigest

object SyncHash {
    fun of(entries: List<BlocklistEntry>): String {
        val csv = BlocklistCsv.render(entries)
        val digest = MessageDigest.getInstance("SHA-256").digest(csv.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * An empty list that has never been synced is clean.
     * Any later edit changes the canonical CSV hash and becomes dirty.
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
