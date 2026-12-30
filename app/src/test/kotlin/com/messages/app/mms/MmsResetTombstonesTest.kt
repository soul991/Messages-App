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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MmsResetTombstonesTest {
    private lateinit var context: Context
    private val token = "0123456789abcdef0123456789abcdef"

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After fun tearDown() {
        context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun suppressionSurvivesReconstructionWithoutKeepingRecoveryToken() {
        val transaction = "invented-carrier-transaction"
        val digest = MmsResetTombstones.digest(byteArrayOf(1, 2, 3))
        var store = MmsResetTombstones(context)
        assertTrue(store.record(token, transaction, digest))
        assertTrue(store.recordedForToken(token))
        store = MmsResetTombstones(context)
        assertTrue(store.blocks(transaction, null))
        assertTrue(store.blocks(null, digest))
        assertFalse(store.blocks("different", null))
        assertTrue(store.forgetToken(token))
        assertFalse(store.recordedForToken(token))
        assertTrue(store.blocks(transaction, null))
        val stored = context.getSharedPreferences("mms_reset_suppression", Context.MODE_PRIVATE).all.toString()
        assertFalse(stored.contains(transaction))
    }

    @Test fun missingStableIdentityCannotAuthorizeDiscard() {
        val store = MmsResetTombstones(context)
        assertFalse(store.record(token, null, null))
        assertFalse(store.record(token, "", "bad"))
        assertFalse(store.record("../unsafe", "invented", null))
        assertFalse(store.recordedForToken(token))
    }

    @Test fun exactNotificationFingerprintCanBeRetainedWithoutPduOrTransaction() {
        val fingerprint = MmsResetTombstones.digest(byteArrayOf(7, 8, 9))
        val store = MmsResetTombstones(context)
        assertTrue(store.record(token, null, null, fingerprint))
        assertTrue(MmsResetTombstones(context).blocks(null, null, fingerprint))
        assertFalse(store.blocks(null, null, MmsResetTombstones.digest(byteArrayOf(7, 8, 0))))
    }
}
