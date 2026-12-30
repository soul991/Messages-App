package com.messages.app.mms

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.messages.core.MessageRepository
import com.messages.core.db.PendingMmsEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MmsVerificationJournalTest {
    private val token = "0123456789abcdef0123456789abcdef"

    @Test fun verifiedCheckpointSurvivesReconstructionAndRejectsDifferentInputs() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = MessageRepository.get(context).db.pendingMms()
        dao.delete(token)
        try {
            var journal = MmsVerificationJournal(dao)
            assertTrue(journal.stage(token, "mms_invented.pdu", 1000))
            assertFalse(journal.stage(token, "mms_other.pdu", 1000))
            assertFalse(journal.stage(token, "mms_invented.pdu", 1001))
            assertFalse(journal.markVerified(token, 0, byteArrayOf(1)))
            assertFalse(journal.markVerified(token, 7, byteArrayOf()))
            assertTrue(journal.markVerified(token, 7, byteArrayOf(1, 2, 3)))
            journal = MmsVerificationJournal(dao)
            val saved = journal.read(token) as MmsVerificationJournal.Entry.Verified
            assertEquals(7L, saved.row.messageId)
            assertTrue(journal.markVerified(token, 7, byteArrayOf(1, 2, 3)))
            assertFalse(journal.markVerified(token, 7, byteArrayOf(1, 2, 4)))
            assertFalse(journal.markVerified(token, 8, byteArrayOf(1, 2, 3)))
            assertFalse(journal.finish(token, 8, saved.sha256))
            assertTrue(journal.read(token) is MmsVerificationJournal.Entry.Verified)
            assertTrue(journal.finish(token, 7, saved.sha256))
            assertEquals(MmsVerificationJournal.Entry.Missing, journal.read(token))
        } finally { dao.delete(token) }
    }

    @Test fun corruptOrUnverifiedCheckpointsCannotAuthorizeCleanup() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = MessageRepository.get(context).db.pendingMms()
        dao.delete(token)
        try {
            dao.insert(PendingMmsEntity(token, "mms_invented.pdu", 1000, "VERIFIED:bad", 7))
            val journal = MmsVerificationJournal(dao)
            assertEquals(MmsVerificationJournal.Entry.Invalid, journal.read(token))
            assertFalse(journal.stage(token, "mms_invented.pdu", 1000))
            assertFalse(journal.markVerified(token, 7, byteArrayOf(1, 2, 3)))
            assertFalse(journal.finish(token, 7, "bad"))
            assertNotNull(dao.byToken(token))
        } finally { dao.delete(token) }
    }
}
