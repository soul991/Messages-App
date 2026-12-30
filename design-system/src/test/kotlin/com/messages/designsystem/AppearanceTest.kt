package com.messages.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceTest {
    @Test
    fun onlySystemTracksNightMode() {
        for (night in listOf(false, true)) {
            assertEquals(night, ThemeMode.SYSTEM.isDark(night))
            assertTrue(ThemeMode.DARK.isDark(night))
            assertFalse(ThemeMode.LIGHT.isDark(night))
        }
    }

    @Test
    fun missingMetricsAndIsolatedSpikesDoNotDisableGlass() {
        val budget = FrameBudget()
        repeat(40) {
            assertFalse(budget.record(-1, 16))
            assertFalse(budget.record(20, 0))
        }
        repeat(2) {
            repeat(7) { assertFalse(budget.record(17, 16)) }
            repeat(23) { assertFalse(budget.record(16, 16)) }
        }
    }

    @Test
    fun sustainedGpuOverrunsRequestFallback() {
        val budget = FrameBudget()
        repeat(22) { assertFalse(budget.record(8, 16)) }
        repeat(7) { assertFalse(budget.record(24, 16)) }
        assertTrue(budget.record(24, 16))
    }
}
