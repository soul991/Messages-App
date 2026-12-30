package com.messages.core.secret

import android.content.Context
import com.messages.core.io.BoundedRead
import java.io.File
import java.util.Base64

/** New locked voice attachments are sealed before any bytes are written to disk. */
object LockedVoiceMedia {
    private const val SUFFIX = ".lockedvoice"
    private const val MAX_AUDIO_BYTES = 1_000_000
    private const val MAX_SEALED_BYTES = 2_000_000

    fun isLockedVoice(file: File): Boolean = file.name.endsWith(SUFFIX)

    /** Returns null on any failure; plaintext is never written to this persistent file. */
    fun write(context: Context, audio: ByteArray): File? {
        if (audio.isEmpty() || audio.size > MAX_AUDIO_BYTES || !LockedContent.available(context)) return null
        var file: File? = null
        return try {
            val dir = File(context.filesDir, "mms_media")
            check(dir.isDirectory || dir.mkdirs())
            file = File.createTempFile("voice_", SUFFIX, dir)
            val sealed = LockedContent.sealText(context, field(file), Base64.getEncoder().encodeToString(audio))
            // User-initiated locked writes require the canonical key, not the pending grade.
            check(sealed.startsWith(LockedContent.MARKER))
            file.writeText(sealed, Charsets.UTF_8)
            file
        } catch (_: Exception) {
            file?.delete()
            null
        }
    }

    fun read(context: Context, file: File): ByteArray? {
        if (!isLockedVoice(file)) return null
        return try {
            val bytes = BoundedRead.readFile(file, MAX_SEALED_BYTES) ?: return null
            val sealed = bytes.toString(Charsets.UTF_8)
            if (!sealed.startsWith(LockedContent.MARKER)) return null
            val opened = LockedContent.openText(context, field(file), sealed)
            if (opened == sealed || LockedContent.isSealed(opened)) return null
            Base64.getDecoder().decode(opened).takeIf { it.isNotEmpty() && it.size <= MAX_AUDIO_BYTES }
        } catch (_: Exception) {
            null
        }
    }

    private fun field(file: File) = "voice-file:${file.name}"
}
