package com.messages.core.media

import android.content.Context
import com.messages.core.db.MessageEntity
import com.messages.core.db.MessagesDatabase
import com.messages.core.db.Spaces
import com.messages.core.db.VoiceMediaOperationEntity
import com.messages.core.io.BoundedRead
import com.messages.core.mms.MmsPduParser
import com.messages.core.secret.LockedMmsMedia
import com.messages.core.secret.LockedPduMedia
import com.messages.core.secret.LockedVoiceMedia
import java.io.File
import java.util.UUID

/** Both paths are journaled before the Room swap. Recovery keeps whichever path
 * Room committed, including files still used by another message. */
internal class MediaMove(private val context: Context, private val db: MessagesDatabase) {
    private val root = File(context.filesDir, "mms_media")

    suspend fun recover() {
        for (entry in db.mediaMoves().pending()) {
            val file = File(root, entry.stagedFileName)
            check(file.canonicalFile.parentFile == root.canonicalFile && file.name == entry.stagedFileName)
            if (!db.messages().hasMediaReference(file.absolutePath) && file.exists()) check(file.delete())
            db.mediaMoves().finish(entry.operationId)
        }
    }

    suspend fun stage(row: MessageEntity, target: String): String? {
        val source = MediaRef.asFile(row.mediaUri)
        val locking = target == Spaces.LOCKED
        val audio = row.mediaMimeType?.startsWith("audio/") == true
        if (source == null) {
            check(!audio || row.mediaUri == null)
            return null
        }
        val pdu = PlainPduMedia.isPdu(source) || LockedPduMedia.isProtected(source)
        val bundle = PlainMmsMedia.isBundle(source) || LockedMmsMedia.isProtected(source)
        if (!audio && !pdu && !bundle && !LockedVoiceMedia.isLockedVoice(source)) return null
        check(source.canonicalFile.parentFile == root.canonicalFile)
        val protected = LockedPduMedia.isProtected(source) || LockedMmsMedia.isProtected(source) ||
            LockedVoiceMedia.isLockedVoice(source)
        if (locking == protected) return null
        suspend fun track(file: File) {
            db.mediaMoves().track(VoiceMediaOperationEntity(UUID.randomUUID().toString(),
                row.id, file.name, "", target, "MOVE_CLEANUP"))
        }
        fun read(file: File) = when {
            LockedPduMedia.isProtected(file) -> LockedPduMedia.read(context, file)
            LockedMmsMedia.isProtected(file) -> LockedMmsMedia.readPayload(context, file)
            LockedVoiceMedia.isLockedVoice(file) -> LockedVoiceMedia.read(context, file)
            PlainPduMedia.isPdu(file) -> PlainPduMedia.read(file)
            PlainMmsMedia.isBundle(file) -> PlainMmsMedia.readPayload(file)
            else -> BoundedRead.readFile(file, MmsPduParser.MAX_PDU_BYTES)
        }
        val bytes = checkNotNull(read(source))
        try {
            track(source)
            val output = if (locking) {
                checkNotNull(when {
                    pdu -> LockedPduMedia.write(context, bytes, false)
                    bundle -> LockedMmsMedia.writePayload(context, bytes)
                    else -> LockedVoiceMedia.write(context, bytes)
                }).also { track(it) }
            } else {
                val suffix = when { pdu -> ".normalpdu"; bundle -> ".mmsbundle"; else -> ".m4a" }
                val file = File(root, "move_${UUID.randomUUID()}$suffix")
                track(file)
                check(file.createNewFile())
                file.outputStream().use { it.write(bytes); it.fd.sync() }
                file
            }
            val verified = checkNotNull(read(output))
            try { check(verified.contentEquals(bytes)) } finally { verified.fill(0) }
            return output.absolutePath
        } finally { bytes.fill(0) }
    }
}
