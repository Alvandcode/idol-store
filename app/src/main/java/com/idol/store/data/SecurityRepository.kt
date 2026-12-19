package com.idol.store.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** گزارش کامل امنیتی منتشرشده در ریپوی کاتالوگ (Idol Security Scanner schema v3). */
@Serializable
data class SecurityReport(
    val schemaVersion: Int = 0,
    val results: List<SecurityResult> = emptyList(),
)

/** نتیجه اسکن یک اپ — فیلدهای legacy و فیلدهای trust/coverage در schema v3. */
@Serializable
data class SecurityResult(
    val id: String,
    /** مستعار سازگار: no_detection / warning / dangerous / incomplete / not_scanned / scan_error */
    val status: String,
    @SerialName("release_version") val releaseVersion: String? = null,
    val release: SecurityReleaseRef? = null,
    @SerialName("overall_status") val overallStatus: String? = null,
    @SerialName("trust_percent") val trustPercent: Int? = null,
    @SerialName("assessment_coverage_percent") val assessmentCoveragePercent: Int? = null,
    @SerialName("trust_model") val trustModel: String? = null,
    @SerialName("trust_findings") val trustFindings: List<SecurityFinding> = emptyList(),
    @SerialName("coverage_gaps") val coverageGaps: List<String> = emptyList(),
    @SerialName("risk_level") val riskLevel: String? = null,
    @SerialName("scan_timestamp") val scanTimestamp: String? = null,
    @SerialName("source_scan") val sourceScan: SecuritySourceScan? = null,
    @SerialName("scanned_assets") val scannedAssets: List<SecurityAsset> = emptyList(),
    val assets: List<SecurityAsset> = emptyList(),
    @SerialName("scan_errors") val scanErrors: List<kotlinx.serialization.json.JsonElement> = emptyList(),
)

/** یافته وزن‌دار مدل اعتماد در schema v3. */
@Serializable
data class SecurityFinding(
    val engine: String? = null,
    val severity: String? = null,
    val penalty: Int? = null,
    val description: String? = null,
    val location: String? = null,
)

/** وضعیت هر موتور اسکن در گزارش */
@Serializable
data class SecuritySourceScan(
    val clamav: SecurityEngineStatus? = null,
    val yara: SecurityEngineStatus? = null,
    val dependency: SecurityEngineStatus? = null,
    val semgrep: SecurityEngineStatus? = null,
    val gitleaks: SecurityEngineStatus? = null,
)

@Serializable
data class SecurityEngineStatus(
    val status: String? = null,
)

/** جزئیات یک موتور برای نمایش: (برچسب منبع، وضعیت خام) */
fun SecurityResult.engineRows(): List<Pair<String, String>> {
    val rows = mutableListOf<Pair<String, String>>()
    sourceScan?.let { s ->
        s.clamav?.status?.let { rows.add("clamav" to it) }
        s.yara?.status?.let { rows.add("yara" to it) }
        s.dependency?.status?.let { rows.add("dependency" to it) }
        s.semgrep?.status?.let { rows.add("semgrep" to it) }
        s.gitleaks?.status?.let { rows.add("gitleaks" to it) }
    }
    val assets = scannedAssets.ifEmpty { assets }
    if (assets.isNotEmpty()) {
        val states = assets.mapNotNull { it.status?.lowercase() }
        val assetState = when {
            states.any { it == "malware_detected" } -> "detection"
            states.any { it == "suspicious_content" } -> "suspicious_content"
            states.any {
                it in setOf("scan_error", "download_or_scan_error", "not_scanned_size_limit")
            } -> "scan_error"
            states.isNotEmpty() && states.all { it == "no_detection" } -> "no_detection"
            else -> "scan_error"
        }
        rows.add("assets" to assetState)
    }
    return rows
}

@Serializable
data class SecurityReleaseRef(
    val tag: String? = null,
)

@Serializable
data class SecurityApkSigner(
    @SerialName("certificate_sha256") val certificateSha256: String? = null,
)

@Serializable
data class SecurityBinary(
    @SerialName("apk_signature") val apkSignature: String? = null,
    @SerialName("apk_signers") val apkSigners: List<SecurityApkSigner> = emptyList(),
)

@Serializable
data class SecurityAsset(
    val name: String,
    val sha256: String? = null,
    val status: String? = null,
    @SerialName("integrity_verified") val integrityVerified: Boolean? = null,
    @SerialName("release_digest_status") val releaseDigestStatus: String? = null,
    val binary: SecurityBinary? = null,
)

/** وضعیت نهایی گیت امنیتی برای نمایش در UI */
enum class SecurityGateStatus { LOADING, ASSESSED, WARNING, INCOMPLETE, NOT_SCANNED, DANGEROUS }

/** نسخه بررسی‌شده در گزارش — یا از فیلد v1 یا v2 */
val SecurityResult.scannedTag: String?
    get() = release?.tag ?: releaseVersion

/** وضعیت گزارش؛ این مقدار نتیجه ارزیابی است، نه مجوز یا منع نصب. */
fun SecurityResult.gateStatusFor(tag: String?, assetName: String? = null): SecurityGateStatus {
    // گزارش بدون تگ نسخه یا مربوط به نسخه دیگر، برای این APK معتبر نیست.
    if (scannedTag.isNullOrBlank() || tag.isNullOrBlank() || scannedTag != tag) {
        return SecurityGateStatus.NOT_SCANNED
    }
    var assetWarning = false
    if (!assetName.isNullOrBlank()) {
        val asset = (scannedAssets.ifEmpty { assets }).firstOrNull {
            it.name.equals(assetName, ignoreCase = true)
        } ?: return SecurityGateStatus.NOT_SCANNED
        when (asset.status?.lowercase()) {
            "malware_detected" -> return SecurityGateStatus.DANGEROUS
            "suspicious_content" -> assetWarning = true
            "no_detection" -> Unit
            else -> return SecurityGateStatus.INCOMPLETE
        }
    }

    // در schema v3 وضعیت فرایند بر alias قدیمی اولویت دارد.
    return when (overallStatus?.uppercase()) {
        "INCOMPLETE" -> SecurityGateStatus.INCOMPLETE
        "NOT_SCANNED" -> SecurityGateStatus.NOT_SCANNED
        "SCAN_ERROR" -> SecurityGateStatus.INCOMPLETE
        "ASSESSED" -> when {
            assetWarning || trustFindings.isNotEmpty() || status == "warning" -> SecurityGateStatus.WARNING
            else -> SecurityGateStatus.ASSESSED
        }
        else -> when (status.lowercase()) {
            "dangerous" -> SecurityGateStatus.DANGEROUS
            "warning" -> SecurityGateStatus.WARNING
            "incomplete", "scan_error" -> SecurityGateStatus.INCOMPLETE
            "no_detection" -> if (assetWarning) SecurityGateStatus.WARNING else SecurityGateStatus.ASSESSED
            "not_scanned" -> SecurityGateStatus.NOT_SCANNED
            else -> SecurityGateStatus.NOT_SCANNED
        }
    }
}

/**
 * خواندن گزارش عمومی اسکن از ریپوی کاتالوگ.
 * نبود یا در دسترس نبودن گزارش هرگز «سالم» تلقی نمی‌شود.
 */
object SecurityRepository {
    private const val REPORT_URL =
        "https://raw.githubusercontent.com/Alvandcode/idol-store-catalog/main/security-results.json"

    private val client = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun load(): List<SecurityResult> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(REPORT_URL)
            .header("Cache-Control", "no-cache")
            .build()
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return@withContext emptyList()
                val report = json.decodeFromString<SecurityReport>(body)
                // اپ فقط گزارش جدید schema v3 را می‌پذیرد؛ گزارش قدیمی بدون امتیاز اعتماد/پوشش کافی نیست.
                if (report.schemaVersion < 3) return@withContext emptyList()
                report.results
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
