package com.callguard.domain

import java.time.Instant

data class BlocklistEntry(
    val number: String,
    val category: String,
    val note: String,
    val addedAt: String,
    val source: String = "user",
)

object BlocklistCsv {
    const val HEADER = "number,category,note,added_at"

    fun parse(text: String): List<BlocklistEntry> {
        val map = linkedMapOf<String, BlocklistEntry>()
        for (rawLine in splitLines(text)) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) continue
            val cols = parseLine(line).map { it.trim() }
            if (cols.isEmpty()) continue
            if (cols[0].equals("number", ignoreCase = true)) continue
            val numberRaw = cols[0]
            if (numberRaw.isEmpty()) continue
            if (numberRaw.endsWith("*") ||
                numberRaw.startsWith("prefix:", ignoreCase = true) ||
                numberRaw.startsWith("regex:", ignoreCase = true)
            ) {
                continue
            }
            val phone = PhoneNormalizer.normalize(numberRaw)
            val number = phone.e164OrNull ?: continue
            val category = slug(cols.getOrNull(1).orEmpty())
            val note = cols.getOrNull(2).orEmpty().take(NOTE_MAX)
            val addedAt = cols.getOrNull(3)?.takeIf { it.isNotBlank() } ?: EPOCH
            val candidate = BlocklistEntry(number, category, note, addedAt)
            val existing = map[number]
            if (existing == null || compareAddedAt(candidate.addedAt, existing.addedAt) >= 0) {
                map[number] = candidate
            }
        }
        return map.values.sortedBy { it.number }
    }

    fun render(entries: List<BlocklistEntry>): String {
        val body = entries
            .sortedBy { it.number }
            .joinToString("\n") { entry ->
                listOf(entry.number, entry.category, entry.note, entry.addedAt).joinToString(",") { escape(it) }
            }
        return if (body.isEmpty()) "$HEADER\n" else "$HEADER\n$body\n"
    }

    /**
     * Deduplicate by normalized number. The later `added_at` wins.
     * On a tie the local row wins so an on-device note is kept.
     */
    fun merge(local: List<BlocklistEntry>, remote: List<BlocklistEntry>): List<BlocklistEntry> {
        val map = linkedMapOf<String, BlocklistEntry>()
        for (entry in remote) consider(map, entry, preferOnTie = false)
        for (entry in local) consider(map, entry, preferOnTie = true)
        return map.values.sortedBy { it.number }
    }

    private fun consider(
        map: LinkedHashMap<String, BlocklistEntry>,
        entry: BlocklistEntry,
        preferOnTie: Boolean,
    ) {
        val existing = map[entry.number]
        if (existing == null) {
            map[entry.number] = entry
            return
        }
        val cmp = compareAddedAt(entry.addedAt, existing.addedAt)
        if (cmp > 0 || (cmp == 0 && preferOnTie)) {
            map[entry.number] = entry
        }
    }

    fun compareAddedAt(a: String, b: String): Int {
        val ia = parseInstant(a)
        val ib = parseInstant(b)
        return when {
            ia != null && ib != null -> ia.compareTo(ib)
            ia != null -> 1
            ib != null -> -1
            else -> a.compareTo(b)
        }
    }

    fun slug(raw: String): String {
        val cleaned = raw.trim().lowercase().filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        return cleaned.take(32).ifBlank { "other" }
    }

    private fun parseInstant(raw: String): Instant? = try {
        Instant.parse(raw.trim())
    } catch (_: Exception) {
        null
    }

    internal fun splitLines(text: String): List<String> {
        val stripped = text.removePrefix("\uFEFF")
        return stripped.split('\n').map { it.trimEnd('\r') }
    }

    internal fun parseLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"')
                        i += 2
                        continue
                    }
                    inQuotes = false
                    i++
                    continue
                }
                cur.append(c)
                i++
            } else {
                when (c) {
                    '"' -> {
                        inQuotes = true
                        i++
                    }
                    ',' -> {
                        out.add(cur.toString())
                        cur.clear()
                        i++
                    }
                    else -> {
                        cur.append(c)
                        i++
                    }
                }
            }
        }
        out.add(cur.toString())
        return out
    }

    private fun escape(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuote) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }

    private const val NOTE_MAX = 200
    internal const val EPOCH = "1970-01-01T00:00:00Z"
}
