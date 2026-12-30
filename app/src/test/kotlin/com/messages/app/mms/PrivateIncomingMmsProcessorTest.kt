package com.messages.app.mms

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.messages.core.MessageRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivateIncomingMmsProcessorTest {
    private lateinit var context: Context
    private lateinit var journal: MmsVerificationJournal
    private lateinit var dao: com.messages.core.db.PendingMmsDao
    private val files = mutableListOf<File>()
    private val tokens = mutableListOf<String>()
    private val wapTokens = mutableListOf<String>()
    private val saved = mutableMapOf<String, Long>()
    private var attempts = 0
    private var failSave = false
    private var crashAt: PrivateIncomingMmsProcessor.Step? = null

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE).edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
        dao = MessageRepository.get(context).db.pendingMms()
        journal = MmsVerificationJournal(dao)
    }

    @After fun tearDown() = runTest {
        tokens.forEach { token ->
            dao.delete(token)
            File(context.filesDir, "mms_incoming_staged/$token.pdu").delete()
        }
        files.forEach { it.delete() }
        wapTokens.forEach { token ->
            val base = File(context.filesDir, "mms_incoming_notifications/$token.wap")
            listOf("", ".bak", ".new", ".reset", ".link", ".keep", ".keep.new", ".keep.bak").forEach { File(base.path + it).delete() }
        }
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE).edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
    }

    private fun add(name: String): String {
        val file = File(MmsTransactions.pduDir(context).apply { mkdirs() }, "mms_processor_$name.pdu")
            .apply { writeBytes(byteArrayOf(1, 2, 3)); files += this }
        val token = MmsTransactions.register(context, file.name,
            Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}"), transactionId = "invented-$name")
        tokens += token
        assertNotNull(MmsTransactions.claimDownloaded(context, token)) // Successful callback.
        MmsTransactions.releaseDownload(token)
        return token
    }

    private fun processor() = PrivateIncomingMmsProcessor(context, journal,
        saveVerified = { pdu, _, transaction ->
            attempts++
            assertArrayEquals(byteArrayOf(1, 2, 3), pdu)
            if (failSave) null else saved.getOrPut(transaction) { saved.size.toLong() + 10 }
        },
        checkpointForTests = { step ->
            if (step == crashAt) { crashAt = null; error("invented interruption") }
        },
    )

    private fun linkWap(token: String, transaction: String): Pair<String, ByteArray> {
        val raw = byteArrayOf(0x8c.toByte(), 0x82.toByte(), 0x98.toByte()) + transaction.toByteArray() +
            byteArrayOf(0, 0x83.toByte()) + "http://mmsc.invalid/$transaction".toByteArray() + byteArrayOf(0)
        val wap = (MmsTransactions.stageIncomingNotification(context, raw) as MmsTransactions.NotificationStage.Stored).token
        wapTokens += wap
        assertTrue(MmsTransactions.linkIncomingNotification(context, wap, token))
        return wap to raw
    }

    @Test fun restartAtEveryCleanupBoundaryDoesNotDuplicateOrLoseTheMessage() = runTest {
        for (step in PrivateIncomingMmsProcessor.Step.entries) {
            val token = add(step.name)
            crashAt = step
            assertEquals(PrivateIncomingMmsProcessor.Result.RETRY, processor().process(token))
            MmsTransactions.resetDownloadClaimsForTests()
            assertEquals(PrivateIncomingMmsProcessor.Result.COMPLETE, processor().process(token))
            assertEquals(MmsVerificationJournal.Entry.Missing, journal.read(token))
            assertEquals(MmsTransactions.DownloadState.Missing, MmsTransactions.inspectDownload(context, token))
            assertFalse(files.last().exists())
        }
        assertEquals(5, saved.size)
        assertEquals(5, attempts) // Once the verified checkpoint is durable, no second save is needed.
    }

    @Test fun failedSaveOrMissingStorageDoesNotDeleteTheOnlyPdu() = runTest {
        val token = add("failure")
        failSave = true
        assertEquals(PrivateIncomingMmsProcessor.Result.RETRY, processor().process(token))
        assertTrue(files.last().exists())
        assertTrue(journal.read(token) is MmsVerificationJournal.Entry.Staged)
        failSave = false
        assertEquals(PrivateIncomingMmsProcessor.Result.COMPLETE, processor().process(token))
        val missing = add("missing")
        assertTrue(files.last().delete())
        assertEquals(PrivateIncomingMmsProcessor.Result.RETRY, processor().process(missing))
        assertTrue(MmsTransactions.inspectDownload(context, missing) is MmsTransactions.DownloadState.Ready)
    }

    @Test fun resetBlocksProcessingUntilItsPlanEnds() = runTest {
        val token = add("reset")
        assertTrue(MmsTransactions.beginConfirmedReset(context))
        assertEquals(PrivateIncomingMmsProcessor.Result.DEFERRED, processor().process(token))
        assertTrue(files.last().exists())
        assertTrue(saved.isEmpty())
    }

    @Test fun changedDownloadAfterVerificationIsRetainedUntilItMatchesAgain() = runTest {
        val token = add("changed")
        val source = files.last()
        val processor = PrivateIncomingMmsProcessor(context, journal,
            saveVerified = { _, _, _ -> 99L },
            checkpointForTests = { step ->
                if (step == PrivateIncomingMmsProcessor.Step.VERIFIED) source.writeBytes(byteArrayOf(4, 5, 6))
            },
        )
        assertEquals(PrivateIncomingMmsProcessor.Result.RETRY, processor.process(token))
        assertTrue(source.exists())
        assertTrue(journal.read(token) is MmsVerificationJournal.Entry.Verified)
        source.writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(PrivateIncomingMmsProcessor.Result.COMPLETE, processor().process(token))
        assertFalse(source.exists())
    }

    @Test fun confirmedResetRedeliveryIsSuppressedAcrossEveryCleanupInterruption() = runTest {
        val digest = MmsResetTombstones.digest(byteArrayOf(1, 2, 3))
        assertTrue(MmsResetTombstones(context).record("a".repeat(32), "original", digest))
        for (step in PrivateIncomingMmsProcessor.SuppressionStep.entries) {
            val token = add("suppressed_${step.name}")
            var interrupt = true
            val first = PrivateIncomingMmsProcessor(context, journal,
                saveVerified = { _, _, _ -> error("Suppressed data must never be saved") },
                suppressionCheckpointForTests = { current ->
                    if (interrupt && current == step) { interrupt = false; error("invented interruption") }
                },
            )
            assertEquals(PrivateIncomingMmsProcessor.Result.RETRY, first.process(token))
            MmsTransactions.resetDownloadClaimsForTests()
            assertEquals(PrivateIncomingMmsProcessor.Result.COMPLETE, processor().process(token))
            assertEquals(MmsVerificationJournal.Entry.Missing, journal.read(token))
            assertEquals(MmsTransactions.DownloadState.Missing, MmsTransactions.inspectDownload(context, token))
            assertFalse(files.last().exists())
        }
        assertEquals(0, attempts)
        assertTrue(MmsResetTombstones(context).blocks(null, digest))
    }

    @Test fun reusedTransactionWithoutMatchingPduIsHeldRatherThanDiscarded() = runTest {
        val token = add("txonly")
        assertTrue(MmsResetTombstones(context).record("b".repeat(32), "invented-txonly", null))
        assertEquals(PrivateIncomingMmsProcessor.Result.RETRY, processor().process(token))
        assertTrue(files.single().exists())
        assertTrue(journal.read(token) is MmsVerificationJournal.Entry.Staged)
        assertEquals(0, attempts)
    }

    @Test fun linkedNotificationIsRemovedOnlyAfterSaveAndVerification() = runTest {
        val token = add("linked")
        val (wap, _) = linkWap(token, "invented-linked")
        crashAt = PrivateIncomingMmsProcessor.Step.NOTIFICATIONS_REMOVED
        assertEquals(PrivateIncomingMmsProcessor.Result.RETRY, processor().process(token))
        assertNull(PrivateWapQueue(context).read(wap))
        assertTrue(files.single().exists())
        assertTrue(journal.read(token) is MmsVerificationJournal.Entry.Verified)
        assertEquals(PrivateIncomingMmsProcessor.Result.COMPLETE, processor().process(token))
        assertEquals(1, attempts)
        assertFalse(files.single().exists())
    }

    @Test fun suppressedPduAlsoRecordsItsLinkedNotificationFingerprint() = runTest {
        val token = add("linked_suppressed")
        val (wap, raw) = linkWap(token, "invented-linked_suppressed")
        val digest = MmsResetTombstones.digest(byteArrayOf(1, 2, 3))
        assertTrue(MmsResetTombstones(context).record("a".repeat(32), null, digest))
        assertEquals(PrivateIncomingMmsProcessor.Result.COMPLETE, processor().process(token))
        assertNull(PrivateWapQueue(context).read(wap))
        assertEquals(MmsTransactions.NotificationStage.Suppressed, MmsTransactions.stageIncomingNotification(context, raw))
        assertEquals(0, attempts)
    }

    @Test fun notificationTaggedDuringResetCannotBeSavedWithoutKeepDecision() = runTest {
        val token = add("uncertain_reset")
        val transaction = "invented-uncertain_reset"
        val raw = byteArrayOf(0x8c.toByte(), 0x82.toByte(), 0x98.toByte()) + transaction.toByteArray() +
            byteArrayOf(0, 0x83.toByte()) + "http://mmsc.invalid/$transaction".toByteArray() + byteArrayOf(0)
        val wap = requireNotNull(PrivateWapQueue(context).stage(raw, true)).also(wapTokens::add)
        assertTrue(MmsTransactions.linkIncomingNotification(context, wap, token))
        assertEquals(PrivateIncomingMmsProcessor.Result.RETRY, processor().process(token))
        assertTrue(files.single().exists())
        assertEquals(0, attempts)
    }
}
