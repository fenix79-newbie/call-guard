package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FilterCatalogTest {
    @Test
    fun builtinListIsPublicHttpsAndNeedsNoToken() {
        val seeded = SubscriptionCatalog.ensureBuiltins(emptyList())
        assertEquals(2, seeded.size)
        val malaysia = seeded.first { it.url == BuiltinFilters.malaysia.url }
        assertEquals(BuiltinFilters.malaysia.name, malaysia.displayName())
        assertTrue(malaysia.enabled)
        assertTrue(malaysia.builtin)
        val usEurope = seeded.first { it.url == BuiltinFilters.usEurope.url }
        assertEquals("US/Europe Blocklist", usEurope.displayName())
        assertFalse(usEurope.enabled)
        assertTrue(usEurope.builtin)
        for (builtin in seeded) {
            assertTrue(builtin.url.startsWith("https://raw.githubusercontent.com/"))
            assertTrue(RuleUrls.isAllowed(builtin.url))
            assertFalse(builtin.url.contains("token", ignoreCase = true))
            assertFalse(builtin.url.contains("ghp_"))
        }
        assertTrue(BuiltinFilters.malaysia.url != BuiltinFilters.usEurope.url)
    }

    @Test
    fun ensureBuiltinsKeepsCustomListsAndDoesNotDuplicate() {
        val custom = Subscription("https://example.com/rules.txt", true, "我的列表", false)
        val once = SubscriptionCatalog.ensureBuiltins(listOf(custom))
        assertEquals(3, once.size)
        assertTrue(once.take(2).all { it.builtin })
        assertEquals(custom.url, once.last().url)
        assertEquals(once, SubscriptionCatalog.ensureBuiltins(once))
    }

    @Test
    fun disablingBuiltinSurvivesReseedAndKeepsTheOfficialName() {
        val disabled = Subscription(BuiltinFilters.malaysia.url, enabled = false, name = "", builtin = false)
        val result = SubscriptionCatalog.ensureBuiltins(listOf(disabled))
        assertEquals(2, result.size)
        val malaysia = result.first { it.url == BuiltinFilters.malaysia.url }
        assertFalse(malaysia.enabled)
        assertTrue(malaysia.builtin)
        assertEquals(BuiltinFilters.malaysia.name, malaysia.displayName())
        val usEurope = result.first { it.url == BuiltinFilters.usEurope.url }
        assertFalse(usEurope.enabled)
        val turnedOn = Subscription(BuiltinFilters.usEurope.url, enabled = true, name = "renamed", builtin = true)
        val kept = SubscriptionCatalog.ensureBuiltins(listOf(turnedOn))
        val stillOn = kept.first { it.url == BuiltinFilters.usEurope.url }
        assertTrue(stillOn.enabled)
        assertEquals(BuiltinFilters.usEurope.name, stillOn.displayName())
    }

    @Test
    fun shippedListsStaySeparateAndDoNotBlockMalaysianAreaCodes() {
        val root = listOf(File("rules"), File("../rules")).first { it.isDirectory }
        val malaysia = root.resolve("blocklist.txt").readText()
        val usEurope = root.resolve("us-europe-blocklist.txt").readText()
        val malaysiaRules = RuleParser.parse(malaysia)
        assertTrue(malaysia.lineSequence().any { it.trim().startsWith("#") || it.trim().startsWith("!") })
        assertTrue(malaysiaRules.prefixes.isEmpty())
        assertTrue(malaysiaRules.regexes.isEmpty())
        assertTrue(malaysiaRules.entries.all { PhoneNormalizer.isMalaysia(it.number) })
        assertTrue(malaysiaRules.entries.all { it.number.count { ch -> ch.isDigit() } >= 10 })
        assertEquals("telemarketer", malaysiaRules.entries.first { it.number == "+60389662066" }.category)
        val parsed = RuleParser.parse(usEurope)
        assertTrue(parsed.entries.isNotEmpty())
        assertTrue(parsed.prefixes.isEmpty())
        assertTrue(parsed.regexes.isEmpty())
        assertTrue(parsed.entries.none { PhoneNormalizer.isMalaysia(it.number) })
        assertTrue(parsed.entries.all { it.number.count { ch -> ch.isDigit() } >= 10 })
        assertTrue(usEurope.contains("MIT License"))
        assertTrue(usEurope.contains("Unlicense"))
        assertTrue(usEurope.contains("CC-BY-NC-SA"))
        assertFalse(usEurope.contains("saracroche_prefixes"))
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
