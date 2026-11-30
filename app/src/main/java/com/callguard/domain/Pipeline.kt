package com.callguard.domain

data class HistoryEntry(
    val number: String?,
    val action: DecisionAction,
    val reason: DecisionReason,
    val atMillis: Long,
    val penipuScore: Int?,
)

interface BlocklistStore {
    fun snapshot(): List<BlocklistEntry>
    fun lastSyncedHash(): String?
    fun upsert(entry: BlocklistEntry)
    fun remove(number: String)
    fun replace(entries: List<BlocklistEntry>, lastSyncedHash: String?)
}

interface RecentCallLog {
    fun lastSeen(number: String): Long?
    fun record(number: String, atMillis: Long)
}

interface HistorySink {
    fun record(entry: HistoryEntry)
}

fun interface SettingsSource {
    fun current(): ScreeningSettings
}

fun interface PenipuGateway {
    fun lookup(number: String): PenipuPhoneReport?
}

class ScreeningPipeline(
    private val blocklist: BlocklistStore,
    private val recentCalls: RecentCallLog,
    private val history: HistorySink,
    private val rules: () -> RuleSnapshot,
    private val settings: SettingsSource,
    private val penipu: PenipuGateway,
    private val allowlist: () -> Set<String> = { emptySet() },
) {
    fun screen(
        raw: String?,
        isContact: Boolean,
        nowMillis: Long,
        readContactsGranted: Boolean? = null,
    ): ScreeningDecision = evaluate(raw, isContact, nowMillis, readContactsGranted, commit = true)

    /** Same rules as [screen], without writing the blocklist, history, or recent-call log. */
    fun simulate(
        raw: String?,
        isContact: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
        readContactsGranted: Boolean? = null,
    ): ScreeningDecision = evaluate(raw, isContact, nowMillis, readContactsGranted, commit = false)

    private fun evaluate(
        raw: String?,
        isContact: Boolean,
        nowMillis: Long,
        readContactsGranted: Boolean?,
        commit: Boolean,
    ): ScreeningDecision {
        val current = settings.current().let { base ->
            if (readContactsGranted == null) base else base.copy(readContactsGranted = readContactsGranted)
        }
        val phone = PhoneNormalizer.normalize(raw)
        val number = phone.e164OrNull
        val rule = rules()
        val decision = ScreeningEngine.decide(
            ScreeningFacts(
                phone = phone,
                isContact = isContact,
                nowMillis = nowMillis,
                recentCallAtMillis = number?.let { recentCalls.lastSeen(it) },
                settings = current,
                localNumbers = blocklist.snapshot().map { it.number }.toSet(),
                prefixes = rule.prefixes,
                regexes = rule.regexes,
                remoteNumbers = rule.remoteNumbers,
                remotePrefixes = rule.remotePrefixes,
                remoteRegexes = rule.remoteRegexes,
                allowNumbers = allowlist(),
                temporaryAllowUntilMillis = current.temporaryAllowUntilMillis,
            ),
        ) { queried ->
            if (!current.penipuEnabled) null else penipu.lookup(queried)
        }
        if (!commit) return decision
        val auto = decision.autoBlock
        if (auto != null) {
            blocklist.upsert(
                BlocklistEntry(
                    number = auto.number,
                    category = auto.category,
                    note = auto.note,
                    addedAt = IsoTimes.format(nowMillis),
                    source = Sources.PENIPU,
                ),
            )
        }
        if (number != null) recentCalls.record(number, nowMillis)
        history.record(
            HistoryEntry(
                number = number,
                action = decision.action,
                reason = decision.reason,
                atMillis = nowMillis,
                penipuScore = decision.penipuScore,
            ),
        )
        return decision
    }
}
