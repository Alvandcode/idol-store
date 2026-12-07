package com.idol.store.ui

import com.idol.store.data.DownloadRecord
import org.junit.Assert.assertEquals
import org.junit.Test

class InstalledAppManagementTest {

    @Test
    fun installedOlderVersionShowsUpdateAvailable() {
        assertEquals(
            InstallStatus.UPDATE_AVAILABLE,
            installStatusOf("1.2.3", "v1.2.4"),
        )
    }

    @Test
    fun installedSameOrNewerVersionIsUpToDate() {
        assertEquals(InstallStatus.UP_TO_DATE, installStatusOf("1.2.4", "v1.2.4"))
        assertEquals(InstallStatus.UP_TO_DATE, installStatusOf("1.3.0", "v1.2.4"))
    }

    @Test
    fun missingInstalledVersionMeansNotInstalled() {
        assertEquals(InstallStatus.NOT_INSTALLED, installStatusOf(null, "v2.0.0"))
    }

    @Test
    fun downloadHistoryRecordExtractsCatalogIdAndReleaseTag() {
        val record = DownloadRecord(
            key = "com.example.app|v2.4.1",
            filePath = "/tmp/example.apk",
            fileName = "example.apk",
            completedAt = 123L,
            sizeBytes = 456L,
        )
        assertEquals("com.example.app", record.appId)
        assertEquals("v2.4.1", record.tag)
        assertEquals("example.apk", record.file.name)
    }
}
