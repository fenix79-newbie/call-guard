package com.callguard.screening

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.TelecomManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.callguard.callGuardGraph
import com.callguard.domain.BlockMode
import com.callguard.domain.DecisionAction
import com.callguard.domain.PhoneNormalizer
import com.callguard.domain.PostCallPolicy

class CallGuardScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val response = try {
            decide(callDetails)
        } catch (error: Throwable) {
            Log.e(TAG, "screening failed (${error.javaClass.simpleName}); allowing the call")
            CallResponse.Builder().build()
        }
        try {
            respondToCall(callDetails, response)
        } catch (error: Throwable) {
            Log.e(TAG, "respondToCall failed (${error.javaClass.simpleName})")
        }
    }

    private fun decide(details: Call.Details): CallResponse {
        if (details.callDirection == Call.Details.DIRECTION_OUTGOING) {
            return CallResponse.Builder().build()
        }
        val graph = callGuardGraph()
        val raw = rawNumber(details)
        val contactsGranted = hasPermission(Manifest.permission.READ_CONTACTS)
        val normalized = PhoneNormalizer.normalize(raw).e164OrNull
        val contact = contactsGranted && ContactsLookup.isKnown(this, normalized)
        val now = System.currentTimeMillis()
        val decision = graph.pipeline.screen(
            raw = raw,
            isContact = contact,
            nowMillis = now,
            readContactsGranted = contactsGranted,
        )
        if (decision.action == DecisionAction.BLOCK) {
            return responseFor(graph.settings.blockMode())
        }
        val settings = graph.settings.current()
        if (PostCallPolicy.shouldOffer(decision, contact, settings.postCallPromptEnabled)) {
            val number = decision.normalizedNumber
            if (number != null) graph.pending.set(number, now)
        }
        return CallResponse.Builder().build()
    }

    private fun rawNumber(details: Call.Details): String? {
        val presentation = details.handlePresentation
        val hidden = presentation == TelecomManager.PRESENTATION_RESTRICTED ||
            presentation == TelecomManager.PRESENTATION_UNKNOWN ||
            presentation == TelecomManager.PRESENTATION_UNAVAILABLE
        if (hidden) return null
        val handle = details.handle ?: return null
        return handle.schemeSpecificPart
    }

    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun responseFor(mode: BlockMode): CallResponse {
        val builder = CallResponse.Builder()
        return when (mode) {
            BlockMode.REJECT_AND_SILENCE -> builder
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSilenceCall(true)
                .setSkipNotification(true)
                .build()
            BlockMode.SILENCE_ONLY -> builder
                .setDisallowCall(false)
                .setRejectCall(false)
                .setSilenceCall(true)
                .setSkipNotification(false)
                .build()
        }
    }

    private companion object {
        const val TAG = "CallGuard"
    }
}

object ContactsLookup {
    fun isKnown(service: CallGuardScreeningService, e164: String?): Boolean = isKnown(service as Context, e164)

    fun isKnown(context: Context, e164: String?): Boolean {
        if (e164.isNullOrBlank()) return false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val candidates = mutableListOf(e164, e164.removePrefix("+"))
        if (e164.startsWith("+60")) candidates.add("0" + e164.removePrefix("+60"))
        return try {
            for (candidate in candidates) {
                val uri = Uri.withAppendedPath(
                    ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(candidate),
                )
                context.contentResolver.query(
                    uri,
                    arrayOf(ContactsContract.PhoneLookup._ID),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) return true
                }
            }
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
