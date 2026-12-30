package com.messages.app.ui.common

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.messages.designsystem.Motion

/**
 * Shared-element plumbing (§9: list→chat transition). MainActivity provides
 * both scopes; row/avatar call sites opt in via [sharedThreadAvatar] without
 * threading scopes through every parameter list.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

val LocalNavAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * True only after the hosting [androidx.compose.animation.SharedTransitionLayout]
 * has placed its child and completed a frame, ensuring lookahead root coordinates
 * are initialized before any [sharedElement]/[sharedBounds] node attaches.
 * Defaults to false so previews/isolated hosts fail safe without crashing.
 */
val LocalSharedTransitionReady = staticCompositionLocalOf { false }

/**
 * Pure gate for attaching shared-element modifiers. Never attaches before the
 * [SharedTransitionLayout] lookahead root is ready (even when [alwaysActive] is
 * true), preventing Compose 1.7's `Uninitialized LayoutCoordinates` crash when a
 * chat route is restored on Activity recreation (`font_scale`, rotation, etc.)
 * or opened via cold-start deep link.
 */
internal fun shouldAttachSharedTransition(
    hasSharedScope: Boolean,
    hasNavScope: Boolean,
    rootReady: Boolean,
    alwaysActive: Boolean,
    transitionCurrentMatchesTarget: Boolean,
    transitionRunning: Boolean,
    transitionSeeking: Boolean,
): Boolean {
    if (!hasSharedScope || !hasNavScope || !rootReady) return false
    return alwaysActive || !transitionCurrentMatchesTarget || transitionRunning || transitionSeeking
}

/**
 * Marks this element as the shared avatar for [threadId] across screens.
 *
 * The sharedElement modifier is attached ONLY while the navigation transition
 * is actually running (Phase 6): a registered shared element costs real
 * composition time per instance, and the Home list pays it for every row on
 * every fling frame otherwise (measured ~half the frame budget on-device).
 * While settled the avatar renders normally in place, so dropping the modifier
 * has no visual effect; when a transition starts, the rows recompose (the
 * transition state is a snapshot read) and both ends register in time for the
 * match. Combined with [LocalSharedTransitionReady], this also covers the
 * "Uninitialized LayoutCoordinates" crash on cold-start deep links and Activity
 * recreation (e.g. `font_scale` or rotation changes while on a chat screen).
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedThreadAvatar(threadId: Long, alwaysActive: Boolean = false): Modifier {
    val sts = LocalSharedTransitionScope.current
    val scope = LocalNavAnimatedVisibilityScope.current
    val rootReady = LocalSharedTransitionReady.current
    val transition = scope?.transition
    if (
        !shouldAttachSharedTransition(
            hasSharedScope = sts != null,
            hasNavScope = scope != null,
            rootReady = rootReady,
            alwaysActive = alwaysActive,
            transitionCurrentMatchesTarget = transition != null && transition.currentState == transition.targetState,
            transitionRunning = transition?.isRunning == true,
            transitionSeeking = transition?.isSeeking == true,
        ) || sts == null || scope == null
    ) {
        return this
    }
    return with(sts) {
        this@sharedThreadAvatar.sharedElement(
            rememberSharedContentState(key = "avatar-$threadId"),
            animatedVisibilityScope = scope,
            boundsTransform = { _, _ -> Motion.spatialDefault() },
        )
    }
}

/**
 * Marks this element as the shared contact name for [threadId] across screens.
 * Uses sharedBounds with boundsTransform using Motion.chatEnter().
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedThreadName(threadId: Long, alwaysActive: Boolean = false): Modifier {
    val sts = LocalSharedTransitionScope.current
    val scope = LocalNavAnimatedVisibilityScope.current
    val rootReady = LocalSharedTransitionReady.current
    val transition = scope?.transition
    if (
        !shouldAttachSharedTransition(
            hasSharedScope = sts != null,
            hasNavScope = scope != null,
            rootReady = rootReady,
            alwaysActive = alwaysActive,
            transitionCurrentMatchesTarget = transition != null && transition.currentState == transition.targetState,
            transitionRunning = transition?.isRunning == true,
            transitionSeeking = transition?.isSeeking == true,
        ) || sts == null || scope == null
    ) {
        return this
    }
    return with(sts) {
        this@sharedThreadName.sharedBounds(
            rememberSharedContentState(key = "name-$threadId"),
            animatedVisibilityScope = scope,
            boundsTransform = { _, _ -> Motion.chatEnter() },
        )
    }
}

// Shared-axis-X pair for sibling screens (settings, dashboard, …) — springs on
// the slide (spatial), critically damped on the fade (effects).
private const val AXIS_FRACTION = 5

fun sharedAxisEnter(forward: Boolean): EnterTransition =
    slideInHorizontally(Motion.spatialDefault()) { full ->
        if (forward) full / AXIS_FRACTION else -full / AXIS_FRACTION
    } + fadeIn(Motion.effectsDefault())

fun sharedAxisExit(forward: Boolean): ExitTransition =
    slideOutHorizontally(Motion.spatialDefault()) { full ->
        if (forward) -full / AXIS_FRACTION else full / AXIS_FRACTION
    } + fadeOut(Motion.effectsFast())

/** Fade-through for the list↔chat pair, so the shared avatar carries the motion. */
private fun chatFade(): androidx.compose.animation.core.FiniteAnimationSpec<Float> =
    if (Motion.animationsEnabled()) androidx.compose.animation.core.tween(Motion.duration(180))
    else androidx.compose.animation.core.snap()

fun fadeThroughEnter(): EnterTransition = fadeIn(chatFade())
fun fadeThroughExit(): ExitTransition = fadeOut(chatFade())
fun homeExitForChat(): ExitTransition = fadeThroughExit()
fun homePopEnterFromChat(): EnterTransition = fadeThroughEnter()

/** Opening Settings / sub-menus: screen behind scales to 0.94 (graphicsLayer, no blur). */
fun screenBehindExitForSubMenu(): ExitTransition =
    scaleOut(
        targetScale = 0.94f,
        animationSpec = Motion.screenSpring(),
    )

fun screenBehindPopEnterFromSubMenu(): EnterTransition =
    scaleIn(
        initialScale = 0.94f,
        animationSpec = Motion.screenSpring(),
    )


