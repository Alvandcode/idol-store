package com.idol.store.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyCredentialMigrationPolicyTest {

    @Test
    fun allowsReadableEncryptedLegacyStore() {
        assertFalse(
            shouldAbortLegacyCredentialMigration(
                legacyEncryptedReadable = true,
                rawLegacyFileHasEntries = true,
                plaintextValuesFound = false,
                encryptedReadFailed = false,
            )
        )
    }

    @Test
    fun allowsPlaintextFallbackWhenKnownCredentialsWereFound() {
        assertFalse(
            shouldAbortLegacyCredentialMigration(
                legacyEncryptedReadable = false,
                rawLegacyFileHasEntries = true,
                plaintextValuesFound = true,
                encryptedReadFailed = false,
            )
        )
    }

    @Test
    fun abortsWhenExistingLegacyStoreIsUnreadable() {
        assertTrue(
            shouldAbortLegacyCredentialMigration(
                legacyEncryptedReadable = false,
                rawLegacyFileHasEntries = true,
                plaintextValuesFound = false,
                encryptedReadFailed = false,
            )
        )
    }

    @Test
    fun abortsWhenEncryptedCredentialReadFails() {
        assertTrue(
            shouldAbortLegacyCredentialMigration(
                legacyEncryptedReadable = true,
                rawLegacyFileHasEntries = true,
                plaintextValuesFound = false,
                encryptedReadFailed = true,
            )
        )
    }
}
