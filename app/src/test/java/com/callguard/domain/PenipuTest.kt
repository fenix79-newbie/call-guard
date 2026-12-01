package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PenipuTest {
    @Test
    fun parsesPhoneRiskPayload() {
        val report = PenipuJson.parse(
            """
            {
              "phone": "0199990001",
              "police_report_count": 2,
              "spam": true,
              "fraud": true,
              "risk": {
                "level": "HIGH",
                "score": 80,
                "reasons": [
                  {"code": "verified_reports", "text": "1 verified community report", "source": "community", "points": 50}
                ]
              }
            }
            """.trimIndent(),
        )
        assertEquals("0199990001", report?.phone)
        assertEquals(true, report?.spam)
        assertEquals(true, report?.fraud)
        assertEquals(80, report?.score)
        assertEquals("HIGH", report?.level)
        assertEquals(2, report?.policeReportCount)
    }

    @Test
    fun parsesStringFlagsAndMissingRisk() {
        val report = PenipuJson.parse("""{"phone":"0312345678","spam":"true","fraud":0,"score":"40"}""")
        assertEquals(true, report?.spam)
        assertEquals(false, report?.fraud)
        assertEquals(40, report?.score)
        assertEquals(0, report?.policeReportCount)
        assertNull(report?.level)
        assertNull(PenipuJson.parse("""{"error":"Query parameter \"q\" is required"}"""))
        assertNull(PenipuJson.parse("<html>nope</html>"))
        assertNull(PenipuJson.parse(""))
    }

    @Test
    fun categoriesFollowFraudSpamAndThreshold() {
        val number = "+60199990001"
        val fraud = PenipuPolicy.autoBlock(
            PenipuPhoneReport("0199990001", spam = true, fraud = true, score = 80, level = "HIGH"),
            number,
            40,
        )
        assertEquals("scam", fraud?.category)
        assertEquals("PenipuMY score=80", fraud?.note)

        val spamOnly = PenipuPolicy.autoBlock(
            PenipuPhoneReport("0199990002", spam = true, fraud = false, score = 10, level = "LOW"),
            number,
            40,
        )
        assertEquals("spam", spamOnly?.category)
        assertEquals("PenipuMY score=10", spamOnly?.note)

        val threshold = PenipuPolicy.autoBlock(
            PenipuPhoneReport(null, spam = false, fraud = false, score = 40, level = "MEDIUM"),
            number,
            40,
        )
        assertEquals("scam", threshold?.category)

        assertNull(
            PenipuPolicy.autoBlock(
                PenipuPhoneReport(null, spam = false, fraud = false, score = 39, level = "LOW"),
                number,
                40,
            ),
        )
        val fraudWithoutScore = PenipuPolicy.autoBlock(
            PenipuPhoneReport(null, spam = false, fraud = true, score = null, level = null),
            number,
            40,
        )
        assertEquals("scam", fraudWithoutScore?.category)
        assertEquals("PenipuMY", fraudWithoutScore?.note)
    }

    @Test
    fun policeReportCountBlocksAndIsKeptOutOfCommunityReports() {
        val report = PenipuPhoneReport(
            phone = "0123456789",
            spam = false,
            fraud = false,
            score = 1,
            level = "LOW",
            policeReportCount = 3,
        )
        val block = PenipuPolicy.autoBlock(report, "+60123456789", 40)
        assertEquals("scam", block?.category)
        assertEquals("PenipuMY score=1 police_report_count=3", block?.note)
        assertNull(
            PenipuPolicy.autoBlock(
                report.copy(policeReportCount = 0),
                "+60123456789",
                40,
            ),
        )
        val fromPenipu = BlocklistEntry(
            number = "+60123456789",
            category = "scam",
            note = block!!.note,
            addedAt = "2026-01-01T00:00:00Z",
            source = Sources.PENIPU,
        )
        val manual = BlocklistEntry(
            number = "+60111111111",
            category = "scam",
            note = "user",
            addedAt = "2026-01-01T00:00:00Z",
            source = Sources.USER,
        )
        val reports = CommunityReports.build(listOf(fromPenipu, manual), { false }, "hash", "2026-01-01")
        assertEquals(listOf("+60111111111"), reports.map { it.number })
    }

    @Test
    fun lookupRequestKeepsTheKeyOutOfTheUrlAndUsesTheStrictTimeout() {
        val request = PenipuRequests.lookup("+60123456789", "pmyv1_secret")
        assertTrue(request.url.startsWith("https://api.penipu.my/v1/phone?q="))
        assertFalse(request.url.contains("pmyv1_secret"))
        assertEquals("pmyv1_secret", request.headers["X-API-Key"])
        assertEquals(2_500L, PenipuPolicy.TIMEOUT_MS)

        var seenTimeout = 0L
        val client = PenipuClient(
            http = HttpTransport { _, timeout ->
                seenTimeout = timeout
                HttpResponse(
                    200,
                    """{"phone":"0123456789","spam":false,"fraud":true,"risk":{"level":"HIGH","score":80,"reasons":[]}}""",
                )
            },
        )
        val report = client.lookup("+60123456789", "pmyv1_secret")
        assertEquals(80, report?.score)
        assertEquals(2_500L, seenTimeout)
    }

    @Test
    fun flaggedNumberIsAddedMarkedDirtyAndThenBlockedLocally() {
        val store = MemoryBlocklist()
        store.replace(emptyList(), SyncHash.of(emptyList()))
        assertFalse(SyncHash.isDirty(store.snapshot(), store.lastSyncedHash()))
        val history = MemoryHistory()
        var lookups = 0
        val pipeline = ScreeningPipeline(
            blocklist = store,
            recentCalls = MemoryRecent(),
            history = history,
            rules = { RuleSnapshot() },
            settings = {
                ScreeningSettings(
                    screeningEnabled = true,
                    contactsWhitelistEnabled = true,
                    repeatedCallBypassEnabled = false,
                    penipuEnabled = true,
                    penipuThreshold = 40,
                )
            },
            penipu = PenipuGateway {
                lookups++
                PenipuPhoneReport(
                    phone = "0123456789",
                    spam = true,
                    fraud = true,
                    score = 80,
                    level = "HIGH",
                )
            },
        )

        val now = 1_700_000_000_000L
        val first = pipeline.screen(raw = "012-345 6789", isContact = false, nowMillis = now, readContactsGranted = true)
        assertEquals(DecisionAction.BLOCK, first.action)
        assertEquals(DecisionReason.PENIPU, first.reason)
        assertEquals(1, lookups)
        val saved = store.snapshot().single()
        assertEquals("+60123456789", saved.number)
        assertEquals("scam", saved.category)
        assertEquals("PenipuMY score=80", saved.note)
        assertEquals(Sources.PENIPU, saved.source)
        assertTrue(SyncHash.isDirty(store.snapshot(), store.lastSyncedHash()))
        assertTrue(planSync(store.snapshot(), store.lastSyncedHash(), GithubConfig.defaults("token")) is SyncPlan.Ready)

        val second = pipeline.screen(raw = "+60 12 345 6789", isContact = false, nowMillis = now + 1_000, readContactsGranted = true)
        assertEquals(DecisionAction.BLOCK, second.action)
        assertEquals(DecisionReason.LOCAL_BLOCKLIST, second.reason)
        assertNull(second.autoBlock)
        assertEquals(1, lookups)
        assertEquals(1, store.snapshot().size)
        assertEquals(listOf(DecisionReason.PENIPU, DecisionReason.LOCAL_BLOCKLIST), history.rows.map { it.reason })
    }
}
