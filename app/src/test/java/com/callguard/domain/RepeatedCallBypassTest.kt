package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class RepeatedCallBypassTest {
    @Test
    fun sameNumberWithinThreeMinutesIsAllowedThenBlockedAgain() {
        val store = MemoryBlocklist()
        store.upsert(entry("+60123456789", "scam"))
        val recent = MemoryRecent()
        val pipeline = pipeline(store, recent, repeated = true)
        val start = 10_000_000L

        val first = pipeline.screen("012-345 6789", isContact = false, nowMillis = start)
        assertEquals(DecisionReason.LOCAL_BLOCKLIST, first.reason)

        val inside = pipeline.screen("60123456789", isContact = false, nowMillis = start + ScreeningEngine.REPEATED_WINDOW_MS)
        assertEquals(DecisionReason.REPEATED_CALL, inside.reason)
        assertEquals(DecisionAction.ALLOW, inside.action)

        val outside = pipeline.screen(
            "+60 12 345 6789",
            isContact = false,
            nowMillis = start + ScreeningEngine.REPEATED_WINDOW_MS + ScreeningEngine.REPEATED_WINDOW_MS + 1,
        )
        assertEquals(DecisionReason.LOCAL_BLOCKLIST, outside.reason)
    }

    @Test
    fun bypassCanBeTurnedOff() {
        val store = MemoryBlocklist()
        store.upsert(entry("+60123456789", "spam"))
        val pipeline = pipeline(store, MemoryRecent(), repeated = false)
        val start = 5_000L
        pipeline.screen("0123456789", false, start)
        val second = pipeline.screen("0123456789", false, start + 1_000)
        assertEquals(DecisionReason.LOCAL_BLOCKLIST, second.reason)
    }

    private fun pipeline(store: MemoryBlocklist, recent: MemoryRecent, repeated: Boolean) = ScreeningPipeline(
        blocklist = store,
        recentCalls = recent,
        history = MemoryHistory(),
        rules = { RuleSnapshot() },
        settings = {
            ScreeningSettings(
                repeatedCallBypassEnabled = repeated,
                contactsWhitelistEnabled = false,
            )
        },
        penipu = PenipuGateway { null },
    )
}
