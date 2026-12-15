package com.idol.store.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.idol.store.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** خطای GitHub API با کد قابل نگاشت به پیام محلی */
class GitHubApiException(
    val code: Int,
    val repo: String? = null,
) : IOException(code.toString())

/** خطاهای سطح استور برای پیام‌های محلی */
enum class StoreErrorKind { INVALID_REPO_URL, NO_STABLE_RELEASE, NO_UNIVERSAL_APK }

class StoreException(val kind: StoreErrorKind, val detail: String? = null) : Exception()

@Serializable
data class DeviceCodeResponse(
    @kotlinx.serialization.SerialName("device_code") val deviceCode: String,
    @kotlinx.serialization.SerialName("user_code") val userCode: String,
    @kotlinx.serialization.SerialName("verification_uri") val verificationUri: String,
    val interval: Int = 5,
)

@Serializable
data class AccessTokenResponse(
    @kotlinx.serialization.SerialName("access_token") val accessToken: String? = null,
    val error: String? = null,
    @kotlinx.serialization.SerialName("error_description") val errorDescription: String? = null,
)

data class DeviceFlowStart(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val interval: Int,
)

sealed interface ExchangeResult {
    data class Success(val token: String) : ExchangeResult
    data object Pending : ExchangeResult
    data object SlowDown : ExchangeResult
    data class Error(val message: String) : ExchangeResult
}

/**
 * مدیریت ورود با حساب گیت‌هاب:
 * 1) Device Flow (کد دستگاه) — نیاز به GITHUB_CLIENT_ID در build.gradle دارد
 * 2) توکن دسترسی شخصی (PAT)
 * توکن به‌صورت رمزنگاری‌شده ذخیره می‌شود.
 */
object AuthManager {

    private const val FILE = "idol_auth_secure_v2"
    private const val LEGACY_FILE = "idol_auth"
    private const val KEY = "gh_token"
    private const val KEY_LOGIN = "gh_login"
    private const val KEY_USER_EMAIL = "user_email"
    private const val KEY_LEGACY_MIGRATION_DONE = "legacy_credentials_migrated_v1"
    private const val KEY_GITHUB_ID = "github_user_id"
    private const val KEY_PENDING_TOKEN = "pending_github_token"
    private const val KEY_PENDING_LOGIN = "pending_github_login"
    private const val KEY_PENDING_ID = "pending_github_id"
    private const val ADMIN_SCOPE = "public_repo read:user"
    private const val USER_SCOPE = "read:user"

    private val client = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    // ---------- ذخیره توکن ----------

    /**
     * Secure token storage. Never downgrade to plaintext preferences.
     *
     * One-time migration: if an older app version stored credentials in the
     * plaintext preferences fallback, copy supported string values into the
     * encrypted store and clear the legacy file only after a successful commit.
     * If encryption is unavailable, fail closed rather than exposing tokens.
     */
    private fun prefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val secure = EncryptedSharedPreferences.create(
            context, FILE, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )

        if (!secure.getBoolean(KEY_LEGACY_MIGRATION_DONE, false)) {
            // The previous release used this same legacy filename for both
            // EncryptedSharedPreferences and a plaintext fallback. First try to
            // open it with the original encryption scheme; only if that yields no
            // readable known keys, inspect it as ordinary SharedPreferences.
            val knownKeys = listOf(KEY, KEY_LOGIN, KEY_USER_EMAIL)
            val legacyEncrypted = try {
                EncryptedSharedPreferences.create(
                    context, LEGACY_FILE, masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            } catch (_: Exception) {
                null
            }
            val encryptedValues = legacyEncrypted?.let { oldSecure ->
                knownKeys.mapNotNull { key ->
                    try {
                        oldSecure.getString(key, null)?.let { key to it }
                    } catch (_: Exception) {
                        null
                    }
                }
            }.orEmpty()
    
            // Also inspect the raw view: the old fallback could have written
            // plaintext keys into the same file after an earlier encrypted session.
            val legacyPlain = context.getSharedPreferences(LEGACY_FILE, Context.MODE_PRIVATE)
            val plaintextValues = knownKeys.mapNotNull { key ->
                (legacyPlain.all[key] as? String)?.let { key to it }
            }
            // Prefer correctly decrypted values if both representations exist.
            val valuesToMigrate = (encryptedValues + plaintextValues).distinctBy { it.first }
    
            if (valuesToMigrate.isNotEmpty()) {
                val editor = secure.edit()
                for ((key, value) in valuesToMigrate) {
                    if (!secure.contains(key)) editor.putString(key, value)
                }
                editor.putBoolean(KEY_LEGACY_MIGRATION_DONE, true)
                check(editor.commit()) { "Secure credential migration failed" }
    
                // Remove only keys that were actually read and copied, and only
                // after the encrypted destination has committed successfully.
                if (encryptedValues.isNotEmpty()) {
                    val cleanup = legacyEncrypted!!.edit()
                    encryptedValues.forEach { (key, _) -> cleanup.remove(key) }
                    cleanup.commit()
                }
                if (plaintextValues.isNotEmpty()) {
                    val cleanup = legacyPlain.edit()
                    plaintextValues.forEach { (key, _) -> cleanup.remove(key) }
                    cleanup.commit()
                }
            } else {
                check(secure.edit().putBoolean(KEY_LEGACY_MIGRATION_DONE, true).commit()) {
                    "Secure credential migration marker failed"
                }
            }
            }
        return secure
    }

    fun hasToken(context: Context): Boolean = !token(context).isNullOrBlank()

    fun token(context: Context): String? = prefs(context).getString(KEY, null)

    /** نام کاربری گیت‌هاب صاحب توکن (برای تشخیص ادمین) */
    fun login(context: Context): String? = prefs(context).getString(KEY_LOGIN, null)

    fun saveSession(context: Context, token: String, login: String?, githubId: Long? = null) {
        val editor = prefs(context).edit()
            .putString(KEY, token)
            .putString(KEY_LOGIN, login)
            .remove(KEY_USER_EMAIL)
        if (githubId != null && githubId > 0) editor.putLong(KEY_GITHUB_ID, githubId)
        else editor.remove(KEY_GITHUB_ID)
        editor.apply()
    }

    /** Pending user credentials are encrypted too, but do not create an active session. */
    fun savePendingUserSession(context: Context, token: String, login: String, githubId: Long) {
        require(githubId > 0)
        prefs(context).edit()
            .putString(KEY_PENDING_TOKEN, token)
            .putString(KEY_PENDING_LOGIN, login)
            .putLong(KEY_PENDING_ID, githubId)
            .apply()
    }

    fun pendingUserLogin(context: Context): String? =
        prefs(context).getString(KEY_PENDING_LOGIN, null)

    fun pendingGithubId(context: Context): Long? =
        prefs(context).getLong(KEY_PENDING_ID, 0L).takeIf { it > 0 }

    fun promotePendingUserSession(context: Context): Boolean {
        val secure = prefs(context)
        val token = secure.getString(KEY_PENDING_TOKEN, null) ?: return false
        val login = secure.getString(KEY_PENDING_LOGIN, null) ?: return false
        val id = secure.getLong(KEY_PENDING_ID, 0L).takeIf { it > 0 } ?: return false
        saveSession(context, token, login, id)
        clearPendingUserSession(context)
        return true
    }

    fun clearPendingUserSession(context: Context) {
        prefs(context).edit()
            .remove(KEY_PENDING_TOKEN)
            .remove(KEY_PENDING_LOGIN)
            .remove(KEY_PENDING_ID)
            .apply()
    }

    fun githubId(context: Context): Long? =
        prefs(context).getLong(KEY_GITHUB_ID, 0L).takeIf { it > 0 }

    fun saveToken(context: Context, token: String) {
        prefs(context).edit().putString(KEY, token).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit()
            .remove(KEY).remove(KEY_LOGIN).remove(KEY_USER_EMAIL).remove(KEY_GITHUB_ID)
            .remove(KEY_PENDING_TOKEN).remove(KEY_PENDING_LOGIN).remove(KEY_PENDING_ID)
            .apply()
    }

    // ---------- نشست کاربر عادی (ایمیل + توکن دستگاه‌محور) ----------

    fun saveUserSession(context: Context, email: String) {
        prefs(context).edit().putString(KEY_USER_EMAIL, email).apply()
    }

    /** ایمیل کاربر عادی (اگر با توکن وارد شده باشد) */
    fun userEmail(context: Context): String? = prefs(context).getString(KEY_USER_EMAIL, null)

    /** آیا کاربر با هر روشی (گیت‌هاب یا کاربر عادی) وارد شده؟ */
    fun hasSession(context: Context): Boolean = hasToken(context) || !userEmail(context).isNullOrBlank()

    // ---------- Device Flow ----------

    suspend fun startDeviceFlow(forAdmin: Boolean = true): DeviceFlowStart = withContext(Dispatchers.IO) {
        val clientId = BuildConfig.GITHUB_CLIENT_ID
        if (clientId.isBlank()) {
            throw ClientIdMissingException()
        }
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("scope", if (forAdmin) ADMIN_SCOPE else USER_SCOPE)
            .build()
        val request = Request.Builder()
            .url("https://github.com/login/device/code")
            .header("Accept", "application/json")
            .post(form)
            .build()
        client.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw GitHubApiException(resp.code)
            val parsed = json.decodeFromString<DeviceCodeResponse>(body)
            DeviceFlowStart(parsed.deviceCode, parsed.userCode, parsed.verificationUri, parsed.interval)
        }
    }

    suspend fun exchangeDeviceCode(clientId: String, deviceCode: String): ExchangeResult =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("client_id", clientId)
                .add("device_code", deviceCode)
                .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                .build()
            val request = Request.Builder()
                .url("https://github.com/login/oauth/access_token")
                .header("Accept", "application/json")
                .post(form)
                .build()
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val parsed = try { json.decodeFromString<AccessTokenResponse>(body) } catch (_: Exception) { null }
                when {
                    parsed?.accessToken != null -> ExchangeResult.Success(parsed.accessToken)
                    parsed?.error == "authorization_pending" -> ExchangeResult.Pending
                    parsed?.error == "slow_down" -> ExchangeResult.SlowDown
                    parsed?.errorDescription != null -> ExchangeResult.Error(parsed.errorDescription)
                    else -> ExchangeResult.Error("")
                }
            }
        }

    suspend fun validateToken(token: String): GhUser {
        val (code, body) = withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("https://api.github.com/user")
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer $token")
                .build()
            client.newCall(request).execute().use { Pair(it.code, it.body?.string().orEmpty()) }
        }
        if (code != 200) throw GitHubApiException(code)
        return json.decodeFromString<GhUser>(body)
    }
}

/** Client ID اپ OAuth تنظیم نشده است */
class ClientIdMissingException : IOException()
