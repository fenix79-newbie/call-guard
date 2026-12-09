package com.callguard.data

import com.callguard.domain.BlocklistEntry
import com.callguard.domain.FeedbackItem
import com.callguard.domain.FeedbackKind
import com.callguard.domain.FeedbackQueue
import com.callguard.domain.MergedLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LocalStoresTest {
    private fun dir(): File = Files.createTempDirectory("cg-store").toFile()

    private fun note(n: Int) = FeedbackItem(
        id = "id-$n", kind = FeedbackKind.IDEA, message = "message number $n", appVersion = "0.5.0", createdAt = n.toLong(),
    )

    @Test
    fun feedbackQueueSurvivesRestart() {
        val file = File(dir(), "feedback-queue.json")
        val first = FileFeedbackStore(file)
        first.update { FeedbackQueue.add(it, note(1)).first }
        first.update { FeedbackQueue.add(it, note(2)).first }
        val reopened = FileFeedbackStore(File(file.path))
        assertEquals(listOf("id-1", "id-2"), reopened.list().map { it.id })
        reopened.update { FeedbackQueue.markSent(it, setOf("id-1")) }
        assertEquals(listOf("id-2"), FileFeedbackStore(file).list().map { it.id })
    }

    @Test
    fun brokenOrMissingQueueFileIsEmpty() {
        val file = File(dir(), "q.json")
        assertTrue(FileFeedbackStore(file).list().isEmpty())
        file.writeText("{{{ not json")
        assertTrue(FileFeedbackStore(file).list().isEmpty())
        val store = FileFeedbackStore(file)
        store.update { FeedbackQueue.add(it, note(3)).first }
        assertEquals(1, store.list().size)
    }

    @Test
    fun syncedNumbersAccumulate() {
        val file = File(dir(), "synced.txt")
        val store = SyncedNumbersStore(file)
        assertTrue(store.all().isEmpty())
        store.addAll(listOf("+60111111111", "+60122222222"))
        SyncedNumbersStore(file).addAll(listOf("+60122222222", "+60133333333"))
        assertEquals(setOf("+60111111111", "+60122222222", "+60133333333"), SyncedNumbersStore(file).all())
    }

    @Test
    fun mergedStorePersistsRecordsAndPins() {
        val file = File(dir(), "merged.json")
        val entry = BlocklistEntry("+60123456789", "scam", "n", "2026-12-01T00:00:00Z")
        MergedStore(file).update { MergedLog.add(it, listOf(entry), 5L) }
        val restored = MergedStore(file).update { MergedLog.restore(it, entry.number).first }
        assertTrue(restored.records.isEmpty())
        assertEquals(setOf(entry.number), MergedStore(file).read().pinned)
    }
}
