package com.messages.core.secret

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.messages.core.mms.MmsPduParser.Attachment
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LockedMmsMediaTest {
    private lateinit var context: Context
    @Before fun setUp() { context = ApplicationProvider.getApplicationContext(); TestKeyBox.install(); LockedContent.destroyKey(context) }
    @After fun tearDown() { LockedContent.destroyKey(context); TestKeyBox.uninstall(); LockedContent.resetCacheForTests() }

    @Test fun protectsAllPartsAndRestoresPrimary() {
        val parts = listOf(Attachment("application/pdf", "a.pdf", byteArrayOf(1, 2)), Attachment("audio/mp4", "voice.m4a", byteArrayOf(3, 4, 5)))
        val file = LockedMmsMedia.write(context, parts, allowPending = true)!!
        try {
            assertFalse(file.readBytes().toString(Charsets.ISO_8859_1).contains("voice.m4a"))
            assertTrue(LockedMmsMedia.verify(context, file, parts))
            assertFalse(LockedMmsMedia.verify(context, file, parts.dropLast(1)))
            val payload = LockedMmsMedia.readPayload(context, file)!!
            val decoded = LockedMmsMedia.decode(payload)!!
            assertEquals(2, decoded.size)
            assertEquals("a.pdf", decoded[0].name)
            assertArrayEquals(parts[0].data, decoded[0].data)
            assertArrayEquals(parts[1].data, decoded[1].data)
            val primary = LockedMmsMedia.readPrimary(context, file)!!
            assertEquals("audio/mp4", primary.mimeType)
            assertArrayEquals(parts[1].data, primary.data)
            primary.data.fill(0); decoded.forEach { it.data.fill(0) }; payload.fill(0)
        } finally { file.delete() }
    }

    @Test fun normalCopySurvivesLockedKeyDestruction() {
        val parts = listOf(Attachment("audio/mp4", "voice.m4a", byteArrayOf(1, 2, 3)), Attachment("application/pdf", "a.pdf", byteArrayOf(4)))
        val protectedFile = LockedMmsMedia.write(context, parts, false)!!
        val payload = LockedMmsMedia.readPayload(context, protectedFile)!!
        val normal = com.messages.core.media.PlainMmsMedia.writePayload(context, payload)!!
        payload.fill(0)
        try {
            LockedContent.destroyKey(context)
            val copy = com.messages.core.media.PlainMmsMedia.readPayload(normal)!!
            val decoded = LockedMmsMedia.decode(copy)!!
            assertEquals(2, decoded.size)
            assertArrayEquals(parts[0].data, decoded[0].data)
            assertArrayEquals(parts[1].data, decoded[1].data)
            copy.fill(0); decoded.forEach { it.data.fill(0) }
        } finally { protectedFile.delete(); normal.delete() }
    }

    @Test fun rejectsTamperingAndMalformedPayload() {
        val file = LockedMmsMedia.write(context, listOf(Attachment("audio/mp4", null, byteArrayOf(1, 2))), true)!!
        try {
            val bytes = file.readBytes(); bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte(); file.writeBytes(bytes)
            assertNull(LockedMmsMedia.readPayload(context, file))
            assertFalse(LockedMmsMedia.verify(context, file, listOf(Attachment("audio/mp4", null, byteArrayOf(1, 2)))))
            assertNull(LockedMmsMedia.decode(byteArrayOf(0, 1, 2)))
            assertNull(LockedMmsMedia.writePayload(context, byteArrayOf(0, 1, 2)))
        } finally { file.delete() }
    }
}
