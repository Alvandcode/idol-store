package com.idol.store.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OAuthTokenResponseTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun decodesExpiringDeviceFlowTokenPair() {
        val response = json.decodeFromString<AccessTokenResponse>(
            """{"access_token":"access-test","expires_in":28800,"refresh_token":"refresh-test","refresh_token_expires_in":15897600,"token_type":"bearer"}"""
        )

        assertEquals("access-test", response.accessToken)
        assertEquals("refresh-test", response.refreshToken)
        assertEquals(28800L, response.expiresIn)
        assertEquals(15897600L, response.refreshTokenExpiresIn)
    }

    @Test
    fun acceptsNonExpiringLegacyTokenResponse() {
        val response = json.decodeFromString<AccessTokenResponse>(
            """{"access_token":"legacy-access","token_type":"bearer"}"""
        )

        assertEquals("legacy-access", response.accessToken)
        assertNull(response.refreshToken)
        assertNull(response.expiresIn)
        assertNull(response.refreshTokenExpiresIn)
    }

    @Test
    fun decodesExpiredRefreshTokenError() {
        val response = json.decodeFromString<AccessTokenResponse>(
            """{"error":"bad_refresh_token","error_description":"The refresh token is invalid or expired."}"""
        )

        assertEquals("bad_refresh_token", response.error)
        assertEquals("The refresh token is invalid or expired.", response.errorDescription)
        assertNull(response.accessToken)
    }
}
