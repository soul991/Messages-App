package com.messages.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch

object JumpToTopDefaults {
    /**
     * Number of scrolled items past which the button springs in.
     * Hidden near the top (<= 6 items), visible when firstVisibleItemIndex > 6.
     */
    const val VISIBILITY_THRESHOLD_INDEX = 6

    fun isVisible(firstVisibleItemIndex: Int): Boolean =
        firstVisibleItemIndex > VISIBILITY_THRESHOLD_INDEX
}

/**
 * Floating glass Jump-to-top button.
 *
 * Sits at bottom-start (16dp edge clearance, measured bottom clearance above the dock).
 * Features:
 * - 44dp visual presentation, 48dp touch target
 * - True backdrop blur via Haze with solid fallback on pre-API 31
 * - 1dp hairline border
 * - High-contrast neutral arrow icon (contrast >= 3:1 against dock glass, NOT green)
 * - Scale & alpha spring entrance/exit only (no slide translation)
 * - Smooth scroll to index 0 on tap
 */
@Composable
fun JumpToTopButton(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    visible: Boolean = true,
    contentDescription: String = "Back to top",
    onClickExtra: (() -> Unit)? = null,
) {
    val coroutineScope = rememberCoroutineScope()
    val showButton by remember(listState) {
        derivedStateOf { JumpToTopDefaults.isVisible(listState.firstVisibleItemIndex) }
    }

    AnimatedVisibility(
        visible = visible && showButton,
        enter = scaleIn(Motion.butterSpring()) + fadeIn(Motion.effectsDefault()),
        exit = scaleOut(Motion.butterSpring()) + fadeOut(Motion.effectsFast()),
        modifier = modifier.testTag("jump_to_top_button"),
    ) {
        LiquidGlassIconButton(
            hazeState = hazeState,
            visualSize = 44.dp,
            onClick = {
                onClickExtra?.invoke()
                coroutineScope.launch {
                    if (Motion.animationsEnabled()) listState.animateScrollToItem(0)
                    else listState.scrollToItem(0)
                }
            },
        ) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowUp,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
