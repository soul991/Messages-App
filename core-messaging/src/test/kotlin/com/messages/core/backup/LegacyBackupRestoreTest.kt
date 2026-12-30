package com.messages.core.backup

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.messages.core.MessageRepository
import com.messages.core.secret.TestKeyBox
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Simulates Android returning dummy content://sms/0 when the app lacks default-SMS role. */
class DummyZeroSmsProvider : ContentProvider() {
    override fun onCreate() = true
    override fun insert(uri: Uri, values: ContentValues?): Uri = Uri.parse("content://sms/0")
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun getType(uri: Uri): String? = null
}

/** A v1-era JSON fixture with later optional fields absent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LegacyBackupRestoreTest {
    @Before fun setUp() { MessageRepository.resetForTests(); TestKeyBox.install() }
    @After fun tearDown() { TestKeyBox.uninstall() }

    @Test fun oldBackupStillRestoresAndIsIdempotent() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fixture = """
          {"formatVersion":1,"exportedAtMillis":1700000000000,"sensitivity":"DEFAULT",
           "otpAutoDelete":false,"hidePreviews":false,"patternLibraryVersion":0,
           "rules":[],"reputations":[],"conversationPrefs":[],
           "messages":[{"address":"+15550001111","body":"invented old backup message",
             "timestamp":1700000000000,"isOutgoing":false,"read":true,"category":"INBOX",
             "dangerous":false,"fraudWarning":false,"protectedLabel":"NONE","score":0,
             "matchedPatternIds":"","matchedComboIds":"","explanations":"","starred":false}]}
        """.trimIndent()
        val first = BackupManager.import(context, fixture).getOrThrow()
        assertEquals(1, first.messagesRestored)
        val second = BackupManager.import(context, fixture).getOrThrow()
        assertEquals(0, second.messagesRestored)
        val rows = MessageRepository.get(context).db.messages().allMessages()
        assertEquals(1, rows.count { it.body == "invented old backup message" })
        assertTrue(MessageRepository.get(context).db.pendingMms().all().isEmpty())
    }
    @Test fun privatePendingPduIsNotIncludedInExplicitBackup() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = java.io.File(context.filesDir, "pending_mms").apply { mkdirs() }
        val pending = java.io.File(directory, "invented-pending.pdu")
        val marker = "INVENTED_PENDING_AUDIO_FIXTURE_4a7d"
        pending.writeText(marker)
        try {
            val backup = BackupManager.export(context, BackupManager.ExportOptions(includeMedia = true))
            assertFalse(backup.contains(marker))
            assertFalse(backup.contains(java.util.Base64.getEncoder().encodeToString(marker.toByteArray())))
            assertFalse(backup.contains(pending.name))
        } finally { pending.delete(); directory.delete() }
    }

    @Test fun dummyZeroProviderIdDoesNotCauseRestoreConflict() = runTest {
        Robolectric.buildContentProvider(DummyZeroSmsProvider::class.java).create("sms")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fixture = """
          {"formatVersion":1,"exportedAtMillis":1700000000000,"sensitivity":"DEFAULT",
           "otpAutoDelete":false,"hidePreviews":false,"patternLibraryVersion":1,
           "rules":[],"reputations":[],"conversationPrefs":[],
           "messages":[
             {"address":"+15550191111","body":"first invented non-default restore",
              "timestamp":1700000001000,"isOutgoing":false,"read":true,"category":"INBOX",
              "dangerous":false,"fraudWarning":false,"protectedLabel":"NONE","score":0,
              "matchedPatternIds":"","matchedComboIds":"","explanations":"","starred":false},
             {"address":"+15550192222","body":"second invented non-default restore",
              "timestamp":1700000002000,"isOutgoing":false,"read":true,"category":"INBOX",
              "dangerous":false,"fraudWarning":false,"protectedLabel":"NONE","score":0,
              "matchedPatternIds":"","matchedComboIds":"","explanations":"","starred":false}
           ]}
        """.trimIndent()
        val stats = BackupManager.import(context, fixture).getOrThrow()
        assertEquals(2, stats.messagesRestored)
        val rows = MessageRepository.get(context).db.messages().allMessages()
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.smsId == null })
    }
}
