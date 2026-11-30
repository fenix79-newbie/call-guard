package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterCatalogTest {
    @Test
    fun builtinListIsPublicHttpsAndNeedsNoToken() {
        val seeded = SubscriptionCatalog.ensureBuiltins(emptyList())
        val builtin = seeded.single()
        assertEquals(BuiltinFilters.malaysia.url, builtin.url)
        assertEquals(BuiltinFilters.malaysia.name, builtin.displayName())
        assertTrue(builtin.enabled)
        assertTrue(builtin.builtin)
        assertTrue(builtin.url.startsWith("https://raw.githubusercontent.com/"))
        assertTrue(RuleUrls.isAllowed(builtin.url))
        assertFalse(builtin.url.contains("token", ignoreCase = true))
        assertFalse(builtin.url.contains("ghp_"))
    }

    @Test
    fun ensureBuiltinsKeepsCustomListsAndDoesNotDuplicate() {
        val custom = Subscription("https://example.com/rules.txt", true, "我的列表", false)
        val once = SubscriptionCatalog.ensureBuiltins(listOf(custom))
        assertEquals(2, once.size)
        assertTrue(once.first().builtin)
        assertEquals(custom.url, once.last().url)
        assertEquals(once, SubscriptionCatalog.ensureBuiltins(once))
    }

    @Test
    fun disablingBuiltinSurvivesReseedAndKeepsTheOfficialName() {
        val disabled = Subscription(BuiltinFilters.malaysia.url, enabled = false, name = "", builtin = false)
        val result = SubscriptionCatalog.ensureBuiltins(listOf(disabled))
        assertEquals(1, result.size)
        assertFalse(result.single().enabled)
        assertTrue(result.single().builtin)
        assertEquals(BuiltinFilters.malaysia.name, result.single().displayName())
    }

    @Test
    fun legacySubscriptionJsonStillLoadsAndRoundTrips() {
        val legacy = """[{"url":"https://example.com/a.txt","enabled":false}]"""
        val decoded = SubscriptionCatalog.decode(legacy)
        assertEquals("https://example.com/a.txt", decoded.single().url)
        assertFalse(decoded.single().enabled)
        assertEquals(0, decoded.single().ruleCount)
        assertEquals("", decoded.single().name)

        val full = Subscription(
            url = "https://example.com/a.txt",
            enabled = true,
            name = "自定义",
            builtin = false,
            ruleCount = 12,
            updatedAt = 1_732_961_640_000L,
        )
        assertEquals(listOf(full), SubscriptionCatalog.decode(SubscriptionCatalog.encode(listOf(full))))
    }

    @Test
    fun compiledRulesFollowTheEnabledSwitch() {
        val subs = listOf(
            Subscription("https://a.example/rules.txt", true, builtin = true),
            Subscription("https://b.example/rules.txt", false),
        )
        val sources = mapOf(
            "https://a.example/rules.txt" to RuleSnapshot(remoteNumbers = setOf("+6011")),
            "https://b.example/rules.txt" to RuleSnapshot(remoteNumbers = setOf("+6012")),
        )
        val merged = SubscriptionCatalog.mergeEnabled(subs, sources)
        assertEquals(setOf("+6011"), merged.remoteNumbers)
    }

    @Test
    fun contributionStaysOffUntilTheSwitchIsOnAndTheUrlIsHttps() {
        assertNull(CommunityPolicy.endpoint(enabled = false, customUrl = "https://example.workers.dev"))
        assertEquals(
            "https://example.workers.dev",
            CommunityPolicy.endpoint(enabled = true, customUrl = "https://example.workers.dev/"),
        )
        assertNull(CommunityPolicy.endpoint(enabled = true, customUrl = "http://insecure.example"))
        assertNull(CommunityPolicy.endpoint(enabled = true, customUrl = ""))
        assertFalse(CommunityPolicy.BUILTIN_REPORT_URL.contains("ghp_"))
    }

    @Test
    fun updateIntervalCoercesToKnownHours() {
        assertEquals(24, UpdateSchedule.coerce(3))
        assertEquals(6, UpdateSchedule.coerce(6))
        assertEquals(12, UpdateSchedule.coerce(12))
        assertEquals(168, UpdateSchedule.coerce(168))
    }

    @Test
    fun activeRuleCountRespectsTheMasterSwitches() {
        assertEquals(
            15,
            ActiveRules.count(
                localNumbers = 4,
                prefixes = 2,
                regexes = 1,
                remoteNumbers = 10,
                remotePrefixes = 1,
                remoteRegexes = 0,
                prefixRegexEnabled = false,
                remoteEnabled = true,
            ),
        )
        assertEquals(
            7,
            ActiveRules.count(
                localNumbers = 4,
                prefixes = 2,
                regexes = 1,
                remoteNumbers = 10,
                remotePrefixes = 1,
                remoteRegexes = 0,
                prefixRegexEnabled = true,
                remoteEnabled = false,
            ),
        )
        val gated = ActiveRules.snapshot(
            localPrefixes = listOf("012"),
            localRegexes = listOf("^\\+6012"),
            remote = RuleSnapshot(remoteNumbers = setOf("+6019")),
            prefixRegexEnabled = false,
            remoteEnabled = false,
        )
        assertTrue(gated.prefixes.isEmpty())
        assertTrue(gated.regexes.isEmpty())
        assertTrue(gated.remoteNumbers.isEmpty())
    }
}
