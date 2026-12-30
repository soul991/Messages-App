package com.messages.app.mms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.telephony.CarrierConfigManager
import android.telephony.SmsManager
import com.messages.core.db.MessageEntity
import com.messages.core.media.MediaRef
import androidx.core.content.FileProvider
import com.messages.app.receiver.MmsSentReceiver
import com.messages.core.MessageRepository
import com.messages.core.io.BoundedRead
import com.messages.core.mms.MmsPduBuilder
import com.messages.core.mms.MmsPduParser
import com.messages.core.send.SendFailure
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Outgoing MMS: read the picked attachment, transcode oversized images down to
 * carrier-safe bytes, write the message to the Telephony provider first
 * (never-lose, mirrors the receive path), build the m-send-req PDU and hand it
 * to SmsManager.sendMultimediaMessage. [MmsSentReceiver] finalizes status.
 */
object MmsSender {

    /**
     * Rough hard ceiling for attachment bytes even on generous carriers;
     * effective per-SIM limits come from [carrierLimits].
     *
     * Public so every path that materialises attachment bytes (including the
     * resend path in ChatViewModel) bounds itself by the SAME number instead of
     * re-deriving one — R-17.
     */
    const val MAX_ATTACHMENT_BYTES = 1_000_000

    // Missing carrier values are inconclusive. Only an explicit opt-out blocks the handoff.
    internal fun carrierAllowsMms(enabled: Boolean?, groupEnabled: Boolean?, group: Boolean) =
        enabled != false && (!group || groupEnabled != false)

    internal fun carrierAllowsMms(context: Context, subId: Int?, address: String): Boolean {
        val config = runCatching {
            com.messages.app.sms.SmsManagers.forSubscription(context, subId).carrierConfigValues
        }.getOrNull()
        return carrierAllowsMms(
            config?.getBoolean(CarrierConfigManager.KEY_MMS_MMS_ENABLED_BOOL, true),
            config?.getBoolean(CarrierConfigManager.KEY_MMS_GROUP_MMS_ENABLED_BOOL, true),
            address.split(';').count { it.isNotBlank() } > 1,
        )
    }

    /**
     * Resolve effective outgoing MMS size and image bounds for [subId] from
     * `SmsManager.carrierConfigValues`, falling back conservatively when the
     * carrier does not report values (`STG2-BUG-01`).
     */
    internal fun carrierLimits(context: Context, subId: Int? = null): MmsImagePolicy.MmsLimits {
        val values = runCatching {
            com.messages.app.sms.SmsManagers.forSubscription(context, subId).carrierConfigValues
        }.getOrNull()
        return MmsImagePolicy.limitsFromCarrierConfig(
            rawMaxMessageBytes = values?.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 0) ?: 0,
            rawMaxWidth = values?.getInt(SmsManager.MMS_CONFIG_MAX_IMAGE_WIDTH, 0) ?: 0,
            rawMaxHeight = values?.getInt(SmsManager.MMS_CONFIG_MAX_IMAGE_HEIGHT, 0) ?: 0,
            hardAttachmentCap = MAX_ATTACHMENT_BYTES,
        )
    }

    /**
     * Reads + (for images) recompresses the content Uri into an MMS-ready
     * attachment fitted to the selected SIM's carrier limits.
     *
     * R-17: the limit is enforced BEFORE bytes are read into memory. Images are
     * decoded from the stream with `inSampleSize`, rotated per EXIF, resized to
     * carrier bounds, and JPEG-recompressed to fit with PDU headroom.
     */
    fun prepareAttachment(
        context: Context,
        uri: Uri,
        subId: Int? = null,
    ): MmsPduParser.Attachment? = try {
        val resolver = context.contentResolver
        val limits = carrierLimits(context, subId)
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val declared = BoundedRead.declaredSize(resolver, uri)
        val isImage = mime.startsWith("image/")
        when {
            // Early rejection on the provider's own declared length.
            isImage && declared != null && declared > MmsImagePolicy.MAX_SOURCE_IMAGE_BYTES -> null
            !isImage && declared != null && declared > limits.maxAttachmentBytes -> null

            isImage -> {
                val bounds = readImageBounds(context, uri)
                val exif = if (mime == "image/gif") MmsImagePolicy.ExifTransform(0)
                    else readExifTransform(context, uri)
                val fitsAsIs = when {
                    mime == "image/gif" ->
                        declared != null && declared <= limits.maxAttachmentBytes
                    mime in SENDABLE_IMAGE_TYPES ->
                        declared != null && declared <= limits.maxAttachmentBytes &&
                            bounds != null &&
                            MmsImagePolicy.dimensionsFit(
                                bounds.outWidth, bounds.outHeight,
                                limits.maxImageWidth, limits.maxImageHeight,
                            ) &&
                            exif.isIdentity
                    else -> false
                }
                val asIs = if (!fitsAsIs) null else {
                    // Bounded even so: a provider may under-declare its length.
                    BoundedRead.readUri(context, uri, limits.maxAttachmentBytes)
                        ?.let { MmsPduParser.Attachment(mime, nameFor(mime), it) }
                }
                asIs ?: compressImage(context, uri, limits, bounds, exif)
                    ?.let { MmsPduParser.Attachment("image/jpeg", "image.jpg", it) }
            }

            // Non-image: no transcode is possible, so the carrier ceiling is absolute.
            else -> BoundedRead.readUri(context, uri, limits.maxAttachmentBytes)
                ?.let { MmsPduParser.Attachment(mime, nameFor(mime), it) }
        }
    } catch (_: Exception) {
        null
    }

    /**
     * Store (provider first) + send one MMS. Returns the stored message id, or
     * null when the send couldn't even be handed to the platform (the stored
     * row is then marked FAILED so the user can retry from the bubble).
     */
    suspend fun send(
        context: Context,
        address: String,
        textBody: String,
        attachment: MmsPduParser.Attachment?,
        subId: Int? = null,
        space: String = com.messages.core.db.Spaces.NORMAL,
    ): Long? {
        val repo = MessageRepository.get(context)
        val transactionId = "T${System.currentTimeMillis().toString(16)}"
        val entity = repo.storeOutgoingMms(
            address, textBody, System.currentTimeMillis(), transactionId, attachment, space,
            requireStoredAttachment = true, subId = subId,
        )
        return submit(context, entity, attachment)
    }

    /** Retry the claimed row, preserving the selected SIM, attachment and recipients. */
    internal suspend fun sendClaimedAttachment(context: Context, message: MessageEntity): Boolean =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
            val attachment = runCatching {
                val ref = message.mediaUri ?: return@runCatching null
                val file = MediaRef.asFile(ref)
                val bytes = when {
                    file != null && file.canonicalFile.parentFile == File(context.filesDir, "mms_media").canonicalFile &&
                        !com.messages.core.secret.LockedVoiceMedia.isLockedVoice(file) ->
                        BoundedRead.readFile(file, MAX_ATTACHMENT_BYTES)
                    ref.matches(Regex("content://mms/part/[0-9]+")) ->
                        BoundedRead.readUri(context, Uri.parse(ref), MAX_ATTACHMENT_BYTES)
                    else -> null
                } ?: return@runCatching null
                if (bytes.isEmpty()) return@runCatching null
                val mime = message.mediaMimeType ?: "application/octet-stream"
                MmsPduParser.Attachment(mime, nameFor(mime), bytes)
            }.getOrNull()
            if (!canRetryAttachment(message, attachment != null)) {
                MessageRepository.get(context).onMmsSendResult(message.id, false, SendFailure.LOCAL_SEND_ERROR)
                return@withContext false
            }
            submit(context, message, attachment) != null
        }

    internal fun canRetryAttachment(message: MessageEntity, hasBytes: Boolean): Boolean =
        message.isOutgoing && !message.trashed && message.sendStatus == "SENDING" &&
            message.mmsTransactionId != null && !isVoiceMessage(message) &&
            (hasBytes || (message.mediaUri == null && message.mediaMimeType == null && message.body.isNotBlank()))

    private suspend fun submit(context: Context, entity: MessageEntity, attachment: MmsPduParser.Attachment?): Long? {
        val repo = MessageRepository.get(context)
        val subId = entity.subId
        val address = entity.address
        val textBody = entity.body
        if (!carrierAllowsMms(context, subId, address)) {
            repo.onMmsSendResult(entity.id, false, SendFailure.MMS_ERROR_MMS_DISABLED_BY_CARRIER)
            return null
        }
        return try {
            val transactionId = requireNotNull(entity.mmsTransactionId)
            val parts = buildList {
                if (textBody.isNotBlank()) {
                    add(MmsPduBuilder.Part("text/plain", null, textBody.toByteArray(Charsets.UTF_8)))
                }
                if (attachment != null) {
                    add(MmsPduBuilder.Part(attachment.mimeType, attachment.name, attachment.data))
                }
            }
            require(parts.isNotEmpty()) { "empty MMS" }
            // Group MMS is one PDU addressed to every recipient (§8.1).
            val pdu = MmsPduBuilder.buildSendReq(repo.recipientsOf(address), parts, transactionId)
            val limits = carrierLimits(context, subId)
            if (!MmsImagePolicy.pduFitsLimit(pdu.size, limits.maxMessageBytes)) {
                repo.onMmsSendResult(entity.id, success = false, resultCode = SendFailure.LOCAL_MMS_TOO_LARGE)
                return null
            }

            if (handoffPdu(context, entity.id, subId, pdu)) entity.id else null
        } catch (_: Exception) {
            repo.onMmsSendResult(entity.id, success = false, resultCode = SendFailure.LOCAL_SEND_ERROR)
            null
        }
    }

    internal sealed interface VoiceSendResult {
        data object CarrierDisabled : VoiceSendResult
        data object CarrierLimitUnavailable : VoiceSendResult
        data object TooLarge : VoiceSendResult
        data object NotStored : VoiceSendResult
        /** A row exists, including when the platform handoff failed; retry from that row. */
        data class Stored(val id: Long, val submitted: Boolean) : VoiceSendResult
    }

    /** Validate the complete PDU before storing or handing off a user-confirmed clip. */
    internal suspend fun sendVoice(
        context: Context,
        address: String,
        audio: ByteArray,
        subId: Int?,
        space: String,
    ): VoiceSendResult = kotlinx.coroutines.withContext(
        kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO,
    ) {
        if (!carrierAllowsMms(context, subId, address)) return@withContext VoiceSendResult.CarrierDisabled
        val limits = com.messages.app.ui.chat.VoiceSizeLimit.forSubscription(context, subId)
            ?: return@withContext VoiceSendResult.CarrierLimitUnavailable
        if (audio.isEmpty() || audio.size > limits.clipBytes) return@withContext VoiceSendResult.TooLarge
        if (address.isBlank()) return@withContext VoiceSendResult.NotStored
        val repo = MessageRepository.get(context)
        val transactionId = "V4VOICE" + java.util.UUID.randomUUID().toString().replace("-", "")
        val attachment = MmsPduParser.Attachment("audio/mp4", "voice.m4a", audio)
        val pdu = try {
            MmsPduBuilder.buildSendReq(
                repo.recipientsOf(address),
                listOf(MmsPduBuilder.Part(attachment.mimeType, attachment.name, attachment.data)),
                transactionId,
            )
        } catch (_: Exception) {
            return@withContext VoiceSendResult.NotStored
        }
        if (!com.messages.app.ui.chat.VoiceSizeLimit.pduFits(pdu.size, limits)) {
            pdu.fill(0)
            return@withContext VoiceSendResult.TooLarge
        }
        val entity = try {
            repo.storeOutgoingMms(
                address, "", System.currentTimeMillis(), transactionId, attachment, space,
                requireStoredAttachment = true, subId = subId,
            )
        } catch (_: Exception) {
            pdu.fill(0)
            // The store can fail immediately after committing. Preserve the
            // existing row rather than invite a duplicate send from preview.
            val existing = repo.db.messages().byMmsTransactionId(transactionId)
                ?: return@withContext VoiceSendResult.NotStored
            repo.onMmsSendResult(existing.id, success = false, resultCode = SendFailure.LOCAL_SEND_ERROR)
            return@withContext VoiceSendResult.Stored(existing.id, submitted = false)
        }
        val submitted = handoffPdu(context, entity.id, subId, pdu)
        VoiceSendResult.Stored(entity.id, submitted)
    }

    internal fun isVoiceMessage(message: com.messages.core.db.MessageEntity): Boolean =
        message.isOutgoing && message.mmsTransactionId?.startsWith("V4VOICE") == true &&
            message.mediaMimeType?.startsWith("audio/") == true

    /** Caller must atomically claim FAILED before entering this method. */
    internal suspend fun sendClaimedVoice(
        context: Context,
        message: com.messages.core.db.MessageEntity,
    ): VoiceSendResult = kotlinx.coroutines.withContext(
        kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO,
    ) {
        val repo = MessageRepository.get(context)
        suspend fun fail(result: VoiceSendResult): VoiceSendResult {
            val code = if (result is VoiceSendResult.TooLarge) SendFailure.LOCAL_MMS_TOO_LARGE
                else SendFailure.LOCAL_SEND_ERROR
            repo.onMmsSendResult(message.id, success = false, resultCode = code)
            return result
        }
        if (!isVoiceMessage(message) || message.sendStatus != "SENDING") {
            return@withContext fail(VoiceSendResult.NotStored)
        }
        if (!carrierAllowsMms(context, message.subId, message.address)) {
            repo.onMmsSendResult(message.id, false, SendFailure.MMS_ERROR_MMS_DISABLED_BY_CARRIER)
            return@withContext VoiceSendResult.CarrierDisabled
        }
        val limits = com.messages.app.ui.chat.VoiceSizeLimit.forSubscription(context, message.subId)
            ?: return@withContext fail(VoiceSendResult.CarrierLimitUnavailable)
        val file = com.messages.core.media.MediaRef.asFile(message.mediaUri)
            ?: return@withContext fail(VoiceSendResult.NotStored)
        val root = runCatching { File(context.filesDir, "mms_media").canonicalFile.path + File.separator }.getOrNull()
            ?: return@withContext fail(VoiceSendResult.NotStored)
        val path = runCatching { file.canonicalFile.path }.getOrNull()
            ?: return@withContext fail(VoiceSendResult.NotStored)
        if (!path.startsWith(root)) return@withContext fail(VoiceSendResult.NotStored)
        val protected = com.messages.core.secret.LockedVoiceMedia.isLockedVoice(file)
        if (message.space == com.messages.core.db.Spaces.LOCKED && !protected) {
            return@withContext fail(VoiceSendResult.NotStored)
        }
        val audio = if (protected) com.messages.core.secret.LockedVoiceMedia.read(context, file)
            else BoundedRead.readFile(file, MAX_ATTACHMENT_BYTES)
        if (audio == null) return@withContext fail(VoiceSendResult.NotStored)
        try {
            if (audio.isEmpty() || audio.size > limits.clipBytes) return@withContext fail(VoiceSendResult.TooLarge)
            val pdu = try {
                MmsPduBuilder.buildSendReq(
                    repo.recipientsOf(message.address),
                    listOf(MmsPduBuilder.Part(message.mediaMimeType ?: "audio/mp4", "voice.m4a", audio)),
                    "V4VOICE" + java.util.UUID.randomUUID().toString().replace("-", ""),
                )
            } catch (_: Exception) {
                return@withContext fail(VoiceSendResult.NotStored)
            }
            if (!com.messages.app.ui.chat.VoiceSizeLimit.pduFits(pdu.size, limits)) {
                pdu.fill(0)
                return@withContext fail(VoiceSendResult.TooLarge)
            }
            VoiceSendResult.Stored(message.id, handoffPdu(context, message.id, message.subId, pdu))
        } finally {
            audio.fill(0)
        }
    }

    private suspend fun handoffPdu(context: Context, messageId: Long, subId: Int?, pdu: ByteArray): Boolean {
        val repo = MessageRepository.get(context)
        var file: File? = null
        var token: String? = null
        return try {
            val directory = MmsTransactions.pduDir(context).apply { mkdirs() }
            file = File.createTempFile("send_${messageId}_", ".pdu", directory)
            file.writeBytes(pdu)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            token = MmsTransactions.register(context, file.name, uri, messageId = messageId)
            val callback = PendingIntent.getBroadcast(
                context, messageId.toInt(),
                Intent(context, MmsSentReceiver::class.java)
                    .setData(Uri.parse("messages-mms://send/$token"))
                    .putExtra(MmsTransactions.EXTRA_TOKEN, token),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            TelephonyGrants.grant(context, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            com.messages.app.sms.SmsManagers.forSubscription(context, subId)
                .sendMultimediaMessage(context, uri, null, null, callback)
            true
        } catch (_: Exception) {
            val record = token?.let { MmsTransactions.consume(context, it) }
            if (record != null) MmsTransactions.settle(context, record) else file?.delete()
            repo.onMmsSendResult(messageId, success = false, resultCode = SendFailure.LOCAL_SEND_ERROR)
            false
        } finally {
            pdu.fill(0)
        }
    }

    private val SENDABLE_IMAGE_TYPES = setOf("image/jpeg", "image/png", "image/gif")

    private fun readImageBounds(context: Context, uri: Uri): BitmapFactory.Options? =
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)
                ?.use { BitmapFactory.decodeStream(it, null, bounds) }
            bounds.takeIf { it.outWidth > 0 && it.outHeight > 0 }
        }.getOrNull()

    private fun readExifTransform(context: Context, uri: Uri): MmsImagePolicy.ExifTransform =
        runCatching {
            val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
            MmsImagePolicy.exifTransformFor(orientation)
        }.getOrDefault(MmsImagePolicy.ExifTransform(0))

    /**
     * Rotate/flip per EXIF, resize to carrier bounds, then step JPEG quality
     * (and dimensions if needed) until the bytes fit within [limits].
     *
     * R-17: bounds are decoded from one stream and subsampled pixels from a
     * second, so the full-resolution image is never materialised in RAM.
     */
    private fun compressImage(
        context: Context,
        uri: Uri,
        limits: MmsImagePolicy.MmsLimits,
        knownBounds: BitmapFactory.Options?,
        exif: MmsImagePolicy.ExifTransform,
    ): ByteArray? {
        var cleanup: Bitmap? = null
        return try {
            val bounds = knownBounds ?: readImageBounds(context, uri) ?: return null
            val maxLong = maxOf(limits.maxImageWidth, limits.maxImageHeight)
            var sample = 1
            while (bounds.outWidth / sample > maxLong * 2 ||
                bounds.outHeight / sample > maxLong * 2
            ) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var current: Bitmap = context.contentResolver.openInputStream(uri)
                ?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
            cleanup = current

            if (!exif.isIdentity) {
                val matrix = Matrix().apply {
                    if (exif.flipHorizontal) postScale(-1f, 1f)
                    if (exif.rotationDegrees != 0) postRotate(exif.rotationDegrees.toFloat())
                }
                val oriented = Bitmap.createBitmap(
                    current, 0, 0, current.width, current.height, matrix, true,
                )
                if (oriented !== current) current.recycle()
                current = oriented
                cleanup = current
            }

            val (targetW, targetH) = MmsImagePolicy.targetDimensions(
                current.width, current.height, limits.maxImageWidth, limits.maxImageHeight,
            )
            if (targetW < current.width || targetH < current.height) {
                val scaled = Bitmap.createScaledBitmap(current, targetW, targetH, true)
                if (scaled !== current) current.recycle()
                current = scaled
                cleanup = current
            }

            var out = compressToJpegBudget(current, limits.maxAttachmentBytes, startQuality = 90)
            while (out.size > limits.maxAttachmentBytes &&
                maxOf(current.width, current.height) > MmsImagePolicy.MIN_IMAGE_DIMENSION
            ) {
                val nextW = (current.width * 0.75f).toInt().coerceAtLeast(1)
                val nextH = (current.height * 0.75f).toInt().coerceAtLeast(1)
                if (nextW == current.width && nextH == current.height) break
                val smaller = Bitmap.createScaledBitmap(current, nextW, nextH, true)
                if (smaller !== current) current.recycle()
                current = smaller
                cleanup = current
                out = compressToJpegBudget(current, limits.maxAttachmentBytes, startQuality = 80)
            }
            if (out.size <= limits.maxAttachmentBytes) out else null
        } catch (_: Exception) {
            null
        } finally {
            cleanup?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    private fun compressToJpegBudget(
        bitmap: Bitmap,
        maxBytes: Int,
        startQuality: Int,
    ): ByteArray {
        val qualities = listOf(startQuality, 75, 60, 45, 30, 20)
            .filter { it <= startQuality }
            .distinct()
        var out = ByteArray(0)
        for (quality in qualities) {
            val buf = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, buf)
            out = buf.toByteArray()
            if (out.size <= maxBytes) break
        }
        return out
    }

    private fun nameFor(mime: String): String = when {
        mime.startsWith("image/jpeg") -> "image.jpg"
        mime.startsWith("image/png") -> "image.png"
        mime.startsWith("image/gif") -> "image.gif"
        mime.startsWith("video/") -> "video.mp4"
        mime.startsWith("audio/") -> "audio.bin"
        else -> "attachment.bin"
    }
}
