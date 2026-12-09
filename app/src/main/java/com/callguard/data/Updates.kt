package com.callguard.data

import com.callguard.domain.CommunityReport
import com.callguard.domain.ReleaseFeed
import com.callguard.domain.ReleaseInfo
import com.callguard.domain.UpdateSource
import com.callguard.domain.UpdateUrls
import com.callguard.domain.HttpRequest
import com.callguard.domain.HttpTransport
import com.callguard.domain.JsonMini
import com.callguard.domain.RuleUrls
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

class ReleaseClient(private val client: OkHttpClient) {
    /** Anonymous read of this repository's public releases. No token is ever sent. */
    fun list(): List<ReleaseInfo> {
        val request = Request.Builder()
            .url("https://api.github.com/repos/${UpdateSource.OWNER}/${UpdateSource.REPO}/releases?per_page=15")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "CallGuard")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("http ${response.code}")
            return ReleaseFeed.parse(response.body?.string().orEmpty())
        }
    }

    /**
     * Downloads an APK to [dest] and returns its SHA-256. Every hop must be https on a GitHub host,
     * and the file may not exceed [UpdateSource.MAX_APK_BYTES]. No credentials are attached.
     */
    fun download(url: String, dest: File): String {
        val bare = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
        var current = url
        repeat(6) {
            if (!UpdateUrls.isTrusted(current)) error("untrusted")
            val request = Request.Builder().url(current).header("User-Agent", "CallGuard").get().build()
            bare.newCall(request).execute().use { response ->
                if (response.code in 300..399) {
                    val next = response.header("Location") ?: error("redirect")
                    current = response.request.url.resolve(next)?.toString() ?: error("redirect")
                    return@use
                }
                if (!response.isSuccessful) error("http ${response.code}")
                val body = response.body ?: error("empty")
                if (body.contentLength() > UpdateSource.MAX_APK_BYTES) error("too_large")
                dest.parentFile?.mkdirs()
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                body.byteStream().use { input ->
                    dest.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > UpdateSource.MAX_APK_BYTES) error("too_large")
                            digest.update(buffer, 0, read)
                            out.write(buffer, 0, read)
                        }
                    }
                }
                return digest.digest().joinToString("") { "%02x".format(it) }
            }
        }
        error("redirect")
    }
}

class CommunityClient(private val transport: HttpTransport) {
    fun post(baseUrl: String, reports: List<CommunityReport>): Int {
        if (reports.isEmpty()) return 0
        val root = baseUrl.trim().trimEnd('/')
        if (!RuleUrls.isAllowed(root)) error("url")
        val payload = mapOf(
            "reports" to reports.map { report ->
                mapOf(
                    "number" to report.number,
                    "reason" to report.reason,
                    "client_hash" to report.clientHash,
                    "payload_hash" to report.payloadHash,
                    "date" to report.date,
                )
            },
        )
        val response = transport.execute(
            HttpRequest(
                url = "$root/report",
                headers = mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                    "User-Agent" to "CallGuard",
                ),
                method = "POST",
                body = JsonMini.encode(payload),
            ),
            20_000,
        )
        if (response.status !in 200..299) error("http ${response.status}")
        return reports.size
    }
}
