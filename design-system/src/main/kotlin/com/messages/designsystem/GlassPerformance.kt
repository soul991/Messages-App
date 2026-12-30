package com.messages.designsystem

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/** A burst of late GPU frames is a reason to shed blur, not proof that blur caused it. */
internal class FrameBudget {
    private var frames = 0
    private var late = 0

    fun record(gpuNanos: Long, deadlineNanos: Long): Boolean {
        if (deadlineNanos <= 0 || gpuNanos < 0) return false
        if (gpuNanos > deadlineNanos) late++
        if (++frames < 30) return false
        val overloaded = late >= 8
        frames = 0
        late = 0
        return overloaded
    }
}

private tailrec fun Context.activityWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.activityWindow()
    else -> null
}

@Composable
internal fun MonitorGlassFrames() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val window = LocalView.current.context.activityWindow() ?: return
    val appearance = LocalAppearance.current
    DisposableEffect(window, appearance) {
        val budget = FrameBudget()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 0L &&
                budget.record(metrics.getMetric(FrameMetrics.GPU_DURATION), metrics.getMetric(FrameMetrics.DEADLINE))
            ) {
                // Session only. Never silently overwrite the user's preference.
                appearance.slowFrames = true
            }
        }
        window.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
        onDispose { window.removeOnFrameMetricsAvailableListener(listener) }
    }
}
