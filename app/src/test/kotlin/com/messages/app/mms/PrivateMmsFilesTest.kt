package com.messages.app.mms

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PrivateMmsFilesTest {
    private val token = "0123456789abcdef0123456789abcdef"

    @Test fun keepsBothCopiesUntilVerifiedAndSurvivesReconstruction() {
        val root = Files.createTempDirectory("private-mms").toFile()
        val source = File(root, "download.pdu").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val directory = File(root, "private")
        val first = PrivateMmsFiles(directory, root, 1024)
        val staged = first.stage(token, source)!!
        assertTrue(source.exists())
        assertArrayEquals(source.readBytes(), staged.readBytes())
        assertFalse(first.deleteAfterVerified(token, source, false))
        val afterRestart = PrivateMmsFiles(directory, root, 1024)
        assertEquals(staged.canonicalFile, afterRestart.stage(token, source)!!.canonicalFile)
        assertTrue(afterRestart.deleteAfterVerified(token, source, true))
        assertFalse(source.exists()); assertFalse(staged.exists())
        directory.delete(); root.delete()
    }

    @Test fun refusesMismatchOversizeAndUnsafeNamesWithoutDeletingSource() {
        val root = Files.createTempDirectory("private-mms").toFile()
        val source = File(root, "download.pdu").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val directory = File(root, "private")
        val store = PrivateMmsFiles(directory, root, 3)
        val staged = store.stage(token, source)!!
        source.writeBytes(byteArrayOf(4, 5, 6))
        assertNull(store.stage(token, source))
        assertFalse(store.deleteAfterVerified(token, source, true))
        assertTrue(source.exists()); assertTrue(staged.exists())
        assertNull(store.stage("../bad", source))
        source.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertNull(store.stage(token, source))
        assertTrue(source.exists()); assertTrue(staged.exists())
        source.delete(); staged.delete(); directory.delete(); root.delete()
    }

    @Test fun confirmedResetDeletionIsContainedAndCanResumeAfterInterruption() {
        val root = Files.createTempDirectory("private-mms-reset").toFile()
        val downloads = File(root, "downloads").apply { mkdirs() }
        val source = File(downloads, "download.pdu").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val other = File(root, "other.pdu").apply { writeBytes(byteArrayOf(4)) }
        val directory = File(root, "private")
        val store = PrivateMmsFiles(directory, downloads, 1024)
        val staged = store.stage(token, source)!!
        assertFalse(store.deleteAfterConfirmedReset(token, other))
        assertTrue(staged.exists()); assertTrue(source.exists()); assertTrue(other.exists())
        assertTrue(staged.delete()) // Simulate interruption after deleting the private copy.
        assertTrue(PrivateMmsFiles(directory, downloads, 1024).deleteAfterConfirmedReset(token, source))
        assertFalse(source.exists()); assertTrue(other.exists())
        assertTrue(store.deleteAfterConfirmedReset(token, source))
        assertFalse(store.deleteAfterConfirmedReset("../unsafe", source))
        other.delete(); directory.delete(); downloads.delete(); root.delete()
    }

    @Test fun recordedVerificationAllowsResumedCleanupButRejectsChangedCopies() {
        val root = Files.createTempDirectory("private-mms-verified").toFile()
        val downloads = File(root, "downloads").apply { mkdirs() }
        val source = File(downloads, "download.pdu").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val directory = File(root, "private")
        val store = PrivateMmsFiles(directory, downloads, 1024)
        val staged = store.stage(token, source)!!
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(byteArrayOf(1, 2, 3))
            .joinToString("") { "%02x".format(it) }
        source.writeBytes(byteArrayOf(4, 5, 6))
        assertFalse(store.deleteAfterRecordedVerification(token, source, hash))
        assertTrue(source.exists()); assertTrue(staged.exists())
        source.writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(staged.delete()) // Interrupted after removing the first verified copy.
        assertTrue(PrivateMmsFiles(directory, downloads, 1024).deleteAfterRecordedVerification(token, source, hash))
        assertFalse(source.exists())
        assertTrue(store.deleteAfterRecordedVerification(token, source, hash))
        assertFalse(store.deleteAfterRecordedVerification(token, File(root, "outside.pdu"), hash))
        assertFalse(store.deleteAfterRecordedVerification(token, source, "invalid"))
        directory.delete(); downloads.delete(); root.delete()
    }
}
