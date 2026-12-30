package com.messages.app.ui.chat

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VoiceTemporaryFilesTest {
    @Test fun removesOnlyAbandonedCaptureFiles() {
        val dir = Files.createTempDirectory("voice-cleanup").toFile()
        val abandoned = File(dir, "voice_old.m4a").apply { writeBytes(byteArrayOf(1, 2)) }
        val unrelated = File(dir, "unrelated.txt").apply { writeText("keep") }
        val subdirectory = File(dir, "voice_directory.m4a").apply { mkdir() }
        assertTrue(VoiceTemporaryFiles.sweep(dir))
        assertFalse(abandoned.exists())
        assertTrue(unrelated.exists())
        assertTrue(subdirectory.isDirectory)
        unrelated.delete()
        subdirectory.delete()
        dir.delete()
    }
}
