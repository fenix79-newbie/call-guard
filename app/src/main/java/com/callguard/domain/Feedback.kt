package com.callguard.domain

enum class FeedbackKind(val wire: String) {
    BUG("bug"),
    IDEA("idea"),
    OTHER("other"),
    ;

    companion object {
        fun fromWire(raw: String?): FeedbackKind = entries.firstOrNull { it.wire == raw } ?: OTHER
    }
}

/** One anonymous feedback note waiting in the local queue. It carries no contact detail. */
data class FeedbackItem(
    val id: String,
    val kind: FeedbackKind,
    val message: String,
    val appVersion: String,
    val createdAt: Long,
    val attempts: Int = 0,
    val lastError: String = "",
)

enum class AddResult { ADDED, TOO_SHORT, QUEUE_FULL, DUPLICATE }

object FeedbackRules {
    const val MIN_MESSAGE = 5
    const val MAX_MESSAGE = 1000
    const val MAX_QUEUE = 50
    const val BATCH_SIZE = 10

    /** A note the Worker rejects this many times stays visible but is no longer retried automatically. */
    const val MAX_REJECTIONS = 3

    /** Normalizes line endings, drops control characters and cuts to the limit without splitting a surrogate pair. */
    fun clean(raw: String): String {
        val unified = raw.replace("\r\n", "\n").replace('\r', '\n')
        val kept = StringBuilder(unified.length)
        for (ch in unified) {
            if (ch == '\n' || ch == '\t' || !ch.isISOControl()) kept.append(ch)
        }
        var text = kept.toString().trim()
        while (text.contains("\n\n\n")) text = text.replace("\n\n\n", "\n\n")
        if (text.length > MAX_MESSAGE) {
            text = text.substring(0, MAX_MESSAGE)
            if (text.isNotEmpty() && text.last().isHighSurrogate()) text = text.dropLast(1)
        }
        return text.trim()
    }
}

object FeedbackQueue {
    fun add(queue: List<FeedbackItem>, item: FeedbackItem): Pair<List<FeedbackItem>, AddResult> {
        if (item.message.length < FeedbackRules.MIN_MESSAGE) return queue to AddResult.TOO_SHORT
        if (queue.any { it.message == item.message && it.kind == item.kind }) return queue to AddResult.DUPLICATE
        if (queue.size >= FeedbackRules.MAX_QUEUE) return queue to AddResult.QUEUE_FULL
        return (queue + item) to AddResult.ADDED
    }

    /** Oldest first. A batch is its own package, never mixed with the rule reports. */
    fun nextBatch(queue: List<FeedbackItem>): List<FeedbackItem> =
        queue.filter { it.attempts < FeedbackRules.MAX_REJECTIONS }.sortedBy { it.createdAt }.take(FeedbackRules.BATCH_SIZE)

    fun markSent(queue: List<FeedbackItem>, ids: Set<String>): List<FeedbackItem> =
        queue.filterNot { it.id in ids }

    /** Only a real rejection counts toward the retry limit. A dead network or a busy server does not. */
    fun markFailed(
        queue: List<FeedbackItem>,
        ids: Set<String>,
        error: String,
        countAttempt: Boolean = true,
    ): List<FeedbackItem> = queue.map {
        if (it.id in ids) {
            it.copy(attempts = it.attempts + if (countAttempt) 1 else 0, lastError = error.take(60))
        } else {
            it
        }
    }

    fun remove(queue: List<FeedbackItem>, id: String): List<FeedbackItem> = queue.filterNot { it.id == id }

    fun encode(queue: List<FeedbackItem>): String = JsonMini.encode(
        queue.map { item ->
            mapOf(
                "id" to item.id,
                "kind" to item.kind.wire,
                "message" to item.message,
                "appVersion" to item.appVersion,
                "createdAt" to item.createdAt,
                "attempts" to item.attempts,
                "lastError" to item.lastError,
            )
        },
    )

    fun decode(raw: String?): List<FeedbackItem> {
        if (raw.isNullOrBlank()) return emptyList()
        val parsed = try {
            JsonMini.parse(raw) as? List<*>
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        return parsed.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val obj = map as Map<String, Any?>
            val id = JsonMini.str(obj, "id") ?: return@mapNotNull null
            val message = JsonMini.str(obj, "message") ?: return@mapNotNull null
            FeedbackItem(
                id = id,
                kind = FeedbackKind.fromWire(JsonMini.str(obj, "kind")),
                message = message,
                appVersion = JsonMini.str(obj, "appVersion").orEmpty(),
                createdAt = JsonMini.long(obj, "createdAt") ?: 0L,
                attempts = JsonMini.int(obj, "attempts") ?: 0,
                lastError = JsonMini.str(obj, "lastError").orEmpty(),
            )
        }
    }
}

data class FeedbackPayload(
    val id: String,
    val kind: String,
    val message: String,
    val appVersion: String,
    val clientHash: String,
    val payloadHash: String,
    val date: String,
)

object FeedbackPayloads {
    fun canonical(id: String, kind: String, message: String, clientHash: String): String =
        "$id|$kind|$message|$clientHash"

    fun build(item: FeedbackItem, clientHash: String, date: String): FeedbackPayload = FeedbackPayload(
        id = item.id,
        kind = item.kind.wire,
        message = item.message,
        appVersion = item.appVersion,
        clientHash = clientHash,
        payloadHash = Digests.sha256(canonical(item.id, item.kind.wire, item.message, clientHash)),
        date = date,
    )

    /** The feedback package. Rule reports go out in a separate request to a different path. */
    fun toJson(payloads: List<FeedbackPayload>): String = JsonMini.encode(
        mapOf(
            "feedback" to payloads.map {
                mapOf(
                    "id" to it.id,
                    "kind" to it.kind,
                    "message" to it.message,
                    "app_version" to it.appVersion,
                    "client_hash" to it.clientHash,
                    "payload_hash" to it.payloadHash,
                    "date" to it.date,
                )
            },
        ),
    )
}

interface FeedbackStore {
    fun list(): List<FeedbackItem>

    /** Read-modify-write in one step, so a flush and a new note never overwrite each other. */
    fun update(block: (List<FeedbackItem>) -> List<FeedbackItem>): List<FeedbackItem>
}

sealed class FlushOutcome {
    data object NothingToSend : FlushOutcome()
    data object NotConfigured : FlushOutcome()
    data class Sent(val count: Int, val remaining: Int) : FlushOutcome()
    data class RateLimited(val sent: Int) : FlushOutcome()
    data class Failed(val code: String) : FlushOutcome()
}

/** Sends queued feedback in batches. Items leave the queue only after the Worker lists their id as accepted. */
class FeedbackFlusher(
    private val store: FeedbackStore,
    private val transport: HttpTransport,
    private val endpoint: () -> String?,
    private val clientHash: () -> String,
    private val today: () -> String,
) {
    fun flush(): FlushOutcome {
        val base = endpoint() ?: return FlushOutcome.NotConfigured
        var sent = 0
        repeat(MAX_BATCHES) {
            val batch = FeedbackQueue.nextBatch(store.list())
            if (batch.isEmpty()) {
                return if (sent == 0) FlushOutcome.NothingToSend else FlushOutcome.Sent(sent, store.list().size)
            }
            val batchIds = batch.map { it.id }.toSet()
            val payloads = batch.map { FeedbackPayloads.build(it, clientHash(), today()) }
            val response = try {
                transport.execute(
                    HttpRequest(
                        url = "$base/feedback",
                        headers = mapOf(
                            "Accept" to "application/json",
                            "Content-Type" to "application/json",
                            "User-Agent" to "CallGuard",
                        ),
                        method = "POST",
                        body = FeedbackPayloads.toJson(payloads),
                    ),
                    20_000,
                )
            } catch (_: Exception) {
                store.update { FeedbackQueue.markFailed(it, batchIds, "network", countAttempt = false) }
                return FlushOutcome.Failed("network")
            }
            val parsed = response.body?.let { runCatching { JsonMini.parseObject(it) }.getOrNull() }
            val accepted = parsed?.let { JsonMini.array(it, "accepted") }.orEmpty()
                .mapNotNull { it as? String }.toSet().intersect(batchIds)
            val rejected = parsed?.let { JsonMini.array(it, "rejected") }.orEmpty()
                .mapNotNull { it as? String }.toSet().intersect(batchIds)
            val unanswered = batchIds - accepted - rejected
            sent += accepted.size
            when {
                response.status == 429 -> {
                    store.update {
                        FeedbackQueue.markFailed(FeedbackQueue.markSent(it, accepted), unanswered, "rate", countAttempt = false)
                    }
                    return FlushOutcome.RateLimited(sent)
                }
                response.status !in 200..299 -> {
                    val client = response.status in 400..499
                    store.update {
                        FeedbackQueue.markFailed(
                            FeedbackQueue.markSent(it, accepted),
                            unanswered,
                            "http ${response.status}",
                            countAttempt = client,
                        )
                    }
                    return FlushOutcome.Failed("http ${response.status}")
                }
            }
            store.update {
                FeedbackQueue.markFailed(FeedbackQueue.markSent(it, accepted), rejected, "rejected")
            }
            if (accepted.isEmpty()) {
                // A reply that confirms nothing means the notes stay queued. Do not loop on them.
                return if (rejected.isNotEmpty()) FlushOutcome.Sent(sent, store.list().size) else FlushOutcome.Failed("empty")
            }
        }
        return FlushOutcome.Sent(sent, store.list().size)
    }

    private companion object {
        const val MAX_BATCHES = 5
    }
}
