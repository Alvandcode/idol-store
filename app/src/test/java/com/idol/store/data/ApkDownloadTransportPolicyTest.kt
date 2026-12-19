package com.idol.store.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkDownloadTransportPolicyTest {

    @Test
    fun acceptsHttpsUrlWithHost() {
        assertTrue(isHttpsDownloadUrl("https://github.com/owner/repo/releases/download/v1/app.apk"))
    }

    @Test
    fun rejectsHttpUrl() {
        assertFalse(isHttpsDownloadUrl("http://example.com/app.apk"))
    }

    @Test
    fun rejectsMalformedOrHostlessUrls() {
        assertFalse(isHttpsDownloadUrl("https://"))
        assertFalse(isHttpsDownloadUrl("not a url"))
        assertFalse(isHttpsDownloadUrl("https:/missing-host/app.apk"))
    }

    @Test
    fun acceptsCaseInsensitiveHttpsScheme() {
        assertTrue(isHttpsDownloadUrl("HTTPS://github.com/owner/repo/releases/download/v1/app.apk"))
    }
}
