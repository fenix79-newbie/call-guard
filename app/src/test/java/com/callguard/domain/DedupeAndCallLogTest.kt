package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DedupeAndCallLogTest {
    private fun entry(number: String, source: String = Sources.USER) =
        BlocklistEntry(number, "scam", "note", "2026-12-01T00:00:00Z", source)

    private val none: (String) -> Boolean = { false }

    @Test
    fun removesOnlySyncedNumbersTheSubscriptionAlreadyHas() {
        val local = listOf(entry("+60123456789"), entry("+60111111111"), entry("+60122222222"))
        val removable = SubscriptionDedupe.removable(
            local = local,
            subscriptionNumbers = setOf("+60123456789", "+60111111111"),
            synced = setOf("+60123456789", "+60122222222"),
            pinned = emptySet(),
            inContacts = none,
        )
        assertEquals(listOf("+60123456789"), removable.map { it.number })
    }

    @Test
    fun neverTouchesPenipuContactsEmergencyOrPinnedNumbers() {
        val local = listOf(
            entry("+60123456789", Sources.PENIPU),
            entry("+60111111111"),
            entry("+60122222222"),
            entry("999"),
        )
        val all = local.map { it.number }.toSet()
        val removable = SubscriptionDedupe.removable(
            local = local,
            subscriptionNumbers = all,
            synced = all,
            pinned = setOf("+60122222222"),
            inContacts = { it == "+60111111111" },
        )
        assertTrue(removable.isEmpty())
    }

    @Test
    fun emptySubscriptionRemovesNothing() {
        assertTrue(SubscriptionDedupe.removable(listOf(entry("+60123456789")), emptySet(), setOf("+60123456789"), emptySet(), none).isEmpty())
    }

    @Test
    fun cleanListStaysCleanAfterRemovalButDirtyListKeepsItsOldHash() {
        val keep = entry("+60111111111")
        val gone = entry("+60123456789")
        val before = SyncHash.of(listOf(gone, keep))
        val cleanHash = SubscriptionDedupe.hashAfterRemoval(true, listOf(keep), before, none)
        assertTrue(!SyncHash.isDirty(listOf(keep), cleanHash))
        assertEquals(before, SubscriptionDedupe.hashAfterRemoval(false, listOf(keep), before, none))
    }

    @Test
    fun mergedLogRoundTripsAndRestorePinsTheNumber() {
        val a = entry("+60123456789")
        val b = entry("+60111111111")
        var state = MergedLog.add(MergedState(), listOf(a, b), 1000L)
        state = MergedLog.decode(MergedLog.encode(state))
        assertEquals(2, state.records.size)
        val (after, restored) = MergedLog.restore(state, a.number)
        assertEquals(a, restored)
        assertEquals(listOf(b.number), after.records.map { it.entry.number })
        assertTrue(a.number in after.pinned)
        assertTrue(a.number in MergedLog.decode(MergedLog.encode(after)).pinned)
        assertNull(MergedLog.restore(after, "+60199999999").second)
    }

    @Test
    fun mergedLogIsCapped() {
        val many = (1..(MergedLog.MAX_RECORDS + 20)).map { entry("+6012%07d".format(it)) }
        assertEquals(MergedLog.MAX_RECORDS, MergedLog.add(MergedState(), many, 1L).records.size)
        assertNotNull(MergedLog.decode("garbage"))
    }

    private fun call(number: String?, type: Int, at: Long) = RawCall(number, type, at)

    @Test
    fun callLogGroupsByNumberNewestFirstAndSkipsContactsHiddenOutgoingAndEmergency() {
        val rows = listOf(
            call("012-3456789", CallLogTypes.MISSED, 100),
            call("+60123456789", CallLogTypes.MISSED, 300),
            call("+60111111111", CallLogTypes.INCOMING, 200),
            call("+60122222222", CallLogTypes.MISSED, 250),
            call("+60133333333", CallLogTypes.OUTGOING, 400),
            call("", CallLogTypes.MISSED, 500),
            call(null, CallLogTypes.MISSED, 510),
            call("999", CallLogTypes.MISSED, 520),
            call("+60144444444", CallLogTypes.REJECTED, 150),
        )
        val result = CallLogScan.recentUnknown(rows, isKnown = { it == "+60122222222" })
        assertEquals(listOf("+60123456789", "+60111111111", "+60144444444"), result.map { it.number })
        assertEquals(2, result[0].count)
        assertEquals(300L, result[0].lastAtMillis)
        assertEquals(CallLogTypes.REJECTED, result[2].lastType)
    }

    @Test
    fun callLogHonoursTheLimit() {
        val rows = (1..50).map { call("+6012%07d".format(it), CallLogTypes.MISSED, it.toLong()) }
        val result = CallLogScan.recentUnknown(rows, { false }, limit = 5)
        assertEquals(5, result.size)
        assertEquals("+6012%07d".format(50), result[0].number)
    }
}
