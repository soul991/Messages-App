package com.messages.core.secret

import android.content.Context
import com.messages.core.io.BoundedRead
import com.messages.core.mms.MmsPduParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** One authenticated file preserves every attachment of a locked audio-containing MMS. */
object LockedMmsMedia {
    private const val SUFFIX = ".lockedmms"
    private const val MAGIC = 0x4d4d5331
    private const val MAX_PARTS = 64
    private const val MAX_LABEL_BYTES = 64 * 1024
    private const val MAX_PAYLOAD = LockedContent.MAX_BINARY_BYTES

    fun isProtected(file: File): Boolean = file.name.endsWith(SUFFIX)

    fun write(context: Context, parts: List<MmsPduParser.Attachment>, allowPending: Boolean): File? {
        val payload = encode(parts) ?: return null
        return try { writePayload(context, payload, allowPending) } finally { payload.fill(0) }
    }

    /** Used by restore only after structural validation of the entire bundle. */
    fun writePayload(context: Context, payload: ByteArray, allowPending: Boolean = false): File? {
        val checked = decode(payload) ?: return null
        checked.forEach { it.data.fill(0) }
        var file: File? = null
        return try {
            val dir = File(context.filesDir, "mms_media")
            check(dir.isDirectory || dir.mkdirs())
            file = File.createTempFile("bundle_", SUFFIX, dir)
            val sealed = LockedContent.sealBinary(context, field(file), payload, allowPending)
            try { file.writeBytes(sealed) } finally { sealed.fill(0) }
            file
        } catch (_: Exception) {
            file?.delete()
            null
        }
    }

    /** Returns authenticated, structurally valid bytes; caller clears the returned array. */
    fun readPayload(context: Context, file: File): ByteArray? {
        if (!isProtected(file)) return null
        val sealed = BoundedRead.readFile(file, MAX_PAYLOAD + 64) ?: return null
        val payload = try { LockedContent.openBinary(context, field(file), sealed) } finally { sealed.fill(0) }
            ?: return null
        val parts = decode(payload)
        if (parts == null) { payload.fill(0); return null }
        parts.forEach { it.data.fill(0) }
        return payload
    }

    /** Caller owns the returned attachment bytes and must clear them after use. */
    fun readPrimary(context: Context, file: File): MmsPduParser.Attachment? {
        val payload = readPayload(context, file) ?: return null
        val parts = try { decode(payload) } finally { payload.fill(0) } ?: return null
        val selected = parts.firstOrNull { isDisplayable(it.mimeType) } ?: parts.firstOrNull()
        parts.filter { it !== selected }.forEach { it.data.fill(0) }
        return selected
    }

    /** Compare authenticated persisted parts to the parsed input before releasing the PDU. */
    fun verify(context: Context, file: File, expected: List<MmsPduParser.Attachment>): Boolean {
        val payload = readPayload(context, file) ?: return false
        val actual = try { decode(payload) } finally { payload.fill(0) } ?: return false
        return try {
            actual.size == expected.size && actual.indices.all { i ->
                actual[i].mimeType == expected[i].mimeType && actual[i].name == expected[i].name &&
                    actual[i].data.contentEquals(expected[i].data)
            }
        } finally { actual.forEach { it.data.fill(0) } }
    }

    internal fun encode(parts: List<MmsPduParser.Attachment>): ByteArray? = try {
        require(parts.isNotEmpty() && parts.size <= MAX_PARTS)
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        data.writeInt(MAGIC)
        data.writeInt(parts.size)
        var total = 8L
        for (part in parts) {
            val mime = part.mimeType.toByteArray(Charsets.UTF_8)
            val name = part.name?.toByteArray(Charsets.UTF_8)
            require(mime.isNotEmpty() && mime.size <= MAX_LABEL_BYTES && (name == null || name.size <= MAX_LABEL_BYTES))
            total += 12L + mime.size + (name?.size ?: 0) + part.data.size
            require(total <= MAX_PAYLOAD)
            data.writeInt(mime.size); data.write(mime)
            data.writeInt(name?.size ?: -1); if (name != null) data.write(name)
            data.writeInt(part.data.size); data.write(part.data)
        }
        data.flush()
        out.toByteArray()
    } catch (_: Exception) { null }

    internal fun decode(payload: ByteArray): List<MmsPduParser.Attachment>? {
        if (payload.size > MAX_PAYLOAD) return null
        val decoded = mutableListOf<MmsPduParser.Attachment>()
        return try {
            val data = DataInputStream(ByteArrayInputStream(payload))
            require(data.readInt() == MAGIC)
            val count = data.readInt()
            require(count in 1..MAX_PARTS)
            fun bytes(length: Int, max: Int): ByteArray {
                require(length in 0..max && length <= data.available())
                return ByteArray(length).also(data::readFully)
            }
            repeat(count) {
                val mime = bytes(data.readInt(), MAX_LABEL_BYTES).toString(Charsets.UTF_8)
                require(mime.isNotEmpty())
                val nameLength = data.readInt()
                val name = if (nameLength == -1) null else bytes(nameLength, MAX_LABEL_BYTES).toString(Charsets.UTF_8)
                val attachment = bytes(data.readInt(), MAX_PAYLOAD)
                decoded += MmsPduParser.Attachment(mime, name, attachment)
            }
            require(data.available() == 0)
            decoded
        } catch (_: Exception) {
            decoded.forEach { it.data.fill(0) }
            null
        }
    }

    private fun field(file: File) = "mms-bundle:${file.name}"
    private fun isDisplayable(mime: String) = mime.startsWith("image/") || mime.startsWith("video/") || mime.startsWith("audio/")
}
