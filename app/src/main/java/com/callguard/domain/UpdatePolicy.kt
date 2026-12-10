package com.callguard.domain

import java.security.MessageDigest

data class ReleaseInfo(
    val tag: String,
    val notes: String,
    val prerelease: Boolean,
    val apkName: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val digest: String?,
)

object UpdateSource {
    const val OWNER = "fenix79-newbie"
    const val REPO = "call-guard"
    const val PACKAGE_NAME = "my.fenix.callguard"
    const val MAX_APK_BYTES = 80L * 1024L * 1024L
}

object ReleaseFeed {
    /** Parses GET /repos/{owner}/{repo}/releases. Drafts and releases without a usable APK are dropped. */
    fun parse(body: String): List<ReleaseInfo> {
        val root = try {
            JsonMini.parse(body) as? List<*>
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        return root.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val obj = map as Map<String, Any?>
            if (JsonMini.bool(obj, "draft")) return@mapNotNull null
            val tag = JsonMini.str(obj, "tag_name") ?: return@mapNotNull null
            val asset = pickApk(JsonMini.array(obj, "assets").orEmpty()) ?: return@mapNotNull null
            ReleaseInfo(
                tag = tag,
                notes = JsonMini.str(obj, "body").orEmpty(),
                prerelease = JsonMini.bool(obj, "prerelease"),
                apkName = asset.first,
                apkUrl = asset.second,
                sizeBytes = asset.third,
                digest = asset.fourth,
            )
        }
    }

    private data class Quad(val first: String, val second: String, val third: Long, val fourth: String?)

    private fun pickApk(assets: List<Any?>): Quad? {
        val apks = assets.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val obj = map as Map<String, Any?>
            val name = JsonMini.str(obj, "name") ?: return@mapNotNull null
            if (!name.endsWith(".apk", ignoreCase = true)) return@mapNotNull null
            val url = JsonMini.str(obj, "browser_download_url") ?: return@mapNotNull null
            Quad(name, url, JsonMini.long(obj, "size") ?: 0L, JsonMini.str(obj, "digest"))
        }
        return apks.firstOrNull { it.first.contains("release", ignoreCase = true) }
            ?: apks.firstOrNull { !it.first.contains("debug", ignoreCase = true) }
    }
}

object UpdatePolicy {
    /** The newest release that is strictly newer than the installed version, or null. */
    fun pick(releases: List<ReleaseInfo>, currentVersionName: String, includePrerelease: Boolean): ReleaseInfo? {
        val current = SemVer.parse(currentVersionName) ?: return null
        return releases
            .filter { includePrerelease || !it.prerelease }
            .filter { UpdateUrls.isReleaseAssetOfThisRepo(it.apkUrl) }
            .filter { it.sizeBytes <= UpdateSource.MAX_APK_BYTES }
            .mapNotNull { release -> SemVer.parse(release.tag)?.let { it to release } }
            .filter { (version, _) -> version > current }
            .maxByOrNull { (version, _) -> version }
            ?.second
    }
}

object UpdateUrls {
    private val hosts = setOf("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

    /** Only https downloads from GitHub's own hosts. This repository's release assets sit under /fenix79-newbie/call-guard/. */
    fun isTrusted(url: String): Boolean {
        val uri = try {
            java.net.URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        if (uri.userInfo != null) return false
        return host in hosts || host.endsWith(".githubusercontent.com")
    }

    fun isReleaseAssetOfThisRepo(url: String): Boolean {
        val uri = try {
            java.net.URI(url.trim())
        } catch (_: Exception) {
            return false
        }
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals("github.com", ignoreCase = true) &&
            (uri.path ?: "").startsWith("/${UpdateSource.OWNER}/${UpdateSource.REPO}/releases/download/")
    }
}

object Fingerprints {
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** 9B:0F:AE:... form, as apksigner prints it. */
    fun pretty(hex: String): String = hex.uppercase().chunked(2).joinToString(":")

    fun normalize(raw: String): String = raw.filter { it.isLetterOrDigit() }.lowercase()
}

object DigestCheck {
    /** GitHub lists asset digests as sha256:<hex>. A missing or unknown digest is not a failure, the signature check still decides. */
    fun matches(expected: String?, actualHex: String): Boolean {
        val raw = expected?.trim().orEmpty()
        if (raw.isEmpty()) return true
        if (!raw.startsWith("sha256:", ignoreCase = true)) return true
        return raw.substringAfter(':').trim().equals(actualHex, ignoreCase = true)
    }
}

enum class ApkVerdict { OK, UNREADABLE, WRONG_PACKAGE, NOT_NEWER, CERT_MISMATCH }

object ApkVerifier {
    /**
     * The downloaded file must be this app, newer than what runs now, and signed by the same
     * certificate as the installed copy. An app with no readable signature is refused.
     */
    fun verify(
        expectedPackage: String,
        installedVersionCode: Long,
        installedCerts: Set<String>,
        apkPackage: String?,
        apkVersionCode: Long?,
        apkCerts: Set<String>,
    ): ApkVerdict {
        if (apkPackage == null || apkVersionCode == null) return ApkVerdict.UNREADABLE
        if (apkPackage != expectedPackage) return ApkVerdict.WRONG_PACKAGE
        if (apkVersionCode <= installedVersionCode) return ApkVerdict.NOT_NEWER
        val installed = installedCerts.map { Fingerprints.normalize(it) }.toSet()
        val candidate = apkCerts.map { Fingerprints.normalize(it) }.toSet()
        if (installed.isEmpty() || candidate.isEmpty() || installed != candidate) return ApkVerdict.CERT_MISMATCH
        return ApkVerdict.OK
    }
}
