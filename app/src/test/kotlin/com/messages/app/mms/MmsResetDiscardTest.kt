package com.messages.app.mms

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.messages.core.mms.MmsPduParser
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
class MmsResetDiscardTest {
    private lateinit var context: Context
    private lateinit var lockedFile: File
    private lateinit var normalFile: File
    private lateinit var locked: String
    private lateinit var normal: String
    private lateinit var staged: File

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE).edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
        val dir = MmsTransactions.pduDir(context).apply { mkdirs() }
        lockedFile = File(dir, "mms_reset_locked.pdu").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        normalFile = File(dir, "mms_reset_normal.pdu").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        fun register(file: File) = MmsTransactions.register(context, file.name,
            Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}"))
        locked = register(lockedFile)
        normal = register(normalFile)
        val store = PrivateMmsFiles(File(context.filesDir, "mms_incoming_staged"), dir, MmsPduParser.MAX_PDU_BYTES.toLong())
        staged = store.stage(locked, lockedFile)!!
    }

    @After fun tearDown() {
        MmsTransactions.resetDownloadClaimsForTests()
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE).edit().clear().commit()
        lockedFile.delete(); normalFile.delete(); staged.delete()
    }

    @Test fun onlyConfirmedMarkedDownloadIsDiscardedAndRestartCannotResurrectIt() {
        var journal = PendingMmsResetJournal(context)
        assertFalse(MmsTransactions.discardForConfirmedReset(context, locked)) // Cancel/no plan.
        assertTrue(lockedFile.exists()); assertTrue(staged.exists()); assertTrue(normalFile.exists())
        assertTrue(MmsTransactions.beginConfirmedReset(context))
        assertNull(MmsTransactions.claimDownloaded(context, locked))
        assertTrue(journal.classify(locked, true))
        assertTrue(journal.classify(normal, false))
        assertFalse(MmsTransactions.discardForConfirmedReset(context, locked)) // Not sealed yet.
        assertTrue(MmsTransactions.sealConfirmedReset(context))
        assertFalse(MmsTransactions.discardForConfirmedReset(context, normal))
        assertFalse(MmsTransactions.discardForConfirmedReset(context, locked)) // No durable suppression yet.
        assertTrue(MmsResetTombstones(context).record(locked, "invented-locked", null))
        assertTrue(MmsTransactions.discardForConfirmedReset(context, locked))
        assertFalse(lockedFile.exists()); assertFalse(staged.exists()); assertTrue(normalFile.exists())

        journal = PendingMmsResetJournal(context) // Simulated process restart after deletion.
        MmsTransactions.resetDownloadClaimsForTests()
        assertNull(MmsTransactions.consume(context, locked))
        assertNull(MmsTransactions.claimDownloaded(context, locked))
        assertTrue(MmsTransactions.discardForConfirmedReset(context, locked))
        assertFalse(MmsTransactions.finishResetDiscard(context, locked))
        assertTrue(journal.deleted(locked))
        assertTrue(MmsTransactions.finishResetDiscard(context, locked))
        assertTrue(journal.wiped())
        assertTrue(journal.finish())
        assertNull(MmsTransactions.claimDownloaded(context, locked))
        assertNotNull(MmsTransactions.claimDownloaded(context, normal))
        assertTrue(normalFile.exists())
    }

    @Test fun newRegistrationPreventsSealingUntilIncludedAndClassified() {
        assertTrue(MmsTransactions.beginConfirmedReset(context))
        val journal = PendingMmsResetJournal(context)
        assertTrue(journal.classify(locked, true))
        assertTrue(journal.classify(normal, false))
        val lateFile = File(MmsTransactions.pduDir(context), "mms_reset_late.pdu")
            .apply { writeBytes(byteArrayOf(9)) }
        try {
            val late = MmsTransactions.register(context, lateFile.name,
                Uri.parse("content://${context.packageName}.fileprovider/mms/${lateFile.name}"))
            assertFalse(MmsTransactions.sealConfirmedReset(context))
            assertTrue(MmsTransactions.includeResetDownloads(context))
            assertFalse(MmsTransactions.sealConfirmedReset(context))
            assertTrue(journal.classify(late, true))
            assertTrue(MmsTransactions.sealConfirmedReset(context))
            val afterSealFile = File(MmsTransactions.pduDir(context), "mms_after_seal.pdu")
                .apply { writeBytes(byteArrayOf(8)) }
            try {
                val afterSeal = MmsTransactions.register(context, afterSealFile.name,
                    Uri.parse("content://${context.packageName}.fileprovider/mms/${afterSealFile.name}"))
                assertEquals(PendingMmsResetJournal.DELETE, journal.read()!!.dispositions[afterSeal])
                assertTrue(MmsTransactions.sealConfirmedReset(context))
                assertFalse(MmsTransactions.finishConfirmedReset(context))
            } finally { afterSealFile.delete() }
        } finally { lateFile.delete() }
    }

    @Test fun activeDownloadClaimPreventsStartingReset() {
        assertNotNull(MmsTransactions.claimDownloaded(context, locked))
        assertFalse(MmsTransactions.beginConfirmedReset(context))
        assertNull(PendingMmsResetJournal(context).read())
        MmsTransactions.releaseDownload(locked)
        assertTrue(MmsTransactions.beginConfirmedReset(context))
    }

    @Test fun resetClassificationCanReadStagedOnlyButRejectsMismatchedCopies() {
        val record = MmsTransactions.claimDownloaded(context, locked)!!
        MmsTransactions.releaseDownload(locked)
        assertArrayEquals(byteArrayOf(1, 2, 3), PersistentPendingMmsResetBackend.loadPdu(context, record))
        lockedFile.writeBytes(byteArrayOf(4, 5, 6))
        assertNull(PersistentPendingMmsResetBackend.loadPdu(context, record))
        assertTrue(lockedFile.delete())
        assertArrayEquals(byteArrayOf(1, 2, 3), PersistentPendingMmsResetBackend.loadPdu(context, record))
        assertTrue(staged.exists())
    }

    @Test fun callbackDuringResetStaysReadyForThePreservedNormalDownload() {
        assertTrue(MmsTransactions.beginConfirmedReset(context))
        assertEquals(MmsTransactions.DownloadClaim.Deferred, MmsTransactions.claimForProcessing(context, normal))
        assertTrue(MmsTransactions.pendingDownloads(context).isEmpty())
        val journal = PendingMmsResetJournal(context)
        assertTrue(journal.classify(locked, true))
        assertTrue(journal.classify(normal, false))
        assertTrue(MmsTransactions.sealConfirmedReset(context))
        assertTrue(MmsResetTombstones(context).record(locked, "invented-locked", null))
        assertTrue(MmsTransactions.discardForConfirmedReset(context, locked))
        assertTrue(journal.deleted(locked))
        assertTrue(MmsTransactions.finishResetDiscard(context, locked))
        assertTrue(journal.wiped()); assertTrue(journal.finish())
        assertEquals(listOf(normal), MmsTransactions.pendingDownloads(context).map { it.token })
        assertTrue(normalFile.exists())
        assertTrue(MmsTransactions.claimForProcessing(context, normal) is MmsTransactions.DownloadClaim.Claimed)
        assertEquals(MmsTransactions.DownloadClaim.Busy, MmsTransactions.claimForProcessing(context, normal))
    }
}
