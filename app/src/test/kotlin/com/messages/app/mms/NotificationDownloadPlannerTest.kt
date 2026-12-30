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
class NotificationDownloadPlannerTest {
    private lateinit var context: Context
    private val tokens = mutableListOf<String>()

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        listOf("mms_transactions", "pending_mms_reset", "mms_reset_suppression").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        MmsTransactions.resetDownloadClaimsForTests()
    }

    @After fun tearDown() {
        tokens.forEach { token ->
            val base = File(context.filesDir, "mms_incoming_notifications/$token.wap")
            listOf("", ".bak", ".new", ".reset", ".link", ".keep", ".keep.new", ".keep.bak", ".sub", ".sub.new", ".sub.bak")
                .forEach { File(base.path + it).delete() }
            File(MmsTransactions.downloadDir(context), "mms_$token.pdu").delete()
        }
        listOf("mms_transactions", "pending_mms_reset", "mms_reset_suppression").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        MmsTransactions.resetDownloadClaimsForTests()
    }

    private fun stage(transaction: String, subId: Int? = null): String {
        val raw = byteArrayOf(0x8c.toByte(), 0x82.toByte(), 0x98.toByte()) + transaction.toByteArray() +
            byteArrayOf(0, 0x83.toByte()) + "http://mmsc.invalid/$transaction".toByteArray() + byteArrayOf(0)
        return (MmsTransactions.stageIncomingNotification(context, raw, subId) as MmsTransactions.NotificationStage.Stored)
            .token.also(tokens::add)
    }

    private fun uri(file: File) = Uri.parse("content://${context.packageName}.fileprovider/incoming_mms/${file.name}")
    private fun plan(token: String) = MmsTransactions.prepareNotificationDownload(context, token, ::uri)

    @Test fun repeatedPlanningUsesOneDurableRecordAndLink() {
        val token = stage("invented-plan")
        val first = plan(token) as MmsTransactions.NotificationDownloadPlan.Prepared
        val second = plan(token) as MmsTransactions.NotificationDownloadPlan.Prepared
        assertEquals(first.record.token, second.record.token)
        assertEquals(first.record.createdAt, second.record.createdAt)
        assertTrue(first.record.persistentDownload)
        assertEquals("http://mmsc.invalid/invented-plan", first.location)
        assertEquals(1, requireNotNull(MmsTransactions.resetDownloadSnapshot(context)).size)
        val entry = requireNotNull(PrivateWapQueue(context).read(token))
        assertEquals(first.record.token, entry.downloadToken)
        assertEquals(first.record.createdAt, entry.downloadCreatedAt)
        entry.pdu.fill(0)
    }

    @Test fun interruptedRegistrationBeforeLinkIsReused() {
        val token = stage("invented-before-link")
        val file = File(MmsTransactions.downloadDir(context), "mms_$token.pdu")
        val existing = MmsTransactions.register(context, file.name, uri(file),
            transactionId = "invented-before-link", persistentDownload = true)
        val planned = plan(token) as MmsTransactions.NotificationDownloadPlan.Prepared
        assertEquals(existing, planned.record.token)
        assertEquals(1, requireNotNull(MmsTransactions.resetDownloadSnapshot(context)).size)
    }

    @Test fun missingLinkedAuthorityIsHeldInsteadOfStartingAnotherDownload() {
        val token = stage("invented-restore")
        val first = plan(token) as MmsTransactions.NotificationDownloadPlan.Prepared
        val target = requireNotNull(MmsTransactions.pduFile(context, first.record))
        target.writeBytes(byteArrayOf(1, 2, 3))
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().remove(first.record.token).commit()
        assertEquals(MmsTransactions.NotificationDownloadPlan.Retry, plan(token))
        assertTrue(requireNotNull(MmsTransactions.resetDownloadSnapshot(context)).isEmpty())
        assertArrayEquals(byteArrayOf(1, 2, 3), target.readBytes())
    }

    @Test fun resetAndStorageFailureRetainTheNotification() {
        val token = stage("invented-deferred")
        assertEquals(MmsTransactions.NotificationDownloadPlan.Retry,
            MmsTransactions.prepareNotificationDownload(context, token) { error("invented failure") })
        assertTrue(requireNotNull(MmsTransactions.resetDownloadSnapshot(context)).isEmpty())
        assertTrue(MmsTransactions.beginConfirmedReset(context))
        assertEquals(MmsTransactions.NotificationDownloadPlan.Deferred, plan(token))
        assertNotNull(PrivateWapQueue(context).read(token))
    }

    @Test fun ambiguousTransactionAndLegacyDanglingLinkRemainPrivate() {
        val token = stage("invented-collision")
        assertTrue(MmsResetTombstones(context).record("a".repeat(32), "invented-collision", null))
        assertEquals(MmsTransactions.NotificationDownloadPlan.Deferred, plan(token))
        val second = stage("invented-old-link")
        File(context.filesDir, "mms_incoming_notifications/$second.wap.link").writeText("b".repeat(32))
        assertEquals(MmsTransactions.NotificationDownloadPlan.Retry, plan(second))
        assertNotNull(PrivateWapQueue(context).read(second))
    }

    @Test fun platformHandoffIsClaimedDurablyAndNotStartedTwice() {
        val token = stage("invented-handoff")
        var calls = 0
        val first = MmsTransactions.handoffNotificationDownload(context, token, ::uri) { calls++ }
        assertEquals(MmsTransactions.NotificationHandoff.STARTED, first)
        MmsTransactions.resetDownloadClaimsForTests()
        assertEquals(MmsTransactions.NotificationHandoff.IN_FLIGHT,
            MmsTransactions.handoffNotificationDownload(context, token, ::uri) { calls++ })
        assertEquals(1, calls)
        val record = requireNotNull(MmsTransactions.resetDownloadSnapshot(context)).single()
        assertTrue(record.downloadStarted)
        assertNotNull(MmsTransactions.claimDownloaded(context, record.token))
        MmsTransactions.releaseDownload(record.token)
        assertEquals(MmsTransactions.NotificationHandoff.IN_FLIGHT,
            MmsTransactions.handoffNotificationDownload(context, token, ::uri) { calls++ })
        assertEquals(1, calls)
    }

    @Test fun uncertainPlatformHandoffIsHeldInsteadOfRepeated() {
        val token = stage("invented-uncertain")
        assertEquals(MmsTransactions.NotificationHandoff.UNCERTAIN,
            MmsTransactions.handoffNotificationDownload(context, token, ::uri) { error("invented binder failure") })
        var calls = 0
        assertEquals(MmsTransactions.NotificationHandoff.IN_FLIGHT,
            MmsTransactions.handoffNotificationDownload(context, token, ::uri) { calls++ })
        assertEquals(0, calls)
        assertNotNull(PrivateWapQueue(context).read(token))
        assertTrue(requireNotNull(MmsTransactions.resetDownloadSnapshot(context)).single().downloadStarted)
    }

    @Test fun failedEmptyDownloadRetriesButCompleteBytesAreRecovered() {
        val key = stage("invented-failure")
        var starts = 0
        fun dispatch() = MmsTransactions.handoffNotificationDownload(context, key, ::uri) { starts++ }
        assertEquals(MmsTransactions.NotificationHandoff.STARTED, dispatch())
        val record = MmsTransactions.resetDownloadSnapshot(context)!!.single()
        PrivateMmsCallback.handle(context, record.token, false) { error("failed callback") }
        assertEquals(MmsTransactions.NotificationHandoff.STARTED, dispatch())
        val bytes = com.messages.core.mms.MmsPduBuilder.buildSendReq(listOf("+15550001111"),
            listOf(com.messages.core.mms.MmsPduBuilder.Part("text/plain", null, "sample".toByteArray())),
            "invented-failure").also { it[1] = 0x84.toByte() }
        val file = requireNotNull(MmsTransactions.pduFile(context, record))
        file.writeBytes(bytes)
        PrivateMmsCallback.handle(context, record.token, false) { error("failed callback") }
        assertEquals(MmsTransactions.NotificationHandoff.IN_FLIGHT, dispatch())
        assertEquals(2, starts)
        assertTrue(MmsTransactions.inspectDownload(context, record.token) is MmsTransactions.DownloadState.Ready)
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test fun resetBarrierPreventsPlatformHandoff() {
        val token = stage("invented-reset")
        assertTrue(MmsTransactions.beginConfirmedReset(context))
        var calls = 0
        assertEquals(MmsTransactions.NotificationHandoff.DEFERRED,
            MmsTransactions.handoffNotificationDownload(context, token, ::uri) { calls++ })
        assertEquals(0, calls)
        assertNotNull(PrivateWapQueue(context).read(token))
    }

    @Test fun receivingSubscriptionIdSurvivesPlanningRetryAndRestartAndBackfillsLegacyRecord() {
        val token = stage("invented-sub", subId = 2)
        val first = plan(token) as MmsTransactions.NotificationDownloadPlan.Prepared
        assertEquals(2, first.record.subId)
        MmsTransactions.resetDownloadClaimsForTests()
        val seen = mutableListOf<Int?>()
        assertEquals(MmsTransactions.NotificationHandoff.STARTED,
            MmsTransactions.handoffNotificationDownload(context, token, ::uri) { seen += it.record.subId })
        assertEquals(listOf<Int?>(2), seen)
        PrivateMmsCallback.handle(context, first.record.token, false) { false }
        val retried = MmsTransactions.handoffNotificationDownload(context, token, ::uri) { seen += it.record.subId }
        assertEquals(MmsTransactions.NotificationHandoff.STARTED, retried)
        assertEquals(listOf<Int?>(2, 2), seen)
        // Legacy record created before subId existed gets backfilled from the staged notification.
        val legacyToken = stage("invented-legacy-sub")
        val legacyFile = File(MmsTransactions.downloadDir(context), "mms_$legacyToken.pdu")
        val registered = MmsTransactions.register(context, legacyFile.name, uri(legacyFile),
            transactionId = "invented-legacy-sub", persistentDownload = true)
        assertNull(requireNotNull(MmsTransactions.resetDownloadSnapshot(context)).single { it.token == registered }.subId)
        assertEquals(legacyToken, stage("invented-legacy-sub", subId = 4))
        val backfilled = plan(legacyToken) as MmsTransactions.NotificationDownloadPlan.Prepared
        assertEquals(4, backfilled.record.subId)
        // Conflicting subscription on an existing record fails closed.
        val conflictToken = stage("invented-conflict-sub", subId = 3)
        val conflictFile = File(MmsTransactions.downloadDir(context), "mms_$conflictToken.pdu")
        MmsTransactions.register(context, conflictFile.name, uri(conflictFile),
            transactionId = "invented-conflict-sub", persistentDownload = true, subId = 1)
        assertEquals(MmsTransactions.NotificationDownloadPlan.Retry, plan(conflictToken))
    }
}
