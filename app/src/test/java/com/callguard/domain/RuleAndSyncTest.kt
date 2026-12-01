package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleAndSyncTest {
    @Test
    fun parsesCsvAndTxtAndMerges() {
        val csv = """
            number,category,note,added_at
            0123456789,scam,"hello, world",2026-01-01T00:00:00Z
            +60111111111,spam,old,2026-01-01T00:00:00Z
            # comment
            ! also a comment
        """.trimIndent()
        val parsed = BlocklistCsv.parse(csv)
        assertEquals("+60111111111", parsed[0].number)
        assertEquals("+60123456789", parsed[1].number)
        assertEquals("hello, world", parsed[1].note)

        val txt = """
            ! Title: sample
            # keep
            +60190000000
            0130000000
            prefix:+6011
            +6018*
            regex:^\+6099\d+
            not a number
        """.trimIndent()
        val rules = RuleParser.parse(txt)
        assertEquals(listOf("+60130000000", "+60190000000"), rules.entries.map { it.number })
        assertEquals("remote", rules.entries[0].category)
        assertEquals(2, rules.prefixes.size)
        assertEquals(listOf("^\\+6099\\d+"), rules.regexes)

        val remote = BlocklistCsv.parse(
            "number,category,note,added_at\n+60123456789,spam,remote,2026-02-01T00:00:00Z\n+60122222222,scam,remote,2026-01-02T00:00:00Z\n",
        )
        val local = BlocklistCsv.parse(csv)
        val merged = BlocklistCsv.merge(local, remote)
        assertEquals(listOf("+60111111111", "+60122222222", "+60123456789"), merged.map { it.number })
        val kept = merged.first { it.number == "+60123456789" }
        assertEquals("spam", kept.category)
        assertEquals("remote", kept.note)
        val rendered = BlocklistCsv.render(merged.reversed())
        assertTrue(rendered.startsWith("number,category,note,added_at\n+60111111111,"))
        assertTrue(rendered.contains("\"hello, world\"") || rendered.contains("remote"))
        assertEquals(SyncHash.of(merged), SyncHash.of(merged.reversed()))
    }

    @Test
    fun tieKeepsLocalRow() {
        val remote = listOf(entry("+60123456789", "spam", "remote", "2026-01-01T00:00:00Z"))
        val local = listOf(entry("+60123456789", "scam", "mine", "2026-01-01T00:00:00Z"))
        val merged = BlocklistCsv.merge(local, remote)
        assertEquals("mine", merged.single().note)
        assertEquals("scam", merged.single().category)
    }

    @Test
    fun dirtyHashSkipsUnchangedAndUploadsAfterEdit() {
        val store = MemoryBlocklist()
        store.replace(emptyList(), SyncHash.of(emptyList()))
        assertFalse(SyncHash.isDirty(store.snapshot(), store.lastSyncedHash()))
        assertTrue(planSync(store.snapshot(), store.lastSyncedHash(), GithubConfig.defaults()) is SyncPlan.SkipUnchanged)

        val calls = FakeGithub()
        val coordinator = GithubSyncCoordinator(store, calls) { GithubConfig.defaults("token") }
        assertTrue(coordinator.syncUp() is SyncOutcome.SkippedUnchanged)
        assertEquals(0, calls.gets)
        assertEquals(0, calls.puts)

        store.upsert(entry("+60123456789", "scam", "PenipuMY score=80", "2026-03-01T00:00:00Z"))
        assertTrue(SyncHash.isDirty(store.snapshot(), store.lastSyncedHash()))
        assertTrue(planSync(store.snapshot(), store.lastSyncedHash(), GithubConfig.defaults()) is SyncPlan.NotConfigured)

        calls.remoteText = "number,category,note,added_at\n+60199999999,spam,cloud,2026-01-01T00:00:00Z\n"
        calls.remoteSha = "abc123"
        val outcome = coordinator.syncUp()
        assertTrue(outcome is SyncOutcome.Uploaded)
        assertEquals(2, (outcome as SyncOutcome.Uploaded).count)
        assertEquals(1, calls.puts)
        assertEquals("abc123", calls.lastSha)
        assertTrue(calls.lastCsv!!.contains("+60123456789 # scam"))
        assertTrue(calls.lastCsv!!.contains("+60199999999 # spam"))
        assertFalse(calls.lastCsv!!.contains("PenipuMY"))
        assertFalse(calls.lastCsv!!.contains("cloud"))
        assertTrue(calls.lastMessage.contains("personal blocklist"))
        assertFalse(SyncHash.isDirty(store.snapshot(), store.lastSyncedHash()))
        assertFalse(calls.lastCsv!!.contains("token"))
    }

    @Test
    fun syncMergesIntoTheRemoteFileAndKeepsItsHeader() {
        val remote = """
            # CallGuard Malaysia Blocklist
            # TODO(BNM): the consumer-alert API returns 404
            # Do not block a whole area code.
            # [scam]
            +60111111111 # scam

            # Community note that must survive a personal sync.
        """.trimIndent()
        val rendered = BlocklistTxt.renderMerged(
            remote,
            listOf(
                entry("+60111111111", "scam", "remote-note"),
                entry("+60389662066", "telemarketer", "on-device note"),
            ),
        )
        assertTrue(rendered.contains("# CallGuard Malaysia Blocklist"))
        assertTrue(rendered.contains("TODO(BNM)"))
        assertTrue(rendered.contains("404"))
        assertTrue(rendered.contains("# Community note that must survive a personal sync."))
        assertTrue(rendered.contains("+60111111111 # scam"))
        assertTrue(rendered.contains("+60389662066 # telemarketer"))
        assertFalse(rendered.contains("on-device note"))
        assertEquals(1, rendered.lines().count { it == "# [scam]" })
        assertEquals(1, rendered.lines().count { it == "# [telemarketer]" })

        val store = MemoryBlocklist()
        store.upsert(entry("+60389662066", "telemarketer", "on-device note", "2026-05-01T00:00:00Z"))
        val calls = FakeGithub()
        calls.remoteText = remote
        calls.remoteSha = "remote-sha"
        val coordinator = GithubSyncCoordinator(store, calls) { GithubConfig.defaults("token") }
        val outcome = coordinator.syncUp()
        assertTrue(outcome is SyncOutcome.Uploaded)
        assertEquals(2, (outcome as SyncOutcome.Uploaded).count)
        val uploaded = calls.lastCsv!!
        assertTrue(uploaded.contains("# TODO(BNM): the consumer-alert API returns 404"))
        assertTrue(uploaded.contains("+60111111111 # scam"))
        assertTrue(uploaded.contains("+60389662066 # telemarketer"))
        assertEquals(listOf("+60111111111", "+60389662066"), store.snapshot().map { it.number })
    }

    @Test
    fun pullRestoresRemoteListOntoAnEmptyPhone() {
        val store = MemoryBlocklist()
        val calls = FakeGithub()
        calls.remoteText = "number,category,note,added_at\n0123456789,scam,from-github,2026-04-01T00:00:00Z\n"
        calls.remoteSha = "def"
        val coordinator = GithubSyncCoordinator(store, calls) { GithubConfig.defaults("token") }
        val outcome = coordinator.pull()
        assertTrue(outcome is SyncOutcome.Pulled)
        assertEquals("+60123456789", store.snapshot().single().number)
        assertFalse(SyncHash.isDirty(store.snapshot(), store.lastSyncedHash()))
    }
}

class MemoryBlocklist : BlocklistStore {
    private val rows = mutableListOf<BlocklistEntry>()
    private var hash: String? = null
    override fun snapshot(): List<BlocklistEntry> = rows.sortedBy { it.number }
    override fun lastSyncedHash(): String? = hash
    override fun upsert(entry: BlocklistEntry) {
        rows.removeAll { it.number == entry.number }
        rows.add(entry)
    }
    override fun remove(number: String) {
        rows.removeAll { it.number == number }
    }
    override fun replace(entries: List<BlocklistEntry>, lastSyncedHash: String?) {
        rows.clear()
        rows.addAll(entries)
        hash = lastSyncedHash
    }
}

class MemoryRecent : RecentCallLog {
    private val seen = mutableMapOf<String, Long>()
    override fun lastSeen(number: String): Long? = seen[number]
    override fun record(number: String, atMillis: Long) {
        seen[number] = atMillis
    }
}

class MemoryHistory : HistorySink {
    val rows = mutableListOf<HistoryEntry>()
    override fun record(entry: HistoryEntry) {
        rows.add(entry)
    }
}

class FakeGithub : GithubContentsApi {
    var gets = 0
    var puts = 0
    var remoteText: String? = "number,category,note,added_at\n"
    var remoteSha: String? = "sha"
    var lastCsv: String? = null
    var lastSha: String? = null
    var lastMessage: String = ""

    override fun get(config: GithubConfig): GithubFile {
        gets++
        return GithubFile(remoteText, remoteSha)
    }

    override fun put(config: GithubConfig, csv: String, sha: String?, message: String) {
        puts++
        lastCsv = csv
        lastSha = sha
        lastMessage = message
        remoteText = csv
    }
}

fun entry(
    number: String,
    category: String,
    note: String = "",
    addedAt: String = "2026-01-01T00:00:00Z",
) = BlocklistEntry(number, category, note, addedAt)
