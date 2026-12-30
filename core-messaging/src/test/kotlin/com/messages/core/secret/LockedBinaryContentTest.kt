package com.messages.core.secret

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LockedBinaryContentTest {
    private lateinit var context: Context
    @Before fun setUp() { context = ApplicationProvider.getApplicationContext(); TestKeyBox.install(); LockedContent.destroyKey(context) }
    @After fun tearDown() { LockedContent.destroyKey(context); TestKeyBox.uninstall(); LockedContent.resetCacheForTests() }

    @Test fun roundTripAuthenticatesPayloadAndField() {
        val plain = byteArrayOf(1, 2, 3, 4, 5)
        val sealed = LockedContent.sealBinary(context, "bundle-one", plain, allowPending = false)
        assertFalse(sealed.contentEquals(plain))
        assertArrayEquals(plain, LockedContent.openBinary(context, "bundle-one", sealed))
        assertNull(LockedContent.openBinary(context, "bundle-two", sealed))
        sealed[sealed.lastIndex] = (sealed.last().toInt() xor 1).toByte()
        assertNull(LockedContent.openBinary(context, "bundle-one", sealed))
    }

    @Test fun incomingCanUsePendingGradeButOutgoingCannot() {
        assertTrue(LockedContent.available(context))
        LockedContent.failRealCipherForTests = true
        try {
            val sealed = LockedContent.sealBinary(context, "bundle", byteArrayOf(9), allowPending = true)
            assertEquals(2, sealed[0].toInt())
            assertArrayEquals(byteArrayOf(9), LockedContent.openBinary(context, "bundle", sealed))
            assertTrue(runCatching { LockedContent.sealBinary(context, "bundle", byteArrayOf(9), allowPending = false) }.isFailure)
        } finally { LockedContent.failRealCipherForTests = false }
    }

    @Test fun rejectsOversizedBinary() {
        assertTrue(runCatching {
            LockedContent.sealBinary(context, "bundle", ByteArray(LockedContent.MAX_BINARY_BYTES + 1), false)
        }.isFailure)
    }
}
