package com.messages.app.mms

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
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
class MmsDownloadRecoveryTest {
    private lateinit var context: Context
    private lateinit var file: File
    private lateinit var token: String

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
        val dir = MmsTransactions.pduDir(context).apply { mkdirs() }
        file = File(dir, "mms_invented.pdu").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val uri = Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}")
        token = MmsTransactions.register(context, file.name, uri, transactionId = "invented-transaction")
    }

    @After fun tearDown() {
        MmsTransactions.resetDownloadClaimsForTests()
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        file.delete()
    }

    @Test fun callbackClaimSurvivesRestartAndCannotBeConsumedTwice() {
        val first = MmsTransactions.claimDownloaded(context, token)!!
        assertTrue(first.downloadReady)
        assertNull(MmsTransactions.claimDownloaded(context, token))
        assertNull(MmsTransactions.finishDownload(context, token, verified = false))
        MmsTransactions.resetDownloadClaimsForTests()
        assertEquals(token, MmsTransactions.pendingDownloads(context).single().token)
        assertNotNull(MmsTransactions.claimDownloaded(context, token))
        assertTrue(file.exists())
        assertNotNull(MmsTransactions.finishDownload(context, token, verified = true))
        assertTrue(MmsTransactions.pendingDownloads(context).isEmpty())
        assertTrue(file.exists()) // Finalization alone never deletes a PDU.
    }

    @Test fun oldUnverifiedDownloadIsNotPruned() {
        assertNotNull(MmsTransactions.claimDownloaded(context, token))
        MmsTransactions.releaseDownload(token)
        MmsTransactions.pruneExpired(context, System.currentTimeMillis() + 7L * 60 * 60 * 1000)
        assertTrue(file.exists())
        assertEquals(token, MmsTransactions.pendingDownloads(context).single().token)
    }

    @Test fun aDownloadedFileSurvivesPruneBeforeCallbackArrives() {
        MmsTransactions.pruneExpired(context, System.currentTimeMillis() + 7L * 60 * 60 * 1000)
        assertTrue(file.exists())
        assertNotNull(MmsTransactions.claimDownloaded(context, token))
    }

    @Test fun delayedDownloadKeepsItsAuthorityEvenBeforeBytesArrive() {
        file.writeBytes(byteArrayOf())
        MmsTransactions.pruneExpired(context, System.currentTimeMillis() + 7L * 60 * 60 * 1000)
        assertTrue(file.exists())
        file.writeBytes(byteArrayOf(7, 8, 9)) // The carrier finishes after the sweep.
        assertNotNull(MmsTransactions.claimDownloaded(context, token))
        assertTrue(file.exists())
    }

    @Test fun resetSnapshotIncludesDownloadsEvenBeforeTheirCallback() {
        file.writeBytes(byteArrayOf())
        assertEquals(listOf(token), MmsTransactions.resetDownloadSnapshot(context)!!.map { it.token })
        assertNotNull(MmsTransactions.claimDownloaded(context, token))
        assertEquals(listOf(token), MmsTransactions.resetDownloadSnapshot(context)!!.map { it.token })
    }

    @Test fun resetSnapshotFailsClosedOnCorruptDownloadAuthority() {
        val prefs = context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putString("a".repeat(32), "{bad").commit())
        assertNull(MmsTransactions.resetDownloadSnapshot(context))
        assertTrue(file.exists())
    }

    @Test fun missingCarrierIdUsesDurableExactPduIdentityAcrossDownloads() {
        val dir = MmsTransactions.pduDir(context)
        val firstFile = File(dir, "mms_without_id_one.pdu").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val secondFile = File(dir, "mms_without_id_two.pdu").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        try {
            fun register(file: File) = MmsTransactions.register(context, file.name,
                Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}"))
            val first = register(firstFile)
            val second = register(secondFile)
            val firstClaim = requireNotNull(MmsTransactions.claimDownloaded(context, first))
            val firstId = requireNotNull(MmsTransactions.resolveReceiveTransaction(context, firstClaim, byteArrayOf(1, 2, 3)))
            assertNull(MmsTransactions.resolveReceiveTransaction(context, firstClaim, byteArrayOf(1, 2, 4)))
            MmsTransactions.releaseDownload(first)
            val secondClaim = requireNotNull(MmsTransactions.claimDownloaded(context, second))
            assertEquals(firstId, MmsTransactions.resolveReceiveTransaction(context, secondClaim, byteArrayOf(1, 2, 3)))
            MmsTransactions.resetDownloadClaimsForTests()
            val records = requireNotNull(MmsTransactions.resetDownloadSnapshot(context))
            assertEquals(firstId, MmsTransactions.receiveTransactionId(records.single { it.token == first }))
            assertEquals(firstId, MmsTransactions.receiveTransactionId(records.single { it.token == second }))
        } finally { firstFile.delete(); secondFile.delete() }
    }
    @Test fun persistentDownloadIsNotInEvictableCacheAndSurvivesPrune() {
        val directory = MmsTransactions.downloadDir(context).apply { mkdirs() }
        val privateFile = File(directory, "mms_persistent_invented.pdu").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        try {
            val uri = Uri.parse("content://${context.packageName}.fileprovider/incoming_mms/${privateFile.name}")
            val privateToken = MmsTransactions.register(context, privateFile.name, uri, persistentDownload = true)
            val record = MmsTransactions.claimDownloaded(context, privateToken)!!
            assertEquals(privateFile.canonicalFile, MmsTransactions.pduFile(context, record)!!.canonicalFile)
            assertFalse(privateFile.canonicalPath.startsWith(context.cacheDir.canonicalPath + File.separator))
            MmsTransactions.releaseDownload(privateToken)
            MmsTransactions.pruneExpired(context, System.currentTimeMillis() + 7L * 60 * 60 * 1000)
            assertTrue(privateFile.exists())
            assertTrue(MmsTransactions.pendingDownloads(context).any { it.token == privateToken })
        } finally { privateFile.delete(); directory.delete() }
    }
}
