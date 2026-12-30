package com.messages.designsystem

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Scaffold
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.chrisbanes.haze.HazeState

/** Transparent compatibility brush for callers awaiting conversion to solid surfaces. */
fun liquidGlassRimBrush(isDark: Boolean): Brush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, Color.Transparent),
)

/** Transparent compatibility brush for legacy sheen callers. */
fun liquidGlassSheenBrush(isDark: Boolean): Brush = Brush.verticalGradient(
    colors = listOf(Color.Transparent, Color.Transparent),
)

/** Never allocate a source layer on the solid path. Each screen owns one state. */
@Composable
fun rememberGlassState(enabled: Boolean = true): HazeState? {
    return null
}

fun Modifier.glassSource(state: HazeState?): Modifier = this

/** Keep the source outside the app bar. Apply [PaddingValues] inside scrolling content. */
@Composable
fun GlassScaffold(
    topBar: @Composable () -> Unit,
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val state = rememberGlassState()
    Scaffold(
        topBar = { GlassTopBar(LocalDarkTheme.current, hazeState = state, content = topBar) },
        snackbarHost = snackbarHost,
    ) { padding ->
        Box(Modifier.fillMaxSize().glassSource(state)) { content(padding) }
    }
}

@Composable
fun GlassTopBar(
    isDark: Boolean,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {},
    ) { content() }
}

/** Opaque shared surface. Legacy parameters remain to preserve existing callers. */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    hazeState: HazeState? = null,
    isDark: Boolean = LocalDarkTheme.current,
    tintColor: Color = if (isDark) DesignTokens.LiquidGlass.Dark.PillContainer else DesignTokens.LiquidGlass.Light.PillContainer,
    fallbackColor: Color = if (isDark) DesignTokens.LiquidGlass.Dark.PillFallback else DesignTokens.LiquidGlass.Light.PillFallback,
    borderWidth: Dp = 0.75.dp,
    windowBlur: Boolean = false,
    shadowElevation: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val fillColor = if (tintColor.alpha >= 1f) tintColor else MaterialTheme.colorScheme.surface
    Box(
        modifier = modifier
            .then(if (shadowElevation > 0.dp) Modifier.shadow(shadowElevation, shape, clip = false) else Modifier)
            .clip(shape)
            .background(fillColor, shape),
    ) {
        content()
    }
}

/**
 * Circular Liquid Glass icon button: 48dp accessible touch target with a 40dp
 * floating glass visual disc, specular rim light, and spring press scale.
 */
@Composable
fun LiquidGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    visualSize: Dp = 40.dp,
    content: @Composable () -> Unit,
) {
    val isDark = LocalDarkTheme.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = Motion.butterSpring(),
        label = "liquid-glass-btn-scale",
    )

    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, radius = visualSize / 2),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassSurface(
            modifier = Modifier
                .size(visualSize)
                .graphicsLayer {
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                },
            shape = CircleShape,
            hazeState = hazeState,
            isDark = isDark,
            tintColor = MaterialTheme.colorScheme.surface,
        ) {
            Box(
                modifier = Modifier.size(visualSize),
                contentAlignment = Alignment.Center,
            ) {
                content()
            }
        }
    }
}

/**
 * macOS / WhatsApp-Mac style floating Liquid Glass action sheet dialog.
 *
 * Outer 32dp translucent glass shell with luminous rim border, optional header
 * (avatar + contact name), and floating inner grouped action cards (20dp radius)
 * inset by 12dp for concentric corners (32 - 12 = 20).
 */
@Composable
fun LiquidGlassSheetDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isDark = LocalDarkTheme.current
    val outerShape = remember { RoundedCornerShape(26.dp) }
    val sheetFill = if (isDark) DesignTokens.LiquidGlass.Dark.SheetContainer else DesignTokens.LiquidGlass.Light.SheetContainer
    val sheetFallback = MaterialTheme.colorScheme.surface

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val windowBlur = rememberSheetBlur()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            LiquidGlassSurface(
                modifier = modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp),
                shape = outerShape,
                isDark = isDark,
                windowBlur = windowBlur,
                tintColor = sheetFallback,
                fallbackColor = sheetFallback,
                borderWidth = 1.dp,
                shadowElevation = 24.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (header != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        ) {
                            header()
                        }
                    }
                    content()
                }
            }
        }
    }
}

/**
 * Floating inner rounded card inside [LiquidGlassSheetDialog] that groups related
 * actions (e.g. conversation controls in one card, destructive actions in another).
 */
@Composable
fun LiquidGlassActionGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isDark = LocalDarkTheme.current
    val groupShape = remember { RoundedCornerShape(18.dp) }
    val groupBg = MaterialTheme.colorScheme.background

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = groupShape,
        color = groupBg,
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

/** Subtle inset hairline divider between rows inside a [LiquidGlassActionGroup]. */
@Composable
fun LiquidGlassActionDivider() {
    val isDark = LocalDarkTheme.current
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = if (isDark) DesignTokens.LiquidGlass.Dark.Divider else DesignTokens.LiquidGlass.Light.Divider,
    )
}

/**
 * Action row inside a [LiquidGlassActionGroup]: crisp icon, Medium 16sp label,
 * >= 52dp height (accessible touch target), spring press scale, and optional
 * destructive semantic red styling.
 */
@Composable
fun LiquidGlassActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val contentColor = if (destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = Motion.butterSpring(),
        label = "glass-action-row-scale",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = contentColor.copy(alpha = 0.14f)),
                role = Role.Button,
                onClick = onClick,
            )
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                fontFamily = InterFontFamily,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = contentColor,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}
