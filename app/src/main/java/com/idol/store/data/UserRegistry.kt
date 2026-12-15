package com.idol.store.data

import com.idol.store.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Registry for regular store users.
 *
 * New accounts are identified only by GitHub's immutable numeric user ID.
 * OAuth access/refresh tokens are never written to the public registry.
 * Unknown legacy fields are ignored while decoding so old rows do not break
 * the registry, but legacy email/device-token credentials are no longer used.
 */
object UserRegistry {

    private val client = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class UserRecord(
        val schema: Int? = null,
        val provider: String? = null,
        val githubId: Long? = null,
        val githubLogin: String? = null,
        val registeredAt: String? = null,
    )

    suspend fun fetchRegistry(): List<UserRecord> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(BuildConfig.USER_REGISTRY_URL).build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return@use emptyList()
            if (!response.isSuccessful) throw GitHubApiException(response.code)
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) emptyList()
            else json.decodeFromString<List<UserRecord>>(body)
        }
    }

    /** GitHub's immutable numeric ID is the sole registration identity. */
    suspend fun isGithubRegistered(githubId: Long): Boolean {
        if (githubId <= 0L) return false
        return fetchRegistry().any {
            it.schema == 2 && it.provider == "github" && it.githubId == githubId
        }
    }
}
