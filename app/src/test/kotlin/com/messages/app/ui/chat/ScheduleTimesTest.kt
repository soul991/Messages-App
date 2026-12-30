package com.messages.app.ui.chat

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTimesTest {
    private val zone = TimeZone.getTimeZone("Asia/Kolkata")
    private fun time(day: Int, hour: Int, minute: Int): Long = Calendar.getInstance(zone).run {
        clear()
        set(2026, Calendar.DECEMBER, day, hour, minute, 0)
        timeInMillis
    }

    @Test fun morningBeforeEightIsToday() {
        val now = time(27, 7, 0)
        val values = ScheduleTimes.presets(now, zone)
        assertEquals(time(27, 8, 0), values[2])
        assertEquals(time(27, 18, 0), values[1])
        assertEquals(now + 3_600_000L, values[0])
    }

    @Test fun eveningAfterSixMovesToNextDay() {
        val now = time(27, 19, 0)
        val values = ScheduleTimes.presets(now, zone)
        assertEquals(time(28, 18, 0), values[1])
        assertEquals(time(28, 8, 0), values[2])
    }

    @Test fun presetWithLessThanOneMinuteMovesToNextDay() {
        val now = time(27, 7, 59) + 30_000L
        assertEquals(time(28, 8, 0), ScheduleTimes.presets(now, zone)[2])
    }

    @Test fun oneMinuteLeadIsRequiredAtSubmission() {
        val now = time(27, 10, 0)
        assertFalse(ScheduleTimes.valid(now, now))
        assertFalse(ScheduleTimes.valid(now + 59_999, now))
        assertTrue(ScheduleTimes.valid(now + 60_000, now))
    }

    @Test fun onlySuccessfulUnchangedActiveDraftIsCleared() {
        assertTrue(ScheduleTimes.shouldClearDraft(true, true, "hello", "hello", false))
        assertFalse(ScheduleTimes.shouldClearDraft(false, true, "hello", "hello", false))
        assertFalse(ScheduleTimes.shouldClearDraft(true, false, "hello", "hello", false))
        assertFalse(ScheduleTimes.shouldClearDraft(true, true, "hello", "new draft", false))
        assertFalse(ScheduleTimes.shouldClearDraft(true, true, "hello", "hello", true))
    }
}
