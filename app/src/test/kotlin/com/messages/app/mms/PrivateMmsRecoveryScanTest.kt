package com.messages.app.mms

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class PrivateMmsRecoveryScanTest {
    @Test fun schedulesBothTypesAndRetriesFailedEnqueues() = runTest {
        val wap = "a".repeat(64)
        val pdu = "b".repeat(32)
        val scheduled = mutableListOf<String>()
        val success = PrivateMmsRecoveryScan.scan(
            notifications = { listOf("w$wap") }, downloads = { listOf(pdu) },
            enqueueNotification = { scheduled += it; false },
            enqueueDownload = { scheduled += it; true },
        )
        assertFalse(success)
        assertEquals(listOf(wap, pdu), scheduled)
    }

    @Test fun unreadableOrMalformedMetadataNeverClaimsSuccess() = runTest {
        assertFalse(PrivateMmsRecoveryScan.scan({ null }, { emptyList() }, { true }, { true }))
        assertFalse(PrivateMmsRecoveryScan.scan({ emptyList() }, { null }, { true }, { true }))
        assertFalse(PrivateMmsRecoveryScan.scan({ listOf("bad") }, { emptyList() }, { fail("invalid token"); true }, { true }))
    }
}
