package com.messages.app.ui.chat

import java.util.Calendar
import java.util.TimeZone

internal object ScheduleTimes {
    const val MIN_LEAD_MILLIS = 60_000L

    fun valid(sendAt: Long, now: Long): Boolean =
        sendAt > now && sendAt - now >= MIN_LEAD_MILLIS

    fun shouldClearDraft(queued: Boolean, active: Boolean, submitted: String, current: String, hasAttachment: Boolean): Boolean =
        queued && active && submitted == current && !hasAttachment

    /** Preserve the app's next 18:00 and next 08:00 presets. */
    fun presets(now: Long, zone: TimeZone = TimeZone.getDefault()): List<Long> {
        fun at(hour: Int, days: Int): Long = Calendar.getInstance(zone).run {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, days)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            timeInMillis
        }
        fun next(hour: Int): Long = at(hour, 0).let { if (valid(it, now)) it else at(hour, 1) }
        return listOf(now + 60L * 60L * 1000L, next(18), next(8))
    }
}
