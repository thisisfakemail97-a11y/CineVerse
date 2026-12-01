package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.ui.theme.DeepBlack
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.LocalAccentColor
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.LocalHoldToSelectSeconds
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * Allows the user to press-and-hold on a movie item for the configurable
 * `LocalHoldToSelectSeconds` duration (0.5s – 2.0s) to pick it up from its spot
 * and drag-and-drop it anywhere in the list.
 *
 * When multiple movies are selected via checkboxes (`selectedCount > 1`), holding on one
 * gathers all selected movies to the touch position of the user's finger (`touchPoint`)
 * with a stacked floating bundle indicator, and dragging moves the entire selected group
 * together through the list!
 */
fun Modifier.holdToReorderItem(
    itemKey: Any,
    enabled: Boolean = true,
    isGrid: Boolean = false,
    stepThresholdDp: Dp = 64.dp,
    selectedCount: Int = 1,
    isPartOfActiveMultiDrag: Boolean = false,
    onGatherMultiSelected: (() -> Unit)? = null,
    onPickedUpChanged: ((Boolean) -> Unit)? = null,
    onMoveByStep: (Int) -> Unit
): Modifier = composed {
    if (!enabled) return@composed this

    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current
    val holdSeconds = LocalHoldToSelectSeconds.current.coerceIn(0.5f, 2.0f)
    val accentColor = LocalAccentColor.current
    val density = LocalDensity.current

    val currentOnMoveByStep by rememberUpdatedState(onMoveByStep)
    val currentOnGatherMultiSelected by rememberUpdatedState(onGatherMultiSelected)
    val currentOnPickedUpChanged by rememberUpdatedState(onPickedUpChanged)
    val currentSelectedCount by rememberUpdatedState(selectedCount)
    val currentHapticsEnabled by rememberUpdatedState(hapticsEnabled)

    var isPickedUp by remember(itemKey) { mutableStateOf(false) }
    var touchPoint by remember(itemKey) { mutableStateOf(Offset.Zero) }
    var dragOffsetX by remember(itemKey) { mutableFloatStateOf(0f) }
    var dragOffsetY by remember(itemKey) { mutableFloatStateOf(0f) }

    val thresholdPx = remember(stepThresholdDp, density) {
        with(density) { stepThresholdDp.toPx().coerceAtLeast(36f) }
    }
    val holdTimeoutMs = remember(holdSeconds) {
        (holdSeconds * 1000f).toLong().coerceIn(500L, 2000L)
    }

    this
        .zIndex(
            when {
                isPickedUp -> 30f
                isPartOfActiveMultiDrag -> 20f
                else -> 0f
            }
        )
        .graphicsLayer {
            when {
                isPickedUp -> {
                    scaleX = if (currentSelectedCount > 1) 1.06f else 1.04f
                    scaleY = if (currentSelectedCount > 1) 1.06f else 1.04f
                    translationX = dragOffsetX * 0.55f
                    translationY = dragOffsetY * 0.55f
                    shadowElevation = 28f
                    alpha = 0.97f
                }
                isPartOfActiveMultiDrag -> {
                    scaleX = 0.95f
                    scaleY = 0.95f
                    alpha = 0.80f
                    shadowElevation = 14f
                }
            }
        }
        .then(
            if (isPickedUp || isPartOfActiveMultiDrag) {
                Modifier.border(
                    width = if (isPickedUp) 2.2.dp else 1.5.dp,
                    color = accentColor,
                    shape = RoundedCornerShape(16.dp)
                )
            } else {
                Modifier
            }
        )
        .drawWithContent {
            drawContent()
            // When multiple movies are picked up, draw a floating stacked bundle at the finger touch position
            if (isPickedUp && currentSelectedCount > 1) {
                val fingerCenter = Offset(
                    x = (touchPoint.x + dragOffsetX * 0.45f).coerceIn(48.dp.toPx(), (size.width - 48.dp.toPx()).coerceAtLeast(48.dp.toPx())),
                    y = (touchPoint.y + dragOffsetY * 0.45f).coerceIn(24.dp.toPx(), (size.height - 24.dp.toPx()).coerceAtLeast(24.dp.toPx()))
                )
                val stackWidth = 116.dp.toPx()
                val stackHeight = 36.dp.toPx()
                val corner = CornerRadius(12.dp.toPx(), 12.dp.toPx())

                // Draw 2 stacked shadow cards behind the touch point to represent the gathered movies
                for (layer in 2 downTo 1) {
                    val offset = (layer * 5).dp.toPx()
                    val topLeft = Offset(
                        fingerCenter.x - stackWidth / 2f + offset,
                        fingerCenter.y - stackHeight / 2f - offset
                    )
                    drawRoundRect(
                        color = DeepBlack.copy(alpha = 0.86f),
                        topLeft = topLeft,
                        size = Size(stackWidth, stackHeight),
                        cornerRadius = corner
                    )
                    drawRoundRect(
                        color = accentColor.copy(alpha = 0.65f),
                        topLeft = topLeft,
                        size = Size(stackWidth, stackHeight),
                        cornerRadius = corner,
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                }

                // Draw primary touch-point bundle capsule + glowing finger aura
                val mainTopLeft = Offset(
                    fingerCenter.x - stackWidth / 2f,
                    fingerCenter.y - stackHeight / 2f
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.28f),
                    radius = 34.dp.toPx(),
                    center = fingerCenter
                )
                drawRoundRect(
                    color = DeepBlack.copy(alpha = 0.94f),
                    topLeft = mainTopLeft,
                    size = Size(stackWidth, stackHeight),
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = ElectricCyan,
                    topLeft = mainTopLeft,
                    size = Size(stackWidth, stackHeight),
                    cornerRadius = corner,
                    style = Stroke(width = 2.dp.toPx())
                )
                // Draw count dots inside the touch bundle representing the movies brought to the finger
                val dotCount = currentSelectedCount.coerceIn(2, 6)
                val dotSpacing = 12.dp.toPx()
                val startX = fingerCenter.x - ((dotCount - 1) * dotSpacing) / 2f
                for (i in 0 until dotCount) {
                    drawCircle(
                        color = accentColor,
                        radius = 4.dp.toPx(),
                        center = Offset(startX + i * dotSpacing, fingerCenter.y)
                    )
                }
            }
        }
        .pointerInput(itemKey, isGrid, thresholdPx, holdTimeoutMs) {
            val touchSlopPx = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val pointerId = down.id
                val initialPos = down.position
                var currentPos = initialPos
                var canceledBeforeHold = false

                // Wait for the user-configured hold duration (0.5s to 2.0s)
                val releasedOrMovedBeforeHold = withTimeoutOrNull(holdTimeoutMs) {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId }
                        if (change == null || !change.pressed || change.isConsumed) {
                            canceledBeforeHold = true
                            break
                        }
                        currentPos = change.position
                        if ((currentPos - initialPos).getDistance() > touchSlopPx) {
                            canceledBeforeHold = true
                            break
                        }
                    }
                    true
                }

                if (releasedOrMovedBeforeHold == null && !canceledBeforeHold) {
                    // Hold duration reached! Pick up the movie (and gather all selected movies if multiple are checked)
                    isPickedUp = true
                    touchPoint = currentPos
                    dragOffsetX = 0f
                    dragOffsetY = 0f

                    if (currentHapticsEnabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    if (currentSelectedCount > 1) {
                        currentOnGatherMultiSelected?.invoke()
                    }
                    currentOnPickedUpChanged?.invoke(true)

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            val delta = change.positionChange()
                            if (delta != Offset.Zero) {
                                change.consume()
                                dragOffsetX += delta.x
                                dragOffsetY += delta.y

                                val primaryDelta = if (isGrid && abs(dragOffsetX) > abs(dragOffsetY)) {
                                    dragOffsetX
                                } else {
                                    dragOffsetY
                                }

                                if (primaryDelta >= thresholdPx) {
                                    currentOnMoveByStep(1)
                                    if (currentHapticsEnabled) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    dragOffsetY = 0f
                                    dragOffsetX = 0f
                                } else if (primaryDelta <= -thresholdPx) {
                                    currentOnMoveByStep(-1)
                                    if (currentHapticsEnabled) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    dragOffsetY = 0f
                                    dragOffsetX = 0f
                                }
                            }
                        }
                    } finally {
                        isPickedUp = false
                        dragOffsetX = 0f
                        dragOffsetY = 0f
                        currentOnPickedUpChanged?.invoke(false)
                    }
                }
            }
        }
}
