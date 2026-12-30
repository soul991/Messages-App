package com.messages.app.ui.chat

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VoiceCaptureSessionTest {
    private class FakeDevice(var failStart: Boolean = false, var failStop: Boolean = false) : VoiceCaptureDevice {
        lateinit var file: File
        var released = false
        override fun start(file: File, maxBytes: Long) {
            this.file = file
            if (failStart) error("start failed")
            file.writeBytes(byteArrayOf(1, 2, 3))
        }
        override fun stop() { if (failStop) error("stop failed") }
        override fun release() { released = true }
    }

    @Test fun previewIsKeptUntilDiscard() {
        val dir = Files.createTempDirectory("voice-session").toFile()
        val recorder = FakeDevice()
        val session = VoiceCaptureSession(dir) { recorder }
        assertTrue(session.start(1024))
        val clip = session.stop()!!
        assertTrue(clip.exists())
        assertTrue(recorder.released)
        assertFalse(session.start(1024))
        session.discard()
        assertFalse(clip.exists())
        dir.delete()
    }

    @Test fun interruptionDeletesActiveFileAndReleasesDevice() {
        val dir = Files.createTempDirectory("voice-session").toFile()
        val recorder = FakeDevice()
        val session = VoiceCaptureSession(dir) { recorder }
        assertTrue(session.start(1024))
        session.discard()
        assertFalse(recorder.file.exists())
        assertTrue(recorder.released)
        assertNull(session.stop())
        dir.delete()
    }

    @Test fun failuresDeleteTheTemporaryFile() {
        for (failureAtStart in listOf(true, false)) {
            val dir = Files.createTempDirectory("voice-session").toFile()
            val recorder = FakeDevice(failStart = failureAtStart, failStop = !failureAtStart)
            val session = VoiceCaptureSession(dir) { recorder }
            if (failureAtStart) assertFalse(session.start(1024)) else {
                assertTrue(session.start(1024))
                assertNull(session.stop())
            }
            assertTrue(recorder.released)
            assertTrue(dir.listFiles()!!.isEmpty())
            dir.delete()
        }
    }
}
