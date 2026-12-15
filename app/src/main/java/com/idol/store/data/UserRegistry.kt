package com.idol.store.data

import android.content.Context
import android.provider.Settings
import android.os.Build
import com.idol.store.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest

/**
 * Mixed-schema user registry:
 * - Legacy records (e/d/t/at) remain readable for existing accounts.
 * - New accounts are matched only by immutable GitHub numeric user ID.
 */
object UserRegistry {

    private val client = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class UserRecord(
        val e: String? = null,
        val d: String? = null,
        val t: String? = null,
        val at: String? = null,
        val schema: Int? = null,
        val provider: String? = null,
        val githubId: Long? = null,
        val githubLogin: String? = null,
        val registeredAt: String? = null,
    )

    fun deviceFingerprint(context: Context): String {
        val androidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
        } catch (_: Exception) { "" }
        val raw = "$androidId|${Build.FINGERPRINT.take(64)}|${Build.MODEL}"
        return sha256(raw)
    }

    private fun deviceHash(context: Context): String =
        sha256("d|" + deviceFingerprint(context) + "|" + BuildConfig.REG_SECRET)

    fun emailHash(email: String): String =
        sha256("e|" + email.trim().lowercase() + "|" + BuildConfig.REG_SECRET)

    fun tokenFor(context: Context, email: String): String =
        sha256("t|" + emailHash(email) + "|" + deviceHash(context) + "|" + BuildConfig.REG_SECRET)

    private fun tokenHashOf(token: String): String = sha256("th|" + token)

    private fun sha256(s: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun isValidEmail(email: String): Boolean =
        Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(email.trim())

    /** Kept only for compatibility with already-issued legacy registration tokens. */
    fun registrationCode(context: Context, email: String): String {
        val payload = json.encodeToString(
            RegistrationPayload.serializer(),
            RegistrationPayload(1, emailHash(email), deviceHash(context), tokenHashOf(tokenFor(context, email))),
        )
        val b64 = android.util.Base64.encodeToString(
            payload.toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP,
        )
        return "IDOLREG1.$b64"
    }

    @Serializable
    data class RegistrationPayload(val v: Int, val e: String, val d: String, val t: String)

    sealed interface AuthResult {
        data class Success(val email: String) : AuthResult
        data object DeviceBoundToOtherEmail : AuthResult
        data object EmailBoundToOtherDevice : AuthResult
        data object InvalidToken : AuthResult
        data object NotRegistered : AuthResult
    }

    suspend fun fetchRegistry(): List<UserRecord> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(BuildConfig.USER_REGISTRY_URL).build()
        client.newCall(request).execute().use { resp ->
            if (resp.code == 404) return@use emptyList()
            if (!resp.isSuccessful) throw GitHubApiException(resp.code)
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) emptyList() else json.decodeFromString<List<UserRecord>>(body)
        }
    }

    /** Immutable GitHub ID is the sole identity key for schema-2 accounts. */
    suspend fun isGithubRegistered(githubId: Long): Boolean {
        if (githubId <= 0) return false
        return fetchRegistry().any { it.githubId == githubId && it.provider == "github" }
    }

    suspend fun checkLogin(context: Context, email: String, enteredToken: String): AuthResult =
        withContext(Dispatchers.IO) {
            val trimmed = email.trim().lowercase()
            if (!isValidEmail(trimmed)) return@withContext AuthResult.NotRegistered
            val expectedToken = tokenFor(context, trimmed)
            if (!enteredToken.trim().equals(expectedToken, ignoreCase = true)) {
                return@withContext AuthResult.InvalidToken
            }
            val registry = try { fetchRegistry() } catch (_: Exception) {
                return@withContext AuthResult.NotRegistered
            }
            val eHash = emailHash(trimmed)
            val dHash = deviceHash(context)
            val tHash = tokenHashOf(expectedToken)
            if (registry.any { it.d == dHash && it.e != null && it.e != eHash }) {
                return@withContext AuthResult.DeviceBoundToOtherEmail
            }
            val record = registry.firstOrNull { it.e == eHash }
            return@withContext when {
                record == null -> AuthResult.NotRegistered
                record.d != dHash -> AuthResult.EmailBoundToOtherDevice
                record.t != tHash -> AuthResult.InvalidToken
                else -> AuthResult.Success(trimmed)
            }
        }

    suspend fun isDeviceRegistered(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            val dHash = deviceHash(context)
            fetchRegistry().any { it.d == dHash }
        } catch (_: Exception) { false }
    }
}
