package com.callguard

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.callguard.call.CallEndWatcher
import com.callguard.screening.ContactsLookup
import com.callguard.data.CachingPenipuGateway
import com.callguard.data.FileBlocklistStore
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
        return community.post(url, reports)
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
