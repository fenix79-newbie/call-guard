package com.callguard.data

import com.callguard.domain.CommunityReport
import com.callguard.domain.GithubRelease
import com.callguard.domain.HttpRequest
import com.callguard.domain.HttpTransport
import com.callguard.domain.JsonMini
import com.callguard.domain.ReleaseJson
import com.callguard.domain.RuleUrls
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URI

class ReleaseClient(private val client: OkHttpClient) {
    fun latest(owner: String, repo: String, token: String): GithubRelease? {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$owner/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "CallGuard")
            .apply {
                if (token.isNotBlank()) header("Authorization", "Bearer $token")
            }
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) return null
            return ReleaseJson.parse(body)
        }
    }

    /**
     * Downloads an APK. The GitHub token is attached only while the host is
     * api.github.com. Redirects to a signed asset host go out without it.
     */
    fun download(url: String, token: String, dest: File) {
        val bare = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
        var current = url
        repeat(5) {
            val host = runCatching { URI(current).host }.getOrNull().orEmpty()
            val builder = Request.Builder().url(current).header("User-Agent", "CallGuard")
            if (token.isNotBlank() && host.equals("api.github.com", ignoreCase = true)) {
                builder.header("Authorization", "Bearer $token")
                builder.header("Accept", "application/octet-stream")
            }
            bare.newCall(builder.build()).execute().use { response ->
                if (response.code in 300..399) {
                    val next = response.header("Location") ?: error("redirect")
                    current = response.request.url.resolve(next)?.toString() ?: error("redirect")
                    return@use
                }
                if (!response.isSuccessful) error("http ${response.code}")
                dest.parentFile?.mkdirs()
                dest.outputStream().use { out ->
                    response.body?.byteStream()?.copyTo(out) ?: error("empty")
                }
                return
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
