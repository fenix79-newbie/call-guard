package com.callguard.ui

import android.Manifest
import android.app.Application
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.callguard.CallGuardApp
import com.callguard.data.Subscription
import com.callguard.domain.AppLanguage
import com.callguard.domain.BlockMode
import com.callguard.domain.BlocklistCsv
import com.callguard.domain.BlocklistEntry
import com.callguard.domain.HistoryEntry
import com.callguard.domain.IsoTimes
import com.callguard.domain.PhoneNormalizer
import com.callguard.domain.PrefixMatcher
import com.callguard.domain.RuleUrls
import com.callguard.domain.SyncHash
import com.callguard.domain.SyncOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
}

data class Banner(val kind: BannerKind, val arg: Int = 0, val extra: Int = 0, val detail: String = "")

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
    val githubPath: String = "rules/my-blocklist.csv",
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
    val busy: Boolean = false,
    val banner: Banner? = null,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = (app as CallGuardApp).graph
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    init {
        refresh()
    }

    fun refresh() {
        val settings = graph.settings.current()
        val github = graph.settings.githubConfig("")
        val entries = graph.blocklist.snapshot()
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
            history = graph.history.list(),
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
            githubTokenSet = !graph.secrets.githubToken().isNullOrBlank(),
            dirty = SyncHash.isDirty(entries, graph.blocklist.lastSyncedHash()),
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
            busy = _state.value.busy,
            banner = _state.value.banner,
        )
        graph.callWatcher.start()
    }

    fun setScreening(enabled: Boolean) = update { graph.settings.setScreeningEnabled(enabled) }
    fun setBlockHidden(enabled: Boolean) = update { graph.settings.setBlockHidden(enabled) }
    fun setBlockInternational(enabled: Boolean) = update { graph.settings.setBlockInternational(enabled) }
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
        val number = PhoneNormalizer.normalize(raw).e164OrNull
        if (number == null) {
            banner(Banner(BannerKind.BAD_NUMBER))
            return
        }
        graph.blocklist.upsert(
            BlocklistEntry(
                number = number,
                category = BlocklistCsv.slug(category),
                note = note.trim().take(200),
                addedAt = IsoTimes.format(System.currentTimeMillis()),
            ),
        )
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

    fun addSubscription(url: String) {
        val trimmed = url.trim()
        if (!RuleUrls.isAllowed(trimmed)) {
            banner(Banner(BannerKind.BAD_URL))
            return
        }
        val current = graph.remoteRules.subscriptions().filterNot { it.url == trimmed }
        graph.remoteRules.saveSubscriptions(current + Subscription(trimmed, true))
        refresh()
    }

    fun setSubscriptionEnabled(url: String, enabled: Boolean) = update {
        val next = graph.remoteRules.subscriptions().map {
            if (it.url == url) it.copy(enabled = enabled) else it
        }
        graph.remoteRules.saveSubscriptions(next)
    }

    fun removeSubscription(url: String) = update {
        graph.remoteRules.saveSubscriptions(graph.remoteRules.subscriptions().filterNot { it.url == url })
    }

    fun refreshSubscriptions() = launchIo {
        val (count, errors) = graph.subscriptions.refresh()
        Banner(BannerKind.SUBS, arg = count, extra = errors)
    }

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
        bannerFor(outcome)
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

    private fun launchIo(block: suspend () -> Banner) {
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val banner = try {
                withContext(Dispatchers.IO) { block() }
            } catch (_: Exception) {
                Banner(BannerKind.NETWORK)
            }
            _state.value = _state.value.copy(busy = false, banner = banner)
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
}
