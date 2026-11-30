package com.callguard.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Fine-grained GitHub PATs and the PenipuMY API key live in Keystore-backed
 * encrypted preferences. Callers must not log the returned strings.
 */
class SecretStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences by lazy { open() }

    fun githubToken(): String? = read(KEY_GITHUB)

    fun setGithubToken(value: String) = write(KEY_GITHUB, value)

    fun clearGithubToken() = prefs.edit().remove(KEY_GITHUB).apply()

    fun penipuKey(): String? = read(KEY_PENIPU)

    fun setPenipuKey(value: String) = write(KEY_PENIPU, value)

    fun clearPenipuKey() = prefs.edit().remove(KEY_PENIPU).apply()

    private fun read(key: String): String? = try {
        prefs.getString(key, null)?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    private fun write(key: String, value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(key).apply()
        } else {
            prefs.edit().putString(key, trimmed).apply()
        }
    }

    private fun open(): SharedPreferences {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            appContext,
            FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private companion object {
        const val FILE = "callguard_secrets"
        const val KEY_GITHUB = "github_pat"
        const val KEY_PENIPU = "penipu_api_key"
    }
}
