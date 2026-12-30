package com.messages.core.mms

import android.content.Context
import android.net.Uri
import android.provider.Telephony
import com.messages.core.io.BoundedRead

/**
 * Read-only retry probe for a normal-space provider write. A partial or
 * ambiguous row is never adopted or deleted. Callers must serialize this
 * probe and any following insert with lock changes and other receive attempts.
 */
internal object ExistingIncomingMms {
    sealed interface Result {
        data object Absent : Result
        data class Complete(val id: Long) : Result
        data object Indeterminate : Result
    }

    fun inspect(
        context: Context,
        transactionId: String,
        threadId: Long,
        sender: String,
        body: String,
        attachments: List<MmsPduParser.Attachment>,
        readPart: (Uri, Int) -> ByteArray? = { uri, limit ->
            context.contentResolver.openInputStream(uri)?.use { BoundedRead.readStream(it, limit) }
        },
    ): Result {
        if (transactionId.isBlank() || threadId <= 0 || sender.isBlank() || attachments.size > 64 ||
            attachments.sumOf { it.data.size.toLong() } > MmsPduParser.MAX_PDU_BYTES || body.length > MmsPduParser.MAX_PDU_BYTES) {
            return Result.Indeterminate
        }
        return try {
            val resolver = context.contentResolver
            val projection = arrayOf(Telephony.Mms._ID, Telephony.Mms.TRANSACTION_ID,
                Telephony.Mms.THREAD_ID, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_TYPE)
            // Search every MMS box: a partial row in an unexpected box must
            // block a retry rather than being mistaken for an absent row.
            val cursor = resolver.query(Telephony.Mms.CONTENT_URI, projection,
                "${Telephony.Mms.TRANSACTION_ID} = ?", arrayOf(transactionId), null) ?: return Result.Indeterminate
            val id = cursor.use {
                if (!it.moveToFirst()) return Result.Absent
                val id = it.getLong(it.getColumnIndexOrThrow(Telephony.Mms._ID))
                if (id <= 0 || it.getString(it.getColumnIndexOrThrow(Telephony.Mms.TRANSACTION_ID)) != transactionId ||
                    it.getLong(it.getColumnIndexOrThrow(Telephony.Mms.THREAD_ID)) != threadId ||
                    it.getInt(it.getColumnIndexOrThrow(Telephony.Mms.MESSAGE_BOX)) != Telephony.Mms.MESSAGE_BOX_INBOX ||
                    it.getInt(it.getColumnIndexOrThrow(Telephony.Mms.MESSAGE_TYPE)) != 132 || it.moveToNext()) {
                    return Result.Indeterminate
                }
                id
            }
            val addressUri = Uri.parse("content://mms/$id/addr")
            val addressCursor = resolver.query(addressUri,
                arrayOf(Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE), null, null, null)
                ?: return Result.Indeterminate
            val addressMatches = addressCursor.use {
                var fromCount = 0
                var matches = false
                while (it.moveToNext()) {
                    if (it.getInt(it.getColumnIndexOrThrow(Telephony.Mms.Addr.TYPE)) == 137) {
                        fromCount++
                        matches = it.getString(it.getColumnIndexOrThrow(Telephony.Mms.Addr.ADDRESS)) == sender
                    }
                }
                fromCount == 1 && matches
            }
            if (!addressMatches) return Result.Indeterminate

            val partUri = Uri.parse("content://mms/$id/part")
            val parts = resolver.query(partUri, arrayOf(Telephony.Mms.Part._ID, Telephony.Mms.Part.CONTENT_TYPE,
                Telephony.Mms.Part.NAME, Telephony.Mms.Part.TEXT), null, null, "${Telephony.Mms.Part._ID} ASC")
                ?: return Result.Indeterminate
            val matches = parts.use { cursorParts ->
                if (body.isNotBlank()) {
                    if (!cursorParts.moveToNext() ||
                        cursorParts.getString(cursorParts.getColumnIndexOrThrow(Telephony.Mms.Part.CONTENT_TYPE)) != "text/plain" ||
                        cursorParts.getString(cursorParts.getColumnIndexOrThrow(Telephony.Mms.Part.TEXT)) != body) return@use false
                }
                for (attachment in attachments) {
                    if (!cursorParts.moveToNext()) return@use false
                    val partId = cursorParts.getLong(cursorParts.getColumnIndexOrThrow(Telephony.Mms.Part._ID))
                    val mime = cursorParts.getString(cursorParts.getColumnIndexOrThrow(Telephony.Mms.Part.CONTENT_TYPE))
                    val name = cursorParts.getString(cursorParts.getColumnIndexOrThrow(Telephony.Mms.Part.NAME))
                    if (partId <= 0 || mime != attachment.mimeType || name != attachment.name) return@use false
                    val data = readPart(Uri.parse("content://mms/part/$partId"), attachment.data.size) ?: return@use false
                    val equal = try { data.contentEquals(attachment.data) } finally { data.fill(0) }
                    if (!equal) return@use false
                }
                !cursorParts.moveToNext()
            }
            if (matches) Result.Complete(id) else Result.Indeterminate
        } catch (_: Exception) {
            Result.Indeterminate
        }
    }
}
