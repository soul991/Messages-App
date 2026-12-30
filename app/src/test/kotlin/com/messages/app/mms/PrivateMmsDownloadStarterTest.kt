package com.messages.app.mms

import android.content.Context
import android.telephony.SmsManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivateMmsDownloadStarterTest {
    @Test fun callbackIdentityUsesTheOpaqueTokenAndCannotCollideAcrossDownloads() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = "a".repeat(32)
        val second = "b".repeat(32)
        val a = PrivateMmsDownloadStarter.callbackIntent(context, first)
        val b = PrivateMmsDownloadStarter.callbackIntent(context, second)
        assertEquals(first, a.getStringExtra(MmsTransactions.EXTRA_TOKEN))
        assertEquals(PrivateMmsDownloadReceiver::class.java.name, a.component?.className)
        assertNotEquals(a.data, b.data)
        try {
            PrivateMmsDownloadStarter.callbackIntent(context, "../unsafe")
            fail("Invalid authority must not create a callback")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun startUsesReceivingSubscriptionManagerAcrossRetry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        listOf("mms_transactions", "pending_mms_reset", "mms_reset_suppression").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        MmsTransactions.resetDownloadClaimsForTests()
        val raw = byteArrayOf(0x8c.toByte(), 0x82.toByte(), 0x98.toByte()) + "starter-sub".toByteArray() +
            byteArrayOf(0, 0x83.toByte()) + "http://mmsc.invalid/starter-sub".toByteArray() + byteArrayOf(0)
        val wapToken = (MmsTransactions.stageIncomingNotification(context, raw, subId = 6) as MmsTransactions.NotificationStage.Stored).token
        val seenSubIds = mutableListOf<Int?>()
        val uriFor: (File) -> android.net.Uri = { file ->
            android.net.Uri.parse("content://${context.packageName}.fileprovider/incoming_mms/${file.name}")
        }
        try {
            val result = PrivateMmsDownloadStarter.start(context, wapToken,
                smsManagerFor = { ctx, subId ->
                    seenSubIds += subId
                    com.messages.app.sms.SmsManagers.forSubscription(ctx, subId)
                },
                uriForFile = uriFor)
            assertEquals(MmsTransactions.NotificationHandoff.STARTED, result)
            assertEquals(listOf<Int?>(6), seenSubIds)
            val record = requireNotNull(MmsTransactions.resetDownloadSnapshot(context)).single()
            assertEquals(6, record.subId)
            PrivateMmsCallback.handle(context, record.token, false) { false }
            val retry = PrivateMmsDownloadStarter.start(context, wapToken,
                smsManagerFor = { ctx, subId ->
                    seenSubIds += subId
                    com.messages.app.sms.SmsManagers.forSubscription(ctx, subId)
                },
                uriForFile = uriFor)
            assertEquals(MmsTransactions.NotificationHandoff.STARTED, retry)
            assertEquals(listOf<Int?>(6, 6), seenSubIds)
        } finally {
            val base = File(context.filesDir, "mms_incoming_notifications/$wapToken.wap")
            listOf("", ".bak", ".new", ".reset", ".link", ".keep", ".keep.new", ".keep.bak", ".sub", ".sub.new", ".sub.bak")
                .forEach { File(base.path + it).delete() }
            File(MmsTransactions.downloadDir(context), "mms_$wapToken.pdu").delete()
            listOf("mms_transactions", "pending_mms_reset", "mms_reset_suppression").forEach {
                context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
            }
            MmsTransactions.resetDownloadClaimsForTests()
        }
    }
}
