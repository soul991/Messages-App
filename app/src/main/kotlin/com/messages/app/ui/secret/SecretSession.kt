package com.messages.app.ui.secret

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.messages.app.security.LockGrace

/**
 * In-memory unlock state of the secret locked space. Process-scoped and
 * deliberately aggressive about re-locking:
 *  - MainActivity.onUserLeaveHint, ACTION_SCREEN_OFF, and onStop → [lock]
 *    (immediate — NO grace period, ever, regardless of the main app-lock's
 *    "Lock after" setting; onPause alone does not lock).
 *  - Navigating to any non-secret destination → [lock] (backing out of the
 *    space re-locks it instantly).
 *  - Single exception: while a locked chat's own attach/camera picker is in
 *    flight ([beginExternalPicker]), `onUserLeaveHint` and `onStop` keep the
 *    session unlocked until the picker returns ([endExternalPicker]) or times
 *    out ([EXTERNAL_PICKER_TIMEOUT_MS]). `ACTION_SCREEN_OFF` and explicit
 *    [lock] always clear the exemption and lock immediately.
 * There is no timed grace and no persisted unlock: a cold start is always
 * locked.
 */
object SecretSession {
    /** Bounded ceiling so an abandoned picker trip still locks on return. */
    const val EXTERNAL_PICKER_TIMEOUT_MS = LockGrace.EXTERNAL_RESULT_TIMEOUT_MS

    var unlocked by mutableStateOf(false)
        private set

    @Volatile
    var externalPickerArmedAtMs: Long = 0L
        private set

    fun unlock() {
        unlocked = true
        externalPickerArmedAtMs = 0L
    }

    fun lock() {
        unlocked = false
        externalPickerArmedAtMs = 0L
    }

    /**
     * Marks a locked chat's own gallery/camera/file picker launch in flight.
     * No-op when already locked so a locked session can never arm an exemption.
     */
    fun beginExternalPicker(nowMs: Long = SystemClock.elapsedRealtime()) {
        if (unlocked) {
            externalPickerArmedAtMs = nowMs
        }
    }

    /** Clears the one-shot exemption when the picker returns (pick/cancel) or fails to launch. */
    fun endExternalPicker() {
        externalPickerArmedAtMs = 0L
    }

    fun isExternalPickerActive(
        nowMs: Long = SystemClock.elapsedRealtime(),
        timeoutMs: Long = EXTERNAL_PICKER_TIMEOUT_MS,
    ): Boolean = unlocked && LockGrace.externalTripActive(
        armedAtMs = externalPickerArmedAtMs,
        nowMs = nowMs,
        timeoutMs = timeoutMs,
    )

    fun onStart(nowMs: Long = SystemClock.elapsedRealtime()) {
        if (externalPickerArmedAtMs > 0L && !isExternalPickerActive(nowMs)) {
            lock()
        }
    }

    fun onUserLeave(nowMs: Long = SystemClock.elapsedRealtime()) {
        if (!isExternalPickerActive(nowMs)) {
            lock()
        }
    }

    fun onStop(nowMs: Long = SystemClock.elapsedRealtime()) {
        if (!isExternalPickerActive(nowMs)) {
            lock()
        }
    }
}
