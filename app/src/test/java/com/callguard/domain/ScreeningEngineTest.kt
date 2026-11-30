package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ScreeningEngineTest {
    private val number = "+60123456789"
    private val flagged = PenipuPhoneReport("0123456789", spam = false, fraud = true, score = 80, level = "HIGH")

    @Test
    fun contactsWhitelistBeatsBlocklistWhenPermissionIsGranted() {
        val decision = decide(
            settings = base().copy(contactsWhitelistEnabled = true, readContactsGranted = true),
            isContact = true,
            local = setOf(number),
        )
        assertEquals(DecisionReason.CONTACT_WHITELIST, decision.reason)
        assertEquals(DecisionAction.ALLOW, decision.action)
    }

    @Test
    fun contactFlagIsIgnoredWithoutReadContacts() {
        val decision = decide(
            settings = base().copy(contactsWhitelistEnabled = true, readContactsGranted = false),
            isContact = true,
            local = setOf(number),
        )
        assertEquals(DecisionReason.LOCAL_BLOCKLIST, decision.reason)
    }

    @Test
    fun localBlocklistBeatsPrefixRemoteAndPenipu() {
        val hits = AtomicInteger()
        val decision = ScreeningEngine.decide(
            facts(
                settings = base().copy(penipuEnabled = true),
                local = setOf(number),
                prefixes = listOf("012"),
                remote = setOf(number),
            ),
        ) {
            hits.incrementAndGet()
            flagged
        }
        assertEquals(DecisionReason.LOCAL_BLOCKLIST, decision.reason)
        assertEquals(0, hits.get())
    }

    @Test
    fun customPrefixBeatsRemoteList() {
        val decision = decide(
            prefixes = listOf("012"),
            remote = setOf(number),
        )
        assertEquals(DecisionReason.PREFIX_RULE, decision.reason)
    }

    @Test
    fun regexAndQuickToggles() {
        val hidden = decide(raw = null, settings = base().copy(blockHiddenNumbers = true))
        assertEquals(DecisionReason.HIDDEN_NUMBER, hidden.reason)

        val shown = decide(raw = null, settings = base().copy(blockHiddenNumbers = false))
        assertEquals(DecisionReason.DEFAULT_ALLOW, shown.reason)

        val intl = decide(
            raw = "+14155552671",
            settings = base().copy(blockNonMalaysiaInternational = true),
        )
        assertEquals(DecisionReason.NON_MALAYSIA_INTERNATIONAL, intl.reason)

        val localIntl = decide(
            raw = "0123456789",
            settings = base().copy(blockNonMalaysiaInternational = true),
        )
        assertEquals(DecisionReason.DEFAULT_ALLOW, localIntl.reason)

        val regex = decide(regexes = listOf("^\\+6012\\d+$"))
        assertEquals(DecisionReason.REGEX_RULE, regex.reason)
        assertEquals(DecisionReason.DEFAULT_ALLOW, decide(regexes = listOf("(")).reason)
    }

    @Test
    fun remoteRuleBeatsPenipuLookup() {
        val hits = AtomicInteger()
        val decision = ScreeningEngine.decide(
            facts(settings = base().copy(penipuEnabled = true), remote = setOf(number)),
        ) {
            hits.incrementAndGet()
            flagged
        }
        assertEquals(DecisionReason.REMOTE_RULE, decision.reason)
        assertEquals(0, hits.get())
    }

    @Test
    fun penipuIsLastAndOnlyThen() {
        val decision = ScreeningEngine.decide(
            facts(settings = base().copy(penipuEnabled = true, penipuThreshold = 40)),
        ) { flagged }
        assertEquals(DecisionReason.PENIPU, decision.reason)
        assertEquals(80, decision.penipuScore)
        assertEquals("scam", decision.autoBlock?.category)
        assertEquals("PenipuMY score=80", decision.autoBlock?.note)
    }

    @Test
    fun screeningOffAllowsWithoutLookup() {
        val hits = AtomicInteger()
        val decision = ScreeningEngine.decide(
            facts(settings = base().copy(screeningEnabled = false, penipuEnabled = true), local = setOf(number)),
        ) {
            hits.incrementAndGet()
            flagged
        }
        assertEquals(DecisionReason.SCREENING_DISABLED, decision.reason)
        assertEquals(0, hits.get())
        assertNull(decision.autoBlock)
    }

    @Test
    fun callEndTransitionAndPostCallOffer() {
        assertEquals(true, CallStates.ended(CallStates.RINGING, CallStates.IDLE))
        assertEquals(true, CallStates.ended(CallStates.OFFHOOK, CallStates.IDLE))
        assertEquals(false, CallStates.ended(CallStates.IDLE, CallStates.IDLE))
        assertEquals(false, CallStates.ended(CallStates.RINGING, CallStates.OFFHOOK))

        val allowed = decide()
        assertEquals(true, PostCallPolicy.shouldOffer(allowed, isContact = false, promptEnabled = true))
        assertEquals(false, PostCallPolicy.shouldOffer(allowed, isContact = true, promptEnabled = true))
        val blocked = decide(local = setOf(number))
        assertEquals(false, PostCallPolicy.shouldOffer(blocked, isContact = false, promptEnabled = true))
    }

    private fun base() = ScreeningSettings(
        repeatedCallBypassEnabled = false,
        penipuEnabled = false,
    )

    private fun decide(
        raw: String? = "0123456789",
        settings: ScreeningSettings = base(),
        isContact: Boolean = false,
        local: Set<String> = emptySet(),
        prefixes: List<String> = emptyList(),
        regexes: List<String> = emptyList(),
        remote: Set<String> = emptySet(),
    ): ScreeningDecision = ScreeningEngine.decide(
        facts(raw, settings, isContact, local, prefixes, regexes, remote),
    )

    private fun facts(
        raw: String? = "0123456789",
        settings: ScreeningSettings = base(),
        isContact: Boolean = false,
        local: Set<String> = emptySet(),
        prefixes: List<String> = emptyList(),
        regexes: List<String> = emptyList(),
        remote: Set<String> = emptySet(),
    ) = ScreeningFacts(
        phone = PhoneNormalizer.normalize(raw),
        isContact = isContact,
        nowMillis = 1_000_000L,
        recentCallAtMillis = null,
        settings = settings,
        localNumbers = local,
        prefixes = prefixes,
        regexes = regexes,
        remoteNumbers = remote,
        remotePrefixes = emptyList(),
    )
}
