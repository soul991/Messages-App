package com.messages.app.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import com.messages.app.mms.MmsTransactions
import com.messages.app.mms.PrivateMmsDownloadReceiver
import com.messages.app.mms.PrivateWapQueue
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.Constructor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MmsReceiversAsyncTest {
    private lateinit var context: Context
    private val trackedWapTokens = mutableListOf<String>()
    private val trackedFiles = mutableListOf<File>()

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        listOf("mms_transactions", "pending_mms_reset", "mms_reset_suppression").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        MmsTransactions.resetDownloadClaimsForTests()
    }

    @After fun tearDown() {
        trackedWapTokens.forEach { token ->
            val base = File(context.filesDir, "mms_incoming_notifications/$token.wap")
            listOf("", ".bak", ".new", ".reset", ".link", ".keep", ".keep.new", ".keep.bak", ".sub", ".sub.new", ".sub.bak")
                .forEach { File(base.path + it).delete() }
            File(MmsTransactions.downloadDir(context), "mms_$token.pdu").delete()
        }
        trackedFiles.forEach { it.delete() }
        listOf("mms_transactions", "pending_mms_reset", "mms_reset_suppression").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        MmsTransactions.resetDownloadClaimsForTests()
    }

    private fun notificationPdu(tx: String): ByteArray =
        byteArrayOf(0x8c.toByte(), 0x82.toByte(), 0x98.toByte()) + tx.toByteArray() +
            byteArrayOf(0, 0x83.toByte()) + "http://mmsc.invalid/$tx".toByteArray() + byteArrayOf(0)

    private fun newPendingResult(resultCode: Int = Activity.RESULT_OK): BroadcastReceiver.PendingResult {
        val ctor: Constructor<BroadcastReceiver.PendingResult> = BroadcastReceiver.PendingResult::class.java
            .getDeclaredConstructor(
                Int::class.javaPrimitiveType,
                String::class.java,
                Bundle::class.java,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                android.os.IBinder::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
        ctor.isAccessible = true
        return ctor.newInstance(resultCode, null, null, 0, true, false, null, 0, 0)
    }

    private fun setTestPendingResult(receiver: BroadcastReceiver, pending: BroadcastReceiver.PendingResult) {
        val field = BroadcastReceiver::class.java.getDeclaredField("mPendingResult")
        field.isAccessible = true
        field.set(receiver, pending)
    }

    private fun getTestPendingResult(receiver: BroadcastReceiver): BroadcastReceiver.PendingResult? {
        val field = BroadcastReceiver::class.java.getDeclaredField("mPendingResult")
        field.isAccessible = true
        return field.get(receiver) as? BroadcastReceiver.PendingResult
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            Thread.sleep(20)
        }
        return predicate()
    }

    @Test fun mmsDeliverReceiverUsesGoAsyncAndPreservesSubscriptionExtras() {
        val pduA = notificationPdu("async-sub-index")
        val tokenA = com.messages.app.mms.MmsResetTombstones.digest(pduA).also(trackedWapTokens::add)
        val receiverA = MmsDeliverReceiver()
        setTestPendingResult(receiverA, newPendingResult(Activity.RESULT_OK))
        val intentA = Intent(Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION)
            .putExtra("data", pduA)
            .putExtra("android.telephony.extra.SUBSCRIPTION_INDEX", 3)
        receiverA.onReceive(context, intentA)
        // goAsync() detaches the PendingResult from the receiver immediately.
        assertNull(getTestPendingResult(receiverA))
        assertTrue(awaitCondition { PrivateWapQueue(context).read(tokenA)?.also { it.pdu.fill(0) } != null })
        val entryA = requireNotNull(PrivateWapQueue(context).read(tokenA))
        assertEquals(3, entryA.subId)
        entryA.pdu.fill(0)

        val pduB = notificationPdu("async-sub-legacy")
        val tokenB = com.messages.app.mms.MmsResetTombstones.digest(pduB).also(trackedWapTokens::add)
        val receiverB = MmsDeliverReceiver()
        setTestPendingResult(receiverB, newPendingResult(Activity.RESULT_OK))
        val intentB = Intent(Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION)
            .putExtra("data", pduB)
            .putExtra("subscription", 5)
        receiverB.onReceive(context, intentB)
        assertNull(getTestPendingResult(receiverB))
        assertTrue(awaitCondition { PrivateWapQueue(context).read(tokenB)?.also { it.pdu.fill(0) } != null })
        val entryB = requireNotNull(PrivateWapQueue(context).read(tokenB))
        assertEquals(5, entryB.subId)
        entryB.pdu.fill(0)
    }

    @Test fun privateAndLegacyDownloadReceiversHandleCallbacksOffMainThreadWithGoAsync() {
        val file1 = File(MmsTransactions.pduDir(context).apply { mkdirs() }, "mms_async_cb1.pdu")
            .apply { writeBytes(byteArrayOf(1, 2, 3)) }.also(trackedFiles::add)
        val token1 = MmsTransactions.register(context, file1.name,
            Uri.parse("content://${context.packageName}.fileprovider/mms/${file1.name}"), subId = 2)
        val privateReceiver = PrivateMmsDownloadReceiver()
        setTestPendingResult(privateReceiver, newPendingResult(Activity.RESULT_OK))
        privateReceiver.onReceive(context, Intent().putExtra(MmsTransactions.EXTRA_TOKEN, token1))
        assertNull(getTestPendingResult(privateReceiver))
        assertTrue(awaitCondition {
            MmsTransactions.inspectDownload(context, token1) is MmsTransactions.DownloadState.Ready
        })
        assertEquals(2, requireNotNull(MmsTransactions.resetDownloadSnapshot(context)).single { it.token == token1 }.subId)

        val file2 = File(MmsTransactions.pduDir(context).apply { mkdirs() }, "mms_async_cb2.pdu")
            .apply { writeBytes(byteArrayOf(4, 5, 6)) }.also(trackedFiles::add)
        val token2 = MmsTransactions.register(context, file2.name,
            Uri.parse("content://${context.packageName}.fileprovider/mms/${file2.name}"), subId = 4)
        val legacyReceiver = MmsDownloadReceiver()
        setTestPendingResult(legacyReceiver, newPendingResult(Activity.RESULT_CANCELED))
        legacyReceiver.onReceive(context, Intent().putExtra(MmsTransactions.EXTRA_TOKEN, token2))
        assertNull(getTestPendingResult(legacyReceiver))
        assertTrue(awaitCondition {
            val raw = context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).getString(token2, null)
            raw != null && raw.contains("\"downloadFailed\":true")
        })
        assertTrue(file2.exists())
    }

    @Test fun mmsSentReceiverConsumesAndSettlesOffMainThreadWithGoAsync() {
        val file = File(MmsTransactions.pduDir(context).apply { mkdirs() }, "send_async_1.pdu")
            .apply { writeBytes(byteArrayOf(7, 8, 9)) }.also(trackedFiles::add)
        val token = MmsTransactions.register(context, file.name,
            Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}"), messageId = 0L)
        val sentReceiver = MmsSentReceiver()
        setTestPendingResult(sentReceiver, newPendingResult(Activity.RESULT_OK))
        sentReceiver.onReceive(context, Intent().putExtra(MmsTransactions.EXTRA_TOKEN, token))
        assertNull(getTestPendingResult(sentReceiver))
        assertTrue(awaitCondition { !file.exists() })
        assertNull(context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).getString(token, null))
    }

    @Test fun mmsSentReceiverPreservesFailureResultCodeAfterGoAsyncDetachesPendingResult() = kotlinx.coroutines.runBlocking {
        val repo = com.messages.core.MessageRepository.get(context)
        val messageId = repo.db.messages().insert(
            com.messages.core.db.MessageEntity(
                threadId = 9001L,
                address = "+15550109001",
                body = "",
                timestamp = 1_000L,
                isOutgoing = true,
                read = true,
                sendStatus = "SENDING",
                mmsTransactionId = "T-async-err-3",
                mediaMimeType = "image/jpeg",
            ),
        )
        try {
            val file = File(MmsTransactions.pduDir(context).apply { mkdirs() }, "send_async_err3.pdu")
                .apply { writeBytes(byteArrayOf(1, 2, 3)) }.also(trackedFiles::add)
            val token = MmsTransactions.register(
                context,
                file.name,
                Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}"),
                messageId = messageId,
            )
            val sentReceiver = MmsSentReceiver()
            // Simulate Android MMS_ERROR_UNABLE_CONNECT_MMS (3).
            setTestPendingResult(sentReceiver, newPendingResult(3))
            sentReceiver.onReceive(context, Intent().putExtra(MmsTransactions.EXTRA_TOKEN, token))
            // goAsync() nulls mPendingResult before the background coroutine runs.
            assertNull(getTestPendingResult(sentReceiver))
            assertTrue(awaitCondition { !file.exists() })
            assertTrue(awaitCondition {
                kotlinx.coroutines.runBlocking {
                    val row = repo.db.messages().byId(messageId)
                    row != null && row.sendStatus == "FAILED"
                }
            })
            val row = requireNotNull(repo.db.messages().byId(messageId))
            assertEquals("FAILED", row.sendStatus)
            assertEquals(3, row.sendResultCode)
        } finally {
            repo.db.messages().userDelete(messageId)
        }
    }
}
