package com.idol.store.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GitHubServiceApkSelectionTest {

    private fun asset(name: String, size: Long = 100L) =
        GhAsset(
            name = name,
            size = size,
            id = 1L,
            url = "https://api.github.com/repos/example/app/releases/assets/1",
            downloadUrl = "https://github.com/example/app/releases/download/v1/$name",
        )

    @Test
    fun prefersUniversalOverArchitectureSpecificApk() {
        val selected = GitHubService.pickCompatibleApk(
            listOf(asset("app-arm64-v8a.apk"), asset("app-universal.apk")),
            arrayOf("arm64-v8a"),
        )
        assertEquals("app-universal.apk", selected?.name)
    }

    @Test
    fun selectsFirstSupportedAbiInDeviceOrder() {
        val selected = GitHubService.pickCompatibleApk(
            listOf(asset("app-armeabi-v7a.apk"), asset("app-arm64-v8a.apk")),
            arrayOf("arm64-v8a", "armeabi-v7a"),
        )
        assertEquals("app-arm64-v8a.apk", selected?.name)
    }

    @Test
    fun selectsArmV7WhenArm64IsUnavailable() {
        val selected = GitHubService.pickCompatibleApk(
            listOf(asset("release-armeabi-v7a.apk")),
            arrayOf("arm64-v8a", "armeabi-v7a"),
        )
        assertEquals("release-armeabi-v7a.apk", selected?.name)
    }

    @Test
    fun usesGenericStandaloneApkAsFallback() {
        val selected = GitHubService.pickCompatibleApk(
            listOf(asset("app-release.apk"), asset("app-x86_64.apk")),
            arrayOf("arm64-v8a"),
        )
        assertEquals("app-release.apk", selected?.name)
    }

    @Test
    fun doesNotOfferBaseOrSplitConfigAsStandaloneApk() {
        val selected = GitHubService.pickCompatibleApk(
            listOf(asset("base.apk"), asset("config.arm64_v8a.apk"), asset("config.en.apk")),
            arrayOf("arm64-v8a"),
        )
        assertNull(selected)
    }

    @Test
    fun rejectsOnlyIncompatibleArchitecture() {
        val selected = GitHubService.pickCompatibleApk(
            listOf(asset("app-x86_64.apk")),
            arrayOf("arm64-v8a", "armeabi-v7a"),
        )
        assertNull(selected)
    }

    @Test
    fun ignoresNonApkAssets() {
        val selected = GitHubService.pickCompatibleApk(
            listOf(asset("source.zip"), asset("checksums.txt")),
            arrayOf("arm64-v8a"),
        )
        assertNull(selected)
    }
}
