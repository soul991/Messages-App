package com.messages.app.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.zIndex

internal fun folderIsInteractive(target: String, selected: String, searching: Boolean) =
    !searching && target == selected

internal fun folderIndex(folder: String): Int =
    DOCK_FOLDERS.indexOf(folder).let { if (it < 0) DOCK_FOLDERS.size else it }

internal fun folderDirection(from: String, to: String, rtl: Boolean): Float =
    if ((folderIndex(to) > folderIndex(from)) != rtl) 1f else -1f

/** Each switch samples the live pose so reversing a glide never jumps back to a slot origin. */
internal class FolderLayer(selected: Boolean) {
    var opacity by mutableFloatStateOf(if (selected) 1f else 0f)
        private set
    var offset by mutableFloatStateOf(0f)
        private set
    val visible get() = opacity > 0f

    fun move(incoming: Boolean, direction: Float): ((Float) -> Unit)? {
        if (!incoming && !visible) return null
        val startAlpha = opacity
        val startX = if (visible) offset else direction / 6f
        val endAlpha = if (incoming) 1f else 0f
        val endX = if (incoming) 0f else -direction / 6f
        return { fraction ->
            // Finish the crossfade near the first third of the pill tween, like the
            // original fast fade. Only the incoming list draws for the rest of the slide.
            val fade = (fraction / 0.6f).coerceAtMost(1f)
            opacity = startAlpha + (endAlpha - startAlpha) * fade
            offset = startX + (endX - startX) * fraction
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun Modifier.folderLayer(layer: FolderLayer, active: Boolean): Modifier =
    zIndex(if (active) 1f else 0f)
        .then(
            if (active) {
                // The stationary parent also owns the strip exposed by the sliding child.
                Modifier.pointerInput(Unit) {}
            } else {
                Modifier.clearAndSetSemantics { invisibleToUser() }
            },
        )
        .graphicsLayer {
            // Keep placement stable inside the navigation lookahead scope. Alpha alone
            // does not remove hit targets, so park invisible layers outside the viewport.
            translationX = if (layer.visible) size.width * layer.offset else size.width * 2f
            // Lazy list items occupy disjoint bounds. Fade them without two full-screen buffers.
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = layer.opacity
        }
