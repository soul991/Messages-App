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
class PrivateMmsCallbackTest {
    private lateinit var context: Context
    private lateinit var file: File
    private lateinit var token: String

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
        file = File(MmsTransactions.pduDir(context).apply { mkdirs() }, "mms_callback_invented.pdu")
            .apply { writeBytes(byteArrayOf(1, 2, 3)) }
        token = MmsTransactions.register(context, file.name,
            Uri.parse("content://${context.packageName}.fileprovider/mms/${file.name}"))
    }

    @After fun tearDown() {
        file.delete()
        context.getSharedPreferences("mms_transactions", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE).edit().clear().commit()
        MmsTransactions.resetDownloadClaimsForTests()
    }

    @Test fun successRecordsReadinessBeforeSchedulingAndKeepsThePdu() {
        var scheduled: String? = null
        assertEquals(PrivateMmsCallback.Outcome.SCHEDULED,
            PrivateMmsCallback.handle(context, token, true) { scheduled = it; true })
        assertEquals(token, scheduled)
        assertTrue(MmsTransactions.inspectDownload(context, token) is MmsTransactions.DownloadState.Ready)
        assertTrue(file.exists())
    }

    @Test fun failedDownloadAndFailedSchedulingRetainTheirAuthority() {
        var calls = 0
        assertEquals(PrivateMmsCallback.Outcome.RETAINED,
            PrivateMmsCallback.handle(context, token, false) { calls++; true })
        assertEquals(0, calls)
        assertEquals(MmsTransactions.DownloadState.Unready, MmsTransactions.inspectDownload(context, token))
        assertTrue(file.exists())
        assertEquals(PrivateMmsCallback.Outcome.RETAINED,
            PrivateMmsCallback.handle(context, token, true) { false })
        assertTrue(MmsTransactions.inspectDownload(context, token) is MmsTransactions.DownloadState.Ready)
        assertTrue(file.exists())
    }

    @Test fun unknownAndBusyCallbacksNeverCreateAFallback() {
        var calls = 0
        assertEquals(PrivateMmsCallback.Outcome.UNKNOWN,
            PrivateMmsCallback.handle(context, "a".repeat(32), true) { calls++; true })
        assertNotNull(MmsTransactions.claimDownloaded(context, token))
        assertEquals(PrivateMmsCallback.Outcome.BUSY,
            PrivateMmsCallback.handle(context, token, true) { calls++; true })
        assertEquals(0, calls)
        assertTrue(file.exists())
    }

    @Test fun callbackDuringResetIsDeferredWithThePduRetained() {
        assertTrue(MmsTransactions.beginConfirmedReset(context))
        assertEquals(PrivateMmsCallback.Outcome.SCHEDULED,
            PrivateMmsCallback.handle(context, token, true) { true })
        assertEquals(MmsTransactions.DownloadState.Deferred, MmsTransactions.inspectDownload(context, token))
        assertTrue(file.exists())
    }
}
