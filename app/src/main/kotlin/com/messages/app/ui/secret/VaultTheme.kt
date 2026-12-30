package com.messages.app.ui.secret

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.messages.app.R
import com.messages.designsystem.FixedDarkColorScheme
import com.messages.designsystem.LocalDarkTheme
import com.messages.designsystem.LocalSentBubble
import com.messages.designsystem.Motion
import com.messages.designsystem.SentBubbleColors

val LocalSecureSurfaces = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun secureDialogProperties(): androidx.compose.ui.window.DialogProperties =
    androidx.compose.ui.window.DialogProperties(
        securePolicy = if (LocalSecureSurfaces.current) {
            androidx.compose.ui.window.SecureFlagPolicy.SecureOn
        } else {
            androidx.compose.ui.window.SecureFlagPolicy.Inherit
        },
    )

@androidx.compose.material3.ExperimentalMaterial3Api
@Composable
fun secureSheetProperties(): androidx.compose.material3.ModalBottomSheetProperties =
    androidx.compose.material3.ModalBottomSheetDefaults.properties(
        securePolicy = if (LocalSecureSurfaces.current) {
            androidx.compose.ui.window.SecureFlagPolicy.SecureOn
        } else {
            androidx.compose.ui.window.SecureFlagPolicy.Inherit
        },
    )

@Composable
fun VaultTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSecureSurfaces provides true, content = content)
}

@Composable
fun VaultLockMark(
    modifier: Modifier = Modifier,
    size: Dp = 80.dp,
) {
    val primary = MaterialTheme.colorScheme.onSurface
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val scale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.9f,
        animationSpec = Motion.spatialDefault(),
        label = "vault-lock-scale",
    )
    Canvas(
        modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        val w = this.size.width
        val stroke = w * 0.075f
        // Shackle: arc from the body's shoulders.
        drawArc(
            color = primary,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.28f, w * 0.10f),
            size = Size(w * 0.44f, w * 0.44f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        // Body: rounded rect, stroked (outline language, not a filled slab).
        drawRoundRect(
            color = primary,
            topLeft = Offset(w * 0.18f, w * 0.42f),
            size = Size(w * 0.64f, w * 0.46f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = Stroke(width = stroke),
        )
        // Keyhole: dot + stem.
        drawCircle(
            color = primary,
            radius = w * 0.055f,
            center = Offset(w / 2f, w * 0.60f),
        )
        drawLine(
            color = primary,
            start = Offset(w / 2f, w * 0.63f),
            end = Offset(w / 2f, w * 0.74f),
            strokeWidth = stroke * 0.8f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun VaultHeaderStrip(modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VaultLockMark(size = 18.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.secret_prompt_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
fun VaultEmptyArt(modifier: Modifier = Modifier) {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val settle by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = Motion.gentle(),
        label = "vault-empty-settle",
    )
    Box(modifier.size(160.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer {
            translationY = (1f - settle) * 14.dp.toPx()
        }) { VaultLockMark(size = 72.dp) }
    }
}
