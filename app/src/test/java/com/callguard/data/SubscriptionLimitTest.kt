package com.callguard.data

import com.callguard.domain.HttpResponse
import com.callguard.domain.HttpTransport
import com.callguard.domain.Subscription
import com.callguard.domain.SubscriptionCatalog
import com.callguard.domain.SubscriptionLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SubscriptionLimitTest {
    @Test
    fun capIsTwoHundredThousand() {
        assertEquals(200_000, SubscriptionLimits.MAX_NUMBERS)
    }

    @Test
    fun shippedUsEuropeListIsAboveTheOldCapAndUnderTheNewOne() {
        val file = rulesFile("us-europe-blocklist.txt")
        val count = file.useLines { lines -> lines.count { it.startsWith("+") } }
        assertTrue("shipped list has $count numbers", count > 50_000)
        assertTrue("shipped list has $count numbers", count <= SubscriptionLimits.MAX_NUMBERS)
    }

    @Test
    fun legacySubscriptionJsonLeavesTruncationUnset() {
        val decoded = SubscriptionCatalog.decode(
            """[{"url":"https://example.com/a.txt","enabled":true}]""",
        )
        assertFalse(decoded.single().truncated)
        assertEquals(0, decoded.single().totalParsed)
    }

    @Test
    fun sourceAboveFiftyThousandLoadsEveryNumber() {
        val count = 50_001
        val url = "https://example.com/over-fifty-thousand.txt"
        val (dir, store) = storeWith(url)
        try {
            val started = System.nanoTime()
            SubscriptionSync(http(url, body(count)), store).refresh()
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            val sub = store.subscriptions().first { it.url == url }
            assertFalse(sub.truncated)
            assertEquals(count, sub.totalParsed)
            assertEquals(count, sub.ruleCount)
            val loaded = store.compiled().remoteNumbers
            assertEquals(count, loaded.size)
            assertTrue(loaded.contains(number(0)))
            assertTrue(loaded.contains(number(count - 1)))
            val reloaded = RemoteRuleStore(dir).subscriptions().first { it.url == url }
            assertFalse(reloaded.truncated)
            assertEquals(count, reloaded.totalParsed)
            assertTrue("load took ${elapsedMs}ms", elapsedMs < 20_000)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sourceAboveTheCapIsTruncatedAndRecordsTheTotal() {
        val count = SubscriptionLimits.MAX_NUMBERS + 1
        val url = "https://example.com/over-cap.txt"
        val (dir, store) = storeWith(url)
        try {
            val started = System.nanoTime()
            SubscriptionSync(http(url, body(count)), store).refresh()
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            val sub = store.subscriptions().first { it.url == url }
            assertTrue(sub.truncated)
            assertEquals(count, sub.totalParsed)
            assertEquals(SubscriptionLimits.MAX_NUMBERS, sub.ruleCount)
            val loaded = store.compiled().remoteNumbers
            assertEquals(SubscriptionLimits.MAX_NUMBERS, loaded.size)
            assertTrue(loaded.contains(number(0)))
            assertTrue(loaded.contains(number(SubscriptionLimits.MAX_NUMBERS - 1)))
            assertFalse(loaded.contains(number(SubscriptionLimits.MAX_NUMBERS)))
            val jsonBytes = File(dir, "remote-rules.json").length()
            assertTrue("compiled JSON was $jsonBytes bytes", jsonBytes in 1 until 8_000_000)
            val reloaded = RemoteRuleStore(dir)
            val again = reloaded.subscriptions().first { it.url == url }
            assertTrue(again.truncated)
            assertEquals(count, again.totalParsed)
            assertEquals(SubscriptionLimits.MAX_NUMBERS, reloaded.compiled().remoteNumbers.size)
            assertTrue("load took ${elapsedMs}ms", elapsedMs < 45_000)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun storeWith(url: String): Pair<File, RemoteRuleStore> {
        val dir = Files.createTempDirectory("callguard-subs").toFile()
        val store = RemoteRuleStore(dir)
        store.saveSubscriptions(listOf(Subscription(url, enabled = true, name = "big")))
        return dir to store
    }

    private fun http(url: String, payload: String): HttpTransport = HttpTransport { request, _ ->
        if (request.url == url) HttpResponse(200, payload) else HttpResponse(404, null)
    }

    private fun body(count: Int): String = buildString(count * 14) {
        repeat(count) { index ->
            append(number(index))
            append('\n')
        }
    }

    private fun number(index: Int): String = "+1" + index.toString().padStart(10, '0')

    private fun rulesFile(name: String): File {
        val candidates = listOf(
            File("rules", name),
            File("../rules", name),
            File("../../rules", name),
        )
        return candidates.firstOrNull { it.isFile } ?: error("missing $name from ${File(".").absolutePath}")
    }
}
