package com.callguard.domain

enum class AppLanguage {
    SYSTEM,
    ZH,
    EN,
    ;

    fun storageValue(): String = when (this) {
        SYSTEM -> "system"
        ZH -> "zh-CN"
        EN -> "en"
    }

    companion object {
        fun fromStorage(raw: String?): AppLanguage = when (raw?.trim()?.lowercase()) {
            null, "" -> ZH
            "system" -> SYSTEM
            "zh", "zh-cn", "zh-hans" -> ZH
            "en", "en-us", "en-gb" -> EN
            else -> ZH
        }
    }
}
