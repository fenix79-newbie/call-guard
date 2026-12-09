package com.callguard.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import androidx.core.content.ContextCompat
import com.callguard.domain.CallLogTypes
import com.callguard.domain.RawCall

/** Reads the system call log. This is optional and only runs after the user grants READ_CALL_LOG. */
object CallLogReader {
    private const val MAX_ROWS = 400
    private const val WINDOW_MS = 30L * 24L * 60L * 60L * 1000L

    fun granted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    fun read(context: Context, nowMillis: Long): List<RawCall> {
        if (!granted(context)) return emptyList()
        val rows = mutableListOf<RawCall>()
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE),
                "${CallLog.Calls.DATE} > ?",
                arrayOf((nowMillis - WINDOW_MS).toString()),
                "${CallLog.Calls.DATE} DESC",
            )?.use { cursor ->
                val numberIndex = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val typeIndex = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val dateIndex = cursor.getColumnIndex(CallLog.Calls.DATE)
                if (numberIndex < 0 || typeIndex < 0 || dateIndex < 0) return emptyList()
                while (cursor.moveToNext() && rows.size < MAX_ROWS) {
                    val type = cursor.getInt(typeIndex)
                    if (type !in CallLogTypes.INTERESTING) continue
                    rows.add(RawCall(cursor.getString(numberIndex), type, cursor.getLong(dateIndex)))
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        }
        return rows
    }
}
