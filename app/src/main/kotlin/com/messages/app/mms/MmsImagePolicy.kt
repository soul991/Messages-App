package com.messages.app.mms

import android.media.ExifInterface
import kotlin.math.roundToInt

/**
 * Pure JVM-testable sizing, EXIF orientation, and PDU ceiling policy for
 * outgoing MMS images. Keeps outgoing photos within carrier limits instead of
 * handing oversized JPEGs straight to `MmsService` (`STG2-BUG-01`).
 */
internal object MmsImagePolicy {

    /** Conservative carrier ceiling when `SmsManager.carrierConfigValues` is unavailable (300 KB). */
    const val DEFAULT_MAX_MESSAGE_BYTES = 307_200

    /** Reserved headroom for MMS PDU headers, recipients, SMIL, and short caption text. */
    const val PDU_OVERHEAD_BYTES = 24_576

    /** Hard ceiling for incoming content URIs before decoding (R-17). */
    const val MAX_SOURCE_IMAGE_BYTES = 32 * 1024 * 1024

    /** Conservative carrier dimension fallback matching common 300 KB MMS limits (e.g. Airtel). */
    const val DEFAULT_MAX_IMAGE_WIDTH = 640
    const val DEFAULT_MAX_IMAGE_HEIGHT = 480

    /** Lower bound when stepping dimensions down for aggressive recompression. */
    const val MIN_IMAGE_DIMENSION = 160

    data class MmsLimits(
        val maxMessageBytes: Int,
        val maxAttachmentBytes: Int,
        val maxImageWidth: Int,
        val maxImageHeight: Int,
    )

    data class ExifTransform(
        val rotationDegrees: Int,
        val flipHorizontal: Boolean = false,
    ) {
        val isIdentity: Boolean get() = rotationDegrees == 0 && !flipHorizontal
    }

    /**
     * Resolve effective outgoing MMS limits from `SmsManager.carrierConfigValues`.
     * Zero/negative values fall back to conservative defaults so unknown carriers
     * do not reject valid photos with `PDU read is too large`.
     */
    fun limitsFromCarrierConfig(
        rawMaxMessageBytes: Int,
        rawMaxWidth: Int,
        rawMaxHeight: Int,
        hardAttachmentCap: Int = MmsSender.MAX_ATTACHMENT_BYTES,
    ): MmsLimits {
        val messageBytes = if (rawMaxMessageBytes > PDU_OVERHEAD_BYTES) {
            rawMaxMessageBytes
        } else {
            DEFAULT_MAX_MESSAGE_BYTES
        }
        val attachmentBytes = (messageBytes - PDU_OVERHEAD_BYTES)
            .coerceIn(1, hardAttachmentCap)
        val width = if (rawMaxWidth > 0) rawMaxWidth.coerceAtLeast(MIN_IMAGE_DIMENSION) else DEFAULT_MAX_IMAGE_WIDTH
        val height = if (rawMaxHeight > 0) rawMaxHeight.coerceAtLeast(MIN_IMAGE_DIMENSION) else DEFAULT_MAX_IMAGE_HEIGHT
        return MmsLimits(
            maxMessageBytes = messageBytes,
            maxAttachmentBytes = attachmentBytes,
            maxImageWidth = width,
            maxImageHeight = height,
        )
    }

    /**
     * Orientation-aware bounds check: a carrier reporting `640x480` accepts
     * both `640x480` landscape and `480x640` portrait photos.
     */
    fun dimensionsFit(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val maxLong = maxOf(maxWidth, maxHeight)
        val maxShort = minOf(maxWidth, maxHeight)
        return maxOf(width, height) <= maxLong && minOf(width, height) <= maxShort
    }

    /**
     * Compute aspect-preserving target dimensions that fit within carrier
     * bounds (never upscales small images).
     */
    fun targetDimensions(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return width.coerceAtLeast(1) to height.coerceAtLeast(1)
        val maxLong = maxOf(maxWidth, maxHeight)
        val maxShort = minOf(maxWidth, maxHeight)
        val srcLong = maxOf(width, height)
        val srcShort = minOf(width, height)
        val scale = minOf(
            1f,
            maxLong.toFloat() / srcLong.toFloat(),
            maxShort.toFloat() / srcShort.toFloat(),
        )
        if (scale >= 1f) return width to height
        return (width * scale).roundToInt().coerceAtLeast(1) to
            (height * scale).roundToInt().coerceAtLeast(1)
    }

    /** Map all 8 EXIF orientation values to rotation/flip operations. */
    fun exifTransformFor(orientation: Int): ExifTransform = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> ExifTransform(90)
        ExifInterface.ORIENTATION_ROTATE_180 -> ExifTransform(180)
        ExifInterface.ORIENTATION_ROTATE_270 -> ExifTransform(270)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> ExifTransform(0, flipHorizontal = true)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> ExifTransform(180, flipHorizontal = true)
        ExifInterface.ORIENTATION_TRANSPOSE -> ExifTransform(90, flipHorizontal = true)
        ExifInterface.ORIENTATION_TRANSVERSE -> ExifTransform(270, flipHorizontal = true)
        else -> ExifTransform(0)
    }

    fun pduFitsLimit(pduBytes: Int, maxMessageBytes: Int): Boolean =
        pduBytes in 1..maxMessageBytes
}
