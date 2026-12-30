package com.messages.app.mms

import android.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MmsImagePolicyTest {

    @Test
    fun falls_back_to_conservative_limits_when_carrier_config_missing() {
        val limits = MmsImagePolicy.limitsFromCarrierConfig(
            rawMaxMessageBytes = 0,
            rawMaxWidth = -1,
            rawMaxHeight = 0,
        )
        assertEquals(MmsImagePolicy.DEFAULT_MAX_MESSAGE_BYTES, limits.maxMessageBytes)
        assertEquals(
            MmsImagePolicy.DEFAULT_MAX_MESSAGE_BYTES - MmsImagePolicy.PDU_OVERHEAD_BYTES,
            limits.maxAttachmentBytes,
        )
        assertTrue(limits.maxAttachmentBytes <= 283_000)
        assertEquals(640, limits.maxImageWidth)
        assertEquals(480, limits.maxImageHeight)
    }

    @Test
    fun reserves_pdu_overhead_for_airtel_300kb_carrier_limit() {
        val limits = MmsImagePolicy.limitsFromCarrierConfig(
            rawMaxMessageBytes = 307_200,
            rawMaxWidth = 640,
            rawMaxHeight = 480,
        )
        assertEquals(307_200, limits.maxMessageBytes)
        assertEquals(282_624, limits.maxAttachmentBytes)
        assertEquals(640, limits.maxImageWidth)
        assertEquals(480, limits.maxImageHeight)
    }

    @Test
    fun respects_larger_carrier_limits_capped_by_hard_attachment_cap() {
        val limits = MmsImagePolicy.limitsFromCarrierConfig(
            rawMaxMessageBytes = 2_000_000,
            rawMaxWidth = 1600,
            rawMaxHeight = 1200,
            hardAttachmentCap = 1_000_000,
        )
        assertEquals(2_000_000, limits.maxMessageBytes)
        assertEquals(1_000_000, limits.maxAttachmentBytes)
        assertEquals(1600, limits.maxImageWidth)
        assertEquals(1200, limits.maxImageHeight)
    }

    @Test
    fun orientation_aware_dimensions_fit_both_landscape_and_portrait() {
        assertTrue(MmsImagePolicy.dimensionsFit(640, 480, 640, 480))
        assertTrue(MmsImagePolicy.dimensionsFit(480, 640, 640, 480))
        assertFalse(MmsImagePolicy.dimensionsFit(700, 525, 640, 480))
        assertFalse(MmsImagePolicy.dimensionsFit(640, 640, 640, 480))
    }

    @Test
    fun target_dimensions_preserve_aspect_ratio_and_never_upscale() {
        assertEquals(640 to 480, MmsImagePolicy.targetDimensions(4000, 3000, 640, 480))
        assertEquals(480 to 640, MmsImagePolicy.targetDimensions(3000, 4000, 640, 480))
        assertEquals(480 to 480, MmsImagePolicy.targetDimensions(1080, 1080, 640, 480))
        assertEquals(320 to 240, MmsImagePolicy.targetDimensions(320, 240, 640, 480))
    }

    @Test
    fun exif_orientations_map_all_eight_cases() {
        assertTrue(MmsImagePolicy.exifTransformFor(ExifInterface.ORIENTATION_NORMAL).isIdentity)
        assertEquals(
            MmsImagePolicy.ExifTransform(90, false),
            MmsImagePolicy.exifTransformFor(ExifInterface.ORIENTATION_ROTATE_90),
        )
        assertEquals(
            MmsImagePolicy.ExifTransform(180, false),
            MmsImagePolicy.exifTransformFor(ExifInterface.ORIENTATION_ROTATE_180),
        )
        assertEquals(
            MmsImagePolicy.ExifTransform(270, false),
            MmsImagePolicy.exifTransformFor(ExifInterface.ORIENTATION_ROTATE_270),
        )
        assertEquals(
            MmsImagePolicy.ExifTransform(0, true),
            MmsImagePolicy.exifTransformFor(ExifInterface.ORIENTATION_FLIP_HORIZONTAL),
        )
        assertEquals(
            MmsImagePolicy.ExifTransform(180, true),
            MmsImagePolicy.exifTransformFor(ExifInterface.ORIENTATION_FLIP_VERTICAL),
        )
        assertEquals(
            MmsImagePolicy.ExifTransform(90, true),
            MmsImagePolicy.exifTransformFor(ExifInterface.ORIENTATION_TRANSPOSE),
        )
        assertEquals(
            MmsImagePolicy.ExifTransform(270, true),
            MmsImagePolicy.exifTransformFor(ExifInterface.ORIENTATION_TRANSVERSE),
        )
    }

    @Test
    fun pdu_fits_limit_rejects_empty_and_oversized_pdus() {
        assertFalse(MmsImagePolicy.pduFitsLimit(0, 307_200))
        assertFalse(MmsImagePolicy.pduFitsLimit(-1, 307_200))
        assertTrue(MmsImagePolicy.pduFitsLimit(307_200, 307_200))
        assertFalse(MmsImagePolicy.pduFitsLimit(307_201, 307_200))
    }
}
