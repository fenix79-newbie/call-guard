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

    /** Opens a pre-filled GitHub issue form. Used for notes the anonymous channel has not sent. */
    fun openIssueDraft(context: Context, title: String, body: String) {
        val url = ISSUES + "?title=" + Uri.encode(title) + "&body=" + Uri.encode(body)
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    fun openSemakMule(context: Context, number: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("phone", number))
        val page = Intent(Intent.ACTION_VIEW, Uri.parse(SEMAK_MULE))
        runCatching { context.startActivity(page) }
    }
}
