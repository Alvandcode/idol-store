package com.idol.store.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.idol.store.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    @kotlinx.serialization.SerialName("refresh_token") val refreshToken: String? = null,
    @kotlinx.serialization.SerialName("expires_in") val expiresIn: Long? = null,
    @kotlinx.serialization.SerialName("refresh_token_expires_in") val refreshTokenExpiresIn: Long? = null,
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
    data class Success(
        val token: String,
        val refreshToken: String? = null,
        val expiresInSeconds: Long? = null,
        val refreshTokenExpiresInSeconds: Long? = null,
    ) : ExchangeResult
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
/**
 * Migration guard: an unreadable existing legacy store must not be silently
 * treated as an empty store, because doing so would strand existing accounts.
 */
internal fun shouldAbortLegacyCredentialMigration(
    legacyEncryptedReadable: Boolean,
    rawLegacyFileHasEntries: Boolean,
    plaintextValuesFound: Boolean,
    encryptedReadFailed: Boolean,
): Boolean = encryptedReadFailed ||
    (!legacyEncryptedReadable && rawLegacyFileHasEntries && !plaintextValuesFound)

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
    private const val KEY_REFRESH_TOKEN = "gh_refresh_token"
    private const val KEY_ACCESS_EXPIRES_AT = "gh_access_expires_at"
    private const val KEY_REFRESH_EXPIRES_AT = "gh_refresh_expires_at"
    private const val KEY_PENDING_REFRESH_TOKEN = "pending_github_refresh_token"
    private const val KEY_PENDING_ACCESS_EXPIRES_AT = "pending_github_access_expires_at"
    private const val KEY_PENDING_REFRESH_EXPIRES_AT = "pending_github_refresh_expires_at"
    private val refreshMutex = Mutex()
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
            // The previous release used this filename for both encrypted
            // preferences and a plaintext fallback. Never mark migration complete
            // when an existing legacy file cannot be interpreted safely.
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

            var encryptedReadFailed = false
            val encryptedValues = legacyEncrypted?.let { oldSecure ->
                knownKeys.mapNotNull { key ->
                    try {
                        oldSecure.getString(key, null)?.let { key to it }
                    } catch (_: Exception) {
                        encryptedReadFailed = true
                        null
                    }
                }
            }.orEmpty()

            // Also inspect the raw view: the old fallback could have written
            // plaintext keys into the same file after an earlier encrypted session.
            val legacyPlain = context.getSharedPreferences(LEGACY_FILE, Context.MODE_PRIVATE)
            val rawLegacyHasEntries = legacyPlain.all.isNotEmpty()
            val plaintextValues = knownKeys.mapNotNull { key ->
                (legacyPlain.all[key] as? String)?.let { key to it }
            }

            check(!shouldAbortLegacyCredentialMigration(
                legacyEncryptedReadable = legacyEncrypted != null,
                rawLegacyFileHasEntries = rawLegacyHasEntries,
                plaintextValuesFound = plaintextValues.isNotEmpty(),
                encryptedReadFailed = encryptedReadFailed,
            )) { "Legacy credentials exist but could not be read safely" }

            // Prefer correctly decrypted values if both representations exist.
            val valuesToMigrate = (encryptedValues + plaintextValues).distinctBy { it.first }

            if (valuesToMigrate.isNotEmpty()) {
                val editor = secure.edit()
                for ((key, value) in valuesToMigrate) {
                    if (!secure.contains(key)) editor.putString(key, value)
                }
                check(editor.commit()) { "Secure credential migration failed" }

                // Do not set the migration marker until cleanup is confirmed.
                // This lets a later launch retry if legacy plaintext could not be removed.
                if (encryptedValues.isNotEmpty()) {
                    val cleanup = legacyEncrypted!!.edit()
                    encryptedValues.forEach { (key, _) -> cleanup.remove(key) }
                    check(cleanup.commit()) { "Encrypted legacy credential cleanup failed" }
                }
                if (plaintextValues.isNotEmpty()) {
                    val cleanup = legacyPlain.edit()
                    plaintextValues.forEach { (key, _) -> cleanup.remove(key) }
                    check(cleanup.commit()) { "Plaintext legacy credential cleanup failed" }
                }
            }

            check(secure.edit().putBoolean(KEY_LEGACY_MIGRATION_DONE, true).commit()) {
                "Secure credential migration marker failed"
            }
        }
        return secure
    }

    fun hasToken(context: Context): Boolean = !token(context).isNullOrBlank()

    fun token(context: Context): String? = prefs(context).getString(KEY, null)

    /** نام کاربری گیت‌هاب صاحب توکن (برای تشخیص ادمین) */
    fun login(context: Context): String? = prefs(context).getString(KEY_LOGIN, null)

    fun saveSession(
        context: Context,
        token: String,
        login: String?,
        githubId: Long? = null,
        refreshToken: String? = null,
        expiresInSeconds: Long? = null,
        refreshTokenExpiresInSeconds: Long? = null,
    ) {
        val now = System.currentTimeMillis()
        val editor = prefs(context).edit()
            .putString(KEY, token)
            .putString(KEY_LOGIN, login)
            .remove(KEY_USER_EMAIL)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_ACCESS_EXPIRES_AT)
            .remove(KEY_REFRESH_EXPIRES_AT)
        if (githubId != null && githubId > 0) editor.putLong(KEY_GITHUB_ID, githubId)
        else editor.remove(KEY_GITHUB_ID)
        if (!refreshToken.isNullOrBlank()) editor.putString(KEY_REFRESH_TOKEN, refreshToken)
        if (expiresInSeconds != null && expiresInSeconds > 0) {
            editor.putLong(KEY_ACCESS_EXPIRES_AT, now + expiresInSeconds * 1000L)
        }
        if (refreshTokenExpiresInSeconds != null && refreshTokenExpiresInSeconds > 0) {
            editor.putLong(KEY_REFRESH_EXPIRES_AT, now + refreshTokenExpiresInSeconds * 1000L)
        }
        check(editor.commit()) { "Secure session save failed" }
    }

    /**
     * Return a usable access token. Expiring OAuth tokens are refreshed shortly
     * before expiry; GitHub rotates the refresh token, so both new values are
     * committed atomically to EncryptedSharedPreferences.
     */
    suspend fun currentToken(context: Context): String? = withContext(Dispatchers.IO) { refreshMutex.withLock {
        val secure = prefs(context)
        val access = secure.getString(KEY, null) ?: return@withLock null
        val expiresAt = secure.getLong(KEY_ACCESS_EXPIRES_AT, 0L)
        if (expiresAt == 0L || expiresAt > System.currentTimeMillis() + 5 * 60 * 1000L) {
            return@withLock access
        }
        val refresh = secure.getString(KEY_REFRESH_TOKEN, null)
            ?: throw GitHubApiException(401)
        val refreshExpiresAt = secure.getLong(KEY_REFRESH_EXPIRES_AT, 0L)
        if (refreshExpiresAt != 0L && refreshExpiresAt <= System.currentTimeMillis()) {
            throw GitHubApiException(401)
        }
        val clientId = BuildConfig.GITHUB_CLIENT_ID
        if (clientId.isBlank()) throw ClientIdMissingException()
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refresh)
            .build()
        val request = Request.Builder()
            .url("https://github.com/login/oauth/access_token")
            .header("Accept", "application/json")
            .post(form)
            .build()
        val parsed = client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            try { json.decodeFromString<AccessTokenResponse>(body) }
            catch (_: Exception) { throw GitHubApiException(response.code) }
        }
        val nextAccess = parsed.accessToken ?: throw GitHubApiException(401)
        if (parsed.expiresIn != null && parsed.expiresIn > 0 && parsed.refreshToken.isNullOrBlank()) {
            throw GitHubApiException(502)
        }
        val now = System.currentTimeMillis()
        val editor = secure.edit().putString(KEY, nextAccess)
        if (!parsed.refreshToken.isNullOrBlank()) editor.putString(KEY_REFRESH_TOKEN, parsed.refreshToken)
        else editor.remove(KEY_REFRESH_TOKEN)
        if (parsed.expiresIn != null && parsed.expiresIn > 0) {
            editor.putLong(KEY_ACCESS_EXPIRES_AT, now + parsed.expiresIn * 1000L)
        } else {
            editor.remove(KEY_ACCESS_EXPIRES_AT)
        }
        if (parsed.refreshTokenExpiresIn != null && parsed.refreshTokenExpiresIn > 0) {
            editor.putLong(KEY_REFRESH_EXPIRES_AT, now + parsed.refreshTokenExpiresIn * 1000L)
        } else {
            editor.remove(KEY_REFRESH_EXPIRES_AT)
        }
        check(editor.commit()) { "Secure token rotation failed" }
        nextAccess
    } }

    /** Update verified identity metadata without discarding an existing refresh-token pair. */
    fun updateSessionIdentity(context: Context, login: String, githubId: Long) {
        require(githubId > 0)
        check(prefs(context).edit()
            .putString(KEY_LOGIN, login)
            .putLong(KEY_GITHUB_ID, githubId)
            .commit()) { "Secure identity update failed" }
    }

    /** Pending user credentials are encrypted too, but do not create an active session. */
    fun savePendingUserSession(
        context: Context,
        token: String,
        login: String,
        githubId: Long,
        refreshToken: String? = null,
        expiresInSeconds: Long? = null,
        refreshTokenExpiresInSeconds: Long? = null,
    ) {
        require(githubId > 0)
        val now = System.currentTimeMillis()
        val editor = prefs(context).edit()
            .putString(KEY_PENDING_TOKEN, token)
            .putString(KEY_PENDING_LOGIN, login)
            .putLong(KEY_PENDING_ID, githubId)
            .remove(KEY_PENDING_REFRESH_TOKEN)
            .remove(KEY_PENDING_ACCESS_EXPIRES_AT)
            .remove(KEY_PENDING_REFRESH_EXPIRES_AT)
        if (!refreshToken.isNullOrBlank()) editor.putString(KEY_PENDING_REFRESH_TOKEN, refreshToken)
        if (expiresInSeconds != null && expiresInSeconds > 0) {
            editor.putLong(KEY_PENDING_ACCESS_EXPIRES_AT, now + expiresInSeconds * 1000L)
        }
        if (refreshTokenExpiresInSeconds != null && refreshTokenExpiresInSeconds > 0) {
            editor.putLong(KEY_PENDING_REFRESH_EXPIRES_AT, now + refreshTokenExpiresInSeconds * 1000L)
        }
        check(editor.commit()) { "Secure pending session save failed" }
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
        val editor = secure.edit()
            .putString(KEY, token)
            .putString(KEY_LOGIN, login)
            .putLong(KEY_GITHUB_ID, id)
            .remove(KEY_USER_EMAIL)
        secure.getString(KEY_PENDING_REFRESH_TOKEN, null)?.let { editor.putString(KEY_REFRESH_TOKEN, it) }
            ?: editor.remove(KEY_REFRESH_TOKEN)
        val accessExpiry = secure.getLong(KEY_PENDING_ACCESS_EXPIRES_AT, 0L)
        val refreshExpiry = secure.getLong(KEY_PENDING_REFRESH_EXPIRES_AT, 0L)
        if (accessExpiry > 0L) editor.putLong(KEY_ACCESS_EXPIRES_AT, accessExpiry) else editor.remove(KEY_ACCESS_EXPIRES_AT)
        if (refreshExpiry > 0L) editor.putLong(KEY_REFRESH_EXPIRES_AT, refreshExpiry) else editor.remove(KEY_REFRESH_EXPIRES_AT)
        editor.remove(KEY_PENDING_TOKEN)
            .remove(KEY_PENDING_LOGIN)
            .remove(KEY_PENDING_ID)
            .remove(KEY_PENDING_REFRESH_TOKEN)
            .remove(KEY_PENDING_ACCESS_EXPIRES_AT)
            .remove(KEY_PENDING_REFRESH_EXPIRES_AT)
        return editor.commit()
    }

    fun clearPendingUserSession(context: Context) {
        prefs(context).edit()
            .remove(KEY_PENDING_TOKEN)
            .remove(KEY_PENDING_LOGIN)
            .remove(KEY_PENDING_ID)
            .remove(KEY_PENDING_REFRESH_TOKEN)
            .remove(KEY_PENDING_ACCESS_EXPIRES_AT)
            .remove(KEY_PENDING_REFRESH_EXPIRES_AT)
            .apply()
    }

    fun githubId(context: Context): Long? =
        prefs(context).getLong(KEY_GITHUB_ID, 0L).takeIf { it > 0 }

    fun saveToken(context: Context, token: String) {
        check(prefs(context).edit()
            .putString(KEY, token)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_ACCESS_EXPIRES_AT)
            .remove(KEY_REFRESH_EXPIRES_AT)
            .commit()) { "Secure token save failed" }
    }

    fun clear(context: Context) {
        prefs(context).edit()
            .remove(KEY).remove(KEY_LOGIN).remove(KEY_USER_EMAIL).remove(KEY_GITHUB_ID)
            .remove(KEY_REFRESH_TOKEN).remove(KEY_ACCESS_EXPIRES_AT).remove(KEY_REFRESH_EXPIRES_AT)
            .remove(KEY_PENDING_TOKEN).remove(KEY_PENDING_LOGIN).remove(KEY_PENDING_ID)
            .remove(KEY_PENDING_REFRESH_TOKEN).remove(KEY_PENDING_ACCESS_EXPIRES_AT).remove(KEY_PENDING_REFRESH_EXPIRES_AT)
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
                    parsed?.accessToken != null -> ExchangeResult.Success(
                        parsed.accessToken,
                        parsed.refreshToken,
                        parsed.expiresIn,
                        parsed.refreshTokenExpiresIn,
                    )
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
