package com.idol.store.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SecurityRepositoryTest {
    @Test
    fun suspiciousAssetIsAWarningNotAnIncompleteScanWhenAssessmentCompleted() {
        val report = SecurityResult(
            id = "sample.app",
            status = "no_detection",
            releaseVersion = "v1.2.3",
            overallStatus = "ASSESSED",
            scannedAssets = listOf(
                SecurityAsset(name = "sample.apk", status = "suspicious_content"),
            ),
        )

        assertEquals(
            SecurityGateStatus.WARNING,
            report.gateStatusFor("v1.2.3", "sample.apk"),
        )
    }

    @Test
    fun confirmedMalwareIsReportedAsDangerousButNotAnInstallDecision() {
        val report = SecurityResult(
            id = "sample.app",
            status = "warning",
            releaseVersion = "v1.2.3",
            overallStatus = "ASSESSED",
            scannedAssets = listOf(
                SecurityAsset(name = "sample.apk", status = "malware_detected"),
            ),
        )

        assertEquals(
            SecurityGateStatus.DANGEROUS,
            report.gateStatusFor("v1.2.3", "sample.apk"),
        )
    }

    @Test
    fun scanErrorRemainsIncomplete() {
        val report = SecurityResult(
            id = "sample.app",
            status = "incomplete",
            releaseVersion = "v1.2.3",
            overallStatus = "INCOMPLETE",
            scannedAssets = listOf(
                SecurityAsset(name = "sample.apk", status = "scan_error"),
            ),
        )

        assertEquals(
            SecurityGateStatus.INCOMPLETE,
            report.gateStatusFor("v1.2.3", "sample.apk"),
        )
    }

    @Test
    fun missingAssetReportIsNotScannedRatherThanUnsafe() {
        val report = SecurityResult(
            id = "sample.app",
            status = "incomplete",
            releaseVersion = "v1.2.3",
            overallStatus = "INCOMPLETE",
        )

        assertEquals(
            SecurityGateStatus.NOT_SCANNED,
            report.gateStatusFor("v1.2.3", "sample.apk"),
        )
    }
}


class ApkSignerIntegrityPolicyTest {
    private val certA = "a".repeat(64)
    private val certB = "b".repeat(64)

    @Test
    fun acceptsExactSignerMatch() {
        org.junit.Assert.assertTrue(matchesSignerCertificates(listOf(certA), setOf(certA)))
    }

    @Test
    fun rejectsSignerMismatch() {
        org.junit.Assert.assertFalse(matchesSignerCertificates(listOf(certA), setOf(certB)))
    }

    @Test
    fun rejectsMissingSignerWhenExpectationExists() {
        org.junit.Assert.assertFalse(matchesSignerCertificates(listOf(certA), emptySet()))
    }

    @Test
    fun comparesMultipleSignersWithoutDependingOnOrder() {
        org.junit.Assert.assertTrue(matchesSignerCertificates(listOf(certA, certB), setOf(certB, certA)))
    }

    @Test
    fun rejectsMalformedOrDuplicateExpectedFingerprints() {
        org.junit.Assert.assertFalse(matchesSignerCertificates(listOf("bad"), setOf(certA)))
        org.junit.Assert.assertFalse(matchesSignerCertificates(listOf(certA, certA), setOf(certA)))
    }

    @Test
    fun preservesLegacyBehaviorWhenScannerHasNoSignerEvidence() {
        org.junit.Assert.assertTrue(matchesSignerCertificates(emptyList(), emptySet()))
    }
}
