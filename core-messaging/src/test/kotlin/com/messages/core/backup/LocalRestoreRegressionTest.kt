package com.messages.core.backup

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import com.messages.core.MessageRepository
import com.messages.core.db.MessageEntity
import com.messages.core.db.SenderReputationEntity
import com.messages.core.db.UserRuleEntity
import com.messages.core.secret.TestKeyBox
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalRestoreRegressionTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Before fun setUp() {
        MessageRepository.resetForTests()
        TestKeyBox.install()
    }

    @After fun tearDown() { TestKeyBox.uninstall() }

    @Test fun localArchiveIncludesOrdinaryMediaAndSurvivesRepeatedImport() = runTest {
        val db = MessageRepository.get(context).db
        val image = File(context.filesDir, "fixture.jpg")
        val bytes = byteArrayOf(4, 9, 1)
        image.writeBytes(bytes)
        db.messages().insert(
            MessageEntity(
                threadId = 1, address = "Fixture", body = "image", timestamp = 1234L,
                isOutgoing = false, mediaUri = image.path, mediaMimeType = "image/jpeg",
            ),
        )
        val uri = Uri.parse("content://fixture/test.mbk")
        val archive = ByteArrayOutputStream()
        val resolver = shadowOf(context.contentResolver)
        resolver.registerOutputStream(uri, archive)
        resolver.registerInputStreamSupplier(uri) { archive.toByteArray().inputStream() }
        val password = "synthetic archive test".toCharArray()
        LocalArchive.export(context, uri, password).getOrThrow()
        assertEquals(true, LocalArchive.isEncrypted(context, uri))
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { db.clearAllTables() }
        assertTrue(image.delete())
        assertTrue(LocalArchive.import(context, uri, "wrong".toCharArray()).isFailure)
        assertTrue(db.messages().allMessages().isEmpty())
        assertEquals(1, LocalArchive.import(context, uri, password).getOrThrow().messagesRestored)
        assertEquals(0, LocalArchive.import(context, uri, password).getOrThrow().messagesRestored)
        val row = db.messages().allMessages().single()
        assertEquals("image/jpeg", row.mediaMimeType)
        assertArrayEquals(bytes, File(requireNotNull(row.mediaUri)).readBytes())
    }

    @Test fun missingMediaCannotProduceASuccessfulLocalArchive() = runTest {
        val db = MessageRepository.get(context).db
        db.messages().insert(
            MessageEntity(
                threadId = 1, address = "Fixture", body = "missing", timestamp = 2345L,
                isOutgoing = false, mediaUri = File(context.filesDir, "missing.jpg").path,
                mediaMimeType = "image/jpeg",
            ),
        )
        val uri = Uri.parse("content://fixture/missing.mbk")
        val archive = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStream(uri, archive)
        val result = LocalArchive.export(context, uri, "synthetic archive test".toCharArray())
        assertTrue(result.isFailure)
        assertEquals(0, archive.size())
    }

    @Test fun strictCheckpointHonoursMediaAndSpamSelections() = runTest {
        val db = MessageRepository.get(context).db
        db.messages().insert(
            MessageEntity(
                threadId = 1, address = "Fixture", body = "missing", timestamp = 2345L,
                isOutgoing = false, mediaUri = File(context.filesDir, "missing.jpg").path,
                mediaMimeType = "image/jpeg", category = "SPAM",
            ),
        )
        val options = BackupManager.ExportOptions(upTo = 2345L, requireComplete = true, includeMedia = true)
        val failure = runCatching { BackupManager.export(context, options) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        var count = 0
        BackupManager.export(context, options.copy(includeMedia = false)) { _, total -> count = total }
        assertEquals(1, count)
        BackupManager.export(context, options.copy(spamMode = BackupManager.SpamMode.OFF)) { _, _ ->
            fail("Excluded spam was exported")
        }
        BackupManager.export(context, options.copy(upTo = 2344L)) { _, _ ->
            fail("Newer message was exported")
        }
        Unit
    }

    @Test fun restoreFillsMissingPreferencesButKeepsExplicitLocalChoices() = runTest {
        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        settings.edit().putBoolean("otp_auto_delete", false).putString("sensitivity", "STRICT").apply()
        val backup = BackupManager.export(context)
        settings.edit().clear().putBoolean("hide_previews", true).putString("sensitivity", "RELAXED").apply()
        BackupManager.import(context, backup).getOrThrow()
        assertTrue(settings.getBoolean("hide_previews", false))
        assertEquals("RELAXED", settings.getString("sensitivity", null))
        assertTrue(settings.contains("otp_auto_delete"))
        assertFalse(settings.getBoolean("otp_auto_delete", true))
        val newerBackup = BackupManager.export(context)
        settings.edit().putBoolean("hide_previews", false).apply()
        BackupManager.import(context, newerBackup).getOrThrow()
        assertFalse(settings.getBoolean("hide_previews", true))
    }

    @Test fun malformedImportedPatternPackFailsBeforeAnyMutation() = runTest {
        val db = MessageRepository.get(context).db
        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        settings.edit()
            .putString("sensitivity", "STRICT")
            .putBoolean("otp_auto_delete", false)
            .putBoolean("hide_previews", true)
            .apply()
        db.messages().insert(
            MessageEntity(
                threadId = 1, address = "Existing", body = "keep", timestamp = 100L,
                isOutgoing = false,
            ),
        )
        db.userRules().insert(
            UserRuleEntity(
                position = 0, kind = "ALLOW", target = "SENDER",
                pattern = "Existing", category = "INBOX",
            ),
        )
        db.reputation().upsert(
            SenderReputationEntity(
                address = "Existing", score = 1,
                userMarkedSpamCount = 0, userMarkedNotSpamCount = 1,
            ),
        )

        val candidate = BackupManager.BackupFile(
            formatVersion = BackupManager.FORMAT_VERSION,
            exportedAtMillis = 200L,
            sensitivity = "RELAXED",
            otpAutoDelete = true,
            hidePreviews = false,
            patternLibraryVersion = 1,
            rules = listOf(
                BackupManager.BackupRule(
                    position = 1, kind = "BLOCK", target = "SENDER",
                    pattern = "IncomingRule", category = "SPAM",
                ),
            ),
            reputations = listOf(
                BackupManager.BackupReputation(
                    address = "IncomingSender", score = -5,
                    userMarkedSpamCount = 2, userMarkedNotSpamCount = 0,
                ),
            ),
            messages = listOf(
                BackupManager.BackupMessage(
                    address = "IncomingSender", body = "should not import", timestamp = 200L,
                    isOutgoing = false, read = false, category = "INBOX",
                    dangerous = false, fraudWarning = false, protectedLabel = "NONE",
                    score = 0, matchedPatternIds = "", matchedComboIds = "",
                    explanations = "", starred = false,
                ),
            ),
            conversationPrefs = emptyList(),
        )
        val json = Json { encodeDefaults = true }
        val packFile = File(context.filesDir, "patterns_imported.json")
        for (badPack in listOf("{not json", """{"version":1,"patterns":[]}""")) {
            val encoded = json.encodeToString(
                BackupManager.BackupFile.serializer(),
                candidate.copy(importedPatternPack = badPack),
            )
            val result = BackupManager.import(context, encoded)
            val err = result.exceptionOrNull()
            assertTrue(err is BackupManager.MalformedBackupException)
            assertTrue(err?.message.orEmpty().contains("pattern pack", ignoreCase = true))
            assertEquals(1, db.messages().allMessages().size)
            assertEquals("Existing", db.messages().allMessages().single().address)
            assertEquals(1, db.userRules().all().size)
            assertEquals("Existing", db.userRules().all().single().pattern)
            assertNull(db.reputation().forSender("IncomingSender"))
            assertEquals("STRICT", settings.getString("sensitivity", null))
            assertFalse(settings.getBoolean("otp_auto_delete", true))
            assertTrue(settings.getBoolean("hide_previews", false))
            assertFalse(packFile.exists())
        }
    }

    @Test fun restoreReusesExistingProviderSmsIdInsteadOfInsertingDuplicate() = runTest {
        val existingId = 42L
        var queryCalls = 0
        var insertCalls = 0
        val fakeSmsProvider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun insert(uri: Uri, values: ContentValues?): Uri? {
                insertCalls++
                return Uri.parse("content://sms/99")
            }
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor {
                queryCalls++
                assertEquals("${Telephony.Sms.DATE} = ? AND ${Telephony.Sms.TYPE} = ?", selection)
                val cursor = MatrixCursor(arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.ADDRESS))
                if (selectionArgs?.toList() == listOf("555000", Telephony.Sms.MESSAGE_TYPE_INBOX.toString())) {
                    cursor.addRow(arrayOf(98001L, "Already present in provider", "OTHER"))
                    cursor.addRow(arrayOf(existingId + 1, "Already present in provider", "+15550001111"))
                    cursor.addRow(arrayOf(existingId, "Already present in provider", "+1 (555) 000-1111"))
                    cursor.addRow(arrayOf(existingId + 2, null, "+15550001111"))
                }
                return cursor
            }
        }
        ShadowContentResolver.registerProviderInternal("sms", fakeSmsProvider)

        val found = BackupManager.findExistingProviderSmsId(
            context, "+15550001111", 555_000L, Telephony.Sms.MESSAGE_TYPE_INBOX, "Already present in provider",
        )
        assertEquals(existingId, found)
        assertNull(
            BackupManager.findExistingProviderSmsId(
                context, "+15550001111", 555_000L, Telephony.Sms.MESSAGE_TYPE_INBOX, "Different body",
            ),
        )
        assertEquals(2, queryCalls)
        assertEquals(0, insertCalls)

        val backup = BackupManager.json.encodeToString(
            BackupManager.BackupFile.serializer(),
            BackupManager.BackupFile(
                formatVersion = BackupManager.FORMAT_VERSION,
                exportedAtMillis = 600_000L,
                sensitivity = "DEFAULT",
                otpAutoDelete = false,
                hidePreviews = false,
                patternLibraryVersion = 1,
                rules = emptyList(),
                reputations = emptyList(),
                conversationPrefs = emptyList(),
                messages = listOf(
                    BackupManager.BackupMessage(
                        address = "+15550001111",
                        body = "Already present in provider",
                        timestamp = 555_000L,
                        isOutgoing = false,
                        read = true,
                        category = "INBOX",
                        dangerous = false,
                        fraudWarning = false,
                        protectedLabel = "NONE",
                        score = 0,
                        matchedPatternIds = "",
                        matchedComboIds = "",
                        explanations = "",
                        starred = false,
                    ),
                ),
            ),
        )
        val stats = BackupManager.import(context, backup).getOrThrow()
        assertEquals(1, stats.messagesRestored)
        assertEquals(3, queryCalls)
        assertEquals(existingId + 2, BackupManager.findExistingProviderSmsId(
            context, "+15550001111", 555_000L, Telephony.Sms.MESSAGE_TYPE_INBOX, "",
        ))
        assertNull(BackupManager.findExistingProviderSmsId(
            context, "+15550001111", 555_000L, Telephony.Sms.MESSAGE_TYPE_SENT, "Already present in provider",
        ))
        assertEquals(0, insertCalls)
        val db = MessageRepository.get(context).db
        assertEquals(existingId, db.messages().allMessages().single().smsId)
    }

    @Test fun duplicateKeyKeepsDirectionAndSenderIdentity() {
        fun key(address: String, sent: Boolean = false) = BackupManager.messageKey(address, 123L, sent, "")
        assertEquals(key("+1 (555) 010-0100"), key("+15550100100"))
        assertFalse(key("AD-BANK") == key("ADBANK"))
        assertFalse(key("123") == key("123", true))
        assertFalse(key("+123") == key("123"))
    }

    @Test fun boundedEncoderRejectsOversizedUtf8BeforeReturningAString() {
        val value = BackupManager.LockedPayload(emptyList(), lockedAddresses = listOf("漢".repeat(100)))
        val result = runCatching {
            BackupManager.encodeBounded(BackupManager.LockedPayload.serializer(), value, 250,
                BackupManager.ExportFailureReason.LOCKED_CHATS_TOO_LARGE)
        }
        assertTrue(result.exceptionOrNull() is BackupManager.ExportLimitException)
    }

    @Test fun strictBackupRefusesOrphanedPendingBlob() = runTest {
        val blob = com.messages.core.secret.SecretSpace.pendingBlobFile(context)
        blob.writeBytes(byteArrayOf(1))
        try {
            val failure = runCatching {
                BackupManager.export(context, BackupManager.ExportOptions(requireComplete = true))
            }.exceptionOrNull()
            assertEquals(BackupManager.ExportFailureReason.LOCKED_CHATS_UNAVAILABLE,
                (failure as BackupManager.ExportLimitException).reason)
        } finally {
            blob.delete()
        }
    }

    @Test fun equalTimestampMediaAndRepeatedRulesSurviveExactlyOnce() = runTest {
        val db = MessageRepository.get(context).db
        for (i in 1..2) {
            val image = File(context.filesDir, "media$i.jpg").apply { writeBytes(byteArrayOf(i.toByte())) }
            db.messages().insert(MessageEntity(threadId = 1, address = "Fixture", body = "",
                timestamp = 2200L, isOutgoing = false, mediaUri = image.path, mediaMimeType = "image/jpeg"))
        }
        val codec = BackupManager.BackupFile.serializer()
        val backup = BackupManager.json.decodeFromString(codec, BackupManager.export(context,
            BackupManager.ExportOptions(requireComplete = true, includeMedia = true)))
        val rule = BackupManager.BackupRule(1, "BLOCK", "SENDER", "Fixture", "SPAM")
        val encoded = BackupManager.json.encodeToString(codec, backup.copy(rules = listOf(rule, rule)))
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { db.clearAllTables() }
        assertEquals(2, BackupManager.import(context, encoded).getOrThrow().messagesRestored)
        assertEquals(0, BackupManager.import(context, encoded).getOrThrow().messagesRestored)
        assertEquals(1, db.userRules().all().size)
        assertEquals(listOf(1, 2), db.messages().allMessages().map {
            File(requireNotNull(it.mediaUri)).readBytes().single().toInt()
        }.sorted())
    }

    @Test fun mediaExcludedMmsKeepsItsTransportAcrossRepeatedBackups() = runTest {
        val db = MessageRepository.get(context).db
        db.messages().insert(MessageEntity(threadId = 1, mmsId = 22, address = "Fixture", body = "Caption",
            timestamp = 3300L, isOutgoing = false, mediaUri = "content://mms/part/22"))
        val options = BackupManager.ExportOptions(includeMedia = false, requireComplete = true)
        val encoded = BackupManager.export(context, options)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { db.clearAllTables() }
        assertEquals(1, BackupManager.import(context, encoded).getOrThrow().messagesRestored)
        assertEquals(0, BackupManager.import(context, encoded).getOrThrow().messagesRestored)
        assertNull(db.messages().allMessages().single().smsId)
        val again = BackupManager.json.decodeFromString(BackupManager.BackupFile.serializer(),
            BackupManager.export(context, options))
        assertTrue(again.messages.single().isMms)
        assertNull(again.messages.single().mediaFileName)
    }
}
