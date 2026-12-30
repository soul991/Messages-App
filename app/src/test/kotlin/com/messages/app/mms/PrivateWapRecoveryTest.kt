package com.messages.app.mms

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivateWapRecoveryTest {
    @Test fun retainedNotificationRetriesAcrossQueueReconstructionUntilCompletion() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val queue = PrivateWapQueue(context)
        val token = requireNotNull(queue.stage(byteArrayOf(43, 11, 8), false))
        try {
            var calls = 0
            repeat(2) {
                val reconstructed = PrivateWapQueue(context)
                assertFalse(PrivateWapRecovery.process(token, reconstructed::planTokens) { actual ->
                    assertEquals(token, actual)
                    calls++
                })
            }
            assertEquals(2, calls)
            // This fixture stands in for the verified-completion deletion.
            assertTrue(queue.deleteAfterLinkedCompletion(token))
            assertTrue(PrivateWapRecovery.process(token, queue::planTokens) { fail("completed entry restarted") })
        } finally {
            queue.deleteAfterLinkedCompletion(token)
        }
    }

    @Test fun unreadableQueueIsRetriedWithoutStartingAnything() {
        assertFalse(PrivateWapRecovery.process("a".repeat(64), { null }) { fail("started on corrupt metadata") })
    }

    @Test fun startFailureRetainsRetryAndCancellationPropagates() {
        val token = "a".repeat(64)
        assertFalse(PrivateWapRecovery.process(token, { listOf("w$token") }) { error("invented failure") })
        try {
            PrivateWapRecovery.process(token, { listOf("w$token") }) {
                throw kotlinx.coroutines.CancellationException("cancelled")
            }
            fail("cancellation was swallowed")
        } catch (_: kotlinx.coroutines.CancellationException) { }
    }
}
