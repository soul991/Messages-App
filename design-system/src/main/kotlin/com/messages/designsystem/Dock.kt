package com.messages.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import kotlin.math.floor
import kotlin.math.hypot
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Floating Navigation Dock Item.
 */
@Immutable
data class DockItem(
    val key: String,
    val title: String,
    val outlinedIcon: ImageVector,
    val filledIcon: ImageVector,
    val unreadCount: Int = 0,
    val category: String? = null,
    val showDot: Boolean = false,
    val unreadDescription: String? = null,
) {
    // Backward compatibility constructors
    constructor(
        key: String,
        title: String,
        icon: ImageVector,
        unreadCount: Int = 0,
    ) : this(
        key = key,
        title = title,
        outlinedIcon = icon,
        filledIcon = icon,
        unreadCount = unreadCount,
        category = null,
        showDot = false,
    )

    constructor(
        key: String,
        title: String,
        outlinedIcon: ImageVector,
        filledIcon: ImageVector,
        unreadCount: Int,
        category: String?,
    ) : this(
        key = key,
        title = title,
        outlinedIcon = outlinedIcon,
        filledIcon = filledIcon,
        unreadCount = unreadCount,
        category = category,
        showDot = false,
    )
}

@Composable
fun BottomDock(
    items: List<DockItem>,
    selectedKey: String,
    onItemSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dockShape = remember { RoundedCornerShape(32.dp) }
    val pillShape = remember { RoundedCornerShape(26.dp) }
    val clipPath = remember { Path() }
    val scope = rememberCoroutineScope()

    Box(
        modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        LiquidGlassSurface(
            modifier = Modifier.widthIn(max = if (LocalDensity.current.fontScale >= 1.3f) 540.dp else 300.dp).fillMaxWidth(),
            shape = dockShape,
            tintColor = colors.dockBackground,
            hazeState = hazeState,
            shadowElevation = 4.dp,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(2.dp)) {
                val density = LocalDensity.current
                val textMeasurer = rememberTextMeasurer()
                val baseLabelStyle = MaterialTheme.typography.labelSmall
                val columns = dockColumnCount(items.size, density.fontScale, maxWidth.value)
                val rows = ((items.size + columns - 1) / columns).coerceAtLeast(1)
                val perTabWidth = maxWidth / columns
                val availLabelPx = with(density) { (perTabWidth - 6.dp).coerceAtLeast(0.dp).toPx() }
                val pillCornerPx = with(density) { 26.dp.toPx() }
                val titles = remember(items) { items.map { it.title } }
                // Uniformly scale down dock labels only when needed so long words (e.g. "Promotional",
                // "Personal") stay on one line instead of wrapping mid-word at 1.5x/2.0x font scale.
                // Measured at SemiBold to match both dock layers pixel-for-pixel.
                val labelFontSize = remember(titles, baseLabelStyle, availLabelPx, density, textMeasurer) {
                    val semiBoldStyle = baseLabelStyle.copy(fontWeight = FontWeight.SemiBold)
                    val maxRatio = items.maxOfOrNull { item ->
                        if (availLabelPx <= 0f) 1f
                        else textMeasurer.measure(
                            text = item.title,
                            style = semiBoldStyle,
                            maxLines = 1,
                            softWrap = false,
                        ).size.width / availLabelPx
                    } ?: 1f
                    if (maxRatio > 1f) {
                        val floorSp = 12.sp
                        val scaled = baseLabelStyle.fontSize / maxRatio
                        if (scaled.value < floorSp.value) floorSp else scaled
                    } else {
                        baseLabelStyle.fontSize
                    }
                }
                val labelStyle = remember(baseLabelStyle, labelFontSize) {
                    baseLabelStyle.copy(
                        fontSize = labelFontSize,
                        lineHeight = labelFontSize * 1.15f,
                    )
                }

                // Single zero-bounce gliding capsule with dual-layer draw-phase clip mask.
                // Drag writes mutableFloatStateOf synchronously (zero coroutine spam, zero recomposition);
                // all motion and clip reads stay strictly in draw/graphicsLayer phases.
                var gridSize by remember { mutableStateOf(IntSize.Zero) }
                var pillInitialized by remember { mutableStateOf(false) }
                val isDragging = remember { mutableStateOf(false) }
                val dragX = remember { mutableFloatStateOf(0f) }
                val dragY = remember { mutableFloatStateOf(0f) }
                val pillX = remember { Animatable(0f) }
                val pillY = remember { Animatable(0f) }

                val selectedIndex = items.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
                val lastSettledKey = remember { mutableStateOf<String?>(null) }
                val lastLayoutSize = remember { mutableStateOf(IntSize.Zero) }
                val lastLayoutCols = remember { mutableIntStateOf(columns) }
                val lastLayoutRtl = remember { mutableStateOf(isRtl) }
                val settleJob = remember { mutableStateOf<Job?>(null) }

                val currentItems by rememberUpdatedState(items)
                val currentSelectedKey by rememberUpdatedState(selectedKey)
                val currentOnSelected by rememberUpdatedState(onItemSelected)
                val currentGridSize by rememberUpdatedState(gridSize)
                val currentColumns by rememberUpdatedState(columns)
                val currentRows by rememberUpdatedState(rows)
                val currentIsRtl by rememberUpdatedState(isRtl)
                val currentPillInitialized by rememberUpdatedState(pillInitialized)

                val cellWidthPx = if (gridSize.width > 0) gridSize.width.toFloat() / columns else 0f
                val cellHeightPx = if (gridSize.height > 0) gridSize.height.toFloat() / rows else 0f
                val cellHeightDp = with(density) { cellHeightPx.toDp() }.coerceAtLeast(48.dp)

                // Unified distance-scaled settle for taps, external changes, and post-scrub release.
                LaunchedEffect(selectedKey, selectedIndex, gridSize, columns, rows, isRtl) {
                    if (isDragging.value || items.isEmpty() || cellWidthPx <= 0f || cellHeightPx <= 0f) return@LaunchedEffect
                    val layoutChanged = lastLayoutSize.value != gridSize ||
                        lastLayoutCols.intValue != columns ||
                        lastLayoutRtl.value != isRtl
                    if (pillInitialized && lastSettledKey.value == selectedKey && !layoutChanged) {
                        return@LaunchedEffect
                    }
                    val (tx, ty) = dockSlotOrigin(
                        index = selectedIndex,
                        columns = columns,
                        cellWidthPx = cellWidthPx,
                        cellHeightPx = cellHeightPx,
                        containerWidthPx = gridSize.width.toFloat(),
                        isRtl = isRtl,
                    )
                    lastSettledKey.value = selectedKey
                    lastLayoutSize.value = gridSize
                    lastLayoutCols.intValue = columns
                    lastLayoutRtl.value = isRtl
                    settleJob.value?.cancel()
                    if (!pillInitialized || layoutChanged) {
                        pillX.snapTo(tx)
                        pillY.snapTo(ty)
                        pillInitialized = true
                    } else {
                        val slotDist = dockSlotDistance(
                            fromX = pillX.value,
                            fromY = pillY.value,
                            toX = tx,
                            toY = ty,
                            cellWidthPx = cellWidthPx,
                            cellHeightPx = cellHeightPx,
                        )
                        val spec = Motion.dockPillTween<Float>(slotDist)
                        settleJob.value = scope.launch {
                            launch { pillX.animateTo(tx, spec) }
                            launch { pillY.animateTo(ty, spec) }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { gridSize = it }
                        .pointerInput(Unit) {
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val list = currentItems
                                val size = currentGridSize
                                if (list.size <= 1 || size.width <= 0 || size.height <= 0) return@awaitEachGesture

                                val startPos: Offset = down.position
                                val cols0 = currentColumns
                                val rws0 = currentRows
                                val cw0 = size.width.toFloat() / cols0
                                val ch0 = size.height.toFloat() / rws0
                                val startSelectedIdx = list.indexOfFirst { it.key == currentSelectedKey }.coerceAtLeast(0)
                                val (curSlotX, curSlotY) = dockSlotOrigin(
                                    index = startSelectedIdx,
                                    columns = cols0,
                                    cellWidthPx = cw0,
                                    cellHeightPx = ch0,
                                    containerWidthPx = size.width.toFloat(),
                                    isRtl = currentIsRtl,
                                )
                                val downSlot = dockSlotForPoint(
                                    xPx = startPos.x,
                                    yPx = startPos.y,
                                    widthPx = size.width.toFloat(),
                                    heightPx = size.height.toFloat(),
                                    itemCount = list.size,
                                    columns = cols0,
                                    isRtl = currentIsRtl,
                                    currentIndex = startSelectedIdx,
                                    hysteresisFraction = 0f,
                                )
                                val pillLiveX = if (currentPillInitialized) pillX.value else curSlotX
                                val pillLiveY = if (currentPillInitialized) pillY.value else curSlotY
                                val (grabOffsetX, grabOffsetY) = dockGrabOffset(
                                    downSlot = downSlot,
                                    activeSlot = startSelectedIdx,
                                    downX = startPos.x,
                                    downY = startPos.y,
                                    pillOriginX = pillLiveX,
                                    pillOriginY = pillLiveY,
                                    cellWidthPx = cw0,
                                    cellHeightPx = ch0,
                                )

                                var dragging = false
                                var lastIdx = startSelectedIdx

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break

                                    val dist = hypot(
                                        (change.position.x - startPos.x).toDouble(),
                                        (change.position.y - startPos.y).toDouble(),
                                    ).toFloat()

                                    if (!dragging && dist > touchSlop) {
                                        dragging = true
                                        settleJob.value?.cancel()
                                        isDragging.value = true
                                    }

                                    if (dragging) {
                                        change.consume()
                                        val cols = currentColumns
                                        val rws = currentRows
                                        val cw = size.width.toFloat() / cols
                                        val ch = size.height.toFloat() / rws
                                        val maxX = (size.width - cw).coerceAtLeast(0f)
                                        val maxY = (size.height - ch).coerceAtLeast(0f)
                                        // Synchronous state-float write preserving grab offset — zero jump, zero recomposition.
                                        dragX.floatValue = (change.position.x - grabOffsetX).coerceIn(0f, maxX)
                                        dragY.floatValue = (change.position.y - grabOffsetY).coerceIn(0f, maxY)
                                        // Apply 0f hysteresis on final ACTION_UP lift so fast flicks land
                                        // in the exact slot under the finger (fixes BUG-26b).
                                        val liftHysteresis = if (!change.pressed) 0f else 0.12f
                                        val hit = dockSlotForPoint(
                                            xPx = change.position.x,
                                            yPx = change.position.y,
                                            widthPx = size.width.toFloat(),
                                            heightPx = size.height.toFloat(),
                                            itemCount = list.size,
                                            columns = cols,
                                            isRtl = currentIsRtl,
                                            currentIndex = lastIdx,
                                            hysteresisFraction = liftHysteresis,
                                        )
                                        if (hit != lastIdx) {
                                            lastIdx = hit
                                            Haptics.tick(view)
                                        }
                                    }

                                    if (!change.pressed) break
                                }

                                if (dragging) {
                                    val cols = currentColumns
                                    val rws = currentRows
                                    val cw = size.width.toFloat() / cols
                                    val ch = size.height.toFloat() / rws
                                    val latestItems = currentItems
                                    val settleIdx = lastIdx.coerceIn(0, (latestItems.size - 1).coerceAtLeast(0))
                                    val settleKey = latestItems[settleIdx].key
                                    val (tx, ty) = dockSlotOrigin(
                                        index = settleIdx,
                                        columns = cols,
                                        cellWidthPx = cw,
                                        cellHeightPx = ch,
                                        containerWidthPx = size.width.toFloat(),
                                        isRtl = currentIsRtl,
                                    )
                                    val releaseX = dragX.floatValue
                                    val releaseY = dragY.floatValue
                                    val slotDist = dockSlotDistance(
                                        fromX = releaseX,
                                        fromY = releaseY,
                                        toX = tx,
                                        toY = ty,
                                        cellWidthPx = cw,
                                        cellHeightPx = ch,
                                    )
                                    val spec = Motion.dockPillTween<Float>(slotDist)
                                    // Record settled target BEFORE flipping isDragging=false so LaunchedEffect
                                    // does not cancel and restart this settle tween when selectedKey updates.
                                    lastSettledKey.value = settleKey
                                    lastLayoutSize.value = size
                                    lastLayoutCols.intValue = cols
                                    lastLayoutRtl.value = currentIsRtl
                                    settleJob.value?.cancel()
                                    settleJob.value = scope.launch {
                                        pillX.snapTo(releaseX)
                                        pillY.snapTo(releaseY)
                                        isDragging.value = false
                                        launch { pillX.animateTo(tx, spec) }
                                        launch { pillY.animateTo(ty, spec) }
                                    }
                                    // Switch inbox cleanly on finger release (zero mid-drag recomposition stall).
                                    if (settleKey != currentSelectedKey) {
                                        currentOnSelected(settleKey)
                                    }
                                }
                            }
                        },
                ) {
                    // Base interactive layer: all tabs rendered strictly in unselected style with semantics & click.
                    Column(Modifier.fillMaxWidth().selectableGroup()) {
                        var flatIndex = 0
                        items.chunked(columns).forEach { rowItems ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                rowItems.forEach { item ->
                                    flatIndex++
                                    val selected = item.key == selectedKey
                                    val source = remember(item.key) { MutableInteractionSource() }
                                    Box(
                                        Modifier.weight(1f).heightIn(min = 48.dp)
                                            .testTag("dock_${item.key}")
                                            .clip(pillShape)
                                            // The clipped ink and glyph layers are decorative.
                                            // Expose one label on the full selectable target.
                                            .semantics {
                                                contentDescription = if (item.unreadCount > 0) {
                                                    val unread = item.unreadDescription ?: item.unreadCount.toString()
                                                    "${item.title}, $unread"
                                                } else item.title
                                            }
                                            .selectable(
                                                selected = selected,
                                                interactionSource = source,
                                                indication = null,
                                                role = Role.Tab,
                                                onClick = {
                                                    if (!selected) {
                                                        Haptics.tick(view)
                                                        onItemSelected(item.key)
                                                    }
                                                },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        DockTabContent(
                                            item = item,
                                            active = false,
                                            labelStyle = labelStyle,
                                            wrapLines = columns < items.size,
                                        )
                                    }
                                }
                                // Keep ragged last row cells aligned to grid column width.
                                val missing = columns - rowItems.size
                                repeat(missing) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    // Invisible geometry marker preserving dock_active_capsule testTag/bounds in LTR & RTL.
                    if (items.isNotEmpty() && cellWidthPx > 0f && cellHeightPx > 0f) {
                        Box(
                            modifier = Modifier
                                .testTag("dock_active_capsule")
                                .size(width = perTabWidth, height = cellHeightDp)
                                .graphicsLayer {
                                    val rawTx = if (isDragging.value) dragX.floatValue else pillX.value
                                    val rawTy = if (isDragging.value) dragY.floatValue else pillY.value
                                    translationX = if (isRtl) rawTx - (gridSize.width - cellWidthPx) else rawTx
                                    translationY = rawTy
                                },
                        )
                    }

                    // Active clipped ink layer (iOS segmented-control / Liquid Glass mask):
                    // fills colors.primary and renders all tabs in selected style strictly inside the moving
                    // rounded-rect capsule in the draw phase — zero color snap, zero ghosting, zero recomposition.
                    val primaryColor = colors.primary
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clearAndSetSemantics { }
                            .drawWithContent {
                                if (!pillInitialized || cellWidthPx <= 0f || cellHeightPx <= 0f) {
                                    return@drawWithContent
                                }
                                val left = if (isDragging.value) dragX.floatValue else pillX.value
                                val top = if (isDragging.value) dragY.floatValue else pillY.value
                                clipPath.rewind()
                                clipPath.addRoundRect(
                                    RoundRect(
                                        left = left,
                                        top = top,
                                        right = left + cellWidthPx,
                                        bottom = top + cellHeightPx,
                                        cornerRadius = CornerRadius(pillCornerPx, pillCornerPx),
                                    ),
                                )
                                clipPath(clipPath) {
                                    drawRect(
                                        color = primaryColor,
                                        topLeft = Offset(left, top),
                                        size = Size(cellWidthPx, cellHeightPx),
                                    )
                                    this@drawWithContent.drawContent()
                                }
                            },
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            items.chunked(columns).forEach { rowItems ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    rowItems.forEach { item ->
                                        Box(
                                            Modifier.weight(1f).heightIn(min = 48.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            DockTabContent(
                                                item = item,
                                                active = true,
                                                labelStyle = labelStyle,
                                                wrapLines = columns < items.size,
                                            )
                                        }
                                    }
                                    val missing = columns - rowItems.size
                                    repeat(missing) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockTabContent(
    item: DockItem,
    active: Boolean,
    labelStyle: TextStyle,
    wrapLines: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val ink = if (active) colors.onPrimary else colors.onSurface
    val badgeBg = if (active) colors.onPrimary else colors.primary
    val badgeFg = if (active) colors.primary else colors.onPrimary
    Column(
        Modifier.clearAndSetSemantics { }.padding(horizontal = 3.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (active) item.filledIcon else item.outlinedIcon,
                contentDescription = null,
                tint = ink,
                modifier = Modifier.size(22.dp),
            )
            if (item.unreadCount > 0) {
                Spacer(Modifier.width(3.dp))
                Text(
                    if (item.unreadCount > 99) "99+" else item.unreadCount.toString(),
                    modifier = Modifier.clip(CircleShape)
                        .background(badgeBg)
                        .padding(horizontal = 4.dp),
                    color = badgeFg,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Text(
            text = item.title,
            style = labelStyle,
            // Identical weight on both layers guarantees pixel-aligned glyphs inside/outside the clip mask.
            fontWeight = FontWeight.SemiBold,
            color = ink,
            textAlign = TextAlign.Center,
            maxLines = if (wrapLines) 2 else 1,
            softWrap = wrapLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun dockGrabOffset(
    downSlot: Int,
    activeSlot: Int,
    downX: Float,
    downY: Float,
    pillOriginX: Float,
    pillOriginY: Float,
    cellWidthPx: Float,
    cellHeightPx: Float,
): Pair<Float, Float> = if (downSlot == activeSlot) {
    (downX - pillOriginX) to (downY - pillOriginY)
} else {
    (cellWidthPx / 2f) to (cellHeightPx / 2f)
}

internal fun dockSlotDistance(
    fromX: Float,
    fromY: Float,
    toX: Float,
    toY: Float,
    cellWidthPx: Float,
    cellHeightPx: Float,
): Float {
    if (cellWidthPx <= 0f || cellHeightPx <= 0f) return 1f
    return hypot(
        ((toX - fromX) / cellWidthPx).toDouble(),
        ((toY - fromY) / cellHeightPx).toDouble(),
    ).toFloat()
}

internal fun dockColumnCount(itemCount: Int, fontScale: Float, widthDp: Float): Int {
    val count = itemCount.coerceAtLeast(1)
    val fitting = (widthDp / 48f).toInt().coerceAtLeast(1)
    return if ((fontScale >= 1.3f && widthDp < 120f * count) || fitting < count) minOf(2, count, fitting) else count
}

/**
 * Pure hit-test helper for continuous dock scrubbing across both single-row and
 * `2×2` large-text grids. Supports RTL mirroring, multi-tab skipping, clamping
 * outside dock bounds, and edge hysteresis to prevent flicker on seams.
 */
internal fun dockSlotForPoint(
    xPx: Float,
    yPx: Float,
    widthPx: Float,
    heightPx: Float,
    itemCount: Int,
    columns: Int,
    isRtl: Boolean,
    currentIndex: Int,
    hysteresisFraction: Float = 0.12f,
): Int {
    if (itemCount <= 1 || widthPx <= 0f || heightPx <= 0f || columns <= 0) return 0
    val safeCols = columns.coerceIn(1, itemCount)
    val rows = ((itemCount + safeCols - 1) / safeCols).coerceAtLeast(1)
    val cellW = widthPx / safeCols
    val cellH = heightPx / rows
    val clampedX = xPx.coerceIn(0f, widthPx - 0.001f)
    val clampedY = yPx.coerceIn(0f, heightPx - 0.001f)

    var visualCol = floor(clampedX / cellW).toInt().coerceIn(0, safeCols - 1)
    var row = floor(clampedY / cellH).toInt().coerceIn(0, rows - 1)

    if (currentIndex in 0 until itemCount && hysteresisFraction > 0f) {
        val curRow = currentIndex / safeCols
        val curLogicalCol = currentIndex % safeCols
        val curVisualCol = if (isRtl) (safeCols - 1 - curLogicalCol) else curLogicalCol
        val padX = cellW * hysteresisFraction
        val padY = cellH * hysteresisFraction

        if (visualCol == curVisualCol + 1 && clampedX < (curVisualCol + 1) * cellW + padX) {
            visualCol = curVisualCol
        } else if (visualCol == curVisualCol - 1 && clampedX > curVisualCol * cellW - padX) {
            visualCol = curVisualCol
        }

        if (row == curRow + 1 && clampedY < (curRow + 1) * cellH + padY) {
            row = curRow
        } else if (row == curRow - 1 && clampedY > curRow * cellH - padY) {
            row = curRow
        }
    }

    val logicalCol = if (isRtl) (safeCols - 1 - visualCol) else visualCol
    return (row * safeCols + logicalCol).coerceIn(0, itemCount - 1)
}

/**
 * Computes the absolute left-to-right `(x, y)` origin (in pixels) of a dock
 * slot inside the grid container.
 */
internal fun dockSlotOrigin(
    index: Int,
    columns: Int,
    cellWidthPx: Float,
    cellHeightPx: Float,
    containerWidthPx: Float,
    isRtl: Boolean,
): Pair<Float, Float> {
    if (columns <= 0) return 0f to 0f
    val row = index / columns
    val logicalCol = index % columns
    val x = if (isRtl) {
        (containerWidthPx - (logicalCol + 1) * cellWidthPx).coerceAtLeast(0f)
    } else {
        logicalCol * cellWidthPx
    }
    val y = row * cellHeightPx
    return x to y
}
