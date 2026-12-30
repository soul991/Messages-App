package com.messages.app.ui.chat

import org.junit.Assert.*
import org.junit.Test

class VoiceSizeLimitTest {
    @Test fun unknownAndTooSmallLimitsFailClosed() {
        assertNull(VoiceSizeLimit.clipBytes(0))
        assertNull(VoiceSizeLimit.clipBytes(48 * 1024 - 1))
    }

    @Test fun reservesPduSpaceAndCapsMemoryUse() {
        assertEquals(16 * 1024, VoiceSizeLimit.clipBytes(48 * 1024))
        assertEquals(300 * 1024 - 32 * 1024, VoiceSizeLimit.clipBytes(300 * 1024))
        assertEquals(1_000_000, VoiceSizeLimit.clipBytes(Int.MAX_VALUE))
    }
    @Test fun checksCompletePduAgainstSelectedCarrierLimit() {
        val limits = VoiceSizeLimit.limits(300 * 1024)!!
        assertTrue(VoiceSizeLimit.pduFits(300 * 1024, limits))
        assertFalse(VoiceSizeLimit.pduFits(300 * 1024 + 1, limits))
        assertFalse(VoiceSizeLimit.pduFits(0, limits))
    }
}
