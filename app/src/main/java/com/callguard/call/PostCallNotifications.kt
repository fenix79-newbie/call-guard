package com.callguard.call

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.callguard.R
import com.callguard.callGuardGraph
import com.callguard.domain.AppLanguage
import com.callguard.domain.BlocklistCsv
import com.callguard.domain.BlocklistEntry
import com.callguard.domain.IsoTimes
import com.callguard.domain.PhoneNormalizer
import com.callguard.ui.PostCallPromptActivity
import java.util.Locale

class PostCallNotifications(private val context: Context) {
    fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL,
            context.getString(R.string.notif_channel),
            NotificationManager.IMPORTANCE_HIGH,
        )
        channel.description = context.getString(R.string.notif_channel_desc)
        manager.createNotificationChannel(channel)
    }

    fun show(number: String, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val localized = context.withLanguage(language)
        val content = PendingIntent.getActivity(
            context,
            requestCode(number, "open"),
            Intent(context, PostCallPromptActivity::class.java).apply {
                putExtra(EXTRA_NUMBER, number)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(localized, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_callguard)
            .setContentTitle(localized.getString(R.string.notif_title))
            .setContentText(localized.getString(R.string.notif_body, number))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setContentIntent(content)
            .addAction(0, localized.getString(R.string.action_block_telemarketer), action(number, ACTION_TELEMARKETER))
            .addAction(0, localized.getString(R.string.action_block_scam), action(number, ACTION_SCAM))
            .addAction(0, localized.getString(R.string.action_ignore), action(number, ACTION_IGNORE))
            .build()
        NotificationManagerCompat.from(context).notify(notificationId(number), notification)
    }

    private fun action(number: String, action: String): PendingIntent {
        val intent = Intent(context, PostCallActionReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_NUMBER, number)
            setPackage(context.packageName)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode(number, action),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL = "callguard_prompts"
        const val EXTRA_NUMBER = "number"
        const val ACTION_TELEMARKETER = "com.callguard.BLOCK_TELEMARKETER"
        const val ACTION_SCAM = "com.callguard.BLOCK_SCAM"
        const val ACTION_IGNORE = "com.callguard.IGNORE_NUMBER"

        fun notificationId(number: String): Int = number.hashCode()

        private fun requestCode(number: String, action: String): Int = (action + number).hashCode()
    }
}

class PostCallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val number = intent.getStringExtra(PostCallNotifications.EXTRA_NUMBER) ?: return
        val graph = context.callGuardGraph()
        val category = when (intent.action) {
            PostCallNotifications.ACTION_TELEMARKETER -> "telemarketer"
            PostCallNotifications.ACTION_SCAM -> "scam"
            else -> null
        }
        if (category != null) {
            val normalized = PhoneNormalizer.normalize(number).e164OrNull
            if (normalized != null) {
                graph.blocklist.upsert(
                    BlocklistEntry(
                        number = normalized,
                        category = BlocklistCsv.slug(category),
                        note = "post-call",
                        addedAt = IsoTimes.format(System.currentTimeMillis()),
                    ),
                )
            }
        }
        NotificationManagerCompat.from(context).cancel(PostCallNotifications.notificationId(number))
    }
}

fun Context.withLanguage(language: AppLanguage): Context {
    val locale = when (language) {
        AppLanguage.ZH -> Locale.forLanguageTag("zh-CN")
        AppLanguage.EN -> Locale.ENGLISH
        AppLanguage.SYSTEM -> return this
    }
    val config = android.content.res.Configuration(resources.configuration)
    config.setLocale(locale)
    config.setLayoutDirection(locale)
    return createConfigurationContext(config)
}
