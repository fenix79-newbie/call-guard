package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V2FeaturesTest {
    @Test
    fun adGuardTextNormalizesMalaysiaAndKeepsCsv() {
        val parsed = BlocklistTxt.parse(
            """
            # [scam] Fake bank call
            012-3456789
            03-20231888 # other
            ! ignored
            +60111111111 # telemarketer
            """.trimIndent(),
        )
        assertEquals(
            listOf("+60111111111", "+60123456789", "+60320231888"),
            parsed.map { it.number },
        )
        assertEquals("telemarketer", parsed[0].category)
        assertEquals("scam", parsed[1].category)
        assertEquals("other", parsed[2].category)

        val csv = BlocklistTxt.parse(
            "number,category,note,added_at\n0123456789,spam,private note,2026-04-01T00:00:00Z\n",
        )
        assertEquals("+60123456789", csv.single().number)
        assertEquals("spam", csv.single().category)
        assertEquals("private note", csv.single().note)
        val rendered = BlocklistTxt.renderSanitized(csv)
        assertTrue(rendered.contains("+60123456789 # spam"))
        assertFalse(rendered.contains("private note"))
        assertTrue(rendered.startsWith("#"))
    }

    @Test
    fun contactsStayLocalAndPenipuStaysOutOfCommunityReports() {
        val store = MemoryBlocklist()
        store.upsert(entry("+60111111111", "scam", "my note"))
        store.upsert(entry("+60122222222", "spam", "friend"))
        store.upsert(
            BlocklistEntry(
                number = "+60133333333",
                category = "scam",
                note = "PenipuMY score=80",
                addedAt = "2026-03-01T00:00:00Z",
                source = Sources.PENIPU,
            ),
        )
        val contacts = setOf("+60122222222")
        val calls = FakeGithub()
        calls.remoteText = "# CallGuard blocklist\n"
        calls.remoteSha = "abc"
        val coordinator = GithubSyncCoordinator(
            store,
            calls,
            { it in contacts },
        ) { GithubConfig.defaults("token") }
        val outcome = coordinator.syncUp()
        assertTrue(outcome is SyncOutcome.Uploaded)
        assertEquals(2, (outcome as SyncOutcome.Uploaded).count)
        val body = calls.lastCsv!!
        assertTrue(body.contains("+60111111111 # scam"))
        assertTrue(body.contains("+60133333333 # scam"))
        assertFalse(body.contains("+60122222222"))
        assertFalse(body.contains("my note"))
        assertFalse(body.contains("PenipuMY"))
        assertFalse(body.contains("friend"))
        assertEquals(3, store.snapshot().size)

        val reports = CommunityReports.build(
            store.snapshot(),
            { it in contacts },
            ClientHash.of("install-id"),
            "2026-03-01",
        )
        assertEquals(listOf("+60111111111"), reports.map { it.number })
        assertEquals("scam", reports.single().reason)
        assertTrue(PayloadHash.verify(reports.single()))
        assertFalse(PayloadHash.verify(reports.single().copy(reason = "spam")))
        assertFalse(body.contains(reports.single().clientHash))
    }

    @Test
    fun emergencyAllowlistAndTemporaryAllowBeatTheBlocklist() {
        val blocked = decideV2(raw = "999", local = setOf("+60123456789"))
        assertEquals(DecisionAction.ALLOW, blocked.action)
        assertEquals(DecisionReason.EMERGENCY, blocked.reason)

        val listed = decideV2(raw = "112")
        assertEquals(DecisionReason.EMERGENCY, listed.reason)

        val allowed = decideV2(
            raw = "0123456789",
            local = setOf("+60123456789"),
            allow = setOf("+60123456789"),
        )
        assertEquals(DecisionReason.ALLOWLIST, allowed.reason)

        val temporary = decideV2(
            raw = "0123456789",
            local = setOf("+60123456789"),
            until = 2_000_000L,
        )
        assertEquals(DecisionReason.TEMPORARY_ALLOW, temporary.reason)

        val expired = decideV2(
            raw = "0123456789",
            local = setOf("+60123456789"),
            until = 500_000L,
        )
        assertEquals(DecisionReason.LOCAL_BLOCKLIST, expired.reason)
    }

    @Test
    fun simulatorDoesNotWriteTheBlocklist() {
        val store = MemoryBlocklist()
        store.upsert(entry("+60123456789", "scam", "keep"))
        val history = MemoryHistory()
        var lookups = 0
        val pipeline = ScreeningPipeline(
            blocklist = store,
            recentCalls = MemoryRecent(),
            history = history,
            rules = { RuleSnapshot() },
            settings = { ScreeningSettings(penipuEnabled = true, repeatedCallBypassEnabled = false) },
            penipu = PenipuGateway {
                lookups++
                PenipuPhoneReport(phone = "+60123456789", spam = true, fraud = true, score = 90, level = "HIGH")
            },
        )
        val decision = pipeline.simulate(raw = "012-3456789", nowMillis = 50_000L)
        assertEquals(DecisionAction.BLOCK, decision.action)
        assertEquals(DecisionReason.LOCAL_BLOCKLIST, decision.reason)
        assertEquals(0, lookups)
        assertEquals(1, store.snapshot().size)
        assertEquals("keep", store.snapshot().single().note)
        assertTrue(history.rows.isEmpty())

        val unknown = pipeline.simulate(raw = "0199990001", nowMillis = 50_000L)
        assertEquals(DecisionReason.PENIPU, unknown.reason)
        assertEquals(1, lookups)
        assertNull(unknown.autoBlock?.let { store.snapshot().find { row -> row.number == unknown.normalizedNumber } })
        assertEquals(1, store.snapshot().size)
    }

    @Test
    fun releaseComparisonUsesSemanticVersions() {
        assertFalse(isNewerRelease("v0.2.0", "0.2.0"))
        assertFalse(isNewerRelease("v0.2.0-beta", "0.2.0"))
        assertTrue(isNewerRelease("v0.2.1", "0.2.0"))
        assertTrue(isNewerRelease("v0.10.0", "v0.9.0"))
        assertTrue(isNewerRelease("v1.0.0", "0.2.0"))
        val release = ReleaseJson.parse(
            """
            {"tag_name":"v0.3.0","body":"notes","assets":[
              {"name":"notes.txt","browser_download_url":"https://example.invalid/notes"},
              {"name":"CallGuard.apk","url":"https://api.github.com/asset","browser_download_url":"https://example.invalid/app.apk"}
            ]}
            """.trimIndent(),
        )
        assertEquals("v0.3.0", release?.tag)
        assertEquals("CallGuard.apk", release?.apkName)
        assertEquals("https://api.github.com/asset", release?.assetApiUrl)
    }

    private fun decideV2(
        raw: String,
        local: Set<String> = emptySet(),
        allow: Set<String> = emptySet(),
        until: Long = 0L,
    ): ScreeningDecision = ScreeningEngine.decide(
        ScreeningFacts(
            phone = PhoneNormalizer.normalize(raw),
            isContact = false,
            nowMillis = 1_000_000L,
            recentCallAtMillis = null,
            settings = ScreeningSettings(repeatedCallBypassEnabled = false),
            localNumbers = local,
            prefixes = emptyList(),
            regexes = emptyList(),
            remoteNumbers = emptySet(),
            remotePrefixes = emptyList(),
            allowNumbers = allow,
            temporaryAllowUntilMillis = until,
        ),
    )
}
