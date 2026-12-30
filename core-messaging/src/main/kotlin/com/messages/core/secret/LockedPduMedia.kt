package com.messages.core.secret

import android.content.Context
import com.messages.core.io.BoundedRead
import com.messages.core.mms.MmsPduParser
import java.io.File

/** Authenticated original receive PDU, including parts the display parser does not render. */
object LockedPduMedia {
    private const val SUFFIX = ".lockedpdu"

    @androidx.annotation.VisibleForTesting
    internal var failWriteForTests = false

    fun isProtected(file: File): Boolean = file.name.endsWith(SUFFIX)

    fun write(context: Context, pdu: ByteArray, allowPending: Boolean): File? {
        if (failWriteForTests || !valid(pdu)) return null
        var file: File? = null
        return try {
            val dir = File(context.filesDir, "mms_media")
            check(dir.isDirectory || dir.mkdirs())
            file = File.createTempFile("pdu_", SUFFIX, dir)
            val sealed = LockedContent.sealBinary(context, field(file), pdu, allowPending)
            try { file.writeBytes(sealed) } finally { sealed.fill(0) }
            file
        } catch (_: Exception) {
            file?.delete()
            null
        }
    }

    /** Returns a fully authenticated, strictly parsed PDU; caller clears returned bytes. */
    fun read(context: Context, file: File): ByteArray? {
        if (!isProtected(file)) return null
        val sealed = BoundedRead.readFile(file, MmsPduParser.MAX_PDU_BYTES + 64) ?: return null
        val pdu = try { LockedContent.openBinary(context, field(file), sealed) } finally { sealed.fill(0) }
            ?: return null
        if (!valid(pdu)) { pdu.fill(0); return null }
        return pdu
    }

    fun verify(context: Context, file: File, expected: ByteArray): Boolean {
        val actual = read(context, file) ?: return false
        return try { actual.contentEquals(expected) } finally { actual.fill(0) }
    }

    /** Caller owns the returned part's data and must clear it. */
    fun readPrimary(context: Context, file: File): MmsPduParser.Attachment? {
        val pdu = read(context, file) ?: return null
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

    private fun field(file: File) = "mms-pdu:${file.name}"
}
