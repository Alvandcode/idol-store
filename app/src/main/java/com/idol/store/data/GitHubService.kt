package com.idol.store.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import android.util.Base64 as AndroidBase64

/**
 * سرویس GitHub API:
 * - گرفتن ریلیزهای پایدار یک ریپو
 * - انتخاب APK یونیورسال از بین asset ها
 * - ستاره‌دادن / ستاره‌برداشتن
 */
class GitHubService(private val tokenProvider: suspend () -> String?) {

    private val client = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun get(url: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
        tokenProvider()?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
        client.newCall(builder.build()).execute().use { resp ->
            Pair(resp.code, resp.body?.string().orEmpty())
        }
    }

    private suspend fun mutation(method: String, url: String): Int = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url)
            .header("Accept", "application/vnd.github+json")
        tokenProvider()?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
        // PUT بدون RequestBody در OkHttp استثنا می‌اندازد → ستاره‌دادن هرگز ثبت نمی‌شد
        if (method == "PUT") {
            builder.put(ByteArray(0).toRequestBody())
        } else {
            builder.delete()
        }
        client.newCall(builder.build()).execute().use { it.code }
    }

    /** ریلیزهای پایدار (بدون draft و prerelease) — جدیدترین اول */
    suspend fun stableReleases(repo: String): List<GhRelease> {
        val (code, body) = get("https://api.github.com/repos/$repo/releases?per_page=30")
        return when (code) {
            200 -> json.decodeFromString<List<GhRelease>>(body)
                .filter { !it.draft && !it.prerelease }

            404 -> throw GitHubApiException(404, repo)
            403, 429 -> throw GitHubApiException(403, repo)
            401 -> throw GitHubApiException(401)
            else -> throw GitHubApiException(code, repo)
        }
    }

    suspend fun isStarred(repo: String): Boolean =
        get("https://api.github.com/user/starred/$repo").first == 204

    /**
     * آیا کاربرِ صاحب توکن، دسترسی push به ریپوی کاتالوگ دارد؟
     * منبع حقیقت همین‌جاست: گیت‌هاب خودش تأیید می‌کند — اسم قابل جعل نیست.
     */
    suspend fun hasPushAccess(repo: String, login: String): Boolean {
        val (code, _) = get("https://api.github.com/repos/$repo/collaborators/$login?permission=push")
        return when (code) {
            204 -> true   // گیت‌هاب واقعاً تأیید کرد: دسترسی push دارد
            404 -> false  // نه همکار است و نه دعوت باز (پاسخ واقعی گیت‌هاب)
            else -> throw GitHubApiException(code, repo)  // 401/403/429/… → علت صریح
        }
    }

    /** اطلاعات کلی ریپو: توضیحات، وب‌سایت، آدرس — برای صفحه اختصاصی هر پروژه */
    suspend fun repoDetails(repo: String): com.idol.store.data.GhRepoInfo {
        val (code, body) = get("https://api.github.com/repos/$repo")
        if (code != 200) throw GitHubApiException(code, repo)
        return json.decodeFromString<com.idol.store.data.GhRepoInfo>(body)
    }

    /**
     * دعوت خودکار کاربر به همکاری (Write) روی ریپو — بخشی از فرایند اتوماتیک تایید ادمین.
     * 201 = دعوت ارسال شد، 204 = قبلاً دسترسی دارد، خطا = باید مالک دستی دعوت کند.
     */
    suspend fun inviteCollaborator(repo: String, login: String, token: String): Boolean {
        val payload = json.encodeToString(InvitePayload.serializer(), InvitePayload("push"))
        val (code, _) = fetch(
            "https://api.github.com/repos/$repo/collaborators/$login", token, method = "PUT", bodyJson = payload
        )
        return code == 201 || code == 204
    }

    /** true = ستاره شد، false = ستاره برداشته شد */
    suspend fun setStarred(repo: String, starred: Boolean): Boolean {
        val code = if (starred) mutation("PUT", "https://api.github.com/user/starred/$repo")
        else mutation("DELETE", "https://api.github.com/user/starred/$repo")
        return code == 204
    }

    suspend fun validateToken(token: String): GhUser {
        val (code, body) = get("https://api.github.com/user")
        if (code != 200) throw GitHubApiException(code)
        return json.decodeFromString<GhUser>(body)
    }

    companion object {

        // ---------- پنل مدیریت: خواندن و کامیت کاتالوگ ----------

        @Serializable
        data class GhContents(
            val sha: String? = null,
            val encoding: String? = null,
            val content: String? = null,
        )

        @Serializable
        data class CommitRequest(
            val message: String,
            val content: String,
            val sha: String? = null,
        )

        @Serializable
        private data class IssueRequest(val title: String, val body: String)

        @Serializable
        private data class InvitePayload(@SerialName("permission") val permission: String)

        /** ساخت issue برای درخواست ورود ادمین — مالک با اعلان ایمیلی گیت‌هاب خبردار می‌شود؛ شماره issue برمی‌گردد */
        suspend fun createIssue(repo: String, title: String, body: String, token: String): Pair<Boolean, Int> {
            val payload = json.encodeToString(
                IssueRequest.serializer(),
                IssueRequest(title, body),
            )
            val (code, respBody) = fetch(
                "https://api.github.com/repos/$repo/issues", token, method = "POST", bodyJson = payload
            )
            val number = try {
                val el = kotlinx.serialization.json.Json.parseToJsonElement(respBody).jsonObject
                (el["number"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
            } catch (_: Exception) { null }
            return Pair(code in 200..201, number ?: -1)
        }

        @Serializable
        private data class IssueUpdate(val state: String)

        /** بستن issue (مثلاً بعد از تایید ادمین) */
        suspend fun closeIssue(repo: String, number: Int, token: String): Boolean {
            val payload = json.encodeToString(
                IssueUpdate.serializer(),
                IssueUpdate("closed"),
            )
            val (code, _) = fetch(
                "https://api.github.com/repos/$repo/issues/$number", token, method = "PATCH", bodyJson = payload
            )
            return code == 200
        }

        /** درخواست‌های باز ادمین: (login، شماره issue) — از تیتر [admin-access] */
        suspend fun openAdminRequests(repo: String, token: String?): List<Pair<String, Int>> {
            val (code, body) = fetch(
                "https://api.github.com/repos/$repo/issues?state=open&per_page=30", token
            )
            if (code != 200) throw GitHubApiException(code)
            @Serializable
            data class Issue(val number: Int, val title: String)
            return try {
                json.decodeFromString<List<Issue>>(body)
                    .filter { it.title.startsWith("[admin-access]") }
                    .map { issue ->
                        val login = issue.title.removePrefix("[admin-access]").trim()
                            .substringBefore(" ").substringBefore(":")
                        Pair(login, issue.number)
                    }
                    .filter { it.first.isNotBlank() }
            } catch (_: Exception) {
                emptyList()
            }
        }

        @Serializable
        data class GhError(val message: String? = null)

        /** (sha، محتوای فعلی فایل) — برای ریپو/فایل ناموجود: (null، null) */
        suspend fun readCatalogFile(repo: String, path: String, token: String?): Pair<String?, String?> {
            val (code, body) = fetch(
                "https://api.github.com/repos/$repo/contents/$path", token
            )
            if (code == 404) return Pair(null, null)
            if (code != 200) throw GitHubApiException(code)
            val parsed = json.decodeFromString<GhContents>(body)
            val decoded = parsed.content
                ?.replace("\n", "")
                ?.let { String(AndroidBase64.decode(it, AndroidBase64.DEFAULT), Charsets.UTF_8) }
            return Pair(parsed.sha, decoded)
        }

        /** کامیت فایل کاتالوگ در ریپو؛ sha جدید را برمی‌گرداند */
        suspend fun commitCatalogFile(
            repo: String,
            path: String,
            message: String,
            content: String,
            token: String,
        ): String {
            val (sha, _) = readCatalogFile(repo, path, token)
            val payload = json.encodeToString(
                CommitRequest(message, AndroidBase64.encodeToString(content.toByteArray(Charsets.UTF_8), AndroidBase64.NO_WRAP), sha)
            )
            val (code, body) = fetch(
                "https://api.github.com/repos/$repo/contents/$path", token, method = "PUT", bodyJson = payload
            )
            if (code !in 200..201) {
                throw GitHubApiException(code)
            }
            return try { json.decodeFromString<GhContents>(body).sha.orEmpty() } catch (_: Exception) { "" }
        }

        private suspend fun fetch(
            url: String,
            token: String?,
            method: String = "GET",
            bodyJson: String? = null,
        ): Pair<Int, String> = withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(url)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
            token?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
            if (bodyJson != null) {
                builder.method(method, bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            } else if (method != "GET") {
                builder.method(method, null)
            }
            client.newCall(builder.build()).execute().use { resp ->
                Pair(resp.code, resp.body?.string().orEmpty())
            }
        }

        // ---------- ابزارها ----------

        /**
         * از ورودی کاربر (کاتالوگ) نام owner/repo را استخراج می‌کند.
         * قبول می‌کند: "owner/repo"، آدرس ریپو، صفحه ریلیز، /releases/latest، ...git
         */
        fun repoFromUrl(input: String): String? {
            val s = input.trim().trimEnd('/')
            val urlMatch = Regex("^https?://github\\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)").find(s)
            if (urlMatch != null) {
                return "${urlMatch.groupValues[1]}/${urlMatch.groupValues[2].removeSuffix(".git")}"
            }
            val shortMatch = Regex("^([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)$").matchEntire(s)
            if (shortMatch != null) return s
            return null
        }

        private val client = OkHttpClient()
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * انتخاب APK سازگار با ABI دستگاه.
         * ترتیب Build.SUPPORTED_ABIS رعایت می‌شود؛ APK یونیورسال/عمومی فقط fallback است.
         * اگر فقط APK معماری نامرتبط وجود داشته باشد، فایل اشتباه پیشنهاد نمی‌شود.
         */
        fun pickCompatibleApk(
            assets: List<GhAsset>,
            supportedAbis: Array<String> = android.os.Build.SUPPORTED_ABIS,
        ): GhAsset? {
            val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
            if (apks.isEmpty()) return null

            fun normalized(name: String) = name.lowercase().replace('_', '-')
            fun isSplit(name: String): Boolean {
                val n = normalized(name)
                return Regex("(^|[./-])(base|split|config|feature|master)([./-]|$)").containsMatchIn(n) ||
                    n == "base.apk" || n.startsWith("config.")
            }
            fun architecture(name: String): String? {
                val n = normalized(name)
                return when {
                    Regex("(^|[.-])(arm64-v8a|aarch64|arm64)([.-]|$)").containsMatchIn(n) -> "arm64-v8a"
                    Regex("(^|[.-])(armeabi-v7a|armv7|armv7a)([.-]|$)").containsMatchIn(n) -> "armeabi-v7a"
                    Regex("(^|[.-])armeabi([.-]|$)").containsMatchIn(n) -> "armeabi"
                    Regex("(^|[.-])(x86-64|x86_64|x64|amd64)([.-]|$)").containsMatchIn(n) -> "x86_64"
                    Regex("(^|[.-])x86([.-]|$)").containsMatchIn(n) -> "x86"
                    else -> null
                }
            }

            // Split APK باید به‌صورت یک مجموعه نصب شود؛ انتخاب base.apk به‌تنهایی
            // باعث خطای INSTALL_FAILED_MISSING_SPLIT می‌شود. تا وقتی نصب session چندفایلی
            // فعال نشده، چنین Releaseای را به‌عنوان APK مستقل معرفی نمی‌کنیم.
            val standalone = apks.filterNot { isSplit(it.name) }
            if (standalone.isEmpty()) return null

            val universal = standalone.filter {
                it.name.contains("universal", ignoreCase = true) ||
                    it.name.contains("fat", ignoreCase = true) ||
                    it.name.contains("all-abi", ignoreCase = true)
            }.maxByOrNull { it.size }
            if (universal != null) return universal

            val generic = standalone.filter { architecture(it.name) == null }
                .maxByOrNull { it.size }
            if (generic != null) return generic

            for (abi in supportedAbis) {
                val match = standalone.filter { architecture(it.name) == abi.lowercase() }
                    .maxByOrNull { it.size }
                if (match != null) return match
            }
            return null
        }

        /** سازگاری قبلی برای محل‌هایی که هنوز انتخاب عمومی لازم دارند. */
        fun pickUniversalApk(assets: List<GhAsset>): GhAsset? =
            pickCompatibleApk(assets, arrayOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86"))
    }
}
