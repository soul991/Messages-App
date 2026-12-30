package com.messages.app.drive

import android.accounts.Account
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import com.messages.app.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DriveSafetyTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val client get() = DriveClient(context, Account("fixture", "test"))

    @Test fun oauthAndDriveErrorsMapToSafeUserGuidance() {
        val developerError = ApiException(Status(CommonStatusCodes.DEVELOPER_ERROR))
        assertEquals(R.string.drive_sign_in_configuration_error, DriveSignInError.messageResource(developerError))

        val recoverable = DriveClient.RecoverableAuthException(Intent())
        assertEquals(R.string.drive_error_needs_permission, DriveSignInError.messageResource(recoverable))

        val forbidden = DriveClient.DriveHttpException(403, "raw secret server detail")
        assertEquals(R.string.drive_access_denied, DriveSignInError.messageResource(forbidden))

        val authFailure = GoogleAuthException("raw auth detail")
        assertEquals(R.string.drive_access_denied, DriveSignInError.messageResource(authFailure))

        val deniedMessage = RuntimeException("OAuth error: ACCESS_DENIED")
        assertEquals(R.string.drive_access_denied, DriveSignInError.messageResource(deniedMessage))

        val nestedIncomplete = RuntimeException(
            "outer",
            IllegalStateException("mid", DriveClient.IncompleteListing()),
        )
        assertEquals(R.string.drive_incomplete_listing, DriveSignInError.messageResource(nestedIncomplete))

        assertEquals(R.string.drive_sign_in_failed, DriveSignInError.messageResource(RuntimeException()))

        // Ensure drive_access_denied cannot interpolate raw error bodies or server text.
        val stringsFile = File("src/main/res/values/strings.xml").takeIf { it.isFile }
            ?: File("app/src/main/res/values/strings.xml")
        assertTrue("strings.xml not found", stringsFile.isFile)
        val accessDeniedLine = stringsFile.readLines().single {
            it.contains("""name="drive_access_denied"""")
        }
        assertFalse("drive_access_denied must not contain format placeholders", accessDeniedLine.contains("%"))
    }

    @Test fun exportLimitReasonsMapToDistinctSafeDriveResources() {
        val stringsFile = File("src/main/res/values/strings.xml").takeIf { it.isFile }
            ?: File("app/src/main/res/values/strings.xml")
        assertTrue("strings.xml not found", stringsFile.isFile)
        val lines = stringsFile.readLines()
        val seenIds = mutableSetOf<Int>()
        val expectedKeys = mapOf(
            com.messages.core.backup.BackupManager.ExportFailureReason.ATTACHMENT_UNAVAILABLE to "drive_export_attachment_unavailable",
            com.messages.core.backup.BackupManager.ExportFailureReason.ATTACHMENTS_TOO_LARGE to "drive_export_attachments_too_large",
            com.messages.core.backup.BackupManager.ExportFailureReason.BACKUP_TOO_LARGE to "drive_export_backup_too_large",
            com.messages.core.backup.BackupManager.ExportFailureReason.LOCKED_CHATS_UNAVAILABLE to "drive_export_locked_chats_unavailable",
            com.messages.core.backup.BackupManager.ExportFailureReason.LOCKED_ATTACHMENT_UNAVAILABLE to "drive_export_locked_attachment_unavailable",
            com.messages.core.backup.BackupManager.ExportFailureReason.LOCKED_ATTACHMENTS_TOO_LARGE to "drive_export_locked_attachments_too_large",
            com.messages.core.backup.BackupManager.ExportFailureReason.LOCKED_CHATS_TOO_LARGE to "drive_export_locked_chats_too_large",
        )
        for (reason in com.messages.core.backup.BackupManager.ExportFailureReason.entries) {
            val ex = com.messages.core.backup.BackupManager.ExportLimitException(reason, "raw internal text")
            assertTrue(IllegalStateException::class.java.isAssignableFrom(ex.javaClass))
            val resId = DriveSignInError.messageResource(ex)
            assertTrue("resource id must differ from generic failure for $reason", resId != R.string.drive_sign_in_failed)
            assertTrue("resource id must be distinct for $reason", seenIds.add(resId))
            val key = expectedKeys.getValue(reason)
            val line = lines.single { it.contains("""name="$key"""") }
            assertFalse("$key must not contain format placeholders", line.contains("%"))
        }
    }

    @Test fun multipleKeysTemplateMatchesFormattedCountWithoutMatchingUnrelatedText() {
        val template = "Multiple backup key files found in Google Drive (%1\$d). Restore an older snapshot before creating new backups."
        assertTrue(
            DriveSignInError.matchesMultipleKeysMessage(
                template,
                "Multiple backup key files found in Google Drive (3). Restore an older snapshot before creating new backups.",
            ),
        )
        assertFalse(DriveSignInError.matchesMultipleKeysMessage(template, "Arbitrary server detail (3)"))
        assertFalse(
            DriveSignInError.matchesMultipleKeysMessage(
                template,
                "Multiple backup key files found in Google Drive (abc). Restore an older snapshot before creating new backups.",
            ),
        )
    }

    @Test fun mixedCustodyRecoveryOnlyAcceptsMatchingSecretAndKey() {
        val plainKey = ByteArray(32) { (it + 7).toByte() }
        val otherKey = ByteArray(32) { (it + 9).toByte() }
        val rightSecret = "correct-recovery-secret".toCharArray()
        val wrongSecret = "wrong-recovery-secret".toCharArray()
        val matchingVault = com.messages.core.backup.MasterKeyVault.seal(
            plainKey, rightSecret, com.messages.core.backup.MasterKeyVault.METHOD_PASSWORD, 1L,
        )
        val mismatchedVault = com.messages.core.backup.MasterKeyVault.seal(
            otherKey, rightSecret, com.messages.core.backup.MasterKeyVault.METHOD_PASSWORD, 1L,
        )
        assertTrue(DriveBackup.completeMixedCustodyIfVerified(plainKey, listOf(matchingVault), rightSecret))
        assertFalse(DriveBackup.completeMixedCustodyIfVerified(plainKey, listOf(matchingVault), wrongSecret))
        assertFalse(DriveBackup.completeMixedCustodyIfVerified(plainKey, listOf(mismatchedVault), rightSecret))
        assertFalse(DriveBackup.completeMixedCustodyIfVerified(plainKey, listOf(matchingVault, mismatchedVault), rightSecret))
        assertFalse(DriveBackup.completeMixedCustodyIfVerified(plainKey, emptyList(), rightSecret))
        assertFalse(DriveBackup.completeMixedCustodyIfVerified(ByteArray(16), listOf(matchingVault), rightSecret))
    }

    @Test fun httpAndAuthFailuresDoNotRetainOrEchoProviderText() {
        val denied = DriveClient.DriveHttpException(400, """{"error":"access_denied","detail":"private"}""")
        assertEquals(R.string.drive_access_denied, DriveSignInError.messageResource(denied))
        assertEquals("HTTP 400", denied.message)
        val other = DriveClient.DriveHttpException(500, "private")
        assertEquals("HTTP 500", other.message)
        assertEquals("HTTP 500", DriveSignInError.reason(other))
        assertFalse(DriveSignInError.reason(GoogleAuthException("private")).contains("private"))
    }

    @Test fun healthDistinguishesAccessFailureAndExistingAppDataFromAnEmptyFolder() {
        assertEquals(DriveBackup.HealthCode.NO_SNAPSHOTS, DriveBackup.noSnapshotStatus(false))
        assertEquals(DriveBackup.HealthCode.OTHER_FILES_ONLY, DriveBackup.noSnapshotStatus(true))
        assertEquals(DriveBackup.HealthCode.NEEDS_REAUTH,
            DriveBackup.healthFailure(DriveClient.DriveHttpException(403, "private")))
        assertEquals(DriveBackup.HealthCode.NEEDS_REAUTH,
            DriveBackup.healthFailure(GoogleAuthException("private")))
        assertEquals(DriveBackup.HealthCode.UNREACHABLE,
            DriveBackup.healthFailure(DriveClient.DriveHttpException(500, "private")))
    }

    @Test fun anEmptyIntermediatePageDoesNotHideAnExistingBackup() {
        var calls = 0
        val result = client.listPages(null) { url ->
            assertTrue(url.contains("incompleteSearch"))
            assertTrue(url.contains("spaces=appDataFolder"))
            when (calls++) {
                0 -> """{"files":[],"nextPageToken":"one+two"}"""
                1 -> {
                    assertTrue(url.contains("pageToken=one%2Btwo"))
                    """{"files":[{"name":"snapshot.mbk","id":"prior","createdTime":"yesterday"}]}"""
                }
                else -> error("Unexpected request")
            }
        }
        assertEquals("prior", result.single().id)
    }

    @Test fun incompleteListingNeverMeansNoBackup() {
        assertThrows(DriveClient.IncompleteListing::class.java) {
            client.listPages(null) { """{"files":[],"incompleteSearch":true}""" }
        }
    }

    @Test fun repeatedTokenCannotLoopOrReturnAPartialListing() {
        var calls = 0
        assertThrows(DriveClient.IncompleteListing::class.java) {
            client.listPages(null) {
                check(++calls <= 2)
                """{"files":[],"nextPageToken":"repeat"}"""
            }
        }
        assertEquals(2, calls)
    }

    @Test fun emptyPagesWithUniqueTokensAreBounded() {
        var calls = 0
        assertThrows(DriveClient.IncompleteListing::class.java) {
            client.listPages(null) {
                check(++calls <= 100)
                """{"files":[],"nextPageToken":"$calls"}"""
            }
        }
        assertEquals(100, calls)
    }

    @Test fun keyMustBeUniquePresentAndMatchBeforeDiscardingRecoveryMaterial() {
        val key = ByteArray(32) { it.toByte() }
        val expected = DriveClient.RemoteFile("a", "key", 32, "today")
        val other = expected.copy(id = "b")
        for (files in listOf(emptyList(), listOf(other), listOf(expected, other))) {
            assertFalse(DriveBackup.accountKeyMatches(files, "a", key) { error("Unexpected download") })
        }
        assertFalse(DriveBackup.accountKeyMatches(listOf(expected), "a", key) { ByteArray(32) })
        assertTrue(DriveBackup.accountKeyMatches(listOf(expected), "a", key) { key.copyOf() })
    }

    @Test fun localizedDigitsAndExactTemplateBoundaries() {
        val t = "[0+.*] 100%% (%1\$d)"
        assertTrue(DriveSignInError.matchesMultipleKeysMessage(t, "[0+.*] 100% (١٢)"))
        assertFalse(DriveSignInError.matchesMultipleKeysMessage(t, "[0+.*] 100% (12)\n"))
        assertFalse(DriveSignInError.matchesMultipleKeysMessage(t, "[0+.*] 100% (123456)"))
        assertFalse(DriveSignInError.matchesMultipleKeysMessage("x%1\$d%1\$d", "x12"))
    }

    @Test fun incompleteListingStopsAtFiveLinks() {
        var error: Throwable = DriveClient.IncompleteListing()
        repeat(6) {
            assertEquals(R.string.drive_incomplete_listing, DriveSignInError.messageResource(error))
            error = java.io.IOException(error)
        }
        assertEquals(R.string.drive_sign_in_failed, DriveSignInError.messageResource(error))
    }

    @Test fun changedListingsAndIncompleteDeletesCannotReportProtection() {
        val deleted = mutableListOf<String>()
        var plain = listOf("a", "new")
        var vaults = setOf("v")
        fun finish() = DriveBackup.finishProtection("a", setOf("v"), { plain }, { vaults }) { deleted += it }
        assertFalse(finish())
        plain = listOf("a")
        vaults = setOf("other")
        assertFalse(finish())
        assertTrue(deleted.isEmpty())
        vaults = setOf("v")
        assertFalse(finish())
        assertEquals(listOf("a"), deleted)
        assertThrows(java.io.IOException::class.java) {
            DriveBackup.finishProtection("a", vaults, { plain }, { vaults }) { throw java.io.IOException() }
        }
        assertTrue(DriveBackup.finishProtection("a", vaults, { plain }, { vaults }) { plain = emptyList() })
    }

    @Test fun restoredRulesAreReportedEvenWhenAllMessagesWereDuplicates() {
        val outcome = DriveBackup.restoreOutcome(0, 4).first
        assertEquals(R.string.drive_restore_settings_rules, DriveBackup.restoreBaseResource(outcome, 1, 0))
        assertEquals(R.string.drive_restore_settings_rules, DriveBackup.restoreBaseResource(outcome, 0, 1))
        assertEquals(R.string.drive_restore_nothing_new, DriveBackup.restoreBaseResource(outcome, 0, 0))
    }

    @Test fun readingStatusPurgesLegacyErrorAndKeepsSafeError() {
        val prefs = DriveBackup.prefs(context)
        prefs.edit().putString("last_error", "fixture").putString("last_safe_error", "safe").commit()
        assertEquals("safe", DriveBackup.status(context).lastError)
        assertFalse(prefs.contains("last_error"))
    }

    @Test fun uploadVerificationRequiresMatchingChecksumOrExactReadBack() {
        val data = "abc".toByteArray()
        val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertTrue(client.snapshotMatches(data, digest.uppercase()) { error("Unexpected download") })
        assertFalse(client.snapshotMatches(data, digest.reversed()) { error("Bad hash ignored") })
        assertTrue(client.snapshotMatches(data, "") { data.copyOf() })
        assertFalse(client.snapshotMatches(data, "") { data.copyOf(2) })
    }

    @Test fun retentionOnlyRemovesOlderOwnedSnapshotsFromAnUnambiguousListing() {
        fun file(n: Int) = DriveClient.RemoteFile("id$n", "messages-snapshot-$n.mbk", 9L, "today")
        val latest = file(3)
        fun expired(vararg items: DriveClient.RemoteFile) =
            DriveBackup.expiredSnapshots(items.toList(), latest.id, latest.name, latest.size)
        val legacy = file(0).copy(name = "legacy.mbk")
        assertEquals(listOf(file(1)), expired(latest, legacy, file(2), file(1)))
        assertTrue(expired(file(2), file(1), file(0)).isEmpty())
        assertTrue(expired(file(4), latest, file(2), file(1)).isEmpty())
        assertTrue(expired(latest, file(2), latest).isEmpty())
        assertTrue(expired(latest.copy(size = 8L), file(2), file(1)).isEmpty())
    }

    @Test fun conflictingCredentialsWarnWithoutClaimingAPendingUnlock() {
        val file = File("src/main/res/values/strings.xml").takeIf { it.isFile }
            ?: File("app/src/main/res/values/strings.xml")
        val result = file.readLines().single { it.contains("""name="restore_credential_conflict"""") }
        assertTrue(result.contains("%1\$s"))
        assertTrue(result.contains("different credential"))
        assertFalse(result.contains("pending", ignoreCase = true))
    }
}
