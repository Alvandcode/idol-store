package com.idol.store.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import com.idol.store.R
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal fun matchesSignerCertificates(expected: List<String>, actual: Set<String>): Boolean {
    if (expected.isEmpty()) return true
    val normalizedExpected = expected.map { it.trim().lowercase() }
    if (normalizedExpected.any { !it.matches(Regex("[0-9a-f]{64}")) }) return false
    if (normalizedExpected.toSet().size != normalizedExpected.size) return false
    val normalizedActual = actual.map { it.trim().lowercase() }.toSet()
    return normalizedActual.isNotEmpty() && normalizedActual == normalizedExpected.toSet()
}

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Downloading(val progress: Int) : DownloadState
    data class Ready(val file: File) : DownloadState
    data class Failed(val message: String) : DownloadState
}

/**
 * موتور دانلود APK:
 * - تلاش اول از browser_download_url (CDN رسمی GitHub)
 * - مسیر جایگزین از GitHub Release Asset API
 * - Resume با اعتبارسنجی Content-Range
 * - SHA-256 در صورت وجود و اعتبارسنجی واقعی بودن APK قبل از Ready
 *
 * توجه: API fallback یک مسیر دوم تحویل GitHub است، نه ادعای وجود CDN مستقل.
 * Mirrorهای ثالث فقط وقتی اضافه می‌شوند که URL معتبر و تحت کنترل در کاتالوگ ثبت شود.
 */
object ApkDownloader {

    private val client = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val scope = CoroutineScope(Dispatchers.IO)
    private val jobs = HashMap<String, Job>()

    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadState>> = _states

    fun start(
        context: Context,
        key: String,
        url: String,
        fileName: String,
        expectedSha256: String? = null,
        fallbackUrls: List<String> = emptyList(),
        expectedSignerCertSha256: List<String> = emptyList(),
    ) {
        synchronized(jobs) {
            if (jobs.containsKey(key)) return

            lateinit var job: Job
            job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val dir = context.getExternalFilesDir("apks") ?: File(context.filesDir, "apks")
                    if (!dir.exists() && !dir.mkdirs()) throw IOException("ساخت پوشه دانلود ممکن نشد")
                    val safeName = fileName.substringAfterLast('/').substringAfterLast('\\')
                    if (!safeName.endsWith(".apk", ignoreCase = true)) {
                        throw IOException("نام فایل APK معتبر نیست")
                    }
                    val file = File(dir, safeName)
                    val sources = (listOf(url) + fallbackUrls)
                        .map { it.trim() }
                        .filter { it.startsWith("https://", ignoreCase = true) }
                        .distinct()
                    if (sources.isEmpty()) throw IOException("هیچ منبع دانلود HTTPS معتبری وجود ندارد")

                    var lastError: Exception? = null
                    var completed = false
                    for ((sourceIndex, source) in sources.withIndex()) {
                        if (sourceIndex > 0) file.delete()
                        repeat(2) { attempt ->
                            if (completed) return@repeat
                            try {
                                downloadFromSource(context, source, file, expectedSha256, key, expectedSignerCertSha256)
                                validateApk(context, file, expectedSignerCertSha256)
                                completed = true
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                lastError = e
                                if (attempt == 1) file.delete()
                            }
                        }
                        if (completed) break
                    }
                    if (!completed) throw IOException(
                        lastError?.message?.takeIf { it.isNotBlank() }
                            ?: context.getString(R.string.err_unknown)
                    )

                    InstalledPkgMap.save(context, key.substringBefore('|'), file)
                    _states.update { it + (key to DownloadState.Ready(file)) }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    _states.update {
                        it + (key to DownloadState.Failed(
                            e.message?.takeIf { m -> m.isNotBlank() }
                                ?: context.getString(R.string.err_unknown)
                        ))
                    }
                } finally {
                    synchronized(jobs) {
                        if (jobs[key] === job) jobs.remove(key)
                    }
                }
            }
            jobs[key] = job
            job.start()
        }
    }

    private fun downloadFromSource(
        context: Context,
        url: String,
        file: File,
        expectedSha256: String?,
        key: String,
        expectedSignerCertSha256: List<String>,
    ) {
        val resumeFrom = if (file.exists()) file.length() else 0L
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/octet-stream")
            .header("User-Agent", "IdolStore-Android")
        if (resumeFrom > 0L) requestBuilder.header("Range", "bytes=$resumeFrom-")

        client.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 416) {
                verifySha256(file, expectedSha256)
                validateApk(context, file, expectedSignerCertSha256)
                return
            }
            if (response.code != 200 && response.code != 206) {
                throw IOException("HTTP " + response.code + " از منبع دانلود")
            }

            val append = response.code == 206
            if (append) {
                val range = response.header("Content-Range")
                    ?: throw IOException("سرور پاسخ Resume معتبر نداد")
                val match = Regex("^bytes (\\d+)-(\\d+)/(\\d+|\\*)$", RegexOption.IGNORE_CASE).matchEntire(range)
                    ?: throw IOException("Content-Range نامعتبر است")
                val actualStart = match.groupValues[1].toLongOrNull()
                    ?: throw IOException("محدوده دانلود نامعتبر است")
                if (actualStart != resumeFrom) throw IOException("محدوده Resume با فایل ناقص هم‌خوانی ندارد")
            } else {
                file.delete()
            }

            val body = response.body ?: throw IOException(context.getString(R.string.err_empty_response))
            val expectedLength = body.contentLength()
            val total = if (expectedLength >= 0L) expectedLength + resumeFrom else -1L
            var done = if (append) resumeFrom else 0L
            body.byteStream().use { input ->
                FileOutputStream(file, append).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    var lastProgress = -1
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0L) {
                            val progress = ((done * 100L) / total).toInt().coerceIn(0, 100)
                            if (progress != lastProgress) {
                                lastProgress = progress
                                _states.update { it + (key to DownloadState.Downloading(progress)) }
                            }
                        }
                    }
                    output.fd.sync()
                }
            }
            if (total > 0L && done != total) {
                throw IOException(context.getString(R.string.err_incomplete, done, total))
            }
        }
        verifySha256(file, expectedSha256)
    }

    private fun validateApk(
        context: Context,
        file: File,
        expectedSignerCertSha256: List<String> = emptyList(),
    ) {
        if (!file.isFile || file.length() < 22L) {
            file.delete()
            throw IOException("فایل دریافتی APK معتبر یا کامل نیست")
        }
        val info = try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        } catch (_: Exception) {
            null
        }
        if (info?.packageName.isNullOrBlank()) {
            file.delete()
            throw IOException("AndroidManifest معتبر در APK پیدا نشد")
        }
        if (expectedSignerCertSha256.isNotEmpty()) {
            val actualSigners = signerCertificateSha256(context, file)
            if (!matchesSignerCertificates(expectedSignerCertSha256, actualSigners)) {
                file.delete()
                throw IOException("گواهی امضای APK با گزارش اسکن همان نسخه مطابقت ندارد")
            }
        }
    }

    private fun signerCertificateSha256(context: Context, file: File): Set<String> {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: return emptySet()
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.toList().orEmpty()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.toList().orEmpty()
        }
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun verifySha256(file: File, expectedSha256: String?) {
        val expected = expectedSha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return
        if (!expected.matches(Regex("[0-9a-f]{64}"))) {
            file.delete()
            throw IOException("Invalid expected SHA-256 digest")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected) {
            file.delete()
            throw IOException("APK SHA-256 does not match the scanned release asset")
        }
    }

    fun cancel(key: String) {
        val job = synchronized(jobs) { jobs.remove(key) }
        job?.cancel()
        _states.update { it - key }
    }
}

/**
 * نگاشت appId → نام پکیج واقعی از APK دانلودشده.
 * این مقدار برای تشخیص نصب محلی است و جای packageName تأییدشده کاتالوگ را نمی‌گیرد.
 */
object InstalledPkgMap {

    private const val FILE = "pkg_map"

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun save(context: Context, appId: String, apkFile: File) {
        try {
            @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            val pkg = info?.packageName?.takeIf { it.isNotBlank() } ?: return
            prefs(context).edit().putString(appId, pkg).apply()
        } catch (_: Exception) {
        }
    }

    fun get(context: Context, appId: String): String? =
        try { prefs(context).getString(appId, null)?.takeIf { it.isNotBlank() } } catch (_: Exception) { null }
}
