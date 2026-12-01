package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FrostWhite
import com.example.ui.theme.IcyBlue
import com.example.ui.theme.LocalAccentColor
import com.example.ui.theme.LocalGlassTransparency
import com.example.ui.theme.LocalThemeMode
import com.example.ui.theme.ThemeMode
import kotlin.math.cos
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import kotlin.math.sin

/**
 * Animated Optical Glass Card with:
 * - Continuous rotating/sweeping border light gradients (`sweepAngleDeg`) around the card perimeter.
 * - Continuous breathing luminous border glow (`breathPulse`) synced to the active ThemeMode:
 *   LIQUID_GLASS, PRISM_GLASS, BIOLUMINESCENT_NEON, SMOKY_OBSIDIAN.
 * - Live reaction to Custom Accent Color (`LocalAccentColor`) and Glass Transparency (`LocalGlassTransparency`).
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    borderWidth: Dp = 1.35.dp,
    onClick: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable BoxScope.() -> Unit
) {
    val themeMode = LocalThemeMode.current
    val accentColor = LocalAccentColor.current
    val glassTransparency = LocalGlassTransparency.current.coerceIn(0f, 1f)
    val opacityFactor = (1f - glassTransparency).coerceIn(0f, 1f)
    val rimFactor = (0.28f + 0.72f * opacityFactor).coerceIn(0f, 1f)
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
        label = "glass_scale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "glass_card_border_anim")
    val sweepAngleDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "glass_card_sweep_angle"
    )
    val breathPulse by infiniteTransition.animateFloat(
        initialValue = 0.76f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glass_card_breath_pulse"
    )

    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val opticalField = LocalLiquidGlassOpticalField.current
    val isTrueLiquidGlass = themeMode == ThemeMode.TRUE_LIQUID_GLASS
    val isH2O = themeMode == ThemeMode.H2O
    val isOpticalGlass = isTrueLiquidGlass || isH2O
    val cardOriginRef = remember { mutableStateOf(Offset.Zero) }
    val surfaceShader = remember(themeMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            when (themeMode) {
                ThemeMode.TRUE_LIQUID_GLASS -> createTrueLiquidGlassSurfaceShader()
                ThemeMode.H2O -> createH2OSurfaceShader()
                else -> null
            }
        } else {
            null
        }
    }

    // Localized elastic touch tracking strictly for ThemeMode.H2O (non-consuming)
    var localTouchPos by remember { mutableStateOf(Offset.Zero) }
    var localTouchDown by remember { mutableStateOf(false) }
    val localTouchEnergy by animateFloatAsState(
        targetValue = if (isH2O && localTouchDown) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 280f),
        label = "h2o_card_local_touch"
    )

    val pressProgress by animateFloatAsState(
        targetValue = if (isPressed && onClick != null) 1f else if (isH2O && localTouchDown) 0.55f else 0f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 360f),
        label = "true_liquid_card_press"
    )

    val effectiveScale = if (isH2O && (isPressed || localTouchDown) && onClick != null) {
        0.985f + (1f - scale) * 0.1f
    } else {
        scale
    }

    var boxModifier = modifier
        .then(
            if (isTrueLiquidGlass) {
                Modifier
                    .shadow(
                        elevation = 10.dp,
                        shape = shape,
                        ambientColor = Color.Transparent,
                        spotColor = Color.Black.copy(alpha = 0.24f),
                        clip = false
                    )
                    .onGloballyPositioned { coords ->
                        cardOriginRef.value = coords.positionInWindow()
                    }
            } else if (isH2O) {
                // H2O glycerin glass has ZERO outer shadow/glow — purely refractive optical edges
                Modifier.onGloballyPositioned { coords ->
                    cardOriginRef.value = coords.positionInWindow()
                }
            } else {
                Modifier
            }
        )
        .then(
            if (isH2O) {
                Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val active = event.changes.firstOrNull { it.pressed }
                            if (active != null) {
                                localTouchPos = active.position
                                localTouchDown = true
                            } else {
                                localTouchDown = false
                            }
                        }
                    }
                }
            } else {
                Modifier
            }
        )
        .graphicsLayer {
            scaleX = effectiveScale
            scaleY = effectiveScale
        }
        .clip(shape)
        .drawWithContent {
            val radiusPx = cornerRadius.toPx()
            val baseStrokePx = if (isPressed && onClick != null) (borderWidth + 0.6.dp).toPx() else borderWidth.toPx()
            val strokePx = baseStrokePx * (0.92f + 0.16f * (breathPulse - 0.76f))
            val lensHeight = (size.height * 0.28f).coerceAtMost(36.dp.toPx())

            if (isTrueLiquidGlass) {
                drawTrueLiquidGlassSurfaceBackdrop(
                    cornerRadiusPx = radiusPx,
                    opacityFactor = opacityFactor,
                    accentColor = accentColor,
                    opticalField = opticalField,
                    cardOriginInWindow = cardOriginRef.value,
                    cachedShader = surfaceShader,
                    isEmphasized = isPressed && onClick != null,
                    pressProgress = pressProgress
                )
                drawContent()
                drawTrueLiquidGlassOpticalRim(
                    cornerRadiusPx = radiusPx,
                    strokeWidthPx = strokePx,
                    opacityFactor = opacityFactor,
                    sweepAngleDeg = sweepAngleDeg,
                    breathPulse = breathPulse,
                    accentColor = accentColor,
                    opticalField = opticalField,
                    cardOriginInWindow = cardOriginRef.value,
                    pressProgress = pressProgress
                )
                return@drawWithContent
            }

            if (isH2O) {
                drawH2OSurfaceBackdrop(
                    cornerRadiusPx = radiusPx,
                    opacityFactor = opacityFactor,
                    accentColor = accentColor,
                    opticalField = opticalField,
                    cardOriginInWindow = cardOriginRef.value,
                    cachedShader = surfaceShader,
                    localTouchPos = localTouchPos,
                    localTouchEnergy = localTouchEnergy,
                    isEmphasized = isPressed && onClick != null,
                    pressProgress = pressProgress
                )
                drawContent()
                drawH2OFresnelOpticalRim(
                    cornerRadiusPx = radiusPx,
                    accentColor = accentColor,
                    opticalField = opticalField,
                    cardOriginInWindow = cardOriginRef.value,
                    localTouchPos = localTouchPos,
                    localTouchEnergy = localTouchEnergy,
                    pressProgress = pressProgress
                )
                return@drawWithContent
            }

            val rad = Math.toRadians(sweepAngleDeg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val cx = size.width / 2f
            val cy = size.height / 2f
            val reach = size.maxDimension * 0.68f
            val gradStart = Offset(cx - cosA * reach, cy - sinA * reach)
            val gradEnd = Offset(cx + cosA * reach, cy + sinA * reach)

            val backgroundBrush = when (themeMode) {
                ThemeMode.LIQUID_GLASS -> {
                    val baseAlpha = (if (isPressed) 0.94f else 0.86f) * opacityFactor
                    val midAlpha = (if (isPressed) 0.97f else 0.92f) * opacityFactor
                    val bottomAlpha = (if (isPressed) 0.99f else 0.96f) * opacityFactor
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF284264).copy(alpha = baseAlpha.coerceIn(0f, 1f)),
                            Color(0xFF112034).copy(alpha = midAlpha.coerceIn(0f, 1f)),
                            Color(0xFF070F1B).copy(alpha = bottomAlpha.coerceIn(0f, 1f))
                        )
                    )
                }
                ThemeMode.PRISM_GLASS -> {
                    val baseAlpha = (if (isPressed) 0.92f else 0.84f) * opacityFactor
                    val midAlpha = (if (isPressed) 0.96f else 0.90f) * opacityFactor
                    val bottomAlpha = (if (isPressed) 0.98f else 0.95f) * opacityFactor
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF23395B).copy(alpha = baseAlpha.coerceIn(0f, 1f)),
                            Color(0xFF19223C).copy(alpha = midAlpha.coerceIn(0f, 1f)),
                            Color(0xFF2B193D).copy(alpha = midAlpha.coerceIn(0f, 1f)),
                            Color(0xFF09111E).copy(alpha = bottomAlpha.coerceIn(0f, 1f))
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                }
                ThemeMode.BIOLUMINESCENT_NEON -> {
                    val baseAlpha = (if (isPressed) 0.94f else 0.88f) * opacityFactor
                    val midAlpha = (if (isPressed) 0.97f else 0.93f) * opacityFactor
                    val bottomAlpha = (if (isPressed) 0.99f else 0.97f) * opacityFactor
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0B2B3C).copy(alpha = baseAlpha.coerceIn(0f, 1f)),
                            Color(0xFF061726).copy(alpha = midAlpha.coerceIn(0f, 1f)),
                            Color(0xFF030B14).copy(alpha = bottomAlpha.coerceIn(0f, 1f))
                        )
                    )
                }
                ThemeMode.SMOKY_OBSIDIAN, ThemeMode.TRUE_LIQUID_GLASS, ThemeMode.H2O -> {
                    val baseAlpha = (if (isPressed) 0.96f else 0.90f) * opacityFactor
                    val midAlpha = (if (isPressed) 0.98f else 0.94f) * opacityFactor
                    val bottomAlpha = (if (isPressed) 1.0f else 0.98f) * opacityFactor
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF1E2430).copy(alpha = baseAlpha.coerceIn(0f, 1f)),
                            Color(0xFF11151E).copy(alpha = midAlpha.coerceIn(0f, 1f)),
                            Color(0xFF090C12).copy(alpha = bottomAlpha.coerceIn(0f, 1f))
                        )
                    )
                }
            }

            val effectiveRim = (rimFactor * breathPulse).coerceIn(0f, 1f)
            val rimStrokeColors = when (themeMode) {
                ThemeMode.LIQUID_GLASS -> listOf(
                    Color.White.copy(alpha = (0.92f * effectiveRim).coerceIn(0f, 1f)),
                    accentColor.copy(alpha = (0.85f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFF00F5D4).copy(alpha = (0.65f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFFE040FB).copy(alpha = (0.48f * effectiveRim).coerceIn(0f, 1f)),
                    accentColor.copy(alpha = (0.78f * effectiveRim).coerceIn(0f, 1f))
                )
                ThemeMode.PRISM_GLASS -> listOf(
                    Color.White.copy(alpha = (0.95f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFF00F5D4).copy(alpha = (0.88f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFFFF007F).copy(alpha = (0.82f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFFFFBE0B).copy(alpha = (0.76f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFF4361EE).copy(alpha = (0.86f * effectiveRim).coerceIn(0f, 1f)),
                    accentColor.copy(alpha = (0.90f * effectiveRim).coerceIn(0f, 1f))
                )
                ThemeMode.BIOLUMINESCENT_NEON -> listOf(
                    Color(0xFF00FFA3).copy(alpha = (0.96f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFF00E5FF).copy(alpha = (0.88f * effectiveRim).coerceIn(0f, 1f)),
                    accentColor.copy(alpha = (0.76f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFF7B2CBF).copy(alpha = (0.58f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFF00FFA3).copy(alpha = (0.90f * effectiveRim).coerceIn(0f, 1f))
                )
                ThemeMode.SMOKY_OBSIDIAN, ThemeMode.TRUE_LIQUID_GLASS, ThemeMode.H2O -> listOf(
                    Color.White.copy(alpha = (0.86f * effectiveRim).coerceIn(0f, 1f)),
                    accentColor.copy(alpha = (0.68f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFF94A3B8).copy(alpha = (0.38f * effectiveRim).coerceIn(0f, 1f)),
                    Color(0xFF334155).copy(alpha = (0.24f * effectiveRim).coerceIn(0f, 1f)),
                    Color.White.copy(alpha = (0.72f * effectiveRim).coerceIn(0f, 1f))
                )
            }

            val rimBrush = Brush.linearGradient(
                colors = rimStrokeColors,
                start = gradStart,
                end = gradEnd
            )

            val glowStrokeWidth = strokePx * 2.6f
            val glowAlphaBoost = ((breathPulse - 0.72f) * 0.42f * rimFactor).coerceIn(0.05f, 0.34f)
            val breathingHaloBrush = Brush.linearGradient(
                colors = rimStrokeColors.map { it.copy(alpha = (it.alpha * glowAlphaBoost).coerceIn(0f, 1f)) },
                start = gradStart,
                end = gradEnd
            )

            val lensBrush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = (0.22f * opacityFactor * (0.88f + 0.12f * breathPulse)).coerceIn(0f, 1f)),
                    Color.White.copy(alpha = (0.05f * opacityFactor).coerceIn(0f, 1f)),
                    Color.Transparent
                ),
                startY = 0f,
                endY = lensHeight.coerceAtLeast(1f)
            )

            drawRect(brush = backgroundBrush)
            drawContent()

            if (opacityFactor > 0.01f && lensHeight > 1f) {
                drawRoundRect(
                    brush = lensBrush,
                    topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                    size = Size((size.width - 2.dp.toPx()).coerceAtLeast(0f), lensHeight),
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )
            }

            // Soft breathing outer/inner border halo
            drawRoundRect(
                brush = breathingHaloBrush,
                topLeft = Offset(glowStrokeWidth / 2f, glowStrokeWidth / 2f),
                size = Size(
                    (size.width - glowStrokeWidth).coerceAtLeast(0f),
                    (size.height - glowStrokeWidth).coerceAtLeast(0f)
                ),
                cornerRadius = CornerRadius(radiusPx, radiusPx),
                style = Stroke(width = glowStrokeWidth)
            )

            // Crisp sweeping specular border rim
            drawRoundRect(
                brush = rimBrush,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(
                    (size.width - strokePx).coerceAtLeast(0f),
                    (size.height - strokePx).coerceAtLeast(0f)
                ),
                cornerRadius = CornerRadius(radiusPx, radiusPx),
                style = Stroke(width = strokePx)
            )
        }

    if (onClick != null) {
        boxModifier = boxModifier.clickable(
            interactionSource = interactionSource,
            indication = null
        ) { onClick() }
    }

    Box(
        modifier = boxModifier,
        content = content
    )
}

/**
 * Animated Squircle Action / Filter / Tab Button with:
 * - Moving color-sweeping border light and breathing luminous glow synced to the active theme
 *   (Liquid Glass, Prism Glass, Bioluminescent Neon, Smoky Frosted Obsidian) and custom accent color.
 */
@Composable
fun GlassPillButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isActive: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val themeMode = LocalThemeMode.current
    val accentColor = LocalAccentColor.current
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = com.example.ui.theme.LocalHapticsEnabled.current
    val glassTransparency = LocalGlassTransparency.current.coerceIn(0f, 1f)
    val opacityFactor = (1f - glassTransparency).coerceIn(0f, 1f)
    val rimFactor = (0.28f + 0.72f * opacityFactor).coerceIn(0f, 1f)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val isTrueLiquidGlass = themeMode == ThemeMode.TRUE_LIQUID_GLASS
    val isH2O = themeMode == ThemeMode.H2O
    val isOpticalPill = isTrueLiquidGlass || isH2O

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) {
            when {
                isH2O -> 0.965f
                isTrueLiquidGlass -> 1.035f
                else -> 0.96f
            }
        } else {
            1f
        },
        animationSpec = when {
            isH2O -> spring(dampingRatio = 0.68f, stiffness = 360f)
            isTrueLiquidGlass -> spring(dampingRatio = 0.56f, stiffness = Spring.StiffnessMediumLow)
            else -> spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)
        },
        label = "pill_press"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "pill_border_anim")
    val sweepAngleDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 3800 else 5600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pill_sweep_angle"
    )
    val breathPulse by infiniteTransition.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.20f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 1800 else 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pill_breath_pulse"
    )

    val cornerDp = if (compact) 13.dp else 15.dp
    val shape = remember(cornerDp, isOpticalPill) {
        if (isOpticalPill) RoundedCornerShape(percent = 50) else RoundedCornerShape(cornerDp)
    }
    val minHeightDp = if (compact) 40.dp else 46.dp

    val primaryRim = when (themeMode) {
        ThemeMode.PRISM_GLASS -> accentColor
        ThemeMode.BIOLUMINESCENT_NEON -> Color(0xFF00FFA3)
        else -> accentColor
    }

    val secondaryRim = when (themeMode) {
        ThemeMode.PRISM_GLASS -> Color(0xFFFF007F)
        ThemeMode.BIOLUMINESCENT_NEON -> Color(0xFF00E5FF)
        ThemeMode.SMOKY_OBSIDIAN -> Color(0xFFCBD5E1)
        else -> Color(0xFF00F5D4)
    }

    val tertiaryRim = when (themeMode) {
        ThemeMode.PRISM_GLASS -> Color(0xFF4361EE)
        ThemeMode.BIOLUMINESCENT_NEON -> accentColor
        ThemeMode.SMOKY_OBSIDIAN -> accentColor
        else -> IcyBlue
    }

    val opticalField = LocalLiquidGlassOpticalField.current
    val pillOriginRef = remember { mutableStateOf(Offset.Zero) }
    val pillShader = remember(themeMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            when (themeMode) {
                ThemeMode.TRUE_LIQUID_GLASS -> createTrueLiquidGlassSurfaceShader()
                ThemeMode.H2O -> createH2OSurfaceShader()
                else -> null
            }
        } else {
            null
        }
    }

    var pillLocalTouch by remember { mutableStateOf(Offset.Zero) }
    var pillLocalDown by remember { mutableStateOf(false) }
    val pillLocalTouchEnergy by animateFloatAsState(
        targetValue = if (isH2O && (pillLocalDown || isPressed)) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 320f),
        label = "h2o_pill_touch"
    )

    val pillPressProgress by animateFloatAsState(
        targetValue = if (isPressed) 1f else if (isActive) 0.45f else 0f,
        animationSpec = spring(dampingRatio = 0.66f, stiffness = 340f),
        label = "true_liquid_pill_press"
    )

    Box(
        modifier = modifier
            .heightIn(min = minHeightDp)
            .then(
                if (isTrueLiquidGlass) {
                    Modifier
                        .shadow(
                            elevation = if (isActive || isPressed) 10.dp else 6.dp,
                            shape = shape,
                            ambientColor = Color.Transparent,
                            spotColor = Color.Black.copy(alpha = 0.24f),
                            clip = false
                        )
                        .onGloballyPositioned { coords ->
                            pillOriginRef.value = coords.positionInWindow()
                        }
                } else if (isH2O) {
                    // H2O glycerin glass has ZERO outer shadow/glow
                    Modifier.onGloballyPositioned { coords ->
                        pillOriginRef.value = coords.positionInWindow()
                    }
                } else {
                    Modifier
                }
            )
            .then(
                if (isH2O) {
                    Modifier.pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val active = event.changes.firstOrNull { it.pressed }
                                if (active != null) {
                                    pillLocalTouch = active.position
                                    pillLocalDown = true
                                } else {
                                    pillLocalDown = false
                                }
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .drawWithContent {
                val rPx = if (isOpticalPill) size.height * 0.5f else cornerDp.toPx()
                val baseStrokeW = if (isActive || isPressed) 1.65.dp.toPx() else 1.25.dp.toPx()
                val strokeW = baseStrokeW * (0.92f + 0.14f * (breathPulse - 0.78f))

                if (isTrueLiquidGlass) {
                    drawTrueLiquidGlassSurfaceBackdrop(
                        cornerRadiusPx = rPx,
                        opacityFactor = opacityFactor,
                        accentColor = accentColor,
                        opticalField = opticalField,
                        cardOriginInWindow = pillOriginRef.value,
                        cachedShader = pillShader,
                        isEmphasized = isActive || isPressed,
                        pressProgress = pillPressProgress
                    )
                    drawContent()
                    drawTrueLiquidGlassOpticalRim(
                        cornerRadiusPx = rPx,
                        strokeWidthPx = strokeW,
                        opacityFactor = opacityFactor,
                        sweepAngleDeg = sweepAngleDeg,
                        breathPulse = breathPulse,
                        accentColor = accentColor,
                        opticalField = opticalField,
                        cardOriginInWindow = pillOriginRef.value,
                        pressProgress = pillPressProgress
                    )
                    return@drawWithContent
                }

                if (isH2O) {
                    drawH2OSurfaceBackdrop(
                        cornerRadiusPx = rPx,
                        opacityFactor = opacityFactor,
                        accentColor = accentColor,
                        opticalField = opticalField,
                        cardOriginInWindow = pillOriginRef.value,
                        cachedShader = pillShader,
                        localTouchPos = pillLocalTouch,
                        localTouchEnergy = pillLocalTouchEnergy,
                        isEmphasized = isActive || isPressed,
                        pressProgress = pillPressProgress
                    )
                    drawContent()
                    drawH2OFresnelOpticalRim(
                        cornerRadiusPx = rPx,
                        accentColor = accentColor,
                        opticalField = opticalField,
                        cardOriginInWindow = pillOriginRef.value,
                        localTouchPos = pillLocalTouch,
                        localTouchEnergy = pillLocalTouchEnergy,
                        pressProgress = pillPressProgress
                    )
                    return@drawWithContent
                }

                val effectiveAlpha = ((if (isActive || isPressed) 0.95f else 0.72f) * rimFactor * breathPulse).coerceIn(0f, 1f)

                val rad = Math.toRadians(sweepAngleDeg.toDouble())
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                val cx = size.width / 2f
                val cy = size.height / 2f
                val reach = size.maxDimension * 0.75f
                val gradStart = Offset(cx - cosA * reach, cy - sinA * reach)
                val gradEnd = Offset(cx + cosA * reach, cy + sinA * reach)

                val bgBrush = if (isActive || isPressed) {
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF2D5F88).copy(alpha = (0.94f * opacityFactor).coerceIn(0f, 1f)),
                            Color(0xFF132D48).copy(alpha = (0.98f * opacityFactor).coerceIn(0f, 1f))
                        )
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF223850).copy(alpha = (0.86f * opacityFactor).coerceIn(0f, 1f)),
                            Color(0xFF0E1A29).copy(alpha = (0.94f * opacityFactor).coerceIn(0f, 1f))
                        )
                    )
                }

                val borderColors = listOf(
                    Color.White.copy(alpha = effectiveAlpha),
                    primaryRim.copy(alpha = effectiveAlpha),
                    secondaryRim.copy(alpha = (effectiveAlpha * 0.85f).coerceIn(0f, 1f)),
                    tertiaryRim.copy(alpha = (effectiveAlpha * 0.75f).coerceIn(0f, 1f)),
                    Color.White.copy(alpha = (effectiveAlpha * 0.90f).coerceIn(0f, 1f))
                )

                val borderBrush = Brush.linearGradient(
                    colors = borderColors,
                    start = gradStart,
                    end = gradEnd
                )

                val haloW = strokeW * 2.3f
                val haloAlpha = if (isActive || isPressed) 0.34f else 0.18f
                val haloBrush = Brush.linearGradient(
                    colors = borderColors.map { it.copy(alpha = (it.alpha * haloAlpha).coerceIn(0f, 1f)) },
                    start = gradStart,
                    end = gradEnd
                )

                drawRect(brush = bgBrush)
                drawContent()

                // Breathing border halo
                drawRoundRect(
                    brush = haloBrush,
                    topLeft = Offset(haloW / 2f, haloW / 2f),
                    size = Size((size.width - haloW).coerceAtLeast(0f), (size.height - haloW).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(rPx, rPx),
                    style = Stroke(width = haloW)
                )

                // Moving border sweep
                drawRoundRect(
                    brush = borderBrush,
                    topLeft = Offset(strokeW / 2f, strokeW / 2f),
                    size = Size((size.width - strokeW).coerceAtLeast(0f), (size.height - strokeW).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(rPx, rPx),
                    style = Stroke(width = strokeW)
                )
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                if (hapticsEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            }
            .padding(
                horizontal = if (compact) 11.dp else 14.dp,
                vertical = if (compact) 7.dp else 9.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                val baseIconTint = if (isActive || isPressed) accentColor else FrostWhite
                androidx.compose.material3.Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = baseIconTint,
                    modifier = Modifier.requiredSize(if (compact) 16.dp else 18.dp)
                )
                if (text.isNotBlank()) {
                    Spacer(modifier = Modifier.width(if (compact) 5.dp else 7.dp))
                }
            }
            if (text.isNotBlank()) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = if (compact) 11.5.sp else 12.5.sp,
                        lineHeight = if (compact) 13.5.sp else 15.sp
                    ),
                    color = if (isActive || isPressed) FrostWhite else FrostWhite.copy(alpha = 0.95f),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    softWrap = true,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Animated Squircle Glass Icon Button with rotating border sweep and breathing glow.
 */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    tint: Color? = null,
    onClick: () -> Unit
) {
    val themeMode = LocalThemeMode.current
    val accentColor = LocalAccentColor.current
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = com.example.ui.theme.LocalHapticsEnabled.current
    val glassTransparency = LocalGlassTransparency.current.coerceIn(0f, 1f)
    val opacityFactor = (1f - glassTransparency).coerceIn(0f, 1f)
    val rimFactor = (0.28f + 0.72f * opacityFactor).coerceIn(0f, 1f)
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val isTrueLiquidGlass = themeMode == ThemeMode.TRUE_LIQUID_GLASS
    val isH2O = themeMode == ThemeMode.H2O
    val isOpticalIcon = isTrueLiquidGlass || isH2O

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) {
            when {
                isH2O -> 0.945f
                isTrueLiquidGlass -> 1.07f
                else -> 0.93f
            }
        } else {
            1f
        },
        animationSpec = when {
            isH2O -> spring(dampingRatio = 0.66f, stiffness = 380f)
            isTrueLiquidGlass -> spring(dampingRatio = 0.54f, stiffness = Spring.StiffnessMediumLow)
            else -> spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)
        },
        label = "icon_scale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "icon_btn_border_anim")
    val sweepAngleDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "icon_btn_sweep_angle"
    )
    val breathPulse by infiniteTransition.animateFloat(
        initialValue = 0.80f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "icon_btn_breath_pulse"
    )

    val activeTint = tint ?: accentColor
    val secondaryColor = when (themeMode) {
        ThemeMode.PRISM_GLASS -> Color(0xFFFF007F)
        ThemeMode.BIOLUMINESCENT_NEON -> Color(0xFF00FFA3)
        ThemeMode.SMOKY_OBSIDIAN -> Color(0xFFCBD5E1)
        else -> Color(0xFF00F5D4)
    }
    val baseIconTint = tint ?: if (isPressed) accentColor else FrostWhite
    val squircleCorner = 15.dp
    val buttonShape = remember(isOpticalIcon) {
        if (isOpticalIcon) CircleShape else RoundedCornerShape(squircleCorner)
    }

    val opticalField = LocalLiquidGlassOpticalField.current
    val iconOriginRef = remember { mutableStateOf(Offset.Zero) }
    val iconShader = remember(themeMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            when (themeMode) {
                ThemeMode.TRUE_LIQUID_GLASS -> createTrueLiquidGlassSurfaceShader()
                ThemeMode.H2O -> createH2OSurfaceShader()
                else -> null
            }
        } else {
            null
        }
    }

    var iconLocalTouch by remember { mutableStateOf(Offset.Zero) }
    var iconLocalDown by remember { mutableStateOf(false) }
    val iconLocalTouchEnergy by animateFloatAsState(
        targetValue = if (isH2O && (iconLocalDown || isPressed)) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 340f),
        label = "h2o_icon_touch"
    )

    val iconPressProgress by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.66f, stiffness = 360f),
        label = "true_liquid_icon_press"
    )

    Box(
        modifier = modifier
            .size(size)
            .then(
                if (isTrueLiquidGlass) {
                    Modifier
                        .shadow(
                            elevation = if (isPressed) 10.dp else 6.dp,
                            shape = buttonShape,
                            ambientColor = Color.Transparent,
                            spotColor = Color.Black.copy(alpha = 0.24f),
                            clip = false
                        )
                        .onGloballyPositioned { coords ->
                            iconOriginRef.value = coords.positionInWindow()
                        }
                } else if (isH2O) {
                    // H2O glycerin glass has ZERO outer shadow/glow
                    Modifier.onGloballyPositioned { coords ->
                        iconOriginRef.value = coords.positionInWindow()
                    }
                } else {
                    Modifier
                }
            )
            .then(
                if (isH2O) {
                    Modifier.pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val active = event.changes.firstOrNull { it.pressed }
                                if (active != null) {
                                    iconLocalTouch = active.position
                                    iconLocalDown = true
                                } else {
                                    iconLocalDown = false
                                }
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(buttonShape)
            .drawWithContent {
                val strokeW = (if (isPressed) 1.75.dp.toPx() else 1.35.dp.toPx()) * (0.92f + 0.14f * (breathPulse - 0.80f))
                val rPx = if (isOpticalIcon) minOf(this.size.width, this.size.height) * 0.5f else squircleCorner.toPx()

                if (isTrueLiquidGlass) {
                    drawTrueLiquidGlassSurfaceBackdrop(
                        cornerRadiusPx = rPx,
                        opacityFactor = opacityFactor,
                        accentColor = activeTint,
                        opticalField = opticalField,
                        cardOriginInWindow = iconOriginRef.value,
                        cachedShader = iconShader,
                        isEmphasized = isPressed,
                        pressProgress = iconPressProgress
                    )
                    drawContent()
                    drawTrueLiquidGlassOpticalRim(
                        cornerRadiusPx = rPx,
                        strokeWidthPx = strokeW,
                        opacityFactor = opacityFactor,
                        sweepAngleDeg = sweepAngleDeg,
                        breathPulse = breathPulse,
                        accentColor = activeTint,
                        opticalField = opticalField,
                        cardOriginInWindow = iconOriginRef.value,
                        pressProgress = iconPressProgress
                    )
                    return@drawWithContent
                }

                if (isH2O) {
                    drawH2OSurfaceBackdrop(
                        cornerRadiusPx = rPx,
                        opacityFactor = opacityFactor,
                        accentColor = activeTint,
                        opticalField = opticalField,
                        cardOriginInWindow = iconOriginRef.value,
                        cachedShader = iconShader,
                        localTouchPos = iconLocalTouch,
                        localTouchEnergy = iconLocalTouchEnergy,
                        isEmphasized = isPressed,
                        pressProgress = iconPressProgress
                    )
                    drawContent()
                    drawH2OFresnelOpticalRim(
                        cornerRadiusPx = rPx,
                        accentColor = activeTint,
                        opticalField = opticalField,
                        cardOriginInWindow = iconOriginRef.value,
                        localTouchPos = iconLocalTouch,
                        localTouchEnergy = iconLocalTouchEnergy,
                        pressProgress = iconPressProgress
                    )
                    return@drawWithContent
                }

                val effectiveRimAlpha = ((if (isPressed) 0.95f else 0.76f) * rimFactor * breathPulse).coerceIn(0f, 1f)

                val rad = Math.toRadians(sweepAngleDeg.toDouble())
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                val cx = this.size.width / 2f
                val cy = this.size.height / 2f
                val reach = this.size.maxDimension * 0.75f
                val gradStart = Offset(cx - cosA * reach, cy - sinA * reach)
                val gradEnd = Offset(cx + cosA * reach, cy + sinA * reach)

                val bgBrush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF2B4769).copy(alpha = ((if (isPressed) 0.95f else 0.86f) * opacityFactor).coerceIn(0f, 1f)),
                        Color(0xFF0F1E2E).copy(alpha = ((if (isPressed) 0.98f else 0.94f) * opacityFactor).coerceIn(0f, 1f))
                    )
                )

                val borderColors = listOf(
                    Color.White.copy(alpha = effectiveRimAlpha),
                    activeTint.copy(alpha = effectiveRimAlpha),
                    secondaryColor.copy(alpha = (effectiveRimAlpha * 0.78f).coerceIn(0f, 1f)),
                    IcyBlue.copy(alpha = (effectiveRimAlpha * 0.60f).coerceIn(0f, 1f)),
                    Color.White.copy(alpha = (effectiveRimAlpha * 0.85f).coerceIn(0f, 1f))
                )

                val borderBrush = Brush.linearGradient(
                    colors = borderColors,
                    start = gradStart,
                    end = gradEnd
                )

                val haloW = strokeW * 2.2f
                val haloBrush = Brush.linearGradient(
                    colors = borderColors.map { it.copy(alpha = (it.alpha * 0.25f).coerceIn(0f, 1f)) },
                    start = gradStart,
                    end = gradEnd
                )

                drawRect(brush = bgBrush)
                drawContent()
                drawRoundRect(
                    brush = haloBrush,
                    topLeft = Offset(haloW / 2f, haloW / 2f),
                    size = Size((this.size.width - haloW).coerceAtLeast(0f), (this.size.height - haloW).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(rPx, rPx),
                    style = Stroke(width = haloW)
                )
                drawRoundRect(
                    brush = borderBrush,
                    topLeft = Offset(strokeW / 2f, strokeW / 2f),
                    size = Size((this.size.width - strokeW).coerceAtLeast(0f), (this.size.height - strokeW).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(rPx, rPx),
                    style = Stroke(width = strokeW)
                )
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                if (hapticsEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.material3.Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = baseIconTint,
            modifier = Modifier.requiredSize(22.dp)
        )
    }
}
