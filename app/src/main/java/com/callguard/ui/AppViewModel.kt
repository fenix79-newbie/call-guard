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
import com.callguard.domain.isNewerRelease
import com.callguard.screening.ContactsLookup
import com.callguard.work.WorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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
}

data class Banner(val kind: BannerKind, val arg: Int = 0, val extra: Int = 0, val detail: String = "")

data class UpdateOffer(
    val tag: String,
    val notes: String,
    val apkName: String,
    val url: String,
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
        Banner(BannerKind.SUBS, arg = count, extra = errors)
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
        val outcome = graph.github.syncUp()
        graph.settings.recordSync(outcome)
        val sent = runCatching { graph.pushCommunityReports() }.getOrDefault(0)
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
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val installed = try {
                val file = withContext(Dispatchers.IO) {
                    val safe = offer.apkName.substringAfterLast('/').ifBlank { "CallGuard-update.apk" }
                        .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val dest = File(getApplication<Application>().cacheDir, "updates/$safe")
                    graph.releases.download(offer.url, graph.secrets.githubToken().orEmpty(), dest)
                    dest
                }
                UpdateInstaller.install(getApplication(), file)
                true
            } catch (_: Exception) {
                false
            }
            _state.value = _state.value.copy(
                busy = false,
                banner = if (installed) null else Banner(BannerKind.NETWORK),
            )
            refresh()
        }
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
        if (sent > 0) Banner(BannerKind.COMMUNITY, sent) else Banner(BannerKind.SUBS, arg = count, extra = errors)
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
        val token = graph.secrets.githubToken().orEmpty()
        val github = graph.settings.githubConfig(token)
        val release = graph.releases.latest(github.owner, github.repo, token)
        if (release == null) {
            return UpdateFetch(if (manual) Banner(BannerKind.NO_UPDATE) else null, null)
        }
        if (!isNewerRelease(release.tag, BuildConfig.VERSION_NAME)) {
            return UpdateFetch(if (manual) Banner(BannerKind.UP_TO_DATE) else null, null)
        }
        val url = if (token.isNotBlank()) {
            release.assetApiUrl ?: release.browserUrl
        } else {
            release.browserUrl ?: release.assetApiUrl
        }
        if (url == null) return UpdateFetch(if (manual) Banner(BannerKind.NO_UPDATE) else null, null)
        return UpdateFetch(null, UpdateOffer(release.tag, release.notes, release.apkName, url))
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
