package com.callguard.domain

data class PenipuPhoneReport(
    val phone: String?,
    val spam: Boolean,
    val fraud: Boolean,
    val score: Int?,
    val level: String?,
    val policeReportCount: Int = 0,
)

data class AutoBlock(
    val number: String,
    val category: String,
    val note: String,
)

object PenipuPolicy {
    const val DEFAULT_THRESHOLD = 40
    const val TIMEOUT_MS = 2_500L

    fun autoBlock(report: PenipuPhoneReport, normalizedNumber: String, threshold: Int): AutoBlock? {
        val highRisk = report.score != null && report.score >= threshold
        val policeReport = report.policeReportCount > 0
        if (!report.fraud && !report.spam && !highRisk && !policeReport) return null
        val category = if (report.fraud || highRisk || policeReport) "scam" else "spam"
        val note = buildString {
            append(if (report.score != null) "PenipuMY score=${report.score}" else "PenipuMY")
            if (policeReport) append(" police_report_count=${report.policeReportCount}")
        }
        return AutoBlock(normalizedNumber, category, note)
    }
}

object PenipuJson {
    fun parse(body: String): PenipuPhoneReport? {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("<")) return null
        val json = JsonMini.parseObject(trimmed) ?: return null
        val hasSignal = "phone" in json || "risk" in json || "spam" in json || "fraud" in json ||
            "police_report_count" in json
        if ("error" in json && !hasSignal) return null
        val risk = JsonMini.obj(json, "risk")
        val score = risk?.let { JsonMini.int(it, "score") } ?: JsonMini.int(json, "score")
        val level = risk?.let { JsonMini.str(it, "level") }
        return PenipuPhoneReport(
            phone = JsonMini.str(json, "phone"),
            spam = JsonMini.bool(json, "spam"),
            fraud = JsonMini.bool(json, "fraud"),
            score = score,
            level = level,
            policeReportCount = JsonMini.int(json, "police_report_count") ?: 0,
        )
    }
}

data class HttpRequest(
    val url: String,
    val headers: Map<String, String>,
    val method: String = "GET",
    val body: String? = null,
)

data class HttpResponse(
    val status: Int,
    val body: String?,
)

fun interface HttpTransport {
    fun execute(request: HttpRequest, timeoutMs: Long): HttpResponse
}

object PenipuRequests {
    fun lookup(number: String, apiKey: String): HttpRequest {
        val encoded = java.net.URLEncoder.encode(number, Charsets.UTF_8.name())
        return HttpRequest(
            url = "https://api.penipu.my/v1/phone?q=$encoded",
            headers = linkedMapOf(
                "X-API-Key" to apiKey,
                "Accept" to "application/json",
                "User-Agent" to "CallGuard/0.4.1",
            ),
        )
    }
}

class PenipuClient(
    private val http: HttpTransport,
    private val timeoutMs: Long = PenipuPolicy.TIMEOUT_MS,
) {
    fun lookup(number: String, apiKey: String): PenipuPhoneReport? {
        if (apiKey.isBlank()) return null
        val response = try {
            http.execute(PenipuRequests.lookup(number, apiKey), timeoutMs)
        } catch (_: Exception) {
            return null
        }
        if (response.status != 200 || response.body.isNullOrBlank()) return null
        return PenipuJson.parse(response.body)
    }
}
