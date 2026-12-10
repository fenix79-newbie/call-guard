package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackTest {
    private fun item(n: Int, message: String = "note number $n is long enough", at: Long = n.toLong(), attempts: Int = 0) =
        FeedbackItem(
            id = "00000000-0000-4000-8000-%012d".format(n),
            kind = FeedbackKind.BUG,
            message = message,
            appVersion = "0.5.0",
            createdAt = at,
            attempts = attempts,
        )

    private class MemoryStore(var items: List<FeedbackItem>) : FeedbackStore {
        override fun list() = items
        override fun update(block: (List<FeedbackItem>) -> List<FeedbackItem>): List<FeedbackItem> {
            items = block(items)
            return items
        }
    }

    private class FakeTransport(private val answer: (HttpRequest) -> HttpResponse) : HttpTransport {
        val requests = mutableListOf<HttpRequest>()
        override fun execute(request: HttpRequest, timeoutMs: Long): HttpResponse {
            requests.add(request)
            return answer(request)
        }
    }

    private fun idsIn(request: HttpRequest): List<String> {
        val root = JsonMini.parseObject(request.body!!)!!
        return JsonMini.array(root, "feedback")!!.map { (it as Map<*, *>)["id"] as String }
    }

    private fun accepting(request: HttpRequest): HttpResponse {
        val ids = idsIn(request)
        return HttpResponse(200, JsonMini.encode(mapOf("accepted" to ids)))
    }

    private fun flusher(store: FeedbackStore, transport: HttpTransport, endpoint: String? = "https://w.example") =
        FeedbackFlusher(store, transport, { endpoint }, { "c".repeat(64) }, { "2026-12-10" })

    @Test
    fun cleanNormalizesAndCuts() {
        assertEquals("a\nb", FeedbackRules.clean("  a\r\nb \u0000 "))
        assertEquals("a\n\nb", FeedbackRules.clean("a\n\n\n\n\nb"))
        assertEquals(FeedbackRules.MAX_MESSAGE, FeedbackRules.clean("x".repeat(5000)).length)
    }

    @Test
    fun cleanNeverEndsInHalfASurrogatePair() {
        val text = "x".repeat(FeedbackRules.MAX_MESSAGE - 1) + "\uD83D\uDE00"
        val cleaned = FeedbackRules.clean(text)
        assertFalse(cleaned.last().isHighSurrogate())
        assertEquals(FeedbackRules.MAX_MESSAGE - 1, cleaned.length)
    }

    @Test
    fun addRejectsShortDuplicateAndFull() {
        val (one, first) = FeedbackQueue.add(emptyList(), item(1))
        assertEquals(AddResult.ADDED, first)
        assertEquals(AddResult.DUPLICATE, FeedbackQueue.add(one, item(2, message = item(1).message)).second)
        assertEquals(AddResult.TOO_SHORT, FeedbackQueue.add(one, item(3, message = "hey")).second)
        val full = (1..FeedbackRules.MAX_QUEUE).map { item(it) }
        assertEquals(AddResult.QUEUE_FULL, FeedbackQueue.add(full, item(999)).second)
    }

    @Test
    fun queueSurvivesEncodeAndDecode() {
        val queue = listOf(
            item(1, message = "line one\nline \"two\" with 中文 and emoji \uD83D\uDE00", attempts = 2).copy(lastError = "rejected"),
            item(2).copy(kind = FeedbackKind.IDEA),
        )
        assertEquals(queue, FeedbackQueue.decode(FeedbackQueue.encode(queue)))
    }

    @Test
    fun brokenQueueFileReadsAsEmpty() {
        assertTrue(FeedbackQueue.decode("not json{").isEmpty())
        assertTrue(FeedbackQueue.decode("").isEmpty())
        assertTrue(FeedbackQueue.decode(null).isEmpty())
        assertTrue(FeedbackQueue.decode("[1,2,{\"id\":\"x\"}]").isEmpty())
    }

    @Test
    fun batchIsOldestFirstAndSkipsNotesThatKeepBeingRejected() {
        val queue = (1..12).map { item(it, at = (100 - it).toLong()) } +
            item(50, at = 1L, attempts = FeedbackRules.MAX_REJECTIONS)
        val batch = FeedbackQueue.nextBatch(queue)
        assertEquals(FeedbackRules.BATCH_SIZE, batch.size)
        assertTrue(batch.none { it.attempts >= FeedbackRules.MAX_REJECTIONS })
        assertEquals(batch.map { it.createdAt }.sorted(), batch.map { it.createdAt })
    }

    @Test
    fun payloadHashMatchesTheWorkerFormula() {
        val it = item(1)
        val payload = FeedbackPayloads.build(it, "d".repeat(64), "2026-12-10")
        assertEquals(Digests.sha256("${it.id}|bug|${it.message}|${"d".repeat(64)}"), payload.payloadHash)
        val json = FeedbackPayloads.toJson(listOf(payload))
        assertTrue(json.contains("\"feedback\""))
        assertFalse(json.contains("\"reports\""))
        assertFalse(json.contains("install"))
    }

    @Test
    fun flushSendsInSeparateBatchesAndEmptiesTheQueue() {
        val store = MemoryStore((1..23).map { item(it) })
        val transport = FakeTransport(::accepting)
        val outcome = flusher(store, transport).flush()
        assertEquals(FlushOutcome.Sent(23, 0), outcome)
        assertEquals(3, transport.requests.size)
        assertTrue(transport.requests.all { it.url == "https://w.example/feedback" && it.method == "POST" })
        assertTrue(store.items.isEmpty())
    }

    @Test
    fun flushWithoutEndpointKeepsEverythingQueued() {
        val store = MemoryStore(listOf(item(1)))
        val transport = FakeTransport(::accepting)
        assertEquals(FlushOutcome.NotConfigured, flusher(store, transport, endpoint = null).flush())
        assertTrue(transport.requests.isEmpty())
        assertEquals(1, store.items.size)
    }

    @Test
    fun flushOnEmptyQueueDoesNothing() {
        val transport = FakeTransport(::accepting)
        assertEquals(FlushOutcome.NothingToSend, flusher(MemoryStore(emptyList()), transport).flush())
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun networkFailureKeepsNotesAndDoesNotCountAsRejection() {
        val store = MemoryStore(listOf(item(1)))
        val transport = FakeTransport { throw java.io.IOException("offline") }
        assertEquals(FlushOutcome.Failed("network"), flusher(store, transport).flush())
        assertEquals(1, store.items.size)
        assertEquals(0, store.items[0].attempts)
        assertEquals("network", store.items[0].lastError)
    }

    @Test
    fun rateLimitKeepsUnansweredNotesAndRemovesAcceptedOnes() {
        val store = MemoryStore((1..3).map { item(it) })
        val first = item(1).id
        val transport = FakeTransport { HttpResponse(429, JsonMini.encode(mapOf("accepted" to listOf(first)))) }
        assertEquals(FlushOutcome.RateLimited(1), flusher(store, transport).flush())
        assertEquals(2, store.items.size)
        assertTrue(store.items.all { it.attempts == 0 && it.lastError == "rate" })
    }

    @Test
    fun serverErrorRetriesLaterButClientErrorCounts() {
        val a = MemoryStore(listOf(item(1)))
        assertEquals(FlushOutcome.Failed("http 502"), flusher(a, FakeTransport { HttpResponse(502, "") }).flush())
        assertEquals(0, a.items[0].attempts)
        val b = MemoryStore(listOf(item(1)))
        assertEquals(FlushOutcome.Failed("http 400"), flusher(b, FakeTransport { HttpResponse(400, "{}") }).flush())
        assertEquals(1, b.items[0].attempts)
    }

    @Test
    fun rejectedNoteStaysQueuedAndStopsAfterThreeRounds() {
        val store = MemoryStore(listOf(item(1), item(2)))
        val bad = item(1).id
        val transport = FakeTransport { request ->
            val ids = idsIn(request)
            HttpResponse(200, JsonMini.encode(mapOf("accepted" to ids - bad, "rejected" to listOf(bad))))
        }
        repeat(FeedbackRules.MAX_REJECTIONS) { flusher(store, transport).flush() }
        assertEquals(listOf(bad), store.items.map { it.id })
        assertEquals(FeedbackRules.MAX_REJECTIONS, store.items[0].attempts)
        val before = transport.requests.size
        assertEquals(FlushOutcome.NothingToSend, flusher(store, transport).flush())
        assertEquals(before, transport.requests.size)
    }

    @Test
    fun aReplyThatConfirmsNothingDoesNotLoop() {
        val store = MemoryStore((1..30).map { item(it) })
        val transport = FakeTransport { HttpResponse(200, "{}") }
        assertEquals(FlushOutcome.Failed("empty"), flusher(store, transport).flush())
        assertEquals(1, transport.requests.size)
        assertEquals(30, store.items.size)
    }

    @Test
    fun idsTheServerInventsAreIgnored() {
        val store = MemoryStore(listOf(item(1)))
        val transport = FakeTransport { HttpResponse(200, JsonMini.encode(mapOf("accepted" to listOf("someone-else")))) }
        assertEquals(FlushOutcome.Failed("empty"), flusher(store, transport).flush())
        assertEquals(1, store.items.size)
    }
}
