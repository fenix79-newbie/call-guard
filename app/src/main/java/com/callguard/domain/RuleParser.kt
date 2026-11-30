package com.callguard.domain

data class ParsedRuleFile(
    val entries: List<BlocklistEntry>,
    val prefixes: List<String>,
    val regexes: List<String>,
)

data class RuleSnapshot(
    val prefixes: List<String> = emptyList(),
    val regexes: List<String> = emptyList(),
    val remoteNumbers: Set<String> = emptySet(),
    val remotePrefixes: List<String> = emptyList(),
    val remoteRegexes: List<String> = emptyList(),
)

object RuleParser {
    /**
     * AdGuard-style list: `!` and `#` comments, one number per line, `prefix:` / trailing `*`,
     * `regex:`, or a `number,category,note,added_at` CSV (header optional).
     */
    fun parse(
        text: String,
        sourceNote: String = "subscribed",
        addedAt: String = "1970-01-01T00:00:00Z",
    ): ParsedRuleFile {
        val entries = linkedMapOf<String, BlocklistEntry>()
        val prefixes = linkedSetOf<String>()
        val regexes = linkedSetOf<String>()
        var inherited = "remote"
        for (rawLine in BlocklistCsv.splitLines(text)) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("[")) continue
            if (line.startsWith("!") || line.startsWith("#")) {
                BlocklistTxt.headerReason(line)?.let { inherited = it }
                continue
            }
            val (body, comment) = BlocklistTxt.splitInline(line)
            if (body.isEmpty()) continue
            val inline = comment?.let { BlocklistTxt.reasonToken(it) }
            if (!body.contains(",")) {
                classifyToken(body, sourceNote, addedAt, entries, prefixes, regexes, inline ?: inherited)
                continue
            }
            val cols = BlocklistCsv.parseLine(body).map { it.trim() }
            if (cols.isEmpty()) continue
            if (cols[0].equals("number", ignoreCase = true)) continue
            val numberRaw = cols[0]
            if (numberRaw.isEmpty()) continue
            val category = inline
                ?: BlocklistCsv.slug(cols.getOrNull(1)?.ifBlank { inherited } ?: inherited).let { slug ->
                    if (slug == "remote" || slug.isBlank()) inherited else slug
                }
            val note = cols.getOrNull(2)?.ifBlank { sourceNote } ?: sourceNote
            val whenAdded = cols.getOrNull(3)?.takeIf { it.isNotBlank() } ?: addedAt
            classifyToken(numberRaw, note, whenAdded, entries, prefixes, regexes, category)
        }
        return ParsedRuleFile(
            entries = entries.values.sortedBy { it.number },
            prefixes = prefixes.toList(),
            regexes = regexes.toList(),
        )
    }

    private fun classifyToken(
        token: String,
        note: String,
        addedAt: String,
        entries: LinkedHashMap<String, BlocklistEntry>,
        prefixes: LinkedHashSet<String>,
        regexes: LinkedHashSet<String>,
        category: String = "remote",
    ) {
        val trimmed = token.trim()
        if (trimmed.startsWith("regex:", ignoreCase = true)) {
            val pattern = trimmed.substring(6).trim()
            if (pattern.isNotEmpty() && pattern.length <= 200) regexes.add(pattern)
            return
        }
        if (trimmed.startsWith("prefix:", ignoreCase = true) || trimmed.endsWith("*")) {
            if (PrefixMatcher.digitsKey(trimmed) != null) prefixes.add(trimmed)
            return
        }
        val number = PhoneNormalizer.normalize(trimmed).e164OrNull ?: return
        val candidate = BlocklistEntry(number, category, note.take(200), addedAt)
        val existing = entries[number]
        if (existing == null || BlocklistCsv.compareAddedAt(candidate.addedAt, existing.addedAt) >= 0) {
            entries[number] = candidate
        }
    }
}

object RuleMatch {
    fun regex(pattern: String, e164: String): Boolean {
        if (pattern.isEmpty() || pattern.length > 200) return false
        val compiled = try {
            Regex(pattern)
        } catch (_: IllegalArgumentException) {
            return false
        }
        return try {
            compiled.containsMatchIn(e164)
        } catch (_: Exception) {
            false
        }
    }
}
