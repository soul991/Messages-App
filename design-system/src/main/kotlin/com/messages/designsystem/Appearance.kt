package com.messages.designsystem

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    fun isDark(systemDark: Boolean) = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

private const val MODE = "appearance_mode"

class Appearance internal constructor(private val prefs: SharedPreferences) {
    var mode by mutableStateOf(readMode())
        private set

    var hapticFeedbackEnabled by mutableStateOf(readHapticFeedback())
        private set

    internal var slowFrames by mutableStateOf(false)

    init {
        Haptics.setEnabled(hapticFeedbackEnabled)
    }

    private fun readMode() = ThemeMode.entries.find { it.name == prefs.getString(MODE, null) }
        ?: ThemeMode.SYSTEM

    private fun readHapticFeedback(): Boolean =
        prefs.getBoolean(Haptics.PREF_HAPTIC_FEEDBACK, true)

    // Multiple windows (including bubbles) can be composed at once.
    internal val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == MODE || key == null) mode = readMode()
        if (key == Haptics.PREF_HAPTIC_FEEDBACK || key == null) {
            val enabled = readHapticFeedback()
            hapticFeedbackEnabled = enabled
            Haptics.setEnabled(enabled)
        }
    }

    fun choose(value: ThemeMode) {
        mode = value
        prefs.edit().putString(MODE, value.name).apply()
    }

    fun setHapticFeedback(enabled: Boolean) {
        hapticFeedbackEnabled = enabled
        Haptics.setEnabled(enabled)
        prefs.edit().putBoolean(Haptics.PREF_HAPTIC_FEEDBACK, enabled).apply()
    }
}

val LocalAppearance = staticCompositionLocalOf<Appearance> { error("MessagesTheme required") }
internal val LocalLiveGlass = staticCompositionLocalOf { false }

@Composable
internal fun rememberAppearance(): Appearance {
    val app = LocalContext.current.applicationContext
    val prefs = remember(app) { app.getSharedPreferences(Haptics.PREFS_NAME, Context.MODE_PRIVATE) }
    // Read before the first composition. Never emit a temporary system theme.
    val state = remember(prefs) { Appearance(prefs) }
    DisposableEffect(state) {
        prefs.registerOnSharedPreferenceChangeListener(state.listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(state.listener) }
    }
    return state
}

@Composable
internal fun liveGlassEnabled(appearance: Appearance): Boolean = false
