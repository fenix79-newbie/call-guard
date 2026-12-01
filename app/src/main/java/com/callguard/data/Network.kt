package com.callguard.data

import com.callguard.domain.GithubConfig
import com.callguard.domain.GithubContentsApi
import com.callguard.domain.GithubException
import com.callguard.domain.GithubFile
import com.callguard.domain.HttpRequest
import com.callguard.domain.HttpResponse
import com.callguard.domain.HttpTransport
import com.callguard.domain.JsonMini
import com.callguard.domain.PenipuClient
import com.callguard.domain.PenipuGateway
import com.callguard.domain.PenipuPhoneReport
import com.callguard.domain.PenipuPolicy
import com.callguard.domain.RuleParser
import com.callguard.domain.SubscriptionLimits
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

class OkHttpTransport(private val client: OkHttpClient) : HttpTransport {
    override fun execute(request: HttpRequest, timeoutMs: Long): HttpResponse {
        val scoped = client.newBuilder()
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (name, value) -> builder.header(name, value) }
        if (request.method == "POST" || request.method == "PUT") {
            val type = "application/json; charset=utf-8".toMediaType()
            builder.method(request.method, (request.body ?: "").toRequestBody(type))
        }
        scoped.newCall(builder.build()).execute().use { response ->
            return HttpResponse(response.code, response.body?.string())
        }
    }
}

class CachingPenipuGateway(
    private val cache: PenipuCacheStore,
    private val client: PenipuClient,
    private val apiKey: () -> String?,
    private val ttlMillis: () -> Long,
    private val now: () -> Long = { System.currentTimeMillis() },
) : PenipuGateway {
    override fun lookup(number: String): PenipuPhoneReport? {
        val moment = now()
        cache.get(number, moment, ttlMillis())?.let { return it }
        val key = apiKey()?.trim().orEmpty()
        if (key.isEmpty()) return null
        val report = client.lookup(number, key) ?: return null
        cache.put(number, report, moment)
        return report
    }
}

class OkHttpGithubApi(private val client: OkHttpClient) : GithubContentsApi {
    override fun get(config: GithubConfig): GithubFile {
        val request = Request.Builder()
            .url(contentsUrl(config, withRef = true))
            .headers(config.token)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return GithubFile(text = null, sha = null)
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw GithubException(mapStatus(response.code))
            val json = JsonMini.parseObject(body) ?: throw GithubException("parse")
            if (JsonMini.str(json, "type") == "dir") throw GithubException("not_file")
            val sha = JsonMini.str(json, "sha") ?: throw GithubException("parse")
            val encoded = JsonMini.str(json, "content").orEmpty()
            val text = if (encoded.isEmpty()) {
                ""
            } else {
                String(Base64.getMimeDecoder().decode(encoded), Charsets.UTF_8)
            }
            return GithubFile(text, sha)
        }
    }

    override fun put(config: GithubConfig, csv: String, sha: String?, message: String) {
        val payload = linkedMapOf<String, Any?>(
            "message" to message,
            "content" to Base64.getEncoder().encodeToString(csv.toByteArray(Charsets.UTF_8)),
            "branch" to config.branch,
        )
        if (!sha.isNullOrBlank()) payload["sha"] = sha
        val body = JsonMini.encode(payload).toRequestBody(JSON)
        val request = Request.Builder()
            .url(contentsUrl(config, withRef = false))
            .headers(config.token)
            .put(body)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw GithubException(mapStatus(response.code))
        }
    }

    private fun Request.Builder.headers(token: String): Request.Builder {
        header("Authorization", "Bearer $token")
        header("Accept", "application/vnd.github+json")
        header("X-GitHub-Api-Version", "2022-11-28")
        header("User-Agent", "CallGuard")
        return this
    }

    private fun contentsUrl(config: GithubConfig, withRef: Boolean): String {
        val path = config.path.split("/").joinToString("/") { segment ->
            URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")
        }
        val base = "https://api.github.com/repos/${config.owner}/${config.repo}/contents/$path"
        if (!withRef) return base
        val ref = URLEncoder.encode(config.branch, Charsets.UTF_8.name())
        return "$base?ref=$ref"
    }

    private fun mapStatus(code: Int): String = when (code) {
        401, 403 -> "auth"
        404 -> "not_found"
        409 -> "conflict"
        else -> "http_$code"
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}

class SubscriptionSync(
    private val http: HttpTransport,
    private val store: RemoteRuleStore,
) {
    fun refresh(onlyUrl: String? = null): Pair<Int, Int> {
        val subs = store.subscriptions()
        val refreshAll = onlyUrl == null || !store.hasPerSourceRules()
        var errors = 0
        for (subscription in subs) {
            if (!subscription.enabled) continue
            if (!refreshAll && subscription.url != onlyUrl) continue
            try {
                val response = http.execute(
                    HttpRequest(
                        url = subscription.url,
                        headers = mapOf("User-Agent" to "CallGuard/0.4.1", "Accept" to "text/plain"),
                    ),
                    TIMEOUT_MS,
                )
                if (response.status != 200 || response.body == null) {
                    errors++
                    continue
                }
                val parsed = RuleParser.parse(response.body, sourceNote = "subscribed")
                val totalParsed = parsed.entries.size
                val numbers = LinkedHashSet<String>(minOf(totalParsed, SubscriptionLimits.MAX_NUMBERS))
                for (entry in parsed.entries) {
                    if (numbers.size >= SubscriptionLimits.MAX_NUMBERS) break
                    numbers.add(entry.number)
                }
                store.saveSource(
                    url = subscription.url,
                    numbers = numbers,
                    prefixes = parsed.prefixes,
                    regexes = parsed.regexes,
                    updatedAt = System.currentTimeMillis(),
                    totalParsed = totalParsed,
                )
            } catch (_: Exception) {
                errors++
            }
        }
        return store.compiled().remoteNumbers.size to errors
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}

fun buildHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

fun buildPenipuClient(transport: HttpTransport): PenipuClient = PenipuClient(
    http = transport,
    timeoutMs = PenipuPolicy.TIMEOUT_MS,
)
