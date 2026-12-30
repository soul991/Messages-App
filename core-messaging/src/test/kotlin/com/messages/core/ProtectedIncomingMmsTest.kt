package com.messages.core

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.messages.core.db.ConversationEntity
import com.messages.core.db.MessageEntity
import com.messages.core.db.Spaces
import com.messages.core.mms.MmsPduParser.Attachment
import com.messages.core.secret.LockedContent
import com.messages.core.secret.LockedMmsMedia
import com.messages.core.secret.LockedPduMedia
import com.messages.core.mms.MmsPduBuilder
import com.messages.core.mms.MmsPduParser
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
import java.io.File

class ProbeMmsProvider : ContentProvider() {
    var writes = 0
    override fun onCreate() = true
    override fun insert(uri: Uri, values: ContentValues?): Uri? { writes++; return null }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun getType(uri: Uri): String? = null
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProtectedIncomingMmsTest {
    private lateinit var context: Context
    private lateinit var repo: MessageRepository
    private lateinit var provider: ProbeMmsProvider
    private val group = "+15550001111;+15550002222"
    private val attachments = listOf(Attachment("audio/mp4", "voice.m4a", byteArrayOf(1, 2, 3)), Attachment("application/pdf", "note.pdf", byteArrayOf(4, 5)))
    private fun raw(text: String, transaction: String): ByteArray = MmsPduBuilder.buildSendReq(
        listOf("+15550001111"), listOf(MmsPduBuilder.Part("text/plain", null, text.toByteArray())) +
            attachments.map { MmsPduBuilder.Part(it.mimeType, it.name, it.data) }, transaction,
    ).also { it[1] = 0x84.toByte() }
    private fun parsed(text: String, transaction: String) = MmsPduParser.parseRetrieveConfStrict(raw(text, transaction))!!.attachments

    @Before fun setUp() {
        MessageRepository.resetForTests()
        TestKeyBox.install()
        context = ApplicationProvider.getApplicationContext()
        provider = Robolectric.buildContentProvider(ProbeMmsProvider::class.java).create("mms").get()
        repo = MessageRepository.get(context)
    }
    @After fun tearDown() {
        LockedContent.failRealCipherForTests = false
        LockedContent.failPendingSealForTests = false
        LockedPduMedia.failWriteForTests = false
        TestKeyBox.uninstall()
        MessageRepository.resetForTests()
    }

    private suspend fun lockGroup() {
        repo.db.conversations().upsert(ConversationEntity(threadId = -700, address = group, space = Spaces.LOCKED))
    }

    @Test fun routeSnapshotDoesNotWriteToSystemProvider() = runTest {
        lockGroup()
        assertEquals(MessageRepository.IncomingMmsRoute.LOCKED,
            repo.incomingMmsRoute("+15550002222;+15550001111"))
        assertEquals(MessageRepository.IncomingMmsRoute.NORMAL, repo.incomingMmsRoute("+15550009999"))
        assertEquals(MessageRepository.IncomingMmsRoute.UNKNOWN,
            repo.incomingMmsRoute("+15550001111;+15550003333"))
        assertEquals(MessageRepository.IncomingMmsRoute.UNKNOWN, repo.incomingMmsRoute(""))
        assertEquals(0, provider.writes)
    }

    @Test fun refreshingLockedGroupKeepsItsParticipantRouting() = runTest {
        lockGroup()
        repo.db.messages().insert(MessageEntity(threadId = -700, address = "+15550001111", body = "",
            timestamp = 2, isOutgoing = false, space = Spaces.LOCKED))
        repo.refreshConversationSummary(-700, Spaces.LOCKED)
        assertEquals(group, repo.db.conversations().byThreadId(-700, Spaces.LOCKED)?.address)
        assertEquals(MessageRepository.IncomingMmsRoute.LOCKED, repo.incomingMmsRoute(group))
        assertEquals(0, provider.writes)
    }

    @Test fun privatePduCanBeClassifiedWithoutProviderAccess() = runTest {
        lockGroup()
        fun pdu(to: List<String>) = MmsPduBuilder.buildSendReq(
            to, listOf(MmsPduBuilder.Part("text/plain", null, "invented".toByteArray())), "route",
        ).also { it[1] = 0x84.toByte() }
        assertEquals(MessageRepository.IncomingMmsRoute.LOCKED,
            repo.incomingMmsRoute(pdu(listOf("+15550002222")), "+15550001111", null))
        assertEquals(MessageRepository.IncomingMmsRoute.NORMAL,
            repo.incomingMmsRoute(pdu(listOf("+15550008888")), "+15550009999", null))
        assertEquals(MessageRepository.IncomingMmsRoute.UNKNOWN,
            repo.incomingMmsRoute(pdu(listOf("+15550003333")), "+15550001111", null))
        assertEquals(MessageRepository.IncomingMmsRoute.UNKNOWN,
            repo.incomingMmsRoute(byteArrayOf(1, 2, 3), "+15550001111", null))
        assertEquals(0, provider.writes)
    }

    @Test fun privateDispatcherProtectsLockedGroupAndRetainsAmbiguousGroup() = runTest {
        lockGroup()
        fun pdu(recipient: String, transaction: String) = MmsPduBuilder.buildSendReq(
            listOf(recipient), listOf(MmsPduBuilder.Part("text/plain", null, "invented".toByteArray()),
                MmsPduBuilder.Part("audio/mp4", "clip.m4a", byteArrayOf(1, 2, 3))), transaction,
        ).also { it[1] = 0x84.toByte() }
        val raw = pdu("+15550002222", "dispatch")
        val saved = repo.savePrivateIncomingMms(raw, "+15550001111", null, 1000, "dispatch")
            as MessageRepository.PrivateIncomingMmsResult.Saved
        val protectedFile = File(requireNotNull(saved.message.mediaUri))
        try {
            assertTrue(LockedPduMedia.verify(context, protectedFile, raw))
            assertEquals(MessageRepository.PrivateIncomingMmsResult.AlreadySaved,
                repo.savePrivateIncomingMms(raw, "+15550001111", null, 1000, "dispatch"))
            assertEquals(MessageRepository.PrivateIncomingMmsResult.Retry,
                repo.savePrivateIncomingMms(pdu("+15550003333", "ambiguous"), "+15550001111", null, 1000, "ambiguous"))
            assertNull(repo.db.messages().byMmsTransactionId("ambiguous"))
            assertEquals(0, provider.writes)
        } finally { protectedFile.delete() }
    }

    @Test fun lockedGroupIsProtectedAndRestartRetryDoesNotDuplicate() = runTest {
        lockGroup()
        val reversed = "+15550002222;+15550001111"
        val first = repo.saveProtectedIncomingMms(reversed, "+15550001111", "invented", 1000, "invented-tx", parsed("invented", "invented-tx"), raw("invented", "invented-tx"))
        assertTrue(first is MessageRepository.ProtectedMmsResult.Saved)
        val message = (first as MessageRepository.ProtectedMmsResult.Saved).message
        assertNull(message.mmsId)
        val file = File(message.mediaUri!!)
        try {
            assertTrue(LockedPduMedia.verify(context, file, raw("invented", "invented-tx")))
            assertEquals(0, provider.writes)
            MessageRepository.resetForTests()
            repo = MessageRepository.get(context)
            val second = repo.saveProtectedIncomingMms(reversed, "+15550001111", "invented", 1000, "invented-tx", parsed("invented", "invented-tx"), raw("invented", "invented-tx"))
            assertEquals(MessageRepository.ProtectedMmsResult.AlreadySaved, second)
            assertEquals(1, repo.db.messages().allInSpace(Spaces.LOCKED).count { it.mmsTransactionId == "invented-tx" })
            assertEquals(0, provider.writes)
        } finally { file.delete() }
    }

    @Test fun normalAndAmbiguousRoutesDoNotTouchSharedProviderHere() = runTest {
        lockGroup()
        assertEquals(MessageRepository.ProtectedMmsResult.NotLocked,
            repo.saveProtectedIncomingMms("+15550009999", "+15550009999", "x", 1000, "normal", parsed("x", "normal"), raw("x", "normal")))
        assertEquals(MessageRepository.ProtectedMmsResult.Unknown,
            repo.saveProtectedIncomingMms("+15550001111;+15550003333", "+15550001111", "x", 1000, "unknown", parsed("x", "unknown"), raw("x", "unknown")))
        assertEquals(0, provider.writes)
        assertNull(repo.db.messages().byMmsTransactionId("unknown"))
    }

    @Test fun carrierIdCollisionDoesNotReplaceValidLockedMedia() = runTest {
        lockGroup()
        val original = raw("same", "collision")
        val stored = repo.saveProtectedIncomingMms(group, "+15550001111", "same", 1000, "collision",
            parsed("same", "collision"), original) as MessageRepository.ProtectedMmsResult.Saved
        val file = File(stored.message.mediaUri!!)
        try {
            val replacement = original.copyOf().also { it[it.lastIndex] = 9 }
            val parts = MmsPduParser.parseRetrieveConfStrict(replacement)!!.attachments
            assertEquals(MessageRepository.ProtectedMmsResult.Unknown,
                repo.saveProtectedIncomingMms(group, "+15550001111", "same", 2000, "collision", parts, replacement))
            assertEquals(file.absolutePath, repo.db.messages().byMmsTransactionId("collision")!!.mediaUri)
            assertTrue(LockedPduMedia.verify(context, file, original))
            assertEquals(0, provider.writes)
        } finally { file.delete() }
    }

    @Test fun damagedProtectedCopyIsRebuiltWithoutDuplicatingTheMessage() = runTest {
        lockGroup()
        val first = repo.saveProtectedIncomingMms(group, "+15550001111", "invented", 1000, "repair", parsed("invented", "repair"), raw("invented", "repair"))
            as MessageRepository.ProtectedMmsResult.Saved
        val damaged = File(first.message.mediaUri!!)
        damaged.writeText("damaged invented fixture")
        var rebuilt: File? = null
        try {
            val retry = repo.saveProtectedIncomingMms(group, "+15550001111", "invented", 1000, "repair", parsed("invented", "repair"), raw("invented", "repair"))
            assertEquals(MessageRepository.ProtectedMmsResult.AlreadySaved, retry)
            rebuilt = File(repo.db.messages().byMmsTransactionId("repair")!!.mediaUri!!)
            assertTrue(LockedPduMedia.verify(context, rebuilt, raw("invented", "repair")))
            assertEquals(1, repo.db.messages().allInSpace(Spaces.LOCKED).count { it.mmsTransactionId == "repair" })
            assertEquals(0, provider.writes)
        } finally { damaged.delete(); rebuilt?.delete() }
    }

    @Test fun storageFailureDoesNotPublishOrCreateAMessage() = runTest {
        lockGroup()
        LockedPduMedia.failWriteForTests = true
        val result = runCatching { repo.saveProtectedIncomingMms(group, "+15550001111", "x", 1000, "storage-failure", parsed("x", "storage-failure"), raw("x", "storage-failure")) }
        assertTrue(result.isFailure)
        assertEquals(0, provider.writes)
        assertNull(repo.db.messages().byMmsTransactionId("storage-failure"))
    }

    @Test fun encryptionFailureDoesNotPublishOrCreateAMessage() = runTest {
        lockGroup()
        assertTrue(LockedContent.available(context))
        LockedContent.failRealCipherForTests = true
        LockedContent.failPendingSealForTests = true
        val result = runCatching { repo.saveProtectedIncomingMms(group, "+15550001111", "x", 1000, "failure", parsed("x", "failure"), raw("x", "failure")) }
        assertTrue(result.isFailure)
        assertEquals(0, provider.writes)
        assertNull(repo.db.messages().byMmsTransactionId("failure"))
    }
}
