package com.callguard.ui

import android.Manifest
import android.app.Application
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.callguard.BuildConfig
import com.callguard.CallGuardApp
import com.callguard.domain.ActiveRules
import com.callguard.domain.AddResult
import com.callguard.domain.ApkVerdict
import com.callguard.domain.CallLogScan
import com.callguard.domain.DigestCheck
import com.callguard.domain.FeedbackItem
import com.callguard.domain.FeedbackKind
import com.callguard.domain.FeedbackQueue
import com.callguard.domain.FeedbackRules
import com.callguard.domain.FlushOutcome
import com.callguard.domain.MergedLog
import com.callguard.domain.MergedRecord
import com.callguard.domain.RecentCaller
import com.callguard.domain.UpdatePolicy
import com.callguard.domain.AppLanguage
import com.callguard.domain.BuiltinFilters
import com.callguard.domain.CommunityPolicy
import com.callguard.domain.Subscription
import com.callguard.domain.BlockMode
import com.callguard.domain.BlocklistEntry
import com.callguard.domain.DecisionAction
import com.callguard.domain.DecisionReason
import com.callguard.domain.EmergencyNumbers
import com.callguard.domain.HistoryEntry
import com.callguard.domain.IsoTimes
import com.callguard.domain.PhoneNormalizer
import com.callguard.domain.PrefixMatcher
import com.callguard.domain.ReportReasons
import com.callguard.domain.RuleUrls
import com.callguard.domain.Sources
import com.callguard.domain.SyncHash
import com.callguard.domain.SyncOutcome
import com.callguard.domain.UploadPolicy
import com.callguard.data.CallLogReader
import com.callguard.screening.ContactsLookup
import com.callguard.work.WorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class BannerKind {
    SKIPPED,
    UPLOADED,
    PULLED,
    AUTH,
    NETWORK,
    CONFIG,
    FAILED,
    SAVED,
    SUBS,
    BAD_NUMBER,
    BAD_URL,
    BAD_PREFIX,
    BAD_REGEX,
    EMERGENCY,
    COMMUNITY,
    UP_TO_DATE,
    NO_UPDATE,
    UPDATE_PERMISSION,
    UPDATE_REFUSED,
    INSTALL_FAILED,
    FEEDBACK_QUEUED,
    FEEDBACK_SHORT,
    FEEDBACK_FULL,
    FEEDBACK_DUP,
    FEEDBACK_EMPTY,
    FEEDBACK_SENT,
    FEEDBACK_NOT_READY,
    FEEDBACK_RATE,
    FEEDBACK_FAILED,
    MERGED,
    RESTORED,
}

data class Banner(val kind: BannerKind, val arg: Int = 0, val extra: Int = 0, val detail: String = "")

data class UpdateOffer(
    val tag: String,
    val notes: String,
    val apkName: String,
    val url: String,
    val digest: String? = null,
    val sizeBytes: Long = 0L,
)

private data class UpdateFetch(val banner: Banner?, val offer: UpdateOffer?)

data class SimulationUi(
    val number: String?,
    val action: DecisionAction,
    val reason: DecisionReason,
    val matched: String?,
)

data class UiState(
    val screeningEnabled: Boolean = true,
    val roleHeld: Boolean = false,
    val contactsGranted: Boolean = false,
    val phoneGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
    val history: List<HistoryEntry> = emptyList(),
    val blocklist: List<BlocklistEntry> = emptyList(),
    val prefixes: List<String> = emptyList(),
    val regexes: List<String> = emptyList(),
    val blockHidden: Boolean = false,
    val blockInternational: Boolean = false,
    val subscriptions: List<Subscription> = emptyList(),
    val githubOwner: String = "fenix79-newbie",
    val githubRepo: String = "call-guard",
    val githubBranch: String = "main",
    val githubPath: String = "rules/blocklist.txt",
    val allowlist: List<String> = emptyList(),
    val temporaryAllowUntil: Long = 0L,
    val workerUrl: String = "",
    val updateOffer: UpdateOffer? = null,
    val simulation: SimulationUi? = null,
    val githubTokenSet: Boolean = false,
    val dirty: Boolean = false,
    val lastSyncStatus: String? = null,
    val lastSyncAt: Long = 0L,
    val blockMode: BlockMode = BlockMode.REJECT_AND_SILENCE,
    val repeatedBypass: Boolean = true,
    val postCallPrompt: Boolean = true,
    val contactsWhitelist: Boolean = true,
    val penipuEnabled: Boolean = false,
    val penipuKeySet: Boolean = false,
    val penipuThreshold: Int = 40,
    val language: AppLanguage = AppLanguage.ZH,
    val remoteRulesEnabled: Boolean = true,
    val prefixRegexEnabled: Boolean = true,
    val autoUpdateRules: Boolean = true,
    val updateIntervalHours: Int = 24,
    val communityContribution: Boolean = false,
    val communityEndpointReady: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val includeBeta: Boolean = false,
    val feedback: List<FeedbackItem> = emptyList(),
    val feedbackEndpointReady: Boolean = false,
    val lastFeedbackSentAt: Long = 0L,
    val callLogGranted: Boolean = false,
    val recentCallers: List<RecentCaller> = emptyList(),
    val mergedRecords: List<MergedRecord> = emptyList(),
    val blockedTotal: Int = 0,
    val activeRuleCount: Int = 0,
    val blockedRecent: Int = 0,
    val busy: Boolean = false,
    val banner: Banner? = null,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = (app as CallGuardApp).graph
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private var updateCheckRunning = false

    init {
        refresh()
        if (_state.value.subscriptions.any { it.enabled && it.updatedAt == 0L }) {
            refreshSubscriptions(announce = false)
        }
    }

    fun onResume() {
        graph.settings.takeInstallError()?.let { banner(Banner(BannerKind.INSTALL_FAILED, detail = it)) }
        refresh()
        maybeCheckForUpdate()
    }

    fun refresh() {
        val settings = graph.settings.current()
        val github = graph.settings.githubConfig("")
        val entries = graph.blocklist.snapshot()
        val uploadable = UploadPolicy.forPrivateSync(entries) { ContactsLookup.isKnown(getApplication(), it) }
        val previous = _state.value
        val history = graph.history.list()
        val compiled = graph.remoteRules.compiled()
        val remoteOn = graph.settings.remoteRulesEnabled()
        val patternsOn = graph.settings.prefixRegexEnabled()
        val now = System.currentTimeMillis()
        val weekAgo = now - 7L * 24L * 60L * 60L * 1000L
        _state.value = UiState(
            screeningEnabled = settings.screeningEnabled,
            roleHeld = roleHeld(),
            contactsGranted = granted(Manifest.permission.READ_CONTACTS),
            phoneGranted = granted(Manifest.permission.READ_PHONE_STATE),
            notificationsGranted = if (Build.VERSION.SDK_INT >= 33) {
                granted(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                true
            },
            history = history,
            blocklist = entries.sortedBy { it.number },
            prefixes = graph.settings.prefixes(),
            regexes = graph.settings.regexes(),
            blockHidden = settings.blockHiddenNumbers,
            blockInternational = settings.blockNonMalaysiaInternational,
            subscriptions = graph.remoteRules.subscriptions(),
            githubOwner = github.owner,
            githubRepo = github.repo,
            githubBranch = github.branch,
            githubPath = github.path,
            allowlist = graph.settings.allowlist().sorted(),
            temporaryAllowUntil = settings.temporaryAllowUntilMillis,
            workerUrl = graph.settings.workerUrl(),
            updateOffer = previous.updateOffer,
            simulation = previous.simulation,
            githubTokenSet = !graph.secrets.githubToken().isNullOrBlank(),
            dirty = SyncHash.isDirty(uploadable, graph.blocklist.lastSyncedHash()),
            lastSyncStatus = graph.settings.lastSyncStatus(),
            lastSyncAt = graph.settings.lastSyncAt(),
            blockMode = settings.blockMode,
            repeatedBypass = settings.repeatedCallBypassEnabled,
            postCallPrompt = settings.postCallPromptEnabled,
            contactsWhitelist = settings.contactsWhitelistEnabled,
            penipuEnabled = settings.penipuEnabled,
            penipuKeySet = !graph.secrets.penipuKey().isNullOrBlank(),
            penipuThreshold = settings.penipuThreshold,
            language = graph.settings.language(),
            remoteRulesEnabled = remoteOn,
            prefixRegexEnabled = patternsOn,
            autoUpdateRules = graph.settings.autoUpdateRules(),
            updateIntervalHours = graph.settings.updateIntervalHours(),
            communityContribution = graph.settings.communityContributionEnabled(),
            communityEndpointReady = CommunityPolicy.endpoint(
                enabled = true,
                customUrl = graph.settings.workerUrl(),
            ) != null,
            autoCheckUpdates = graph.settings.autoCheckUpdates(),
            includeBeta = graph.settings.includePrerelease(),
            feedback = graph.feedbackStore.list().sortedByDescending { it.createdAt },
            feedbackEndpointReady = CommunityPolicy.endpoint(
                enabled = true,
                customUrl = graph.settings.workerUrl(),
            ) != null,
            lastFeedbackSentAt = graph.settings.lastFeedbackSentAt(),
            callLogGranted = CallLogReader.granted(getApplication()),
            recentCallers = previous.recentCallers,
            mergedRecords = graph.merged.read().records.sortedByDescending { it.mergedAt },
            blockedTotal = history.count { it.action == DecisionAction.BLOCK },
            activeRuleCount = ActiveRules.count(
                localNumbers = entries.size,
                prefixes = graph.settings.prefixes().size,
                regexes = graph.settings.regexes().size,
                remoteNumbers = compiled.remoteNumbers.size,
                remotePrefixes = compiled.remotePrefixes.size,
                remoteRegexes = compiled.remoteRegexes.size,
                prefixRegexEnabled = patternsOn,
                remoteEnabled = remoteOn,
            ),
            blockedRecent = history.count { it.action == DecisionAction.BLOCK && it.atMillis >= weekAgo },
            busy = previous.busy,
            banner = previous.banner,
        )
        graph.callWatcher.start()
    }

    fun setScreening(enabled: Boolean) = update { graph.settings.setScreeningEnabled(enabled) }
    fun setBlockHidden(enabled: Boolean) = update { graph.settings.setBlockHidden(enabled) }
    fun setBlockInternational(enabled: Boolean) = update { graph.settings.setBlockInternational(enabled) }
    fun setRemoteRules(enabled: Boolean) = update { graph.settings.setRemoteRulesEnabled(enabled) }
    fun setPrefixRegex(enabled: Boolean) = update { graph.settings.setPrefixRegexEnabled(enabled) }

    fun setAutoUpdateRules(enabled: Boolean) {
        graph.settings.setAutoUpdateRules(enabled)
        WorkScheduler.schedule(getApplication())
        refresh()
    }

    fun setUpdateInterval(hours: Int) {
        graph.settings.setUpdateIntervalHours(hours)
        WorkScheduler.schedule(getApplication())
        refresh()
    }

    fun setCommunityContribution(enabled: Boolean) = update { graph.settings.setCommunityContribution(enabled) }
    fun setAutoCheckUpdates(enabled: Boolean) = update { graph.settings.setAutoCheckUpdates(enabled) }
    fun setIncludeBeta(enabled: Boolean) = update { graph.settings.setIncludePrerelease(enabled) }
    fun setRepeated(enabled: Boolean) = update { graph.settings.setRepeatedBypass(enabled) }
    fun setPostCall(enabled: Boolean) = update { graph.settings.setPostCallPrompt(enabled) }
    fun setContactsWhitelist(enabled: Boolean) = update { graph.settings.setContactsWhitelist(enabled) }
    fun setPenipuEnabled(enabled: Boolean) = update { graph.settings.setPenipuEnabled(enabled) }
    fun setThreshold(value: Int) = update { graph.settings.setThreshold(value) }
    fun setBlockMode(mode: BlockMode) = update { graph.settings.setBlockMode(mode) }

    fun setLanguage(language: AppLanguage) {
        graph.settings.setLanguage(language)
        graph.applyLanguage(language)
        refresh()
    }

    fun addNumber(raw: String, category: String, note: String) {
        if (EmergencyNumbers.isProtectedNumber(raw)) {
            banner(Banner(BannerKind.EMERGENCY))
            return
        }
        val number = PhoneNormalizer.normalize(raw).e164OrNull
        if (number == null || EmergencyNumbers.isProtectedNumber(number)) {
            banner(Banner(BannerKind.BAD_NUMBER))
            return
        }
        graph.blocklist.upsert(
            BlocklistEntry(
                number = number,
                category = ReportReasons.normalize(category),
                note = note.trim().take(200),
                addedAt = IsoTimes.format(System.currentTimeMillis()),
                source = Sources.USER,
            ),
        )
        refresh()
    }

    fun allowBlocked(number: String) {
        val normalized = PhoneNormalizer.normalize(number).e164OrNull ?: return
        graph.blocklist.remove(normalized)
        graph.settings.setAllowlist(graph.settings.allowlist() + normalized)
        refresh()
    }

    fun addAllow(raw: String) {
        val number = PhoneNormalizer.normalize(raw).e164OrNull
            ?: EmergencyNumbers.lookupKey(PhoneNormalizer.normalize(raw))
        if (number == null) {
            banner(Banner(BannerKind.BAD_NUMBER))
            return
        }
        graph.settings.setAllowlist(graph.settings.allowlist() + number)
        refresh()
    }

    fun removeAllow(number: String) = update { graph.settings.setAllowlist(graph.settings.allowlist() - number) }

    fun temporaryAllowOneHour() = update {
        graph.settings.setTemporaryAllowUntil(System.currentTimeMillis() + 60L * 60L * 1000L)
    }

    fun clearTemporaryAllow() = update { graph.settings.setTemporaryAllowUntil(0L) }

    fun saveWorkerUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isNotEmpty() && !RuleUrls.isAllowed(trimmed)) {
            banner(Banner(BannerKind.BAD_URL))
            return
        }
        graph.settings.setWorkerUrl(trimmed)
        banner(Banner(BannerKind.SAVED))
        refresh()
    }

    fun removeNumber(number: String) = update { graph.blocklist.remove(number) }

    fun addPrefix(raw: String) {
        if (PrefixMatcher.digitsKey(raw) == null) {
            banner(Banner(BannerKind.BAD_PREFIX))
            return
        }
        graph.settings.setPrefixes((graph.settings.prefixes() + raw.trim()).distinct())
        refresh()
    }

    fun removePrefix(raw: String) = update {
        graph.settings.setPrefixes(graph.settings.prefixes().filterNot { it == raw })
    }

    fun addRegex(raw: String) {
        val pattern = raw.trim()
        val invalid = pattern.isEmpty() || pattern.length > 200 || runCatching { Regex(pattern) }.isFailure
        if (invalid) {
            banner(Banner(BannerKind.BAD_REGEX))
            return
        }
        graph.settings.setRegexes((graph.settings.regexes() + pattern).distinct())
        refresh()
    }

    fun removeRegex(raw: String) = update {
        graph.settings.setRegexes(graph.settings.regexes().filterNot { it == raw })
    }

    fun addSubscription(url: String, name: String = "") {
        val trimmed = url.trim()
        if (!RuleUrls.isAllowed(trimmed)) {
            banner(Banner(BannerKind.BAD_URL))
            return
        }
        val current = graph.remoteRules.subscriptions()
        val spec = BuiltinFilters.byUrl(trimmed)
        val next = if (current.any { it.url == trimmed }) {
            current.map { item ->
                if (item.url != trimmed) {
                    item
                } else {
                    item.copy(
                        enabled = true,
                        name = name.trim().ifBlank { item.name },
                        builtin = spec != null || item.builtin,
                    )
                }
            }
        } else {
            current + Subscription(
                url = trimmed,
                enabled = true,
                name = name.trim().ifBlank { spec?.name.orEmpty() },
                builtin = spec != null,
            )
        }
        graph.remoteRules.saveSubscriptions(next)
        refresh()
    }

    fun setSubscriptionEnabled(url: String, enabled: Boolean) {
        val next = graph.remoteRules.subscriptions().map {
            if (it.url == url) it.copy(enabled = enabled) else it
        }
        graph.remoteRules.saveSubscriptions(next)
        refresh()
        val item = next.firstOrNull { it.url == url }
        if (enabled && item != null && item.updatedAt == 0L) refreshSubscription(url)
    }

    fun removeSubscription(url: String) = update {
        val current = graph.remoteRules.subscriptions()
        if (current.any { it.url == url && it.builtin }) return@update
        graph.remoteRules.saveSubscriptions(current.filterNot { it.url == url })
    }

    fun refreshSubscription(url: String) = launchIo {
        val (count, errors) = graph.subscriptions.refresh(url)
        val moved = runCatching { graph.mergeIntoSubscriptions() }.getOrDefault(0)
        if (moved > 0) Banner(BannerKind.MERGED, moved) else Banner(BannerKind.SUBS, arg = count, extra = errors)
    }

    fun refreshSubscriptions() = refreshSubscriptions(announce = true)

    fun saveGithubToken(token: String) {
        graph.secrets.setGithubToken(token)
        banner(Banner(BannerKind.SAVED))
        refresh()
    }

    fun clearGithubToken() {
        graph.secrets.clearGithubToken()
        refresh()
    }

    fun savePenipuKey(key: String) {
        graph.secrets.setPenipuKey(key)
        banner(Banner(BannerKind.SAVED))
        refresh()
    }

    fun clearPenipuKey() {
        graph.secrets.clearPenipuKey()
        refresh()
    }

    fun syncUp(owner: String, repo: String, branch: String, path: String) = launchIo {
        graph.settings.saveGithub(owner, repo, branch, path)
        val outcome = graph.syncPrivate()
        graph.settings.recordSync(outcome)
        val sent = runCatching { graph.pushCommunityReports() }.getOrDefault(0)
        runCatching { graph.mergeIntoSubscriptions() }
        if (sent > 0 && (outcome is SyncOutcome.SkippedUnchanged || outcome is SyncOutcome.Pulled)) {
            Banner(BannerKind.COMMUNITY, sent)
        } else {
            bannerFor(outcome)
        }
    }

    fun pull(owner: String, repo: String, branch: String, path: String) = launchIo {
        graph.settings.saveGithub(owner, repo, branch, path)
        val outcome = graph.github.pull()
        graph.settings.recordSync(outcome)
        runCatching { graph.mergeIntoSubscriptions() }
        bannerFor(outcome)
    }

    fun dismissBanner() {
        _state.value = _state.value.copy(banner = null)
    }

    fun dismissUpdate() {
        _state.value = _state.value.copy(updateOffer = null)
    }

    fun checkForUpdate() = checkForUpdate(manual = true)

    fun downloadUpdate() {
        val offer = _state.value.updateOffer ?: return
        val app = getApplication<Application>()
        if (!UpdateInstaller.canInstall(app)) {
            UpdateInstaller.openInstallSettings(app)
            banner(Banner(BannerKind.UPDATE_PERMISSION))
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val failure: Banner? = try {
                withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, "updates")
                    dir.listFiles()?.forEach { it.delete() }
                    val dest = File(dir, "CallGuard-update.apk")
                    val sha = graph.releases.download(offer.url, dest)
                    if (!DigestCheck.matches(offer.digest, sha)) {
                        dest.delete()
                        return@withContext Banner(BannerKind.UPDATE_REFUSED, detail = "digest")
                    }
                    val verdict = UpdateInstaller.verify(app, dest)
                    if (verdict != ApkVerdict.OK) {
                        dest.delete()
                        return@withContext Banner(BannerKind.UPDATE_REFUSED, detail = verdict.name)
                    }
                    UpdateInstaller.install(app, dest)
                    null
                }
            } catch (_: Exception) {
                Banner(BannerKind.NETWORK)
            }
            _state.value = _state.value.copy(
                busy = false,
                banner = failure,
                updateOffer = if (failure == null) null else _state.value.updateOffer,
            )
            refresh()
        }
    }

    fun submitFeedback(kind: FeedbackKind, raw: String): Boolean {
        val message = FeedbackRules.clean(raw)
        val item = FeedbackItem(
            id = UUID.randomUUID().toString(),
            kind = kind,
            message = message,
            appVersion = BuildConfig.VERSION_NAME,
            createdAt = System.currentTimeMillis(),
        )
        var result = AddResult.ADDED
        graph.feedbackStore.update { queue ->
            val (next, added) = FeedbackQueue.add(queue, item)
            result = added
            next
        }
        banner(
            when (result) {
                AddResult.ADDED -> Banner(
                    BannerKind.FEEDBACK_QUEUED,
                    arg = if (_state.value.feedbackEndpointReady) 1 else 0,
                )
                AddResult.TOO_SHORT -> Banner(BannerKind.FEEDBACK_SHORT, arg = FeedbackRules.MIN_MESSAGE)
                AddResult.QUEUE_FULL -> Banner(BannerKind.FEEDBACK_FULL, arg = FeedbackRules.MAX_QUEUE)
                AddResult.DUPLICATE -> Banner(BannerKind.FEEDBACK_DUP)
            },
        )
        refresh()
        return result == AddResult.ADDED
    }

    fun deleteFeedback(id: String) {
        graph.feedbackStore.update { FeedbackQueue.remove(it, id) }
        refresh()
    }

    fun sendFeedbackNow() = launchIo {
        when (val outcome = graph.flushFeedback()) {
            FlushOutcome.NothingToSend -> Banner(BannerKind.FEEDBACK_EMPTY)
            FlushOutcome.NotConfigured -> Banner(BannerKind.FEEDBACK_NOT_READY)
            is FlushOutcome.Sent -> Banner(BannerKind.FEEDBACK_SENT, arg = outcome.count, extra = outcome.remaining)
            is FlushOutcome.RateLimited -> Banner(BannerKind.FEEDBACK_RATE, arg = outcome.sent)
            is FlushOutcome.Failed -> Banner(BannerKind.FEEDBACK_FAILED, detail = outcome.code)
        }
    }

    fun loadRecentCallers() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val callers = withContext(Dispatchers.IO) {
                val rows = CallLogReader.read(app, System.currentTimeMillis())
                CallLogScan.recentUnknown(rows, isKnown = { ContactsLookup.isKnown(app, it) })
            }
            _state.value = _state.value.copy(recentCallers = callers)
            refresh()
        }
    }

    fun blockCaller(number: String) {
        addNumber(number, "other", "")
    }

    fun restoreMerged(number: String) {
        var restored: BlocklistEntry? = null
        graph.merged.update { current ->
            val (next, entry) = MergedLog.restore(current, number)
            restored = entry
            next
        }
        restored?.let { graph.blocklist.upsert(it) }
        banner(Banner(BannerKind.RESTORED))
        refresh()
    }

    fun simulate(raw: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val decision = try {
                withContext(Dispatchers.IO) {
                    graph.pipeline.simulate(
                        raw = raw,
                        isContact = false,
                        nowMillis = System.currentTimeMillis(),
                        readContactsGranted = granted(Manifest.permission.READ_CONTACTS),
                    )
                }
            } catch (_: Exception) {
                _state.value = _state.value.copy(busy = false, banner = Banner(BannerKind.NETWORK))
                return@launch
            }
            _state.value = _state.value.copy(
                busy = false,
                simulation = SimulationUi(
                    number = decision.normalizedNumber,
                    action = decision.action,
                    reason = decision.reason,
                    matched = decision.matchedRule,
                ),
            )
        }
    }

    private fun maybeCheckForUpdate() {
        if (!graph.settings.autoCheckUpdates()) return
        val now = System.currentTimeMillis()
        if (now - graph.settings.lastUpdateCheckAt() < UPDATE_INTERVAL_MS) return
        checkForUpdate(manual = false)
    }

    private fun refreshSubscriptions(announce: Boolean) = launchIo(announce) {
        val (count, errors) = graph.subscriptions.refresh()
        val sent = if (announce) runCatching { graph.pushCommunityReports() }.getOrDefault(0) else 0
        val moved = runCatching { graph.mergeIntoSubscriptions() }.getOrDefault(0)
        when {
            moved > 0 -> Banner(BannerKind.MERGED, moved)
            sent > 0 -> Banner(BannerKind.COMMUNITY, sent)
            else -> Banner(BannerKind.SUBS, arg = count, extra = errors)
        }
    }

    private fun checkForUpdate(manual: Boolean) {
        if (updateCheckRunning) return
        updateCheckRunning = true
        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { fetchUpdate(manual) }
            } catch (_: Exception) {
                UpdateFetch(banner = if (manual) Banner(BannerKind.NETWORK) else null, offer = _state.value.updateOffer)
            }
            updateCheckRunning = false
            _state.value = _state.value.copy(updateOffer = result.offer, banner = result.banner ?: _state.value.banner)
            refresh()
        }
    }

    private fun fetchUpdate(manual: Boolean): UpdateFetch {
        graph.settings.setLastUpdateCheckAt(System.currentTimeMillis())
        val releases = graph.releases.list()
        if (releases.isEmpty()) {
            return UpdateFetch(if (manual) Banner(BannerKind.NO_UPDATE) else null, null)
        }
        val release = UpdatePolicy.pick(releases, BuildConfig.VERSION_NAME, graph.settings.includePrerelease())
        if (release == null) {
            return UpdateFetch(if (manual) Banner(BannerKind.UP_TO_DATE) else null, null)
        }
        return UpdateFetch(
            null,
            UpdateOffer(
                tag = release.tag,
                notes = release.notes,
                apkName = release.apkName,
                url = release.apkUrl,
                digest = release.digest,
                sizeBytes = release.sizeBytes,
            ),
        )
    }

    private fun launchIo(announce: Boolean = true, block: suspend () -> Banner) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val banner = try {
                withContext(Dispatchers.IO) { block() }
            } catch (_: Exception) {
                Banner(BannerKind.NETWORK)
            }
            _state.value = _state.value.copy(
                busy = false,
                banner = if (announce) banner else _state.value.banner,
            )
            refresh()
        }
    }

    private fun update(block: () -> Unit) {
        block()
        refresh()
    }

    private fun banner(banner: Banner) {
        _state.value = _state.value.copy(banner = banner)
    }

    private fun granted(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(getApplication(), permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun roleHeld(): Boolean {
        val manager = getApplication<Application>().getSystemService(RoleManager::class.java) ?: return false
        return manager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
    }

    private fun bannerFor(outcome: SyncOutcome): Banner = when (outcome) {
        SyncOutcome.SkippedUnchanged -> Banner(BannerKind.SKIPPED)
        is SyncOutcome.Uploaded -> Banner(BannerKind.UPLOADED, outcome.count)
        is SyncOutcome.Pulled -> Banner(BannerKind.PULLED, outcome.count)
        is SyncOutcome.NotConfigured -> Banner(BannerKind.CONFIG, detail = outcome.missing)
        is SyncOutcome.Failed -> when (outcome.code) {
            "auth" -> Banner(BannerKind.AUTH)
            "network" -> Banner(BannerKind.NETWORK)
            else -> Banner(BannerKind.FAILED, detail = outcome.code)
        }
    }

    private companion object {
        const val UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L
    }
}
