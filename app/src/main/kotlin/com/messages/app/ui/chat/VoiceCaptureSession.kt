package com.messages.app.ui.chat

import java.io.File

/** Owns one private temporary recording until it is sent or explicitly discarded. */
internal class VoiceCaptureSession(
    private val directory: File,
    private val deviceFactory: () -> VoiceCaptureDevice,
) {
    private var device: VoiceCaptureDevice? = null
    private var recording: File? = null
    private var preview: File? = null

    fun start(maxBytes: Long): Boolean {
        if (device != null || preview != null || maxBytes <= 0) return false
        var file: File? = null
        var next: VoiceCaptureDevice? = null
        return try {
            check(directory.isDirectory || directory.mkdirs())
            file = File.createTempFile("voice_", ".m4a", directory)
            next = deviceFactory()
            next.start(file, maxBytes)
            recording = file
            device = next
            true
        } catch (_: Exception) {
            runCatching { next?.release() }
            file?.delete()
            false
        }
    }

    fun stop(): File? {
        val current = device ?: return null
        val file = recording
        device = null
        recording = null
        val completed = try {
            current.stop()
            file?.takeIf { it.isFile && it.length() > 0 }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { current.release() }
        }
        if (completed == null) file?.delete()
        preview = completed
        return completed
    }

    /** Interruptions, leaving the screen and explicit discard destroy the temporary clip. */
    fun discard() {
        val current = device
        val file = recording
        device = null
        recording = null
        if (current != null) {
            runCatching { current.stop() }
            runCatching { current.release() }
        }
        file?.delete()
        preview?.delete()
        preview = null
    }
}

internal interface VoiceCaptureDevice {
    fun start(file: File, maxBytes: Long)
    fun stop()
    fun release()
}
