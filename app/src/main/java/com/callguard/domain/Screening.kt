package com.callguard.domain

enum class BlockMode {
    REJECT_AND_SILENCE,
    SILENCE_ONLY,
}

enum class DecisionAction {
    ALLOW,
    BLOCK,
}

enum class DecisionReason {
    SCREENING_DISABLED,
    EMERGENCY,
    ALLOWLIST,
    TEMPORARY_ALLOW,
    CONTACT_WHITELIST,
    REPEATED_CALL,
    LOCAL_BLOCKLIST,
    HIDDEN_NUMBER,
    NON_MALAYSIA_INTERNATIONAL,
    PREFIX_RULE,
    REGEX_RULE,
    REMOTE_RULE,
    PENIPU,
    DEFAULT_ALLOW,
}

data class ScreeningSettings(
    val screeningEnabled: Boolean = true,
    val contactsWhitelistEnabled: Boolean = true,
    val readContactsGranted: Boolean = false,
    val repeatedCallBypassEnabled: Boolean = true,
    val blockHiddenNumbers: Boolean = false,
    val blockNonMalaysiaInternational: Boolean = false,
    val penipuEnabled: Boolean = false,
    val penipuThreshold: Int = PenipuPolicy.DEFAULT_THRESHOLD,
    val blockMode: BlockMode = BlockMode.REJECT_AND_SILENCE,
    val postCallPromptEnabled: Boolean = true,
    val temporaryAllowUntilMillis: Long = 0L,
)

data class ScreeningDecision(
    val action: DecisionAction,
    val reason: DecisionReason,
    val normalizedNumber: String?,
    val hidden: Boolean,
    val matchedRule: String? = null,
    val penipuScore: Int? = null,
    val autoBlock: AutoBlock? = null,
)

data class ScreeningFacts(
    val phone: PhoneId,
    val isContact: Boolean,
    val nowMillis: Long,
    val recentCallAtMillis: Long?,
    val settings: ScreeningSettings,
    val localNumbers: Set<String>,
    val prefixes: List<String>,
    val regexes: List<String>,
    val remoteNumbers: Set<String>,
    val remotePrefixes: List<String>,
    val remoteRegexes: List<String> = emptyList(),
    val allowNumbers: Set<String> = emptySet(),
    val temporaryAllowUntilMillis: Long = 0L,
)

object ScreeningEngine {
    const val REPEATED_WINDOW_MS = 3 * 60 * 1000L

    /**
     * [penipu] is invoked only when every earlier rule has allowed the call.
     * A local blocklist hit therefore never reaches the network.
     */
    fun decide(
        facts: ScreeningFacts,
        penipu: (String) -> PenipuPhoneReport? = { null },
    ): ScreeningDecision {
        val settings = facts.settings
        val number = facts.phone.e164OrNull
        val hidden = facts.phone is PhoneId.Hidden

        fun allow(reason: DecisionReason) = ScreeningDecision(
            action = DecisionAction.ALLOW,
            reason = reason,
            normalizedNumber = number,
            hidden = hidden,
        )

        fun block(
            reason: DecisionReason,
            matched: String? = null,
            score: Int? = null,
            auto: AutoBlock? = null,
        ) = ScreeningDecision(
            action = DecisionAction.BLOCK,
            reason = reason,
            normalizedNumber = number,
            hidden = hidden,
            matchedRule = matched,
            penipuScore = score,
            autoBlock = auto,
        )

        if (!settings.screeningEnabled) return allow(DecisionReason.SCREENING_DISABLED)

        if (EmergencyNumbers.matches(facts.phone)) return allow(DecisionReason.EMERGENCY)

        val keys = buildSet {
            number?.let { add(it) }
            EmergencyNumbers.lookupKey(facts.phone)?.let { add(it) }
        }
        if (keys.any { it in facts.allowNumbers }) return allow(DecisionReason.ALLOWLIST)

        val until = facts.temporaryAllowUntilMillis.takeIf { it > 0L } ?: settings.temporaryAllowUntilMillis
        if (until > facts.nowMillis) return allow(DecisionReason.TEMPORARY_ALLOW)

        if (settings.contactsWhitelistEnabled &&
            settings.readContactsGranted &&
            facts.isContact &&
            number != null
        ) {
            return allow(DecisionReason.CONTACT_WHITELIST)
        }

        if (settings.repeatedCallBypassEnabled && number != null && facts.recentCallAtMillis != null) {
            val delta = facts.nowMillis - facts.recentCallAtMillis
            if (delta in 0..REPEATED_WINDOW_MS) return allow(DecisionReason.REPEATED_CALL)
        }

        if (number != null && number in facts.localNumbers) {
            return block(DecisionReason.LOCAL_BLOCKLIST)
        }

        if (hidden && settings.blockHiddenNumbers) return block(DecisionReason.HIDDEN_NUMBER)

        if (PhoneNormalizer.isNonMalaysiaInternational(facts.phone) && settings.blockNonMalaysiaInternational) {
            return block(DecisionReason.NON_MALAYSIA_INTERNATIONAL)
        }

        if (number != null) {
            facts.prefixes.firstOrNull { PrefixMatcher.matches(number, it) }?.let {
                return block(DecisionReason.PREFIX_RULE, matched = it)
            }
            facts.regexes.firstOrNull { RuleMatch.regex(it, number) }?.let {
                return block(DecisionReason.REGEX_RULE, matched = it)
            }
            if (number in facts.remoteNumbers) return block(DecisionReason.REMOTE_RULE)
            facts.remotePrefixes.firstOrNull { PrefixMatcher.matches(number, it) }?.let {
                return block(DecisionReason.REMOTE_RULE, matched = it)
            }
            facts.remoteRegexes.firstOrNull { RuleMatch.regex(it, number) }?.let {
                return block(DecisionReason.REMOTE_RULE, matched = it)
            }
        }

        if (settings.penipuEnabled && number != null) {
            val report = penipu(number)
            if (report != null) {
                val auto = PenipuPolicy.autoBlock(report, number, settings.penipuThreshold)
                if (auto != null) {
                    return block(DecisionReason.PENIPU, score = report.score, auto = auto)
                }
            }
        }

        return allow(DecisionReason.DEFAULT_ALLOW)
    }
}

object PostCallPolicy {
    /** Incoming, not a saved contact, not blocked, and we have a real number to store. */
    fun shouldOffer(decision: ScreeningDecision, isContact: Boolean, promptEnabled: Boolean): Boolean {
        if (!promptEnabled || isContact) return false
        if (decision.action != DecisionAction.ALLOW) return false
        if (decision.normalizedNumber == null) return false
        if (decision.reason == DecisionReason.CONTACT_WHITELIST) return false
        if (decision.reason == DecisionReason.SCREENING_DISABLED) return false
        if (decision.reason == DecisionReason.EMERGENCY) return false
        if (decision.reason == DecisionReason.ALLOWLIST) return false
        return true
    }
}

/** TelephonyManager call-state values. IDLE=0, RINGING=1, OFFHOOK=2. */
object CallStates {
    const val IDLE = 0
    const val RINGING = 1
    const val OFFHOOK = 2

    fun ended(previous: Int, current: Int): Boolean {
        return current == IDLE && (previous == RINGING || previous == OFFHOOK)
    }
}
