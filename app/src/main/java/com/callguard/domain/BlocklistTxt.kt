package com.callguard.domain

/**
 * AdGuard-style blocklist. `#` and `!` lines are comments. `# [scam]` sets the
 * category for the following numbers. `+60123456789 # scam` is an inline reason.
 * A `number,category,note,added_at` CSV is still accepted.
 */
object BlocklistTxt {
    private val header = Regex("""^[#!]\s*\[([A-Za-z0-9_-]+)]""")
    private val sectionMarker = Regex("""^[#!]\s*\[[A-Za-z0-9_-]+]\s*$""")
    private val defaultHeader = listOf(
        "# CallGuard blocklist",
        "# Numbers are E.164. Lines starting with # or ! are comments.",
    )

    fun parse(text: String): List<BlocklistEntry> {
        if (isCsv(text)) return BlocklistCsv.parse(text)
        val map = linkedMapOf<String, BlocklistEntry>()
        var category = "other"
        for (rawLine in BlocklistCsv.splitLines(text)) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("!")) continue
            if (line.startsWith("#") || line.startsWith("[")) {
                headerReason(line)?.let { category = it }
                continue
            }
            val (body, comment) = splitInline(line)
            if (body.isEmpty()) continue
            if (body.contains(",")) {
                parseCsvRow(body, map)
                continue
            }
            if (isPattern(body)) continue
            val number = PhoneNormalizer.normalize(body).e164OrNull ?: continue
            if (EmergencyNumbers.isProtectedNumber(number)) continue
            val reason = comment?.let { reasonToken(it) } ?: category
            map[number] = BlocklistEntry(
                number = number,
                category = ReportReasons.normalize(reason),
                note = "",
                addedAt = BlocklistCsv.EPOCH,
                source = Sources.USER,
            )
        }
        return map.values.sortedBy { it.number }
    }

    fun renderSanitized(entries: List<BlocklistEntry>): String = renderMerged(null, entries)

    /**
     * Rebuild the number sections, but keep comment lines already in the remote file.
     * A personal sync must not replace the community header with a shorter generated one.
     * Exact `# [scam]` section markers are rewritten with the merged numbers.
     */
    fun renderMerged(remoteText: String?, entries: List<BlocklistEntry>): String {
        val header = if (remoteText.isNullOrBlank()) defaultHeader else preservedHeader(remoteText)
        val lines = mutableListOf<String>()
        lines += header
        val rows = sanitizedRows(entries)
        val separate = header != defaultHeader && lines.lastOrNull()?.isBlank() != true && rows.isNotEmpty()
        if (separate) lines += ""
        for (reason in listOf("scam", "telemarketer", "spam", "other")) {
            val group = rows.filter { it.second == reason }
            if (group.isEmpty()) continue
            lines += "# [$reason]"
            group.forEach { (number, label) -> lines += "$number # $label" }
        }
        lines += ""
        return lines.joinToString("\n")
    }

    private fun preservedHeader(remoteText: String): List<String> {
        val kept = mutableListOf<String>()
        for (raw in BlocklistCsv.splitLines(remoteText)) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                if (kept.isNotEmpty() && kept.last().isNotEmpty()) kept += ""
                continue
            }
            val comment = trimmed.startsWith("#") || trimmed.startsWith("!")
            if (comment && !sectionMarker.matches(trimmed)) kept += trimmed
        }
        while (kept.lastOrNull()?.isEmpty() == true) kept.removeAt(kept.lastIndex)
        return kept.ifEmpty { defaultHeader }
    }

    private fun sanitizedRows(entries: List<BlocklistEntry>): List<Pair<String, String>> {
        return entries
            .mapNotNull { entry ->
                val number = PhoneNormalizer.normalize(entry.number).e164OrNull ?: return@mapNotNull null
                if (EmergencyNumbers.isProtectedNumber(number)) return@mapNotNull null
                number to ReportReasons.normalize(entry.category)
            }
            .distinctBy { it.first }
            .sortedBy { it.first }
    }

    fun headerReason(line: String): String? {
        val match = header.find(line.trim()) ?: return null
        return ReportReasons.normalize(match.groupValues[1])
    }

    fun reasonToken(comment: String): String? {
        val token = comment.trim().substringBefore(' ').substringBefore('\t')
        val slug = BlocklistCsv.slug(token)
        return slug.takeIf { it in ReportReasons.ALLOWED }
    }

    fun splitInline(line: String): Pair<String, String?> {
        val hash = line.indexOf('#')
        if (hash < 0) return line.trim() to null
        val body = line.substring(0, hash).trim()
        if (body.isEmpty()) return line.trim() to null
        val comment = line.substring(hash + 1).trim()
        return body to comment.ifBlank { null }
    }

    private fun isCsv(text: String): Boolean {
        val first = BlocklistCsv.splitLines(text).map { it.trim() }.firstOrNull { line ->
            line.isNotEmpty() && !line.startsWith("#") && !line.startsWith("!")
        } ?: return false
        if (!first.contains(",")) return false
        val head = first.substringBefore(",").trim()
        return head.equals("number", ignoreCase = true) || head.any { it.isDigit() }
    }

    private fun isPattern(body: String): Boolean {
        return body.startsWith("regex:", ignoreCase = true) ||
            body.startsWith("prefix:", ignoreCase = true) ||
            body.endsWith("*")
    }

    private fun parseCsvRow(line: String, map: LinkedHashMap<String, BlocklistEntry>) {
        val cols = BlocklistCsv.parseLine(line).map { it.trim() }
        if (cols.isEmpty() || cols[0].equals("number", ignoreCase = true)) return
        val number = PhoneNormalizer.normalize(cols[0]).e164OrNull ?: return
        if (EmergencyNumbers.isProtectedNumber(number)) return
        val candidate = BlocklistEntry(
            number = number,
            category = ReportReasons.normalize(cols.getOrNull(1).orEmpty()),
            note = cols.getOrNull(2).orEmpty().take(200),
            addedAt = cols.getOrNull(3)?.takeIf { it.isNotBlank() } ?: BlocklistCsv.EPOCH,
        )
        val existing = map[number]
        if (existing == null || BlocklistCsv.compareAddedAt(candidate.addedAt, existing.addedAt) >= 0) {
            map[number] = candidate
        }
    }
}

object BlocklistMeta {
    fun encode(entries: List<BlocklistEntry>): String {
        val rows = entries.map { entry ->
            mapOf(
                "number" to entry.number,
                "category" to entry.category,
                "note" to entry.note,
                "addedAt" to entry.addedAt,
                "source" to entry.source,
            )
        }
        return JsonMini.encode(rows)
    }

    fun overlay(entries: List<BlocklistEntry>, metaText: String): List<BlocklistEntry> {
        val parsed = JsonMini.parse(metaText) as? List<*> ?: return entries
        val extras = linkedMapOf<String, BlocklistEntry>()
        for (item in parsed) {
            val map = item as? Map<*, *> ?: continue
            @Suppress("UNCHECKED_CAST")
            val obj = map as Map<String, Any?>
            val number = JsonMini.str(obj, "number") ?: continue
            extras[number] = BlocklistEntry(
                number = number,
                category = JsonMini.str(obj, "category").orEmpty(),
                note = JsonMini.str(obj, "note").orEmpty(),
                addedAt = JsonMini.str(obj, "addedAt").orEmpty(),
                source = JsonMini.str(obj, "source") ?: Sources.USER,
            )
        }
        return entries.map { entry ->
            val extra = extras[entry.number] ?: return@map entry
            entry.copy(
                category = extra.category.ifBlank { entry.category },
                note = extra.note,
                addedAt = extra.addedAt.ifBlank { entry.addedAt },
                source = extra.source.ifBlank { Sources.USER },
            )
        }
    }
}
