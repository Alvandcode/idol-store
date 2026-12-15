package com.idol.store.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyCredentialMigrationPolicyTest {

    @Test
    fun allowsReadableEncryptedLegacyStore() {
        assertFalse(shouldAbortLegacyCredentialMigration(true, true, false, false))
    }

    @Test
    fun allowsPlaintextAdminCredentialFallback() {
        assertFalse(shouldAbortLegacyCredentialMigration(false, true, true, false))
    }

    @Test
    fun abortsWhenExistingLegacyStoreIsUnreadable() {
        assertTrue(shouldAbortLegacyCredentialMigration(false, true, false, false))
    }

    @Test
    fun abortsWhenEncryptedCredentialReadFails() {
        assertTrue(shouldAbortLegacyCredentialMigration(true, true, false, true))
    }

    @Test
    fun doesNotTreatRetiredUserEmailAsMigratableCredential() {
        // A legacy email by itself is deliberately not enough to suppress
        // the unreadable-store guard; the active account model is GitHub-only.
        assertTrue(shouldAbortLegacyCredentialMigration(false, true, false, false))
    }
}
