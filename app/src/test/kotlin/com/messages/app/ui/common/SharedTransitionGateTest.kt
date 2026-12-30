package com.messages.app.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the Compose 1.7 `SharedTransitionScope` uninitialized
 * `LookaheadRoot` crash (`SharedTransitionScope.kt:1059`).
 *
 * When `MainActivity` is recreated (`font_scale`, rotation, locale, dark mode,
 * process death) while a chat destination is on top, or on a cold-start deep
 * link, `ChatScreen` passes `alwaysActive = true`. The gate must still refuse
 * to attach shared-element modifiers until the hosting `SharedTransitionLayout`
 * has placed its child and completed a frame (`rootReady == true`).
 */
class SharedTransitionGateTest {

    @Test
    fun blocks_when_root_not_ready_even_if_always_active_or_transitioning() {
        assertFalse(
            shouldAttachSharedTransition(
                hasSharedScope = true,
                hasNavScope = true,
                rootReady = false,
                alwaysActive = true,
                transitionCurrentMatchesTarget = true,
                transitionRunning = false,
                transitionSeeking = false,
            ),
        )
        assertFalse(
            shouldAttachSharedTransition(
                hasSharedScope = true,
                hasNavScope = true,
                rootReady = false,
                alwaysActive = false,
                transitionCurrentMatchesTarget = false,
                transitionRunning = true,
                transitionSeeking = true,
            ),
        )
    }

    @Test
    fun blocks_when_either_scope_is_missing() {
        assertFalse(
            shouldAttachSharedTransition(
                hasSharedScope = false,
                hasNavScope = true,
                rootReady = true,
                alwaysActive = true,
                transitionCurrentMatchesTarget = false,
                transitionRunning = true,
                transitionSeeking = true,
            ),
        )
        assertFalse(
            shouldAttachSharedTransition(
                hasSharedScope = true,
                hasNavScope = false,
                rootReady = true,
                alwaysActive = true,
                transitionCurrentMatchesTarget = false,
                transitionRunning = true,
                transitionSeeking = true,
            ),
        )
    }

    @Test
    fun attaches_when_root_ready_and_always_active() {
        assertTrue(
            shouldAttachSharedTransition(
                hasSharedScope = true,
                hasNavScope = true,
                rootReady = true,
                alwaysActive = true,
                transitionCurrentMatchesTarget = true,
                transitionRunning = false,
                transitionSeeking = false,
            ),
        )
    }

    @Test
    fun respects_idle_guard_when_root_ready_and_not_always_active() {
        // Settled Home list row: do not attach sharedElement modifier.
        assertFalse(
            shouldAttachSharedTransition(
                hasSharedScope = true,
                hasNavScope = true,
                rootReady = true,
                alwaysActive = false,
                transitionCurrentMatchesTarget = true,
                transitionRunning = false,
                transitionSeeking = false,
            ),
        )
        // Active forward/back navigation transition.
        assertTrue(
            shouldAttachSharedTransition(
                hasSharedScope = true,
                hasNavScope = true,
                rootReady = true,
                alwaysActive = false,
                transitionCurrentMatchesTarget = false,
                transitionRunning = false,
                transitionSeeking = false,
            ),
        )
        assertTrue(
            shouldAttachSharedTransition(
                hasSharedScope = true,
                hasNavScope = true,
                rootReady = true,
                alwaysActive = false,
                transitionCurrentMatchesTarget = true,
                transitionRunning = true,
                transitionSeeking = false,
            ),
        )
        // Predictive back gesture seeking.
        assertTrue(
            shouldAttachSharedTransition(
                hasSharedScope = true,
                hasNavScope = true,
                rootReady = true,
                alwaysActive = false,
                transitionCurrentMatchesTarget = true,
                transitionRunning = false,
                transitionSeeking = true,
            ),
        )
    }
}
