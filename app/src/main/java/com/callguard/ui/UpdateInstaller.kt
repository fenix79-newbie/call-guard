package com.callguard.ui

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.callguard.callGuardGraph
import com.callguard.domain.ApkVerdict
import com.callguard.domain.ApkVerifier
import com.callguard.domain.Fingerprints
import com.callguard.domain.UpdateSource
import java.io.File

/**
 * Checks a downloaded APK and hands it to the system PackageInstaller.
 * The APK must be this app, newer than the running copy, and signed by the same certificate.
 * Android itself refuses a different signer as well, so there are two independent checks.
 */
object UpdateInstaller {
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun verify(context: Context, apk: File): ApkVerdict {
        val pm = context.packageManager
        val archive = archiveInfo(pm, apk)
        val installed = installedInfo(pm, context.packageName)
        return ApkVerifier.verify(
            expectedPackage = UpdateSource.PACKAGE_NAME,
            installedVersionCode = installed?.longVersionCode ?: Long.MAX_VALUE,
            installedCerts = certsOf(installed),
            apkPackage = archive?.packageName,
            apkVersionCode = archive?.longVersionCode,
            apkCerts = certsOf(archive),
        )
    }

    /** SHA-256 of the certificate this install is signed with, for the About screen. */
    fun installedFingerprint(context: Context): String? {
        val info = installedInfo(context.packageManager, context.packageName) ?: return null
        return certsOf(info).firstOrNull()?.let { Fingerprints.pretty(it) }
    }

    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("callguard-update.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val intent = Intent(context, InstallResultReceiver::class.java).setAction(InstallResultReceiver.ACTION)
            val pending = PendingIntent.getBroadcast(
                context,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pending.intentSender)
        }
    }

    @Suppress("DEPRECATION")
    private fun installedInfo(pm: PackageManager, packageName: String): PackageInfo? = try {
        pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    } catch (_: Exception) {
        null
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, apk: File): PackageInfo? = try {
        pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
    } catch (_: Exception) {
        null
    }

    private fun certsOf(info: PackageInfo?): Set<String> {
        val signing = info?.signingInfo ?: return emptySet()
        val signers = signing.apkContentsSigners ?: return emptySet()
        return signers.map { Fingerprints.sha256Hex(it.toByteArray()) }.toSet()
    }
}

/** Receives the installer's status. It opens the system confirmation page and remembers real failures. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                }
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirm) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                context.callGuardGraph().settings.recordInstallError("$status $message".trim())
            }
        }
    }

    companion object {
        const val ACTION = "my.fenix.callguard.INSTALL_RESULT"
    }
}
