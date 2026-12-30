package com.messages.app.mms

import android.content.Context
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
class PrivateWapQueueTest {
    private lateinit var context: Context
    private val tokens = mutableSetOf<String>()
    private fun track(token: String?): String = requireNotNull(token).also(tokens::add)

    @Before fun setUp() { context = ApplicationProvider.getApplicationContext() }

    @After fun tearDown() {
        val directory = File(context.filesDir, "mms_incoming_notifications")
        tokens.forEach { token ->
            File(directory, "$token.wap").delete()
            File(directory, "$token.wap.bak").delete()
            File(directory, "$token.wap.new").delete()
            File(directory, "$token.wap.reset").delete()
            File(directory, "$token.wap.link").delete()
            File(directory, "$token.wap.keep").delete()
            File(directory, "$token.wap.keep.new").delete()
            File(directory, "$token.wap.keep.bak").delete()
            File(directory, "$token.wap.sub").delete()
            File(directory, "$token.wap.sub.new").delete()
            File(directory, "$token.wap.sub.bak").delete()
        }
    }

    @Test fun stagedNotificationSurvivesReconstructionAndRemembersResetArrival() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        val first = PrivateWapQueue(context)
        val token = track(first.stage(bytes, false))
        var queue = PrivateWapQueue(context)
        val initial = requireNotNull(queue.read(token))
        assertFalse(initial.duringReset); assertArrayEquals(bytes, initial.pdu)
        initial.pdu.fill(0)
        assertEquals(token, queue.stage(bytes, true))
        queue = PrivateWapQueue(context)
        val upgraded = requireNotNull(queue.read(token))
        assertTrue(upgraded.duringReset); assertArrayEquals(bytes, upgraded.pdu)
        upgraded.pdu.fill(0)
        assertEquals(token, queue.stage(bytes, false))
        assertTrue(requireNotNull(queue.read(token)).duringReset)
        val entries = requireNotNull(queue.all())
        assertEquals(listOf(token), entries.map { it.token })
        entries.forEach { it.pdu.fill(0) }
    }

    @Test fun corruptOrInterruptedEntryIsRetainedAndBlocksEnumeration() {
        val queue = PrivateWapQueue(context)
        val raw = byteArrayOf(8, 9, 10)
        val token = track(queue.stage(raw, false))
        val file = File(context.filesDir, "mms_incoming_notifications/$token.wap")
        file.writeBytes(byteArrayOf(1, 2))
        assertNull(queue.read(token))
        assertNull(queue.all())
        assertNull(queue.stage(raw, false))
        assertTrue(file.exists())
        assertNull(queue.read("../unsafe"))
    }

    @Test fun interruptedAtomicWriteIsNotSilentlyOverwritten() {
        val raw = byteArrayOf(11, 12, 13)
        val token = MmsResetTombstones.digest(raw).also(tokens::add)
        val directory = File(context.filesDir, "mms_incoming_notifications").apply { mkdirs() }
        val incomplete = File(directory, "$token.wap.new").apply { writeBytes(byteArrayOf(4, 5)) }
        val queue = PrivateWapQueue(context)
        assertNull(queue.all())
        assertNull(queue.stage(raw, true))
        assertTrue(incomplete.exists())
    }

    @Test fun notificationLinkIsImmutableAndCorruptionFailsClosed() {
        val queue = PrivateWapQueue(context)
        val token = track(queue.stage(byteArrayOf(20, 21, 22), false))
        val first = "a".repeat(32)
        assertFalse(queue.link(token, "unsafe", 1000))
        assertTrue(queue.link(token, first, 1000))
        assertTrue(queue.link(token, first, 1000))
        assertFalse(queue.link(token, "b".repeat(32), 1000))
        assertFalse(queue.link(token, first, 1001))
        val entry = requireNotNull(queue.read(token))
        assertEquals(first, entry.downloadToken)
        assertEquals(1000L, entry.downloadCreatedAt)
        entry.pdu.fill(0)
        File(context.filesDir, "mms_incoming_notifications/$token.wap.link").writeText("broken")
        assertNull(queue.read(token))
        assertNull(queue.planTokens())
    }

    @Test fun subscriptionIdPersistsImmutablyAndFailsClosedOnCorruption() {
        val raw = byteArrayOf(30, 31, 32)
        val queue = PrivateWapQueue(context)
        assertNull(queue.stage(raw, false, subId = -1))
        assertNull(queue.stage(raw, false, subId = Int.MAX_VALUE))
        val token = track(queue.stage(raw, false, subId = 2))
        val restored = requireNotNull(PrivateWapQueue(context).read(token))
        assertEquals(2, restored.subId)
        restored.pdu.fill(0)
        // Re-staging with another subId must not overwrite the original receiving SIM.
        assertEquals(token, PrivateWapQueue(context).stage(raw, false, subId = 5))
        val kept = requireNotNull(PrivateWapQueue(context).read(token))
        assertEquals(2, kept.subId)
        kept.pdu.fill(0)
        // A legacy entry without .sub can learn its subId once on redelivery.
        val legacyRaw = byteArrayOf(33, 34, 35)
        val legacyToken = track(queue.stage(legacyRaw, false))
        assertNull(requireNotNull(queue.read(legacyToken)).subId.also { })
        assertEquals(legacyToken, queue.stage(legacyRaw, false, subId = 7))
        val upgraded = requireNotNull(PrivateWapQueue(context).read(legacyToken))
        assertEquals(7, upgraded.subId)
        upgraded.pdu.fill(0)
        assertTrue(queue.deleteAfterLinkedCompletion(legacyToken))
        assertFalse(File(context.filesDir, "mms_incoming_notifications/$legacyToken.wap.sub").exists())
        // Corrupt .sub and lingering .sub.new both fail closed.
        File(context.filesDir, "mms_incoming_notifications/$token.wap.sub").writeText("bad")
        assertNull(queue.read(token))
        assertNull(queue.planTokens())
        File(context.filesDir, "mms_incoming_notifications/$token.wap.sub").writeText("2")
        File(context.filesDir, "mms_incoming_notifications/$token.wap.sub.new").writeText("2")
        assertNull(queue.read(token))
        assertNull(queue.planTokens())
    }
}
