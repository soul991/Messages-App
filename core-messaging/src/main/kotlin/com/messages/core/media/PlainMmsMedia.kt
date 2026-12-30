package com.messages.core.media

import android.content.Context
import com.messages.core.io.BoundedRead
import com.messages.core.mms.MmsPduParser
import com.messages.core.secret.LockedMmsMedia
import java.io.File

/** Normal-space copy of a formerly locked multi-part MMS. */
object PlainMmsMedia {
    private const val SUFFIX = ".mmsbundle"
    private const val MAX_PAYLOAD = 9 * 1024 * 1024

    fun isBundle(file: File): Boolean = file.name.endsWith(SUFFIX)

    fun writePayload(context: Context, payload: ByteArray): File? {
        val parts = LockedMmsMedia.decode(payload) ?: return null
        parts.forEach { it.data.fill(0) }
        var file: File? = null
        return try {
            val dir = File(context.filesDir, "mms_media")
            check(dir.isDirectory || dir.mkdirs())
            file = File.createTempFile("normal_bundle_", SUFFIX, dir)
            file.writeBytes(payload)
            file
        } catch (_: Exception) {
            file?.delete()
            null
        }
    }

    fun readPayload(file: File): ByteArray? {
        if (!isBundle(file)) return null
        val payload = BoundedRead.readFile(file, MAX_PAYLOAD) ?: return null
        val parts = LockedMmsMedia.decode(payload)
        if (parts == null) { payload.fill(0); return null }
        parts.forEach { it.data.fill(0) }
        return payload
    }

    fun readPrimary(file: File): MmsPduParser.Attachment? {
        val payload = readPayload(file) ?: return null
        val parts = try { LockedMmsMedia.decode(payload) } finally { payload.fill(0) } ?: return null
        val selected = parts.firstOrNull {
            it.mimeType.startsWith("image/") || it.mimeType.startsWith("video/") || it.mimeType.startsWith("audio/")
        } ?: parts.firstOrNull()
        parts.filter { it !== selected }.forEach { it.data.fill(0) }
        return selected
    }
}
