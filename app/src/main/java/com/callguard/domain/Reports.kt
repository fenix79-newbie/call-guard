package com.callguard.domain

import java.security.MessageDigest

object Digests {
    fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

object ClientHash {
    const val SALT = "callguard-install-v1"

    fun of(installId: String): String = Digests.sha256("$SALT:${installId.trim()}")
}

data class CommunityReport(
    val number: String,
    val reason: String,
    val clientHash: String,
    val payloadHash: String,
    val date: String,
)

object PayloadHash {
    fun canonical(number: String, reason: String, clientHash: String): String =
        "$number|$reason|$clientHash"

    fun compute(number: String, reason: String, clientHash: String): String =
        Digests.sha256(canonical(number, reason, clientHash))

    fun verify(report: CommunityReport): Boolean {
        val expected = compute(report.number, report.reason, report.clientHash)
        return report.payloadHash.equals(expected, ignoreCase = true)
    }
}

object CommunityReports {
    fun build(
        entries: List<BlocklistEntry>,
        inContacts: (String) -> Boolean,
        clientHash: String,
        date: String,
    ): List<CommunityReport> {
        return UploadPolicy.forCommunity(entries, inContacts).map { entry ->
            val reason = ReportReasons.normalize(entry.category)
            CommunityReport(
                number = entry.number,
                reason = reason,
                clientHash = clientHash,
                payloadHash = PayloadHash.compute(entry.number, reason, clientHash),
                date = date,
            )
        }.sortedBy { it.number }
    }
}

object UtcDates {
    fun day(millis: Long): String {
        return java.time.format.DateTimeFormatter.ISO_LOCAL_DATE
            .withZone(java.time.ZoneOffset.UTC)
            .format(java.time.Instant.ofEpochMilli(millis))
    }
}

data class SemVer(val major: Int, val minor: Int, val patch: Int) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        return patch.compareTo(other.patch)
    }

    companion object {
        fun parse(raw: String): SemVer? {
            val cleaned = raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore("-")
                .substringBefore("+")
            if (cleaned.isEmpty()) return null
            val parts = cleaned.split(".")
            if (parts.isEmpty() || parts.size > 4) return null
            val nums = parts.map { it.toIntOrNull() ?: return null }
            return SemVer(
                nums.getOrElse(0) { 0 },
                nums.getOrElse(1) { 0 },
                nums.getOrElse(2) { 0 },
            )
        }
    }
}

fun isNewerRelease(latestTag: String, currentVersionName: String): Boolean {
    val latest = SemVer.parse(latestTag) ?: return false
    val current = SemVer.parse(currentVersionName) ?: return false
    return latest > current
}

data class GithubRelease(
    val tag: String,
    val notes: String,
    val apkName: String,
    val assetApiUrl: String?,
    val browserUrl: String?,
)

object ReleaseJson {
    fun parse(body: String): GithubRelease? {
        val json = JsonMini.parseObject(body) ?: return null
        val tag = JsonMini.str(json, "tag_name") ?: return null
        val notes = JsonMini.str(json, "body").orEmpty()
        val assets = JsonMini.array(json, "assets").orEmpty()
        for (item in assets) {
            val map = item as? Map<*, *> ?: continue
            @Suppress("UNCHECKED_CAST")
            val obj = map as Map<String, Any?>
            val name = JsonMini.str(obj, "name") ?: continue
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            return GithubRelease(
                tag = tag,
                notes = notes,
                apkName = name,
                assetApiUrl = JsonMini.str(obj, "url"),
                browserUrl = JsonMini.str(obj, "browser_download_url"),
            )
        }
        return null
    }
}
