package com.messages.designsystem

import android.content.Context
import android.view.View
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class MotionAndHapticsTest {

    private class RecordingView(context: Context) : View(context) {
        val calls = mutableListOf<Int>()
        override fun performHapticFeedback(feedbackConstant: Int): Boolean {
            calls.add(feedbackConstant)
            return true
        }
    }

    @Before
    fun setUp() {
        Haptics.resetForTests()
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(Haptics.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @After
    fun tearDown() {
        Haptics.resetForTests()
    }

    @Test
    fun dockPillTweenIsNonSpringDistanceScaledFiniteTween() {
        val expectedEasing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1.0f)
        val hop1 = Motion.dockPillTween<Float>(1f)
        val hop2 = Motion.dockPillTween<Float>(2f)
        val hop3 = Motion.dockPillTween<Float>(3f)
        val hopShort = Motion.dockPillTween<Float>(0.2f)
        val hopFar = Motion.dockPillTween<Float>(5f)

        listOf(hop1, hop2, hop3, hopShort, hopFar).forEach { spec ->
            assertFalse("dockPillTween must not use a spring", spec is SpringSpec<*>)
            assertTrue("dockPillTween should be a TweenSpec when animations are enabled", spec is TweenSpec<*>)
            assertEquals(expectedEasing, (spec as TweenSpec<*>).easing)
        }
        assertEquals(220, (hop1 as TweenSpec<*>).durationMillis)
        assertEquals(265, (hop2 as TweenSpec<*>).durationMillis)
        assertEquals(310, (hop3 as TweenSpec<*>).durationMillis)
        assertEquals(220, (hopShort as TweenSpec<*>).durationMillis)
        assertEquals(310, (hopFar as TweenSpec<*>).durationMillis)
    }

    @Test
    fun hapticsDefaultsEnabledAndRespectsGlobalToggle() {
        val app = RuntimeEnvironment.getApplication()
        val view = RecordingView(app)

        assertTrue(Haptics.isEnabled(app))
        Haptics.tick(view)
        Haptics.confirm(view)
        Haptics.longPress(view)
        assertEquals(3, view.calls.size)

        Haptics.setEnabled(false)
        assertFalse(Haptics.isEnabled(app))
        Haptics.tick(view)
        Haptics.confirm(view)
        Haptics.longPress(view)
        assertEquals("Disabled haptics must suppress all performHapticFeedback calls", 3, view.calls.size)

        Haptics.setEnabled(true)
        assertTrue(Haptics.isEnabled(app))
        Haptics.tick(view)
        assertEquals(4, view.calls.size)
    }
}
