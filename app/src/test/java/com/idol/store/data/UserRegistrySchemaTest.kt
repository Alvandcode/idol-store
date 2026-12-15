package com.idol.store.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserRegistrySchemaTest {

    @Test
    fun decodesGithubIdentityAndIgnoresRetiredLegacyCredentials() {
        val source = """
            [
              {
                "e": "legacy-email-hash",
                "d": "legacy-device-hash",
                "t": "legacy-token-hash",
                "at": "2025-01-01T00:00:00Z"
              },
              {
                "schema": 2,
                "provider": "github",
                "githubId": 123456789,
                "githubLogin": "new-user",
                "registeredAt": "2026-12-15T00:00:00Z"
              }
            ]
        """.trimIndent()

        val records = Json { ignoreUnknownKeys = true }
            .decodeFromString<List<UserRegistry.UserRecord>>(source)

        assertEquals(2, records.size)
        assertNull(records[0].githubId)
        assertEquals(2, records[1].schema)
        assertEquals("github", records[1].provider)
        assertEquals(123456789L, records[1].githubId)
        assertEquals("new-user", records[1].githubLogin)
    }

    @Test
    fun githubIdentityUsesNumericImmutableId() {
        val user = Json { ignoreUnknownKeys = true }
            .decodeFromString<GhUser>("""{"login":"example-user","id":123456789}""")

        assertEquals("example-user", user.login)
        assertEquals(123456789L, user.id)
    }
}
