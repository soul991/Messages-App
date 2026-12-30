package com.messages.designsystem

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class AppearancePersistenceTest {
    @Test
    fun preferencesAreReadyOnFirstReadAndPropagateAcrossWindows() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("appearance-test", Context.MODE_PRIVATE)
        val main = Appearance(prefs)
        val bubble = Appearance(prefs)
        assertEquals(ThemeMode.SYSTEM, main.mode)
        prefs.registerOnSharedPreferenceChangeListener(main.listener)
        prefs.registerOnSharedPreferenceChangeListener(bubble.listener)
        try {
            main.choose(ThemeMode.DARK)
            assertEquals(ThemeMode.DARK, bubble.mode)
            val fresh = Appearance(prefs)
            assertEquals(ThemeMode.DARK, fresh.mode)
            fresh.choose(ThemeMode.LIGHT)
            assertEquals(ThemeMode.LIGHT, bubble.mode)
            fresh.choose(ThemeMode.SYSTEM)
            assertEquals(ThemeMode.SYSTEM, Appearance(prefs).mode)

            // Haptic feedback defaults on, persists across fresh instances, and syncs across windows.
            assertTrue(main.hapticFeedbackEnabled)
            assertTrue(bubble.hapticFeedbackEnabled)
            assertTrue(Haptics.isEnabled(RuntimeEnvironment.getApplication()))

            main.setHapticFeedback(false)
            assertFalse(main.hapticFeedbackEnabled)
            assertFalse(bubble.hapticFeedbackEnabled)
            assertFalse(Haptics.isEnabled(RuntimeEnvironment.getApplication()))
            assertFalse(Appearance(prefs).hapticFeedbackEnabled)

            bubble.setHapticFeedback(true)
            assertTrue(main.hapticFeedbackEnabled)
            assertTrue(Haptics.isEnabled(RuntimeEnvironment.getApplication()))
        } finally {
            prefs.unregisterOnSharedPreferenceChangeListener(main.listener)
            prefs.unregisterOnSharedPreferenceChangeListener(bubble.listener)
            Haptics.resetForTests()
        }
    }
}
