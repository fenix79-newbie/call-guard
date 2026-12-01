package com.callguard.domain

/**
 * Built-in public lists. Open-source installs can enable these with a switch.
 * The URL is a raw HTTPS file, so no repository token is required.
 */
object BuiltinFilters {
    data class Spec(val name: String, val url: String, val enabledByDefault: Boolean)

    val malaysia = Spec(
        name = "Malaysia Blocklist",
        url = "https://raw.githubusercontent.com/fenix79-newbie/call-guard/main/rules/blocklist.txt",
        enabledByDefault = true,
    )

    val usEurope = Spec(
        name = "US/Europe Blocklist",
        url = "https://raw.githubusercontent.com/fenix79-newbie/call-guard/main/rules/us-europe-blocklist.txt",
        enabledByDefault = false,
    )

    val all = listOf(malaysia, usEurope)

    fun byUrl(url: String): Spec? = all.firstOrNull { it.url == url.trim() }
}

object SubscriptionLimits {
    /** Per-subscription phone-number cap. Prefix and regex rules are not counted here. */
    const val MAX_NUMBERS = 200_000
}

data class Subscription(
    val url: String,
    val enabled: Boolean,
    val name: String = "",
    val builtin: Boolean = false,
    val ruleCount: Int = 0,
    val updatedAt: Long = 0L,
    val truncated: Boolean = false,
    val totalParsed: Int = 0,
) {
    fun displayName(): String {
        if (name.isNotBlank()) return name
        BuiltinFilters.byUrl(url)?.let { return it.name }
        return url.removePrefix("https://").removePrefix("http://").substringBefore("?")
    }
}

object SubscriptionCatalog {
    fun ensureBuiltins(items: List<Subscription>): List<Subscription> {
        val tagged = items.map { item ->
            val spec = BuiltinFilters.byUrl(item.url)
            if (spec == null) {
                item.copy(builtin = false)
            } else {
                item.copy(builtin = true, name = spec.name)
            }
        }
        val known = tagged.map { it.url }.toSet()
        val missing = BuiltinFilters.all.filter { it.url !in known }.map { spec ->
            Subscription(
                url = spec.url,
                enabled = spec.enabledByDefault,
                name = spec.name,
                builtin = true,
            )
        }
        return (missing + tagged).distinctBy { it.url }
    }

    fun decode(raw: String?): List<Subscription> {
        if (raw.isNullOrBlank()) return emptyList()
        val parsed = JsonMini.parse(raw) as? List<*> ?: return emptyList()
        return parsed.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val obj = map as Map<String, Any?>
            val url = JsonMini.str(obj, "url") ?: return@mapNotNull null
            Subscription(
                url = url,
                enabled = JsonMini.bool(obj, "enabled"),
                name = JsonMini.str(obj, "name").orEmpty(),
                builtin = JsonMini.bool(obj, "builtin"),
                ruleCount = JsonMini.int(obj, "ruleCount") ?: 0,
                updatedAt = JsonMini.long(obj, "updatedAt") ?: 0L,
                truncated = JsonMini.bool(obj, "truncated"),
                totalParsed = JsonMini.int(obj, "totalParsed") ?: 0,
            )
        }
    }

    fun encode(items: List<Subscription>): String {
        val encoded = items.map { item ->
            mapOf(
                "url" to item.url,
                "enabled" to item.enabled,
                "name" to item.name,
                "builtin" to item.builtin,
                "ruleCount" to item.ruleCount,
                "updatedAt" to item.updatedAt,
                "truncated" to item.truncated,
                "totalParsed" to item.totalParsed,
            )
        }
        return JsonMini.encode(encoded)
    }

    /** Merge only the lists whose switch is on. Disabled lists stay downloaded but idle. */
    fun mergeEnabled(
        subscriptions: List<Subscription>,
        sources: Map<String, RuleSnapshot>,
    ): RuleSnapshot {
        val enabled = subscriptions.filter { it.enabled }.map { it.url }.toSet()
        val numbers = linkedSetOf<String>()
        val prefixes = mutableListOf<String>()
        val regexes = mutableListOf<String>()
        for (url in enabled) {
            val source = sources[url] ?: continue
            numbers.addAll(source.remoteNumbers)
            prefixes.addAll(source.remotePrefixes)
            regexes.addAll(source.remoteRegexes)
        }
        return RuleSnapshot(
            remoteNumbers = numbers,
            remotePrefixes = prefixes.distinct(),
            remoteRegexes = regexes.distinct(),
        )
    }
}

object ActiveRules {
    fun snapshot(
        localPrefixes: List<String>,
        localRegexes: List<String>,
        remote: RuleSnapshot,
        prefixRegexEnabled: Boolean,
        remoteEnabled: Boolean,
    ): RuleSnapshot = RuleSnapshot(
        prefixes = if (prefixRegexEnabled) localPrefixes else emptyList(),
        regexes = if (prefixRegexEnabled) localRegexes else emptyList(),
        remoteNumbers = if (remoteEnabled) remote.remoteNumbers else emptySet(),
        remotePrefixes = if (remoteEnabled) remote.remotePrefixes else emptyList(),
        remoteRegexes = if (remoteEnabled) remote.remoteRegexes else emptyList(),
    )

    fun count(
        localNumbers: Int,
        prefixes: Int,
        regexes: Int,
        remoteNumbers: Int,
        remotePrefixes: Int,
        remoteRegexes: Int,
        prefixRegexEnabled: Boolean,
        remoteEnabled: Boolean,
    ): Int {
        var total = localNumbers.coerceAtLeast(0)
        if (prefixRegexEnabled) total += prefixes.coerceAtLeast(0) + regexes.coerceAtLeast(0)
        if (remoteEnabled) {
            total += remoteNumbers.coerceAtLeast(0) +
                remotePrefixes.coerceAtLeast(0) +
                remoteRegexes.coerceAtLeast(0)
        }
        return total
    }
}

object UpdateSchedule {
    val hours = listOf(6, 12, 24, 168)

    fun coerce(hours: Int): Int = if (hours in this.hours) hours else 24
}

object CommunityPolicy {
    /**
     * Optional built-in ingest. Empty means contribution uses only a Worker URL
     * saved in the developer settings. No token is embedded here.
     */
    const val BUILTIN_REPORT_URL = ""

    fun endpoint(enabled: Boolean, customUrl: String): String? {
        if (!enabled) return null
        val custom = customUrl.trim().trimEnd('/')
        if (custom.isNotEmpty() && RuleUrls.isAllowed(custom)) return custom
        val builtin = BUILTIN_REPORT_URL.trim().trimEnd('/')
        if (builtin.isNotEmpty() && RuleUrls.isAllowed(builtin)) return builtin
        return null
    }
}
