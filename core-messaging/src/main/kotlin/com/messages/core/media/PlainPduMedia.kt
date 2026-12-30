package com.messages.core.media

import android.content.Context
import com.messages.core.io.BoundedRead
import com.messages.core.mms.MmsPduParser
import java.io.File

/** Original PDU of a message explicitly restored or moved into normal space. */
object PlainPduMedia {
    private const val SUFFIX = ".normalpdu"
    fun isPdu(file: File): Boolean = file.name.endsWith(SUFFIX)

    fun write(context: Context, pdu: ByteArray): File? {
        if (!valid(pdu)) return null
        var file: File? = null
        return try {
            val dir = File(context.filesDir, "mms_media")
            check(dir.isDirectory || dir.mkdirs())
            file = File.createTempFile("normal_pdu_", SUFFIX, dir)
            file.writeBytes(pdu)
            file
        } catch (_: Exception) { file?.delete(); null }
    }

    fun read(file: File): ByteArray? {
        if (!isPdu(file)) return null
        val pdu = BoundedRead.readFile(file, MmsPduParser.MAX_PDU_BYTES) ?: return null
        if (!valid(pdu)) { pdu.fill(0); return null }
        return pdu
    }

    fun readPrimary(file: File): MmsPduParser.Attachment? {
        val pdu = read(file) ?: return null
        val parts = try { MmsPduParser.parseRetrieveConfStrict(pdu)?.attachments } finally { pdu.fill(0) } ?: return null
        val selected = parts.firstOrNull {
            it.mimeType.startsWith("image/") || it.mimeType.startsWith("video/") || it.mimeType.startsWith("audio/")
        } ?: parts.firstOrNull()
        parts.filter { it !== selected }.forEach { it.data.fill(0) }
        return selected
    }

    private fun valid(pdu: ByteArray): Boolean {
        val parsed = MmsPduParser.parseRetrieveConfStrict(pdu) ?: return false
        parsed.attachments.forEach { it.data.fill(0) }
        return true
    }
}
