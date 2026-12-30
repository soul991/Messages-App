package com.messages.core.backfill

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * V2-25: the MMS table stores seconds where the SMS table stores milliseconds.
 * Multiplying an already-millisecond value would file the message tens of
 * thousands of years in the future, where it sorts above everything else in
 * every conversation forever.
 */
class MmsDateTest {

    @Test
    fun `seconds are scaled to milliseconds`() {
        // 2024-01-01T00:00:00Z
        assertEquals(1_704_067_200_000L, BackfillWorker.mmsDateToMillis(1_704_067_200L))
    }

    @Test
    fun `values already in milliseconds are left alone`() {
        assertEquals(1_704_067_200_000L, BackfillWorker.mmsDateToMillis(1_704_067_200_000L))
    }

    @Test
    fun `epoch zero stays epoch zero`() {
        assertEquals(0L, BackfillWorker.mmsDateToMillis(0L))
    }

    @Test
    fun `botmessage json descriptor never shadows real media part`() {
        val parts = listOf(
            10L to "application/vnd.gsma.botmessage.v1.0+json",
            11L to "application/smil",
            12L to "text/html",
            13L to "image/jpeg",
        )
        assertEquals(13L to "image/jpeg", BackfillWorker.selectAttachmentPart(parts))
    }

    @Test
    fun `rcs and oma descriptors are excluded and real media is preferred over other payloads`() {
        assertEquals(
            null,
            BackfillWorker.selectAttachmentPart(
                listOf(
                    1L to "application/vnd.gsma.botmessage.v1.0+json",
                    2L to "application/vnd.gsma.rcs.fthttp+xml",
                    3L to "application/vnd.oma.drm.message",
                ),
            ),
        )
        assertEquals(
            21L to "video/mp4",
            BackfillWorker.selectAttachmentPart(
                listOf(
                    20L to "application/pdf",
                    21L to "video/mp4",
                ),
            ),
        )
    }

    @Test fun parametersAndCaseDoNotHideMediaOrPromoteText() {
        val parts = listOf(1L to "Text/Plain; charset=utf-8", 2L to "text/html; charset=utf-8")
        assertEquals(null, BackfillWorker.selectAttachmentPart(parts))
        assertEquals(3L to "image/jpeg", BackfillWorker.selectAttachmentPart(
            parts + listOf(3L to " Image/JPEG ; charset=binary", 4L to "video/mp4"),
        ))
    }
}
