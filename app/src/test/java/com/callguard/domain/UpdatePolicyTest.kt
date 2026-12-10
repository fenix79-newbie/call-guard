package com.callguard.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {
    private val base = "https://github.com/fenix79-newbie/call-guard/releases/download"

    private fun release(tag: String, prerelease: Boolean = false, size: Long = 5_000_000L, url: String? = null) = ReleaseInfo(
        tag = tag,
        notes = "",
        prerelease = prerelease,
        apkName = "CallGuard-${tag}-release.apk",
        apkUrl = url ?: "$base/$tag/CallGuard-${tag}-release.apk",
        sizeBytes = size,
        digest = null,
    )

    @Test
    fun versionComparison() {
        assertTrue(isNewerRelease("v0.5.0", "0.4.1"))
        assertTrue(isNewerRelease("v0.10.0", "0.9.9"))
        assertTrue(isNewerRelease("v1.0.0", "0.99.99"))
        assertFalse(isNewerRelease("v0.5.0", "0.5.0"))
        assertFalse(isNewerRelease("v0.5.0-beta", "0.5.0"))
        assertFalse(isNewerRelease("v0.4.1", "0.5.0"))
        assertFalse(isNewerRelease("garbage", "0.5.0"))
    }

    @Test
    fun picksNewestStrictlyNewerRelease() {
        val list = listOf(release("v0.4.1"), release("v0.5.2"), release("v0.5.1"), release("v0.3.0"))
        assertEquals("v0.5.2", UpdatePolicy.pick(list, "0.5.0", includePrerelease = false)?.tag)
        assertNull(UpdatePolicy.pick(list, "0.5.2", includePrerelease = false))
    }

    @Test
    fun prereleasesNeedTheSwitch() {
        val list = listOf(release("v0.4.1"), release("v0.5.1-beta", prerelease = true))
        assertNull(UpdatePolicy.pick(list, "0.5.0", includePrerelease = false))
        assertEquals("v0.5.1-beta", UpdatePolicy.pick(list, "0.5.0", includePrerelease = true)?.tag)
        assertEquals("v0.5.1-beta", UpdatePolicy.pick(list, "0.4.1", includePrerelease = true)?.tag)
    }

    @Test
    fun ignoresDownloadsFromOtherPlacesAndOversizedFiles() {
        val evil = release("v9.0.0", url = "https://evil.example/CallGuard.apk")
        val otherRepo = release("v9.0.0", url = "https://github.com/someone/else/releases/download/v9/x.apk")
        val http = release("v9.0.0", url = "http://github.com/fenix79-newbie/call-guard/releases/download/v9/x.apk")
        val huge = release("v9.0.0", size = UpdateSource.MAX_APK_BYTES + 1)
        assertNull(UpdatePolicy.pick(listOf(evil, otherRepo, http, huge), "0.5.0", includePrerelease = true))
    }

    @Test
    fun trustedHostsOnly() {
        assertTrue(UpdateUrls.isTrusted("https://github.com/a/b"))
        assertTrue(UpdateUrls.isTrusted("https://objects.githubusercontent.com/x"))
        assertTrue(UpdateUrls.isTrusted("https://release-assets.githubusercontent.com/x"))
        assertFalse(UpdateUrls.isTrusted("http://github.com/a/b"))
        assertFalse(UpdateUrls.isTrusted("https://github.com.evil.example/a"))
        assertFalse(UpdateUrls.isTrusted("https://evil.example/github.com"))
        assertFalse(UpdateUrls.isTrusted("https://user@github.com/a"))
        assertFalse(UpdateUrls.isTrusted("not a url"))
    }

    @Test
    fun parsesReleaseList() {
        val body = """
            [
              {"tag_name":"v0.5.0-beta","prerelease":true,"draft":false,"body":"notes","assets":[
                {"name":"app-debug.apk","size":1,"browser_download_url":"$base/v0.5.0-beta/app-debug.apk"},
                {"name":"CallGuard-v0.5.0-release.apk","size":4200000,"digest":"sha256:ABCDEF",
                 "browser_download_url":"$base/v0.5.0-beta/CallGuard-v0.5.0-release.apk"}]},
              {"tag_name":"v0.6.0","draft":true,"assets":[{"name":"x.apk","size":1,"browser_download_url":"$base/v0.6.0/x.apk"}]},
              {"tag_name":"v0.4.1","prerelease":false,"assets":[]},
              {"tag_name":"v0.4.0","prerelease":false,"assets":[{"name":"notes.txt","browser_download_url":"$base/v0.4.0/notes.txt"}]}
            ]
        """.trimIndent()
        val parsed = ReleaseFeed.parse(body)
        assertEquals(listOf("v0.5.0-beta"), parsed.map { it.tag })
        assertEquals("CallGuard-v0.5.0-release.apk", parsed[0].apkName)
        assertTrue(parsed[0].prerelease)
        assertEquals(4_200_000L, parsed[0].sizeBytes)
        assertEquals("sha256:ABCDEF", parsed[0].digest)
        assertTrue(ReleaseFeed.parse("not json").isEmpty())
        assertTrue(ReleaseFeed.parse("{}").isEmpty())
    }

    @Test
    fun digestCheck() {
        assertTrue(DigestCheck.matches("sha256:ABCDEF", "abcdef"))
        assertFalse(DigestCheck.matches("sha256:abcdef", "000000"))
        assertTrue(DigestCheck.matches(null, "abc"))
        assertTrue(DigestCheck.matches("md5:zz", "abc"))
    }

    @Test
    fun fingerprintFormatting() {
        assertEquals("9B:0F:AE", Fingerprints.pretty("9b0fae"))
        assertEquals("9b0fae", Fingerprints.normalize("9B:0F:AE"))
        assertEquals(64, Fingerprints.sha256Hex(byteArrayOf(1, 2, 3)).length)
    }

    private val mine = setOf("9B:0F:AE:7A")

    private fun verdict(
        pkg: String? = "my.fenix.callguard",
        code: Long? = 6L,
        certs: Set<String> = mine,
        installed: Set<String> = mine,
        installedCode: Long = 5L,
    ) = ApkVerifier.verify(UpdateSource.PACKAGE_NAME, installedCode, installed, pkg, code, certs)

    @Test
    fun apkVerifierAcceptsOnlySameAppNewerAndSameCertificate() {
        assertEquals(ApkVerdict.OK, verdict())
        assertEquals(ApkVerdict.OK, verdict(certs = setOf("9b0fae7a")))
        assertEquals(ApkVerdict.UNREADABLE, verdict(pkg = null))
        assertEquals(ApkVerdict.UNREADABLE, verdict(code = null))
        assertEquals(ApkVerdict.WRONG_PACKAGE, verdict(pkg = "com.other.app"))
        assertEquals(ApkVerdict.NOT_NEWER, verdict(code = 5L))
        assertEquals(ApkVerdict.NOT_NEWER, verdict(code = 4L))
        assertEquals(ApkVerdict.CERT_MISMATCH, verdict(certs = setOf("24:68:5E:2B")))
        assertEquals(ApkVerdict.CERT_MISMATCH, verdict(certs = emptySet()))
        assertEquals(ApkVerdict.CERT_MISMATCH, verdict(installed = emptySet()))
        assertEquals(ApkVerdict.CERT_MISMATCH, verdict(certs = mine + "24:68:5E:2B"))
    }
}
