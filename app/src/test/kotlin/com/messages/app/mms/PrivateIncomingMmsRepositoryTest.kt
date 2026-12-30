package com.messages.app.mms

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import com.messages.core.MessageRepository
import com.messages.core.db.ConversationEntity
import com.messages.core.db.Spaces
import com.messages.core.mms.MmsPduBuilder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

class InventedCompleteMmsProvider : ContentProvider() {
    var writes = 0
    var transaction = "invented-normal"
    var threadId = 700L
    override fun onCreate() = true
    override fun insert(uri: Uri, values: ContentValues?): Uri? { writes++; return null }
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int { writes++; return 0 }
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int { writes++; return 0 }
    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val columns = projection ?: return null
        val result = MatrixCursor(columns)
        val path = uri.pathSegments
        when {
            path.isEmpty() && selectionArgs?.firstOrNull() == transaction -> result.addRow(columns.map { column -> when (column) {
                Telephony.Mms._ID -> 42L
                Telephony.Mms.TRANSACTION_ID -> transaction
                Telephony.Mms.THREAD_ID -> threadId
                Telephony.Mms.MESSAGE_BOX -> Telephony.Mms.MESSAGE_BOX_INBOX
                Telephony.Mms.MESSAGE_TYPE -> 132
                else -> null
            } }.toTypedArray())
            path == listOf("42", "addr") -> result.addRow(columns.map { column -> when (column) {
                Telephony.Mms.Addr.ADDRESS -> "+15550001111"
                Telephony.Mms.Addr.TYPE -> 137
                else -> null
            } }.toTypedArray())
            path == listOf("42", "part") -> result.addRow(columns.map { column -> when (column) {
                Telephony.Mms.Part._ID -> 1L
                Telephony.Mms.Part.CONTENT_TYPE -> "text/plain"
                Telephony.Mms.Part.NAME -> null
                Telephony.Mms.Part.TEXT -> "invented body"
                else -> null
            } }.toTypedArray())
            else -> return null
        }
        return result
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivateIncomingMmsRepositoryTest {
    @Test fun verifiedNormalPduIsStoredBeforeItsPrivateCopiesAreRemoved() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE)
        val resetPrefs = context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE)
        prefs.edit().clear().commit(); resetPrefs.edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
        val provider = Robolectric.buildContentProvider(InventedCompleteMmsProvider::class.java).create("mms").get()
        val repository = MessageRepository.get(context)
        val sender = "+15550001111"
        repository.db.conversations().upsert(ConversationEntity(threadId = 700L, address = sender, space = Spaces.NORMAL))
        val pdu = MmsPduBuilder.buildSendReq(listOf(sender),
            listOf(MmsPduBuilder.Part("text/plain", null, "invented body".toByteArray())), "invented-normal")
            .also { it[1] = 0x84.toByte() }
        val file = File(MmsTransactions.pduDir(context).apply { mkdirs() }, "mms_invented_repository.pdu").apply { writeBytes(pdu) }
        val token = MmsTransactions.register(context, file.name,
            Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}"),
            address = sender, transactionId = "invented-normal", subId = 2)
        try {
            assertNotNull(MmsTransactions.claimDownloaded(context, token))
            MmsTransactions.releaseDownload(token)
            val processor = PrivateIncomingMmsProcessor.forRepository(context, repository, ownNumbers = { null })
            assertEquals(PrivateIncomingMmsProcessor.Result.COMPLETE, processor.process(token))
            val message = requireNotNull(repository.db.messages().byMmsTransactionId("invented-normal"))
            assertEquals("invented body", message.body)
            assertEquals(42L, message.mmsId)
            assertEquals(2, message.subId)
            assertFalse(file.exists())
            assertNull(repository.db.pendingMms().byToken(token))
            assertEquals(MmsTransactions.DownloadState.Missing, MmsTransactions.inspectDownload(context, token))
            assertEquals(0, provider.writes)
            repository.db.providerRows().deleteForMessage(message.id)
            repository.db.messages().userDelete(message.id)
        } finally {
            repository.db.pendingMms().delete(token)
            repository.db.conversations().deleteByThreadId(700L, Spaces.NORMAL)
            File(context.filesDir, "mms_incoming_staged/$token.pdu").delete()
            file.delete()
            prefs.edit().clear().commit(); resetPrefs.edit().clear().commit()
            MmsTransactions.resetDownloadClaimsForTests()
        }
    }

    @Test fun identicalIdlessRedeliveriesShareOneStoredMessage() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE)
        val resetPrefs = context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE)
        val suppression = context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE)
        prefs.edit().clear().commit(); resetPrefs.edit().clear().commit(); suppression.edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
        val provider = Robolectric.buildContentProvider(InventedCompleteMmsProvider::class.java).create("mms").get()
        val repository = MessageRepository.get(context)
        val sender = "+15550001111"
        repository.db.conversations().upsert(ConversationEntity(threadId = 701L, address = sender, space = Spaces.NORMAL))
        val pdu = MmsPduBuilder.buildSendReq(listOf(sender),
            listOf(MmsPduBuilder.Part("text/plain", null, "invented body".toByteArray())), "invented-pdu")
            .also { it[1] = 0x84.toByte() }
        val identity = "V4PDU-" + MmsResetTombstones.digest(pdu)
        provider.transaction = identity
        provider.threadId = 701L
        val files = (1..2).map { File(MmsTransactions.pduDir(context).apply { mkdirs() }, "mms_idless_$it.pdu").apply { writeBytes(pdu) } }
        val tokens = files.map { file -> MmsTransactions.register(context, file.name,
            Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}"), address = sender) }
        try {
            val processor = PrivateIncomingMmsProcessor.forRepository(context, repository, ownNumbers = { null })
            for (token in tokens) {
                assertNotNull(MmsTransactions.claimDownloaded(context, token))
                MmsTransactions.releaseDownload(token)
                assertEquals(PrivateIncomingMmsProcessor.Result.COMPLETE, processor.process(token))
            }
            assertEquals(1, repository.db.messages().allInSpace(Spaces.NORMAL).count { it.mmsTransactionId == identity })
            assertTrue(files.none { it.exists() })
            assertEquals(0, provider.writes)
        } finally {
            repository.db.messages().byMmsTransactionId(identity)?.let { message ->
                repository.db.providerRows().deleteForMessage(message.id)
                repository.db.messages().userDelete(message.id)
            }
            repository.db.conversations().deleteByThreadId(701L, Spaces.NORMAL)
            tokens.forEach { token ->
                repository.db.pendingMms().delete(token)
                File(context.filesDir, "mms_incoming_staged/$token.pdu").delete()
            }
            files.forEach { it.delete() }
            prefs.edit().clear().commit(); resetPrefs.edit().clear().commit(); suppression.edit().clear().commit()
            MmsTransactions.resetDownloadClaimsForTests()
        }
    }
}
