@file:Suppress("DEPRECATION")

package com.callguard.call

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.callguard.callGuardGraph
import com.callguard.domain.CallStates

class CallEndWatcher(private val context: Context) {
    private var registered = false
    private var previous = CallStates.IDLE

    fun start() {
        if (registered) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val telephony = context.getSystemService(TelephonyManager::class.java) ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                registerCurrent(context, telephony) { state -> onState(state) }
            } else {
                registerLegacy(telephony) { state -> onState(state) }
            }
            registered = true
        } catch (error: SecurityException) {
            Log.w(TAG, "call state unavailable (${error.javaClass.simpleName})")
        }
    }

    private fun onState(state: Int) {
        val prior = previous
        previous = state
        if (!CallStates.ended(prior, state)) return
        val graph = context.callGuardGraph()
        if (!graph.settings.current().postCallPromptEnabled) return
        val number = graph.pending.consumeIfFresh(System.currentTimeMillis(), MAX_AGE_MS) ?: return
        graph.notifications.show(number, graph.settings.language())
    }

    private companion object {
        const val TAG = "CallGuard"
        const val MAX_AGE_MS = 6L * 60L * 60L * 1000L
    }
}

@RequiresApi(31)
private fun registerCurrent(context: Context, telephony: TelephonyManager, onState: (Int) -> Unit) {
    val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) = onState(state)
    }
    telephony.registerTelephonyCallback(context.mainExecutor, callback)
}

@Suppress("DEPRECATION")
private fun registerLegacy(telephony: TelephonyManager, onState: (Int) -> Unit) {
    val listener = object : PhoneStateListener() {
        override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            onState(state)
        }
    }
    telephony.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
}
