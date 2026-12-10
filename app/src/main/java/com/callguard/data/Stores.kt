package com.callguard.data

import android.content.Context
import android.content.SharedPreferences
import com.callguard.domain.AppLanguage
import com.callguard.domain.BlockMode
import com.callguard.domain.BlocklistCsv
import com.callguard.domain.BlocklistEntry
import com.callguard.domain.BlocklistMeta
import com.callguard.domain.BlocklistStore
import com.callguard.domain.BlocklistTxt
import com.callguard.domain.EmergencyNumbers
import com.callguard.domain.DecisionAction
import com.callguard.domain.DecisionReason
import com.callguard.domain.GithubConfig
import com.callguard.domain.HistoryEntry
import com.callguard.domain.HistorySink
import com.callguard.domain.JsonMini
import com.callguard.domain.PenipuPhoneReport
import com.callguard.domain.RecentCallLog
import com.callguard.domain.RuleSnapshot
import com.callguard.domain.ScreeningSettings
import com.callguard.domain.Subscription
import com.callguard.domain.SubscriptionCatalog
import com.callguard.domain.SubscriptionLimits
import com.callguard.domain.SyncOutcome
import com.callguard.domain.UpdateSchedule
import java.io.File

class SettingsStore(private val prefs: SharedPreferences) {
    fun current(): ScreeningSettings = ScreeningSettings(
        screeningEnabled = prefs.getBoolean(KEY_SCREENING, true),
        contactsWhitelistEnabled = prefs.getBoolean(KEY_CONTACTS, true),
        readContactsGranted = false,
        repeatedCallBypassEnabled = prefs.getBoolean(KEY_REPEATED, true),
        blockHiddenNumbers = prefs.getBoolean(KEY_HIDDEN, false),
        blockNonMalaysiaInternational = prefs.getBoolean(KEY_INTL, false),
        penipuEnabled = prefs.getBoolean(KEY_PENIPU, false),
        penipuThreshold = prefs.getInt(KEY_THRESHOLD, 40).coerceIn(0, 100),
        blockMode = blockMode(),
        postCallPromptEnabled = prefs.getBoolean(KEY_PROMPT, true),
        temporaryAllowUntilMillis = prefs.getLong(KEY_TEMP_ALLOW, 0L),
    )

    fun blockMode(): BlockMode = when (prefs.getString(KEY_MODE, null)) {
        BlockMode.SILENCE_ONLY.name -> BlockMode.SILENCE_ONLY
        else -> BlockMode.REJECT_AND_SILENCE
    }

    fun setScreeningEnabled(value: Boolean) = prefs.edit().putBoolean(KEY_SCREENING, value).apply()
    fun setContactsWhitelist(value: Boolean) = prefs.edit().putBoolean(KEY_CONTACTS, value).apply()
    fun setRepeatedBypass(value: Boolean) = prefs.edit().putBoolean(KEY_REPEATED, value).apply()
    fun setBlockHidden(value: Boolean) = prefs.edit().putBoolean(KEY_HIDDEN, value).apply()
    fun setBlockInternational(value: Boolean) = prefs.edit().putBoolean(KEY_INTL, value).apply()

    fun remoteRulesEnabled(): Boolean = prefs.getBoolean(KEY_REMOTE, true)

    fun setRemoteRulesEnabled(value: Boolean) = prefs.edit().putBoolean(KEY_REMOTE, value).apply()

    fun prefixRegexEnabled(): Boolean = prefs.getBoolean(KEY_PREFIX_REGEX, true)

    fun setPrefixRegexEnabled(value: Boolean) = prefs.edit().putBoolean(KEY_PREFIX_REGEX, value).apply()

    fun autoUpdateRules(): Boolean = prefs.getBoolean(KEY_AUTO_RULES, true)

    fun setAutoUpdateRules(value: Boolean) = prefs.edit().putBoolean(KEY_AUTO_RULES, value).apply()

    fun updateIntervalHours(): Int = UpdateSchedule.coerce(prefs.getInt(KEY_INTERVAL, 24))

    fun setUpdateIntervalHours(hours: Int) {
        prefs.edit().putInt(KEY_INTERVAL, UpdateSchedule.coerce(hours)).apply()
    }

    /** Existing installs that already saved a Worker URL keep contributing until the switch is changed. */
    fun communityContributionEnabled(): Boolean {
        if (prefs.contains(KEY_CONTRIB)) return prefs.getBoolean(KEY_CONTRIB, false)
        return workerUrl().isNotBlank()
    }

    fun setCommunityContribution(value: Boolean) = prefs.edit().putBoolean(KEY_CONTRIB, value).apply()

    fun autoCheckUpdates(): Boolean = prefs.getBoolean(KEY_AUTO_APP, true)

    fun setAutoCheckUpdates(value: Boolean) = prefs.edit().putBoolean(KEY_AUTO_APP, value).apply()
    fun setPenipuEnabled(value: Boolean) = prefs.edit().putBoolean(KEY_PENIPU, value).apply()
    fun setThreshold(value: Int) = prefs.edit().putInt(KEY_THRESHOLD, value.coerceIn(0, 100)).apply()
    fun setBlockMode(mode: BlockMode) = prefs.edit().putString(KEY_MODE, mode.name).apply()
    fun setPostCallPrompt(value: Boolean) = prefs.edit().putBoolean(KEY_PROMPT, value).apply()

    fun setTemporaryAllowUntil(millis: Long) = prefs.edit().putLong(KEY_TEMP_ALLOW, millis).apply()

    fun penipuTtlMillis(): Long = prefs.getInt(KEY_TTL_HOURS, 24).coerceIn(1, 24 * 30).toLong() * 60L * 60L * 1000L

    fun language(): AppLanguage = AppLanguage.fromStorage(prefs.getString(KEY_LANG, null))

    fun setLanguage(language: AppLanguage) = prefs.edit().putString(KEY_LANG, language.storageValue()).apply()

    fun ensureLanguageDefault(): AppLanguage {
        if (!prefs.contains(KEY_LANG)) {
            prefs.edit().putString(KEY_LANG, AppLanguage.ZH.storageValue()).apply()
            return AppLanguage.ZH
        }
        return language()
    }

    fun prefixes(): List<String> = jsonStringList(prefs.getString(KEY_PREFIXES, null))

    fun regexes(): List<String> = jsonStringList(prefs.getString(KEY_REGEXES, null))

    fun setPrefixes(values: List<String>) = prefs.edit().putString(KEY_PREFIXES, JsonMini.encode(values)).apply()

    fun setRegexes(values: List<String>) = prefs.edit().putString(KEY_REGEXES, JsonMini.encode(values)).apply()

    fun githubConfig(token: String): GithubConfig = GithubConfig(
        owner = prefs.getString(KEY_OWNER, null)?.ifBlank { null } ?: "fenix79-newbie",
        repo = prefs.getString(KEY_REPO, null)?.ifBlank { null } ?: "call-guard",
        branch = prefs.getString(KEY_BRANCH, null)?.ifBlank { null } ?: "main",
        path = githubPath(),
        token = token,
    )

    fun saveGithub(owner: String, repo: String, branch: String, path: String) {
        prefs.edit()
            .putString(KEY_OWNER, owner.trim())
            .putString(KEY_REPO, repo.trim())
            .putString(KEY_BRANCH, branch.trim())
            .putString(KEY_PATH, path.trim())
            .apply()
    }

    fun recordSync(outcome: SyncOutcome) {
        val code = when (outcome) {
            SyncOutcome.SkippedUnchanged -> "skipped"
            is SyncOutcome.NotConfigured -> "config:${outcome.missing}"
            is SyncOutcome.Uploaded -> "uploaded:${outcome.count}"
            is SyncOutcome.Pulled -> "pulled:${outcome.count}"
            is SyncOutcome.Failed -> "failed:${outcome.code}"
        }
        prefs.edit()
            .putString(KEY_SYNC_STATUS, code)
            .putLong(KEY_SYNC_AT, System.currentTimeMillis())
            .apply()
    }

    fun lastSyncStatus(): String? = prefs.getString(KEY_SYNC_STATUS, null)
    fun lastSyncAt(): Long = prefs.getLong(KEY_SYNC_AT, 0L)

    fun allowlist(): Set<String> = jsonStringList(prefs.getString(KEY_ALLOW, null)).toSet()

    fun setAllowlist(values: Set<String>) = prefs.edit().putString(KEY_ALLOW, JsonMini.encode(values.sorted())).apply()

    fun workerUrl(): String = prefs.getString(KEY_WORKER, null).orEmpty()

    fun setWorkerUrl(url: String) = prefs.edit().putString(KEY_WORKER, url.trim()).apply()

    fun installId(): String {
        val existing = prefs.getString(KEY_INSTALL, null)
        if (!existing.isNullOrBlank()) return existing
        val created = java.util.UUID.randomUUID().toString()
        prefs.edit().putString(KEY_INSTALL, created).apply()
        return created
    }

    fun lastUpdateCheckAt(): Long = prefs.getLong(KEY_UPDATE_AT, 0L)

    fun setLastUpdateCheckAt(millis: Long) = prefs.edit().putLong(KEY_UPDATE_AT, millis).apply()

    fun includePrerelease(): Boolean = prefs.getBoolean(KEY_BETA, false)

    fun setIncludePrerelease(value: Boolean) = prefs.edit().putBoolean(KEY_BETA, value).apply()

    fun lastFeedbackSentAt(): Long = prefs.getLong(KEY_FEEDBACK_AT, 0L)

    fun setLastFeedbackSentAt(millis: Long) = prefs.edit().putLong(KEY_FEEDBACK_AT, millis).apply()

    /** The installer service writes a failure here. The UI shows it once the app is back in front. */
    fun recordInstallError(text: String) = prefs.edit().putString(KEY_INSTALL_ERROR, text.take(120)).apply()

    fun takeInstallError(): String? {
        val value = prefs.getString(KEY_INSTALL_ERROR, null) ?: return null
        prefs.edit().remove(KEY_INSTALL_ERROR).apply()
        return value
    }

    private fun githubPath(): String {
        val stored = prefs.getString(KEY_PATH, null)?.ifBlank { null }
        if (stored == null || stored == LEGACY_PATH) return "rules/blocklist.txt"
        return stored
    }

    private fun jsonStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val parsed = JsonMini.parse(raw) as? List<*> ?: return emptyList()
        return parsed.mapNotNull { it as? String }.filter { it.isNotBlank() }
    }

    companion object {
        const val KEY_HASH = "blocklist_synced_hash"
        private const val KEY_SCREENING = "screening_enabled"
        private const val KEY_CONTACTS = "contacts_whitelist"
        private const val KEY_REPEATED = "repeated_bypass"
        private const val KEY_HIDDEN = "block_hidden"
        private const val KEY_INTL = "block_international"
        private const val KEY_REMOTE = "remote_rules_enabled"
        private const val KEY_PREFIX_REGEX = "prefix_regex_enabled"
        private const val KEY_AUTO_RULES = "auto_update_rules"
        private const val KEY_INTERVAL = "update_interval_hours"
        private const val KEY_CONTRIB = "community_contribution"
        private const val KEY_AUTO_APP = "auto_check_updates"
        private const val KEY_PENIPU = "penipu_enabled"
        private const val KEY_THRESHOLD = "penipu_threshold"
        private const val KEY_TTL_HOURS = "penipu_ttl_hours"
        private const val KEY_MODE = "block_mode"
        private const val KEY_PROMPT = "post_call_prompt"
        private const val KEY_LANG = "language"
        private const val KEY_PREFIXES = "prefixes"
        private const val KEY_REGEXES = "regexes"
        private const val KEY_OWNER = "github_owner"
        private const val KEY_REPO = "github_repo"
        private const val KEY_BRANCH = "github_branch"
        private const val KEY_PATH = "github_path"
        private const val KEY_SYNC_STATUS = "sync_status"
        private const val KEY_SYNC_AT = "sync_at"
        private const val KEY_TEMP_ALLOW = "temporary_allow_until"
        private const val KEY_ALLOW = "allowlist"
        private const val KEY_WORKER = "worker_url"
        private const val KEY_INSTALL = "install_id"
        private const val KEY_UPDATE_AT = "update_check_at"
        private const val KEY_BETA = "include_prerelease"
        private const val KEY_FEEDBACK_AT = "feedback_sent_at"
        private const val KEY_INSTALL_ERROR = "install_error"
        private const val LEGACY_PATH = "rules/my-blocklist.csv"
    }
}

class FileBlocklistStore(
    private val file: File,
    private val prefs: SharedPreferences,
) : BlocklistStore {
    private val lock = Any()

    override fun snapshot(): List<BlocklistEntry> = synchronized(lock) { read() }

    override fun lastSyncedHash(): String? = synchronized(lock) {
        prefs.getString(SettingsStore.KEY_HASH, null)
    }

    override fun upsert(entry: BlocklistEntry) = synchronized(lock) {
        val next = read().filterNot { it.number == entry.number } + entry
        write(next)
    }

    override fun remove(number: String) = synchronized(lock) {
        write(read().filterNot { it.number == number })
    }

    override fun replace(entries: List<BlocklistEntry>, lastSyncedHash: String?) = synchronized(lock) {
        write(entries)
        prefs.edit().apply {
            if (lastSyncedHash == null) remove(SettingsStore.KEY_HASH) else putString(SettingsStore.KEY_HASH, lastSyncedHash)
        }.apply()
    }

    private val meta = File(file.parentFile, "blocklist-meta.json")
    private val legacyCsv = File(file.parentFile, "blocklist.csv")

    private fun read(): List<BlocklistEntry> {
        if (!file.exists() && legacyCsv.exists()) {
            val migrated = BlocklistCsv.parse(legacyCsv.readText())
            write(migrated)
            legacyCsv.delete()
        }
        if (!file.exists()) return emptyList()
        val parsed = BlocklistTxt.parse(file.readText())
        if (!meta.exists()) return parsed
        return BlocklistMeta.overlay(parsed, meta.readText())
    }

    private fun write(entries: List<BlocklistEntry>) {
        file.parentFile?.mkdirs()
        val kept = entries.filterNot { EmergencyNumbers.isProtectedNumber(it.number) }
        writeAtomic(meta, BlocklistMeta.encode(kept))
        writeAtomic(file, BlocklistTxt.renderSanitized(kept))
    }

    private fun writeAtomic(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.writeText(tmp.readText())
            tmp.delete()
        }
    }
}

class FileRecentCalls(private val file: File) : RecentCallLog {
    private val lock = Any()

    override fun lastSeen(number: String): Long? = synchronized(lock) {
        read()[number]
    }

    override fun record(number: String, atMillis: Long) = synchronized(lock) {
        val map = read().toMutableMap()
        map[number] = atMillis
        val cutoff = atMillis - DAY_MS
        val kept = map.filterValues { it >= cutoff }
        write(kept)
    }

    private fun read(): Map<String, Long> {
        if (!file.exists()) return emptyMap()
        val parsed = JsonMini.parseObject(file.readText()) ?: return emptyMap()
        return parsed.mapNotNull { (key, value) ->
            val time = (value as? Number)?.toLong() ?: return@mapNotNull null
            key to time
        }.toMap()
    }

    private fun write(map: Map<String, Long>) {
        file.parentFile?.mkdirs()
        file.writeText(JsonMini.encode(map))
    }

    private companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}

class FileHistory(private val file: File) : HistorySink {
    private val lock = Any()

    override fun record(entry: HistoryEntry) = synchronized(lock) {
        val next = (read() + entry).takeLast(MAX)
        write(next)
    }

    fun list(): List<HistoryEntry> = synchronized(lock) { read().asReversed() }

    private fun read(): List<HistoryEntry> {
        if (!file.exists()) return emptyList()
        val parsed = JsonMini.parse(file.readText()) as? List<*> ?: return emptyList()
        return parsed.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val obj = map as Map<String, Any?>
            val action = runCatching { DecisionAction.valueOf(JsonMini.str(obj, "action").orEmpty()) }.getOrNull()
                ?: return@mapNotNull null
            val reason = runCatching { DecisionReason.valueOf(JsonMini.str(obj, "reason").orEmpty()) }.getOrNull()
                ?: return@mapNotNull null
            HistoryEntry(
                number = JsonMini.str(obj, "number"),
                action = action,
                reason = reason,
                atMillis = JsonMini.long(obj, "at") ?: return@mapNotNull null,
                penipuScore = JsonMini.int(obj, "score"),
            )
        }
    }

    private fun write(entries: List<HistoryEntry>) {
        file.parentFile?.mkdirs()
        val encoded = entries.map { entry ->
            mapOf(
                "number" to entry.number,
                "action" to entry.action.name,
                "reason" to entry.reason.name,
                "at" to entry.atMillis,
                "score" to entry.penipuScore,
            )
        }
        file.writeText(JsonMini.encode(encoded))
    }

    private companion object {
        const val MAX = 200
    }
}

class PenipuCacheStore(private val file: File) {
    private val lock = Any()

    fun get(number: String, nowMillis: Long, ttlMillis: Long): PenipuPhoneReport? = synchronized(lock) {
        val entry = read()[number] ?: return@synchronized null
        if (nowMillis - entry.fetchedAt > ttlMillis) {
            val next = read().toMutableMap()
            next.remove(number)
            write(next)
            return@synchronized null
        }
        entry.report
    }

    fun put(number: String, report: PenipuPhoneReport, nowMillis: Long) = synchronized(lock) {
        val next = read().toMutableMap()
        next[number] = Cached(report, nowMillis)
        write(next)
    }

    private data class Cached(val report: PenipuPhoneReport, val fetchedAt: Long)

    private fun read(): Map<String, Cached> {
        if (!file.exists()) return emptyMap()
        val parsed = JsonMini.parse(file.readText()) as? List<*> ?: return emptyMap()
        val out = linkedMapOf<String, Cached>()
        for (item in parsed) {
            val map = item as? Map<*, *> ?: continue
            @Suppress("UNCHECKED_CAST")
            val obj = map as Map<String, Any?>
            val number = JsonMini.str(obj, "number") ?: continue
            val fetched = JsonMini.long(obj, "fetchedAt") ?: continue
            out[number] = Cached(
                PenipuPhoneReport(
                    phone = JsonMini.str(obj, "phone"),
                    spam = JsonMini.bool(obj, "spam"),
                    fraud = JsonMini.bool(obj, "fraud"),
                    score = JsonMini.int(obj, "score"),
                    level = JsonMini.str(obj, "level"),
                    policeReportCount = JsonMini.int(obj, "policeReportCount") ?: 0,
                ),
                fetched,
            )
        }
        return out
    }

    private fun write(map: Map<String, Cached>) {
        file.parentFile?.mkdirs()
        val encoded = map.map { (number, cached) ->
            mapOf(
                "number" to number,
                "fetchedAt" to cached.fetchedAt,
                "phone" to cached.report.phone,
                "spam" to cached.report.spam,
                "fraud" to cached.report.fraud,
                "score" to cached.report.score,
                "level" to cached.report.level,
                "policeReportCount" to cached.report.policeReportCount,
            )
        }
        file.writeText(JsonMini.encode(encoded))
    }
}

class RemoteRuleStore(private val filesDir: File) {
    constructor(context: Context) : this(context.filesDir)

    private val subFile = File(filesDir, "subscriptions.json")
    private val compiledFile = File(filesDir, "remote-rules.json")
    private val lock = Any()

    fun subscriptions(): List<Subscription> = synchronized(lock) {
        val current = readSubs()
        val merged = SubscriptionCatalog.ensureBuiltins(current)
        if (!subFile.exists() || merged != current) writeSubs(merged)
        merged
    }

    fun saveSubscriptions(items: List<Subscription>) = synchronized(lock) {
        writeSubs(SubscriptionCatalog.ensureBuiltins(items))
    }

    fun hasPerSourceRules(): Boolean = synchronized(lock) {
        if (!compiledFile.exists()) return@synchronized false
        val root = JsonMini.parseObject(compiledFile.readText()) ?: return@synchronized false
        root["sources"] is Map<*, *>
    }

    fun saveSource(
        url: String,
        numbers: Set<String>,
        prefixes: List<String>,
        regexes: List<String>,
        updatedAt: Long,
        totalParsed: Int = numbers.size,
    ) = synchronized(lock) {
        val limit = SubscriptionLimits.MAX_NUMBERS
        val stored = if (numbers.size <= limit) {
            numbers
        } else {
            HashSet<String>(limit).apply {
                for (number in numbers.asSequence().sorted()) {
                    if (size >= limit) break
                    add(number)
                }
            }
        }
        val parsed = maxOf(totalParsed, numbers.size)
        val truncated = parsed > stored.size
        val count = stored.size + prefixes.size + regexes.size
        val subs = readSubs().map { item ->
            if (item.url == url) {
                item.copy(
                    ruleCount = count,
                    updatedAt = updatedAt,
                    truncated = truncated,
                    totalParsed = parsed,
                )
            } else {
                item
            }
        }
        writeSubs(subs)
        val sources = readSources().toMutableMap()
        sources[url] = RuleSnapshot(
            remoteNumbers = stored,
            remotePrefixes = prefixes,
            remoteRegexes = regexes,
        )
        writeSources(sources)
    }

    fun compiled(): RuleSnapshot = synchronized(lock) {
        if (!compiledFile.exists()) return@synchronized RuleSnapshot()
        val root = JsonMini.parseObject(compiledFile.readText()) ?: return@synchronized RuleSnapshot()
        if (root["sources"] !is Map<*, *>) {
            return@synchronized RuleSnapshot(
                remoteNumbers = stringSet(root, "numbers"),
                remotePrefixes = stringList(root, "prefixes"),
                remoteRegexes = stringList(root, "regexes"),
            )
        }
        SubscriptionCatalog.mergeEnabled(readSubs(), readSources())
    }

    private fun readSubs(): List<Subscription> {
        if (!subFile.exists()) return emptyList()
        return SubscriptionCatalog.decode(subFile.readText())
    }

    private fun writeSubs(items: List<Subscription>) {
        subFile.parentFile?.mkdirs()
        subFile.writeText(SubscriptionCatalog.encode(items))
    }

    private fun readSources(): Map<String, RuleSnapshot> {
        if (!compiledFile.exists()) return emptyMap()
        val root = JsonMini.parseObject(compiledFile.readText()) ?: return emptyMap()
        val sources = root["sources"] as? Map<*, *> ?: return emptyMap()
        val out = linkedMapOf<String, RuleSnapshot>()
        for ((key, value) in sources) {
            if (key !is String) continue
            val obj = value as? Map<*, *> ?: continue
            @Suppress("UNCHECKED_CAST")
            val map = obj as Map<String, Any?>
            out[key] = RuleSnapshot(
                remoteNumbers = stringSet(map, "numbers"),
                remotePrefixes = stringList(map, "prefixes"),
                remoteRegexes = stringList(map, "regexes"),
            )
        }
        return out
    }

    private fun writeSources(sources: Map<String, RuleSnapshot>) {
        compiledFile.parentFile?.mkdirs()
        val encoded = sources.mapValues { (_, snapshot) ->
            mapOf(
                "numbers" to snapshot.remoteNumbers.sorted(),
                "prefixes" to snapshot.remotePrefixes,
                "regexes" to snapshot.remoteRegexes,
            )
        }
        compiledFile.writeText(JsonMini.encode(mapOf("sources" to encoded)))
    }

    private fun stringSet(map: Map<String, Any?>, key: String): Set<String> {
        return JsonMini.array(map, key).orEmpty().mapNotNull { it as? String }.toSet()
    }

    private fun stringList(map: Map<String, Any?>, key: String): List<String> {
        return JsonMini.array(map, key).orEmpty().mapNotNull { it as? String }
    }
}

class PendingPromptStore(private val prefs: SharedPreferences) {
    fun set(number: String, atMillis: Long) {
        prefs.edit().putString(KEY, "$atMillis\n$number").apply()
    }

    fun consumeIfFresh(nowMillis: Long, maxAgeMillis: Long): String? {
        val raw = prefs.getString(KEY, null) ?: return null
        prefs.edit().remove(KEY).apply()
        val split = raw.split('\n', limit = 2)
        if (split.size != 2) return null
        val at = split[0].toLongOrNull() ?: return null
        if (nowMillis - at > maxAgeMillis || nowMillis < at) return null
        return split[1].takeIf { it.startsWith("+") }
    }

    private companion object {
        const val KEY = "pending_prompt"
    }
}
