package com.callguard.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.callguard.CallGuardApp
import com.callguard.domain.SyncOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class GithubSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as CallGuardApp).graph
        val outcome = withContext(Dispatchers.IO) {
            val sync = graph.github.syncUp()
            graph.settings.recordSync(sync)
            runCatching { graph.pushCommunityReports() }
            sync
        }
        return when (outcome) {
            is SyncOutcome.Failed -> if (outcome.code == "network") Result.retry() else Result.failure()
            else -> Result.success()
        }
    }
}

class SubscriptionSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            (applicationContext as CallGuardApp).graph.subscriptions.refresh()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

object WorkScheduler {
    private const val GITHUB = "callguard-github-sync"
    private const val SUBSCRIPTIONS = "callguard-subscription-sync"

    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val github = PeriodicWorkRequestBuilder<GithubSyncWorker>(7, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()
        val manager = WorkManager.getInstance(context)
        manager.enqueueUniquePeriodicWork(GITHUB, ExistingPeriodicWorkPolicy.UPDATE, github)
        val settings = (context.applicationContext as CallGuardApp).graph.settings
        if (!settings.autoUpdateRules()) {
            manager.cancelUniqueWork(SUBSCRIPTIONS)
            return
        }
        val hours = settings.updateIntervalHours().toLong()
        val subscriptions = PeriodicWorkRequestBuilder<SubscriptionSyncWorker>(hours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        manager.enqueueUniquePeriodicWork(SUBSCRIPTIONS, ExistingPeriodicWorkPolicy.UPDATE, subscriptions)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        WorkScheduler.schedule(context)
        (context.applicationContext as CallGuardApp).graph.callWatcher.start()
    }
}
