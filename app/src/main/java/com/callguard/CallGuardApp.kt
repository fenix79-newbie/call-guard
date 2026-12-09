package com.callguard

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.callguard.call.CallEndWatcher
import com.callguard.screening.ContactsLookup
import com.callguard.data.CachingPenipuGateway
import com.callguard.data.FileBlocklistStore
import com.callguard.data.FileFeedbackStore
import com.callguard.data.MergedStore
import com.callguard.data.SyncedNumbersStore
import com.callguard.data.FileHistory
import com.callguard.data.FileRecentCalls
import com.callguard.data.CommunityClient
import com.callguard.data.OkHttpGithubApi
import com.callguard.data.OkHttpTransport
import com.callguard.data.ReleaseClient
import com.callguard.data.PendingPromptStore
import com.callguard.data.PenipuCacheStore
import com.callguard.data.RemoteRuleStore
import com.callguard.data.SecretStore
import com.callguard.data.SettingsStore
import com.callguard.data.SubscriptionSync
import com.callguard.data.buildHttpClient
import com.callguard.data.buildPenipuClient
import com.callguard.domain.ActiveRules
import com.callguard.domain.AppLanguage
import com.callguard.domain.ClientHash
import com.callguard.domain.CommunityPolicy
import com.callguard.domain.CommunityReports
import com.callguard.domain.FeedbackFlusher
import com.callguard.domain.FlushOutcome
import com.callguard.domain.MergedLog
import com.callguard.domain.SubscriptionDedupe
import com.callguard.domain.SyncHash
import com.callguard.domain.SyncOutcome
import com.callguard.domain.UploadPolicy
import com.callguard.domain.GithubSyncCoordinator
import com.callguard.domain.ScreeningPipeline
import com.callguard.domain.UtcDates
import com.callguard.work.WorkScheduler
import java.io.File

class CallGuardApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.applyLanguage(graph.settings.ensureLanguageDefault())
        graph.notifications.ensureChannel()
        WorkScheduler.schedule(this)
        graph.callWatcher.start()
    }
}

class AppGraph(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("callguard_prefs", Context.MODE_PRIVATE)
    val settings = SettingsStore(prefs)
    val secrets = SecretStore(appContext)
    val blocklist = FileBlocklistStore(File(appContext.filesDir, "blocklist.txt"), prefs)
    val history = FileHistory(File(appContext.filesDir, "history.json"))
    val recentCalls = FileRecentCalls(File(appContext.filesDir, "recent-calls.json"))
    val remoteRules = RemoteRuleStore(appContext)
    val pending = PendingPromptStore(prefs)
    private val http = buildHttpClient()
    private val transport = OkHttpTransport(http)
    val penipu = CachingPenipuGateway(
        cache = PenipuCacheStore(File(appContext.filesDir, "penipu-cache.json")),
        client = buildPenipuClient(transport),
        apiKey = { secrets.penipuKey() },
        ttlMillis = { settings.penipuTtlMillis() },
    )
    val pipeline = ScreeningPipeline(
        blocklist = blocklist,
        recentCalls = recentCalls,
        history = history,
        rules = {
            ActiveRules.snapshot(
                localPrefixes = settings.prefixes(),
                localRegexes = settings.regexes(),
                remote = remoteRules.compiled(),
                prefixRegexEnabled = settings.prefixRegexEnabled(),
                remoteEnabled = settings.remoteRulesEnabled(),
            )
        },
        settings = { settings.current() },
        penipu = penipu,
        allowlist = { settings.allowlist() },
    )
    val github = GithubSyncCoordinator(
        blocklist = blocklist,
        api = OkHttpGithubApi(http),
        config = { settings.githubConfig(secrets.githubToken().orEmpty()) },
        inContacts = { number -> ContactsLookup.isKnown(appContext, number) },
    )
    val subscriptions = SubscriptionSync(transport, remoteRules)
    val releases = ReleaseClient(http)
    val community = CommunityClient(transport)
    val feedbackStore = FileFeedbackStore(File(appContext.filesDir, "feedback-queue.json"))
    val syncedNumbers = SyncedNumbersStore(File(appContext.filesDir, "synced-numbers.txt"))
    val merged = MergedStore(File(appContext.filesDir, "merged-into-subscriptions.json"))
    val feedback = FeedbackFlusher(
        store = feedbackStore,
        transport = transport,
        endpoint = { CommunityPolicy.endpoint(enabled = true, customUrl = settings.workerUrl()) },
        clientHash = { ClientHash.of(settings.installId()) },
        today = { UtcDates.day(System.currentTimeMillis()) },
    )
    val callWatcher = CallEndWatcher(appContext)
    val notifications = com.callguard.call.PostCallNotifications(appContext)

    fun pushCommunityReports(): Int {
        if (!settings.communityContributionEnabled()) return 0
        val url = CommunityPolicy.endpoint(enabled = true, customUrl = settings.workerUrl()) ?: return 0
        val reports = CommunityReports.build(
            entries = blocklist.snapshot(),
            inContacts = { ContactsLookup.isKnown(appContext, it) },
            clientHash = ClientHash.of(settings.installId()),
            date = UtcDates.day(System.currentTimeMillis()),
        )
        val sent = community.post(url, reports)
        syncedNumbers.addAll(reports.map { it.number })
        return sent
    }

    /** Sends queued feedback as its own package. Notes only leave the queue once the Worker confirms them. */
    fun flushFeedback(): FlushOutcome {
        val outcome = feedback.flush()
        if (outcome is FlushOutcome.Sent && outcome.count > 0) {
            settings.setLastFeedbackSentAt(System.currentTimeMillis())
        }
        return outcome
    }

    /** Private GitHub sync. A clean result means every uploadable number is now on the server side. */
    fun syncPrivate(): SyncOutcome {
        val outcome = github.syncUp()
        if (outcome is SyncOutcome.Uploaded || outcome is SyncOutcome.SkippedUnchanged) {
            syncedNumbers.addAll(
                UploadPolicy.forPrivateSync(blocklist.snapshot()) { ContactsLookup.isKnown(appContext, it) }
                    .map { it.number },
            )
        }
        return outcome
    }

    /**
     * Drops local numbers that an enabled subscription already contains, but only ones that were
     * already uploaded. They go to a restorable log. Returns how many moved.
     */
    fun mergeIntoSubscriptions(): Int {
        if (!settings.remoteRulesEnabled()) return 0
        val subscriptionNumbers = remoteRules.compiled().remoteNumbers
        if (subscriptionNumbers.isEmpty()) return 0
        val inContacts = { number: String -> ContactsLookup.isKnown(appContext, number) }
        val entries = blocklist.snapshot()
        val uploadable = UploadPolicy.forPrivateSync(entries, inContacts)
        val wasClean = !SyncHash.isDirty(uploadable, blocklist.lastSyncedHash())
        val synced = syncedNumbers.all() + if (wasClean) uploadable.map { it.number } else emptyList<String>()
        val pinned = merged.read().pinned
        val removable = SubscriptionDedupe.removable(entries, subscriptionNumbers, synced, pinned, inContacts)
        if (removable.isEmpty()) return 0
        val gone = removable.map { it.number }.toSet()
        val remaining = entries.filterNot { it.number in gone }
        merged.update { MergedLog.add(it, removable, System.currentTimeMillis()) }
        blocklist.replace(
            remaining,
            SubscriptionDedupe.hashAfterRemoval(wasClean, remaining, blocklist.lastSyncedHash(), inContacts),
        )
        return removable.size
    }

    fun applyLanguage(language: AppLanguage) {
        val locales = when (language) {
            AppLanguage.ZH -> LocaleListCompat.forLanguageTags("zh-CN")
            AppLanguage.EN -> LocaleListCompat.forLanguageTags("en")
            AppLanguage.SYSTEM -> LocaleListCompat.getEmptyLocaleList()
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }
}

fun Context.callGuardGraph(): AppGraph = (applicationContext as CallGuardApp).graph
