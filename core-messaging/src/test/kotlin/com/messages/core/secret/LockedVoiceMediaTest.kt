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
class LockedVoiceMediaTest {
    private lateinit var context: Context

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        TestKeyBox.install()
        LockedContent.destroyKey(context)
    }

    @After fun tearDown() {
        LockedContent.destroyKey(context)
        TestKeyBox.uninstall()
        LockedContent.resetCacheForTests()
    }

    @Test fun encryptedFileRoundTripsAndRejectsTampering() {
        val sample = "invented audio bytes".toByteArray()
        val file = LockedVoiceMedia.write(context, sample)!!
        try {
            assertFalse(file.readBytes().contentEquals(sample))
            assertFalse(file.readText().contains("invented audio"))
            assertArrayEquals(sample, LockedVoiceMedia.read(context, file))
            file.writeText(file.readText().dropLast(5) + "xxxxx")
            assertNull(LockedVoiceMedia.read(context, file))
        } finally { file.delete() }
    }

    @Test fun ciphertextCannotBeMovedToAnotherFilename() {
        val file = LockedVoiceMedia.write(context, byteArrayOf(1, 2, 3))!!
        val other = java.io.File(file.parentFile, "other.lockedvoice")
        try {
            file.copyTo(other, overwrite = true)
            assertNull(LockedVoiceMedia.read(context, other))
        } finally { file.delete(); other.delete() }
    }

    @Test fun refusesEmptyAndOversizedRecordings() {
        assertNull(LockedVoiceMedia.write(context, byteArrayOf()))
        assertNull(LockedVoiceMedia.write(context, ByteArray(1_000_001)))
    }
}
