package com.callguard.data

import com.callguard.domain.FeedbackItem
import com.callguard.domain.FeedbackQueue
import com.callguard.domain.FeedbackStore
import com.callguard.domain.MergedLog
import com.callguard.domain.MergedState
import java.io.File

internal fun atomicWrite(file: File, text: String) {
    file.parentFile?.mkdirs()
    val tmp = File(file.parentFile, file.name + ".tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(file)) {
        file.writeText(text)
        tmp.delete()
    }
}

/** The feedback queue on disk. A broken file reads as an empty queue instead of crashing the app. */
class FileFeedbackStore(private val file: File) : FeedbackStore {
    private val lock = Any()

    override fun list(): List<FeedbackItem> = synchronized(lock) {
        if (!file.exists()) emptyList() else FeedbackQueue.decode(runCatching { file.readText() }.getOrNull())
    }

    /** Read-modify-write under one lock so a background flush cannot drop a note typed at the same moment. */
    override fun update(block: (List<FeedbackItem>) -> List<FeedbackItem>): List<FeedbackItem> = synchronized(lock) {
        val current = if (!file.exists()) emptyList() else FeedbackQueue.decode(runCatching { file.readText() }.getOrNull())
        val next = block(current)
        atomicWrite(file, FeedbackQueue.encode(next))
        next
    }
}

/** Numbers that a private sync or the community channel has already taken. One number per line. */
class SyncedNumbersStore(private val file: File) {
    private val lock = Any()

    fun all(): Set<String> = synchronized(lock) {
        if (!file.exists()) emptySet() else file.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun addAll(numbers: Collection<String>) = synchronized(lock) {
        if (numbers.isEmpty()) return@synchronized
        val merged = (all() + numbers).sorted()
        atomicWrite(file, merged.joinToString("\n"))
    }
}

class MergedStore(private val file: File) {
    private val lock = Any()

    fun read(): MergedState = synchronized(lock) {
        if (!file.exists()) MergedState() else MergedLog.decode(runCatching { file.readText() }.getOrNull())
    }

    fun update(block: (MergedState) -> MergedState): MergedState = synchronized(lock) {
        val next = block(if (!file.exists()) MergedState() else MergedLog.decode(runCatching { file.readText() }.getOrNull()))
        atomicWrite(file, MergedLog.encode(next))
        next
    }
}
