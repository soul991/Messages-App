package com.messages.app.mms

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.messages.core.MessageRepository
import com.messages.core.db.MessageEntity
import com.messages.core.mms.MmsPduParser
import com.messages.core.send.SendFailure
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MmsRoutingTest {
    private val message = MessageEntity(
        threadId = 1, address = "5550100;5550101", body = "caption", timestamp = 1,
        isOutgoing = true, mediaUri = "missing.jpg", mediaMimeType = "image/jpeg",
        sendStatus = "SENDING", subId = 2, mmsTransactionId = "test",
    )

    @Test fun explicitCarrierRestrictionsRespectGroupAndSingleRecipients() {
        assertTrue(MmsSender.carrierAllowsMms(null, null, true))
        assertFalse(MmsSender.carrierAllowsMms(false, true, false))
        assertFalse(MmsSender.carrierAllowsMms(true, false, true))
        assertTrue(MmsSender.carrierAllowsMms(true, false, false))
        assertTrue(MmsSender.carrierAllowsMms(true, true, true))
    }

    @Test fun captionDoesNotReplaceLostAttachment() {
        assertFalse(MmsSender.canRetryAttachment(message, false))
        assertFalse(MmsSender.canRetryAttachment(message.copy(mediaUri = null), false))
        assertTrue(MmsSender.canRetryAttachment(message, true))
        assertFalse(MmsSender.canRetryAttachment(message.copy(trashed = true), true))
        assertFalse(MmsSender.canRetryAttachment(message.copy(sendStatus = "FAILED"), true))
        assertFalse(MmsSender.canRetryAttachment(message.copy(isOutgoing = false), true))
        assertFalse(MmsSender.canRetryAttachment(message.copy(mmsTransactionId = null), true))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MmsRetryStorageTest {
    @Test fun failedGroupMessageKeepsSimAndCannotLoseMediaOrBeClaimedTwice() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = MessageRepository.get(context)
        val msg = repo.storeOutgoingMms(
            "5550100;5550101", "caption", 1700000000000L, "synthetic-test",
            MmsPduParser.Attachment("image/jpeg", "test.jpg", byteArrayOf(1, 2, 3)),
            requireStoredAttachment = true, subId = 2,
        )
        val file = File(requireNotNull(msg.mediaUri))
        try {
            assertTrue(file.isFile)
            repo.onMmsSendResult(msg.id, false, SendFailure.MMS_ERROR_UNABLE_CONNECT_MMS)
            val failed = requireNotNull(repo.db.messages().byId(msg.id))
            assertEquals(2, failed.subId)
            assertEquals("FAILED", failed.sendStatus)
            assertEquals(SendFailure.MMS_ERROR_UNABLE_CONNECT_MMS, failed.sendResultCode)
            assertNull(failed.nextRetryAt)
            assertEquals(0, failed.retryCount)
            assertTrue(repo.changeSendSubId(msg.id, 1))
            val claimed = requireNotNull(repo.claimFailedForResend(msg.id))
            assertEquals(1, claimed.subId)
            assertEquals(listOf("5550100", "5550101"), repo.recipientsOf(claimed.address))
            assertNull(repo.claimFailedForResend(msg.id))
            assertTrue(file.delete())
            assertFalse(MmsSender.sendClaimedAttachment(context, claimed))
            assertEquals("FAILED", repo.db.messages().byId(msg.id)?.sendStatus)
        } finally {
            file.delete()
            repo.db.messages().userDelete(msg.id)
        }
    }
}
