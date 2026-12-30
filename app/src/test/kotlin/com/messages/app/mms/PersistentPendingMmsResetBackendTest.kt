package com.messages.app.mms

import android.content.Context
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.messages.core.MessageRepository
import com.messages.core.db.ConversationEntity
import com.messages.core.db.MessageEntity
import com.messages.core.db.PendingMmsEntity
import com.messages.core.db.Spaces
import com.messages.core.mms.MmsPduBuilder
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import java.io.File

class ResetProbeProvider : ContentProvider() {
    var writes = 0
    override fun onCreate() = true
    override fun insert(uri: Uri, values: ContentValues?): Uri? { writes++; return null }
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int { writes++; return 0 }
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int { writes++; return 0 }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersistentPendingMmsResetBackendTest {
    private lateinit var context: Context
    private val files = mutableListOf<File>()
    private val wapTokens = mutableListOf<String>()
    private val routes = mutableMapOf<String, DurableMmsRoute>()
    private val records = mutableSetOf<String>()
    private var wipes = 0
    private var interruptRemoval = false

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE).edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
    }

    @After fun tearDown() {
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE).edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
        files.forEach { it.delete() }
        wapTokens.forEach { token ->
            val base = File(context.filesDir, "mms_incoming_notifications/$token.wap")
            listOf("", ".bak", ".new", ".reset", ".link", ".keep", ".keep.new", ".keep.bak").forEach { File(base.path + it).delete() }
        }
    }

    private fun add(name: String, route: DurableMmsRoute): String {
        val file = File(MmsTransactions.pduDir(context).apply { mkdirs() }, "mms_reset_$name.pdu")
            .apply { writeBytes(byteArrayOf(1, 2, 3)); files += this }
        val token = MmsTransactions.register(context, file.name,
            Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}"), transactionId = "invented-$name")
        routes[token] = route
        records += token
        return token
    }

    private fun coordinator() = PendingMmsResetCoordinator(PersistentPendingMmsResetBackend(
        context, classify = { routes.getValue(it.token) },
        removeRecovery = {
            if (interruptRemoval) { interruptRemoval = false; error("invented interruption") }
            records.remove(it); true
        },
        wipe = { wipes++; true },
    ))

    private fun stageWap(transaction: String): Pair<String, ByteArray> {
        val raw = byteArrayOf(0x8c.toByte(), 0x82.toByte(), 0x98.toByte()) + transaction.toByteArray() +
            byteArrayOf(0, 0x83.toByte()) + "http://mmsc.invalid/$transaction".toByteArray() + byteArrayOf(0)
        val staged = MmsTransactions.stageIncomingNotification(context, raw) as MmsTransactions.NotificationStage.Stored
        wapTokens += staged.token
        return staged.token to raw
    }

    @Test fun startupCannotInitiateResetButResumesConfirmedPlanWithActualWipe() = runTest {
        val repository = MessageRepository.get(context)
        val token = add("opaque", DurableMmsRoute.UNKNOWN)
        repository.db.conversations().upsert(ConversationEntity(threadId = 991, address = "+15550001991", space = Spaces.LOCKED))
        assertTrue(IncomingMmsReset.run(context))
        assertTrue(files.single().exists())
        assertNotNull(repository.db.conversations().byThreadId(991, Spaces.LOCKED))
        assertTrue(MmsTransactions.beginConfirmedReset(context))
        MmsTransactions.resetDownloadClaimsForTests()
        assertTrue(IncomingMmsReset.run(context))
        assertFalse(files.single().exists())
        assertNull(repository.db.conversations().byThreadId(991, Spaces.LOCKED))
        assertNull(MmsTransactions.claimDownloaded(context, token))
        assertFalse(IncomingMmsReset.pending(context))
    }

    @Test fun cancelKeepsEveryFileAndRecoveryRecord() = runTest {
        add("locked", DurableMmsRoute.LOCKED)
        add("normal", DurableMmsRoute.NORMAL)
        assertEquals(PendingResetResult.CANCELLED, coordinator().run(false))
        assertNull(PendingMmsResetJournal(context).read())
        assertEquals(2, records.size)
        assertTrue(files.all { it.exists() })
        assertEquals(0, wipes)
        assertTrue(context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE).all.isEmpty())
    }

    @Test fun interruptedConfirmedResetResumesAndKeepsNormalPending() = runTest {
        val locked = add("locked", DurableMmsRoute.LOCKED)
        val unknown = add("unknown", DurableMmsRoute.UNKNOWN)
        val normal = add("normal", DurableMmsRoute.NORMAL)
        interruptRemoval = true
        assertEquals(PendingResetResult.RETRY, coordinator().run(true))
        assertEquals(0, wipes)
        MmsTransactions.resetDownloadClaimsForTests()
        assertEquals(PendingResetResult.COMPLETE, coordinator().run(true))
        assertEquals(setOf(normal), records)
        assertNull(MmsTransactions.claimDownloaded(context, locked))
        assertNull(MmsTransactions.claimDownloaded(context, unknown))
        assertNotNull(MmsTransactions.claimDownloaded(context, normal))
        assertFalse(files[0].exists()); assertFalse(files[1].exists()); assertTrue(files[2].exists())
        assertEquals(1, wipes)
        assertNull(PendingMmsResetJournal(context).read())
        assertTrue(MmsResetTombstones(context).blocks("invented-locked", null))
        assertTrue(MmsResetTombstones(context).blocks("invented-unknown", null))
        assertFalse(MmsResetTombstones(context).blocks("invented-normal", null))
        assertFalse(MmsResetTombstones(context).recordedForToken(locked))
        assertFalse(MmsResetTombstones(context).recordedForToken(unknown))
    }

    @Test fun resetKeepsAnUnknownItemWhenNoStableRedeliveryIdentityExists() = runTest {
        val token = add("no_identity", DurableMmsRoute.UNKNOWN)
        val prefs = context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE)
        val json = org.json.JSONObject(requireNotNull(prefs.getString(token, null))).apply { remove("transactionId") }
        assertTrue(prefs.edit().putString(token, json.toString()).commit())
        assertEquals(PendingResetResult.RETRY, coordinator().run(true))
        assertTrue(files.single().exists())
        assertTrue(token in records)
        assertEquals(0, wipes)
        assertNotNull(PendingMmsResetJournal(context).read())
    }

    @Test fun downloadRegisteredDuringWipeIsHandledBeforeResetFinishes() = runTest {
        add("before_locked", DurableMmsRoute.LOCKED)
        val normal = add("before_normal", DurableMmsRoute.NORMAL)
        var late: String? = null
        val backend = PersistentPendingMmsResetBackend(context,
            classify = { routes.getValue(it.token) },
            removeRecovery = { records.remove(it); true },
            wipe = {
                wipes++
                if (late == null) late = add("during_wipe", DurableMmsRoute.UNKNOWN)
                true
            },
        )
        assertEquals(PendingResetResult.RETRY, PendingMmsResetCoordinator(backend).run(true))
        assertNotNull(late)
        assertEquals(PendingMmsResetJournal.DELETE, PendingMmsResetJournal(context).read()!!.dispositions[late])
        assertEquals(PendingResetResult.COMPLETE, PendingMmsResetCoordinator(backend).run(true))
        assertEquals(setOf(normal), records)
        assertTrue(files[1].exists())
        assertFalse(files.last().exists())
        assertTrue(MmsResetTombstones(context).blocks("invented-during_wipe", null))
        assertEquals(2, wipes)
    }

    @Test fun resetPreservesLinkedNormalNotificationAndSuppressesUnknownRedelivery() = runTest {
        val normal = add("linked_normal", DurableMmsRoute.NORMAL)
        val (normalWap, _) = stageWap("invented-linked_normal")
        assertTrue(MmsTransactions.linkIncomingNotification(context, normalWap, normal))
        val (unknownWap, unknownRaw) = stageWap("invented-unlinked")
        assertEquals(PendingResetResult.COMPLETE, coordinator().run(true))
        assertTrue(files.single().exists())
        val retained = requireNotNull(PrivateWapQueue(context).read(normalWap))
        assertEquals(normal, retained.downloadToken)
        assertTrue(retained.resetKept)
        retained.pdu.fill(0)
        assertNull(PrivateWapQueue(context).read(unknownWap))
        assertTrue(MmsResetTombstones(context).blocks(null, null, unknownWap))
        assertEquals(MmsTransactions.NotificationStage.Suppressed, MmsTransactions.stageIncomingNotification(context, unknownRaw))
    }

    @Test fun normalNotificationArrivingBeforeSealGetsDurableKeepDecision() = runTest {
        val normal = add("during_reset_normal", DurableMmsRoute.NORMAL)
        val backend = PersistentPendingMmsResetBackend(context,
            classify = { routes.getValue(it.token) }, removeRecovery = { records.remove(it); true }, wipe = { wipes++; true })
        assertTrue(backend.beginOrResume())
        val (wap, _) = stageWap("invented-during_reset_normal")
        assertTrue(MmsTransactions.linkIncomingNotification(context, wap, normal))
        assertEquals(PendingResetResult.COMPLETE, PendingMmsResetCoordinator(backend).run(true))
        val retained = requireNotNull(PrivateWapQueue(context).read(wap))
        assertTrue(retained.duringReset)
        assertTrue(retained.resetKept)
        assertEquals(normal, retained.downloadToken)
        retained.pdu.fill(0)
        assertTrue(files.single().exists())
    }

    @Test fun interruptedNotificationDiscardRemainsSuppressedAfterRestart() = runTest {
        val (wap, raw) = stageWap("invented-interrupted")
        val backend = PersistentPendingMmsResetBackend(context,
            classify = { DurableMmsRoute.UNKNOWN }, removeRecovery = { true }, wipe = { wipes++; true })
        assertTrue(backend.beginOrResume())
        for (token in backend.unclassified()) assertTrue(backend.recordDisposition(token, true))
        assertTrue(backend.sealPlan())
        val planToken = "w$wap"
        assertTrue(MmsResetTombstones(context).record(planToken, "invented-interrupted", null, wap))
        assertTrue(MmsTransactions.discardNotificationForConfirmedReset(context, planToken))
        assertEquals(PendingResetResult.COMPLETE, PendingMmsResetCoordinator(backend).run(true))
        assertFalse(MmsResetTombstones(context).recordedForToken(planToken))
        assertEquals(MmsTransactions.NotificationStage.Suppressed, MmsTransactions.stageIncomingNotification(context, raw))
    }

    @Test fun unrelatedNotificationCannotBorrowNormalDownloadIdentity() = runTest {
        val normal = add("link_owner", DurableMmsRoute.NORMAL)
        val (wap, _) = stageWap("different-transaction")
        assertFalse(MmsTransactions.linkIncomingNotification(context, wap, normal))
        assertEquals(PendingResetResult.COMPLETE, coordinator().run(true))
        assertTrue(files.single().exists())
        assertNull(PrivateWapQueue(context).read(wap))
        assertTrue(MmsResetTombstones(context).blocks(null, null, wap))
    }

    @Test fun notificationArrivingDuringWipeIsRecordedBeforeResetFinishes() = runTest {
        var late: Pair<String, ByteArray>? = null
        val backend = PersistentPendingMmsResetBackend(context,
            classify = { DurableMmsRoute.UNKNOWN }, removeRecovery = { true },
            wipe = {
                wipes++
                if (late == null) late = stageWap("invented-wap-during-wipe")
                true
            })
        assertEquals(PendingResetResult.RETRY, PendingMmsResetCoordinator(backend).run(true))
        val (token, raw) = requireNotNull(late)
        assertTrue(requireNotNull(PrivateWapQueue(context).read(token)).duringReset)
        assertEquals(PendingResetResult.COMPLETE, PendingMmsResetCoordinator(backend).run(true))
        assertNull(PrivateWapQueue(context).read(token))
        assertEquals(MmsTransactions.NotificationStage.Suppressed, MmsTransactions.stageIncomingNotification(context, raw))
    }

    @Test fun repositoryBackendClassifiesInventedPdusAndDeletesOnlyMarkedQueueRows() = runTest {
        val provider = Robolectric.buildContentProvider(ResetProbeProvider::class.java).create("mms").get()
        val repository = MessageRepository.get(context)
        val threadId = -485027L
        val lockedAddress = "+15550001111;+15550002222"
        repository.db.conversations().upsert(ConversationEntity(threadId = threadId, address = lockedAddress, space = Spaces.LOCKED))
        suspend fun addPdu(label: String, sender: String, recipient: String): String {
            val token = add(label, DurableMmsRoute.UNKNOWN)
            val file = files.last()
            file.writeBytes(MmsPduBuilder.buildSendReq(listOf(recipient),
                listOf(MmsPduBuilder.Part("text/plain", null, "invented".toByteArray())), label).also { it[1] = 0x84.toByte() })
            val prefs = context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE)
            val json = org.json.JSONObject(requireNotNull(prefs.getString(token, null))).put("address", sender)
            assertTrue(prefs.edit().putString(token, json.toString()).commit())
            assertNotNull(MmsTransactions.claimDownloaded(context, token))
            MmsTransactions.releaseDownload(token)
            repository.db.pendingMms().insert(PendingMmsEntity(token, file.name, 1L, "STAGED"))
            return token
        }
        val locked = addPdu("repo_locked", "+15550001111", "+15550002222")
        val unknown = addPdu("repo_unknown", "+15550001111", "+15550003333")
        val normal = addPdu("repo_normal", "+15550009999", "+15550008888")
        val unknownPdu = files[1].readBytes()
        val unknownDigest = MmsResetTombstones.digest(unknownPdu)
        val prefs = context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE)
        val unknownJson = org.json.JSONObject(requireNotNull(prefs.getString(unknown, null))).apply { remove("transactionId") }
        assertTrue(prefs.edit().putString(unknown, unknownJson.toString()).commit())
        try {
            val backend = PersistentPendingMmsResetBackend.forRepository(context, repository, ownNumbers = { null }, wipe = { wipes++; true })
            assertEquals(PendingResetResult.CANCELLED, PendingMmsResetCoordinator(backend).run(false))
            assertTrue(files.all { it.exists() })
            assertTrue(backend.beginOrResume())
            for (token in backend.unclassified()) {
                assertTrue(backend.recordDisposition(token, backend.route(token) != DurableMmsRoute.NORMAL))
            }
            assertTrue(backend.sealPlan())
            val interrupted = requireNotNull(backend.nextDeletion())
            val interruptedRecord = requireNotNull(MmsTransactions.resetDownloadSnapshot(context)?.singleOrNull { it.token == interrupted })
            val interruptedPdu = requireNotNull(PersistentPendingMmsResetBackend.loadPdu(context, interruptedRecord))
            val interruptedHash = MmsResetTombstones.digest(interruptedPdu).also { interruptedPdu.fill(0) }
            assertTrue(MmsResetTombstones(context).record(interrupted, interruptedRecord.transactionId, interruptedHash))
            assertTrue(MmsTransactions.discardForConfirmedReset(context, interrupted))
            assertNotNull(repository.db.pendingMms().byToken(interrupted)) // Crash before queue deletion.
            MmsTransactions.resetDownloadClaimsForTests()
            val resumed = PersistentPendingMmsResetBackend.forRepository(context, repository, ownNumbers = { null }, wipe = { wipes++; true })
            assertEquals(PendingResetResult.COMPLETE, PendingMmsResetCoordinator(resumed).run(true))
            assertNull(repository.db.pendingMms().byToken(locked))
            assertNull(repository.db.pendingMms().byToken(unknown))
            assertNotNull(repository.db.pendingMms().byToken(normal))
            assertFalse(files[0].exists()); assertFalse(files[1].exists()); assertTrue(files[2].exists())
            assertTrue(MmsResetTombstones(context).blocks(null, unknownDigest))
            assertEquals(0, provider.writes)
            assertEquals(1, wipes)
            val redelivery = add("repo_redelivery", DurableMmsRoute.UNKNOWN)
            files.last().writeBytes(unknownPdu)
            assertNotNull(MmsTransactions.claimDownloaded(context, redelivery))
            MmsTransactions.releaseDownload(redelivery)
            val processor = PrivateIncomingMmsProcessor.forRepository(context, repository, ownNumbers = { null })
            assertEquals(PrivateIncomingMmsProcessor.Result.COMPLETE, processor.process(redelivery))
            assertFalse(files.last().exists())
            assertNull(repository.db.pendingMms().byToken(redelivery))
            assertEquals(0, provider.writes)
        } finally {
            repository.db.pendingMms().delete(locked)
            repository.db.pendingMms().delete(unknown)
            repository.db.pendingMms().delete(normal)
            repository.db.conversations().deleteByThreadId(threadId, Spaces.LOCKED)
        }
    }

    @Test fun resetPreservesVerifiedNormalMessageWhenPduCleanupWasInterrupted() = runTest {
        val repository = MessageRepository.get(context)
        val token = add("verified_normal", DurableMmsRoute.NORMAL)
        val record = requireNotNull(MmsTransactions.claimDownloaded(context, token))
        MmsTransactions.releaseDownload(token)
        val id = repository.db.messages().insert(MessageEntity(threadId = 8945, address = "+15550009999",
            body = "invented", timestamp = 1, isOutgoing = false, space = Spaces.NORMAL,
            mmsTransactionId = MmsTransactions.receiveTransactionId(record)))
        val journal = MmsVerificationJournal(repository.db.pendingMms())
        try {
            assertTrue(journal.stage(token, record.fileName, record.createdAt))
            assertTrue(journal.markVerified(token, id, byteArrayOf(1, 2, 3)))
            assertTrue(files.single().delete()) // Crash after both PDU copies were removed.
            val backend = PersistentPendingMmsResetBackend.forRepository(context, repository, ownNumbers = { null }, wipe = { wipes++; true })
            assertEquals(PendingResetResult.COMPLETE, PendingMmsResetCoordinator(backend).run(true))
            assertTrue(journal.read(token) is MmsVerificationJournal.Entry.Verified)
            assertNotNull(repository.db.messages().byId(id))
            assertTrue(MmsTransactions.pendingDownloads(context).any { it.token == token })
        } finally {
            repository.db.pendingMms().delete(token)
            repository.db.messages().userDelete(id)
        }
    }

    @Test fun resetPreservesNormalMessageAfterRoomCheckpointWasRemoved() = runTest {
        val repository = MessageRepository.get(context)
        val token = add("normal_cleanup_marker", DurableMmsRoute.NORMAL)
        val record = requireNotNull(MmsTransactions.claimDownloaded(context, token))
        val id = repository.db.messages().insert(MessageEntity(threadId = 8946, address = "+15550009999",
            body = "invented", timestamp = 1, isOutgoing = false, space = Spaces.NORMAL,
            mmsTransactionId = MmsTransactions.receiveTransactionId(record)))
        val journal = MmsVerificationJournal(repository.db.pendingMms())
        try {
            assertTrue(journal.stage(token, record.fileName, record.createdAt))
            assertTrue(journal.markVerified(token, id, byteArrayOf(1, 2, 3)))
            val entry = journal.read(token) as MmsVerificationJournal.Entry.Verified
            assertTrue(files.single().delete())
            assertTrue(MmsTransactions.markVerifiedFilesRemoved(context, token, id, entry.sha256))
            assertTrue(journal.finish(token, id, entry.sha256))
            MmsTransactions.releaseDownload(token) // Simulated interruption before authority removal.
            val backend = PersistentPendingMmsResetBackend.forRepository(context, repository, ownNumbers = { null }, wipe = { wipes++; true })
            assertEquals(PendingResetResult.COMPLETE, PendingMmsResetCoordinator(backend).run(true))
            assertNotNull(repository.db.messages().byId(id))
            val remaining = MmsTransactions.pendingDownloads(context).single { it.token == token }
            assertEquals(id, remaining.cleanupMessageId)
        } finally {
            MmsTransactions.releaseDownload(token)
            repository.db.pendingMms().delete(token)
            repository.db.messages().userDelete(id)
        }
    }
}
