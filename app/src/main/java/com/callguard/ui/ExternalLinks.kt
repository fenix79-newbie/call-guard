package com.callguard.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri

internal object ExternalLinks {
    const val ISSUES = "https://github.com/fenix79-newbie/call-guard/issues/new"
    const val SEMAK_MULE = "https://semakmule.rmp.gov.my/"

    fun openFeedback(context: Context) {
        val issues = Intent(Intent.ACTION_VIEW, Uri.parse(ISSUES))
        if (runCatching { context.startActivity(issues) }.isFailure) {
            val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:?subject=CallGuard%20feedback"))
            runCatching { context.startActivity(mail) }
        }
    }

    fun openSemakMule(context: Context, number: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("phone", number))
        val page = Intent(Intent.ACTION_VIEW, Uri.parse(SEMAK_MULE))
        runCatching { context.startActivity(page) }
    }
}
