package com.messages.core.secret

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.messages.core.mms.MmsPduBuilder
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LockedPduMediaTest {
    private lateinit var context: Context
    @Before fun setUp() { context = ApplicationProvider.getApplicationContext(); TestKeyBox.install(); LockedContent.destroyKey(context) }
    @After fun tearDown() { LockedContent.destroyKey(context); TestKeyBox.uninstall(); LockedContent.resetCacheForTests() }

    @Test fun originalMultipartPduIncludingUndisplayedMarkupSurvives() {
        val audio = byteArrayOf(1, 2, 3, 4)
        val markup = "invented smil markup".toByteArray()
        val pdu = MmsPduBuilder.buildSendReq(listOf("+15550001111"), listOf(
            MmsPduBuilder.Part("audio/mp4", "voice.m4a", audio),
            MmsPduBuilder.Part("application/smil", "layout.smil", markup),
        ), "invented-tx").also { it[1] = 0x84.toByte() }
        val file = LockedPduMedia.write(context, pdu, allowPending = true)!!
        try {
            assertFalse(file.readBytes().toString(Charsets.ISO_8859_1).contains("invented smil markup"))
            assertTrue(LockedPduMedia.verify(context, file, pdu))
            val read = LockedPduMedia.read(context, file)!!
            assertArrayEquals(pdu, read)
            val primary = LockedPduMedia.readPrimary(context, file)!!
            assertEquals("audio/mp4", primary.mimeType)
            assertArrayEquals(audio, primary.data)
            primary.data.fill(0); read.fill(0)
            val damaged = file.readBytes(); damaged[damaged.lastIndex] = (damaged.last().toInt() xor 1).toByte(); file.writeBytes(damaged)
            assertFalse(LockedPduMedia.verify(context, file, pdu))
        } finally { file.delete() }
    }

    @Test fun truncatedPduIsNotAccepted() {
        assertNull(LockedPduMedia.write(context, byteArrayOf(0x8c.toByte(), 0x84.toByte(), 0x84.toByte()), true))
    }
}
