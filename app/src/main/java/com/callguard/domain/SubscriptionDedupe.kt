package com.callguard.domain

/** A local number that was moved into a subscription list. Kept so it can be restored. */
data class MergedRecord(val entry: BlocklistEntry, val mergedAt: Long)

object SubscriptionDedupe {
    /**
     * Local entries that an enabled subscription already covers and that were already uploaded.
     * Never touches PenipuMY entries, contacts, emergency numbers, numbers the user pinned back,
     * or anything not yet synced.
     */
    fun removable(
        local: List<BlocklistEntry>,
        subscriptionNumbers: Set<String>,
        synced: Set<String>,
        pinned: Set<String>,
        inContacts: (String) -> Boolean,
    ): List<BlocklistEntry> {
        if (subscriptionNumbers.isEmpty()) return emptyList()
        return local.filter { entry ->
            entry.source != Sources.PENIPU &&
                entry.number in subscriptionNumbers &&
                entry.number in synced &&
                entry.number !in pinned &&
                !EmergencyNumbers.isProtectedNumber(entry.number) &&
                !inContacts(entry.number)
        }
    }

    /**
     * The hash to store after removing synced entries. When the list was clean before, it stays clean.
     * When it had unsynced edits, the old hash is kept so those edits still upload.
     */
    fun hashAfterRemoval(
        wasClean: Boolean,
        remaining: List<BlocklistEntry>,
        lastSyncedHash: String?,
        inContacts: (String) -> Boolean,
    ): String? {
        if (!wasClean) return lastSyncedHash
        return SyncHash.of(UploadPolicy.forPrivateSync(remaining, inContacts))
    }
}

/** Persisted state of the merge: what moved, and what the user pinned back. */
data class MergedState(
    val records: List<MergedRecord> = emptyList(),
    val pinned: Set<String> = emptySet(),
)

object MergedLog {
    const val MAX_RECORDS = 500

    fun add(state: MergedState, entries: List<BlocklistEntry>, atMillis: Long): MergedState {
        val numbers = entries.map { it.number }.toSet()
        val kept = state.records.filterNot { it.entry.number in numbers }
        val next = (kept + entries.map { MergedRecord(it, atMillis) }).takeLast(MAX_RECORDS)
        return state.copy(records = next)
    }

    /** Restoring pins the number so the next merge does not remove it again. */
    fun restore(state: MergedState, number: String): Pair<MergedState, BlocklistEntry?> {
        val record = state.records.firstOrNull { it.entry.number == number } ?: return state to null
        val next = state.copy(
            records = state.records.filterNot { it.entry.number == number },
            pinned = state.pinned + number,
        )
        return next to record.entry
    }

    fun encode(state: MergedState): String = JsonMini.encode(
        mapOf(
            "pinned" to state.pinned.sorted(),
            "records" to state.records.map { rec ->
                mapOf(
                    "number" to rec.entry.number,
                    "category" to rec.entry.category,
                    "note" to rec.entry.note,
                    "addedAt" to rec.entry.addedAt,
                    "source" to rec.entry.source,
                    "mergedAt" to rec.mergedAt,
                )
            },
        ),
    )

    fun decode(raw: String?): MergedState {
        if (raw.isNullOrBlank()) return MergedState()
        val root = try {
            JsonMini.parseObject(raw)
        } catch (_: Exception) {
            null
        } ?: return MergedState()
        val pinned = JsonMini.array(root, "pinned").orEmpty().mapNotNull { it as? String }.toSet()
        val records = JsonMini.array(root, "records").orEmpty().mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val obj = map as Map<String, Any?>
            val number = JsonMini.str(obj, "number") ?: return@mapNotNull null
            MergedRecord(
                entry = BlocklistEntry(
                    number = number,
                    category = JsonMini.str(obj, "category").orEmpty().ifBlank { "other" },
                    note = JsonMini.str(obj, "note").orEmpty(),
                    addedAt = JsonMini.str(obj, "addedAt").orEmpty(),
                    source = JsonMini.str(obj, "source").orEmpty().ifBlank { Sources.USER },
                ),
                mergedAt = JsonMini.long(obj, "mergedAt") ?: 0L,
            )
        }
        return MergedState(records, pinned)
    }
}
