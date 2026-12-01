package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.LocalGlassTransparency
import com.example.ui.theme.LocalThemeMode
import com.example.ui.theme.SteelBlue
import com.example.ui.theme.ThemeMode
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

sealed class Screen(val route: String, val description: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    object Home : Screen("home", "Home", Icons.Default.Home)
    object Search : Screen("search", "Search", Icons.Default.Search)
    object Library : Screen("library", "Library", Icons.Default.Bookmark)
    object Diary : Screen("diary", "Movie Diary", Icons.AutoMirrored.Filled.MenuBook)
    object Profile : Screen("profile", "Settings", Icons.Default.Person)
}

/**
 * Floating Liquid Glass capsule dock with:
 * - Animated sweeping border lights and breathing glow synced to LocalThemeMode and accentColor.
 * - Dynamic transparency controlled by LocalGlassTransparency (0% to 100% transparent).
 * - Fluid Search Button Dock Morphing when switching between Home and other tabs.
 */
@Composable
fun CineverseBottomNavBar(
    currentRoute: String,
    accentColor: Color = ElectricCyan,
    onNavigate: (String) -> Unit
) {
    val themeMode = LocalThemeMode.current
    val glassTransparency = LocalGlassTransparency.current.coerceIn(0f, 1f)
    val opacityFactor = (1f - glassTransparency).coerceIn(0f, 1f)
    val rimFactor = (0.28f + 0.72f * opacityFactor).coerceIn(0f, 1f)

    val infiniteTransition = rememberInfiniteTransition(label = "dock_border_anim")
    val sweepAngleDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dock_sweep_angle"
    )
    val breathPulse by infiniteTransition.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.20f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dock_breath_pulse"
    )

    val items = remember {
        listOf(
            Screen.Home,
            Screen.Search,
            Screen.Library,
            Screen.Diary,
            Screen.Profile
        )
    }

    val isOnHome = currentRoute == Screen.Home.route

    val searchSlotWidth by animateDpAsState(
        targetValue = if (isOnHome) 0.dp else 52.dp,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = 260f
        ),
        label = "search_dock_slot_width"
    )

    val searchVerticalOffsetDp by animateDpAsState(
        targetValue = if (isOnHome) (-165).dp else 0.dp,
        animationSpec = spring(
            dampingRatio = 0.70f,
            stiffness = 240f
        ),
        label = "search_dock_vertical_glide"
    )

    val searchDockScale by animateFloatAsState(
        targetValue = if (isOnHome) 0.35f else 1f,
        animationSpec = spring(
            dampingRatio = 0.68f,
            stiffness = 280f
        ),
        label = "search_dock_scale"
    )

    val searchDockAlpha by animateFloatAsState(
        targetValue = if (isOnHome) 0f else 1f,
        animationSpec = tween(durationMillis = if (isOnHome) 180 else 320, easing = FastOutSlowInEasing),
        label = "search_dock_alpha"
    )

    val secondaryColor = when (themeMode) {
        ThemeMode.PRISM_GLASS -> Color(0xFFFF007F)
        ThemeMode.BIOLUMINESCENT_NEON -> Color(0xFF00FFA3)
        ThemeMode.SMOKY_OBSIDIAN -> Color(0xFFCBD5E1)
        else -> Color(0xFF00F5D4)
    }

    val tertiaryColor = when (themeMode) {
        ThemeMode.PRISM_GLASS -> Color(0xFF4361EE)
        ThemeMode.BIOLUMINESCENT_NEON -> Color(0xFF7B2CBF)
        ThemeMode.SMOKY_OBSIDIAN -> accentColor
        else -> Color(0xFFE040FB)
    }

    val opticalField = LocalLiquidGlassOpticalField.current
    val isTrueLiquidGlass = themeMode == ThemeMode.TRUE_LIQUID_GLASS
    val isH2O = themeMode == ThemeMode.H2O
    val isOpticalFluidDock = isTrueLiquidGlass || isH2O
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = com.example.ui.theme.LocalHapticsEnabled.current
    val latestRoute by rememberUpdatedState(currentRoute)
    val latestOnNavigate by rememberUpdatedState(onNavigate)
    val latestHapticsEnabled by rememberUpdatedState(hapticsEnabled)

    val dockOriginRef = remember { mutableStateOf(Offset.Zero) }
    val dockSizeRef = remember { mutableStateOf(Size.Zero) }
    val dockShader = remember(themeMode) {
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

    DisposableEffect(isOpticalFluidDock) {
        opticalField.navActive = isOpticalFluidDock
        onDispose {
            opticalField.navActive = false
        }
    }

    // Sliding & continuously draggable optical droplet tracker (strictly for 5th & 6th optical themes)
    val tabCentersPx = remember { mutableStateMapOf<String, Float>() }
    val dockInnerWidthPx = remember { mutableFloatStateOf(0f) }
    val dockInnerOriginRef = remember { mutableStateOf(Offset.Zero) }
    var isDraggingBar by remember { mutableStateOf(false) }
    var dragFingerX by remember { mutableFloatStateOf(0f) }
    var dragVelocityStretch by remember { mutableFloatStateOf(0f) }

    val targetBubbleCenterX = if (isDraggingBar && dockInnerWidthPx.floatValue > 0f) {
        dragFingerX.coerceIn(32f, (dockInnerWidthPx.floatValue - 32f).coerceAtLeast(32f))
    } else {
        tabCentersPx[currentRoute] ?: (dockInnerWidthPx.floatValue * 0.5f)
    }

    val animatedBubbleCenterX by animateFloatAsState(
        targetValue = targetBubbleCenterX,
        animationSpec = if (isDraggingBar) {
            spring(dampingRatio = 0.78f, stiffness = 520f)
        } else if (isH2O) {
            // Tuned Apple-style spring-damper: fluid glide, restrained settle, zero cartoon bounce
            spring(dampingRatio = 0.74f, stiffness = 280f)
        } else {
            spring(dampingRatio = 0.60f, stiffness = 230f)
        },
        label = "liquid_nav_bubble_x"
    )
    // Trailing metaball anchor for smooth WWDC25 H2O liquid droplet fusion neck while gliding
    val trailingBubbleCenterX by animateFloatAsState(
        targetValue = targetBubbleCenterX,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 145f),
        label = "h2o_nav_bubble_trail_x"
    )
    val bubbleStretchImpulse = if (isOpticalFluidDock) {
        val springStretch = (abs(animatedBubbleCenterX - targetBubbleCenterX) / if (isH2O) 128f else 105f)
            .coerceIn(0f, if (isH2O) 0.28f else 0.38f)
        maxOf(springStretch, if (isDraggingBar) dragVelocityStretch else 0f)
            .coerceIn(0f, if (isH2O) 0.30f else 0.42f)
    } else {
        0f
    }

    val dockShape = remember(isOpticalFluidDock) {
        if (isOpticalFluidDock) RoundedCornerShape(percent = 50) else RoundedCornerShape(24.dp)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 14.dp)
            .testTag("bottom_nav_dock"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isOpticalFluidDock) 64.dp else 60.dp)
                .then(
                    if (isOpticalFluidDock) {
                        Modifier
                            .then(
                                if (isTrueLiquidGlass) {
                                    Modifier.shadow(
                                        elevation = 10.dp,
                                        shape = dockShape,
                                        ambientColor = Color.Transparent,
                                        spotColor = Color.Black.copy(alpha = 0.28f),
                                        clip = false
                                    )
                                } else {
                                    // H2O glycerin dock: zero outer shadow/glow — purely refractive optics
                                    Modifier
                                }
                            )
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInWindow()
                                val sz = Size(coords.size.width.toFloat(), coords.size.height.toFloat())
                                dockOriginRef.value = pos
                                dockSizeRef.value = sz
                                opticalField.navActive = true
                                opticalField.navLeft = pos.x
                                opticalField.navTop = pos.y
                                opticalField.navRight = pos.x + sz.width
                                opticalField.navBottom = pos.y + sz.height
                            }
                            // Continuous liquid drag-along physics across the glycerin capsule bar
                            .pointerInput(Unit) {
                                val dragSlopPx = 10.dp.toPx()
                                awaitPointerEventScope {
                                    var downX = 0f
                                    var prevX = 0f
                                    var dragging = false
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull() ?: continue
                                        if (change.pressed) {
                                            val x = change.position.x
                                            if (!dragging && downX == 0f) {
                                                downX = x
                                                prevX = x
                                            }
                                            val dxFromDown = abs(x - downX)
                                            if (!dragging && dxFromDown > dragSlopPx) {
                                                dragging = true
                                                isDraggingBar = true
                                            }
                                            if (dragging) {
                                                change.consume()
                                                val innerPadPx = 8.dp.toPx()
                                                val localInnerX = x - innerPadPx
                                                val stepVel = abs(x - prevX)
                                                prevX = x
                                                dragFingerX = localInnerX
                                                dragVelocityStretch = (stepVel / 28f).coerceIn(0.06f, 0.38f)

                                                // Live snap/switch tab smoothly as glycerin droplet glides over icons
                                                val nearestEntry = tabCentersPx.entries
                                                    .filter { entry ->
                                                        entry.key != Screen.Search.route || latestRoute != Screen.Home.route
                                                    }
                                                    .minByOrNull { abs(it.value - localInnerX) }
                                                if (nearestEntry != null && nearestEntry.key != latestRoute) {
                                                    if (latestHapticsEnabled) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                    latestOnNavigate(nearestEntry.key)
                                                }
                                            }
                                        } else {
                                            downX = 0f
                                            prevX = 0f
                                            dragging = false
                                            isDraggingBar = false
                                            dragVelocityStretch = 0f
                                        }
                                    }
                                }
                            }
                    } else {
                        Modifier
                    }
                )
                .clip(dockShape)
                .drawWithContent {
                    val strokeW = 1.35.dp.toPx() * (0.92f + 0.14f * (breathPulse - 0.78f))
                    val rPx = if (isOpticalFluidDock) size.height * 0.5f else 24.dp.toPx()

                    if (isOpticalFluidDock) {
                        // Sync live sliding/dragged optical droplet window coordinates to the GPU RenderEffect
                        opticalField.navActive = true
                        opticalField.navBubbleCenterX = dockInnerOriginRef.value.x + animatedBubbleCenterX
                        opticalField.navPrevBubbleCenterX = dockInnerOriginRef.value.x + trailingBubbleCenterX
                        opticalField.navBubbleCenterY = dockOriginRef.value.y + size.height * 0.5f
                        opticalField.navBubbleHalfW = 31.dp.toPx()
                        opticalField.navBubbleHalfH = 24.dp.toPx()
                        opticalField.navBubbleStretch = bubbleStretchImpulse

                        if (isH2O) {
                            val localDragPos = Offset(
                                x = (animatedBubbleCenterX + 8.dp.toPx()).coerceIn(0f, size.width),
                                y = size.height * 0.5f
                            )
                            drawH2OSurfaceBackdrop(
                                cornerRadiusPx = rPx,
                                opacityFactor = opacityFactor,
                                accentColor = accentColor,
                                opticalField = opticalField,
                                cardOriginInWindow = dockOriginRef.value,
                                cachedShader = dockShader,
                                localTouchPos = localDragPos,
                                localTouchEnergy = if (isDraggingBar) 0.9f else 0.25f,
                                isEmphasized = isDraggingBar,
                                pressProgress = if (isDraggingBar) 0.65f else 0f,
                                isNavBarOverlay = true
                            )
                            drawContent()
                            drawH2OFresnelOpticalRim(
                                cornerRadiusPx = rPx,
                                accentColor = accentColor,
                                opticalField = opticalField,
                                cardOriginInWindow = dockOriginRef.value,
                                localTouchPos = localDragPos,
                                localTouchEnergy = if (isDraggingBar) 0.9f else 0.25f,
                                pressProgress = if (isDraggingBar) 0.65f else 0f
                            )
                        } else {
                            drawTrueLiquidGlassSurfaceBackdrop(
                                cornerRadiusPx = rPx,
                                opacityFactor = opacityFactor,
                                accentColor = accentColor,
                                opticalField = opticalField,
                                cardOriginInWindow = dockOriginRef.value,
                                cachedShader = dockShader,
                                isEmphasized = isDraggingBar,
                                pressProgress = if (isDraggingBar) 0.75f else 0f,
                                isNavBarOverlay = true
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
                                cardOriginInWindow = dockOriginRef.value,
                                pressProgress = if (isDraggingBar) 0.75f else 0f
                            )
                        }
                        return@drawWithContent
                    }

                    val effectiveRim = (0.82f * rimFactor * breathPulse).coerceIn(0f, 1f)

                    val rad = Math.toRadians(sweepAngleDeg.toDouble())
                    val cosA = cos(rad).toFloat()
                    val sinA = sin(rad).toFloat()
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val reach = size.maxDimension * 0.72f
                    val gradStart = Offset(cx - cosA * reach, cy - sinA * reach)
                    val gradEnd = Offset(cx + cosA * reach, cy + sinA * reach)

                    val bgBrush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF284566).copy(alpha = (0.86f * opacityFactor).coerceIn(0f, 1f)),
                            Color(0xFF16283E).copy(alpha = (0.92f * opacityFactor).coerceIn(0f, 1f)),
                            Color(0xFF0A1422).copy(alpha = (0.96f * opacityFactor).coerceIn(0f, 1f))
                        )
                    )

                    val sheenBrush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = (0.22f * opacityFactor * (0.88f + 0.12f * breathPulse)).coerceIn(0f, 1f)),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = size.height * 0.42f
                    )

                    val rimColors = listOf(
                        Color.White.copy(alpha = (effectiveRim * 0.94f).coerceIn(0f, 1f)),
                        accentColor.copy(alpha = (effectiveRim * 0.88f).coerceIn(0f, 1f)),
                        secondaryColor.copy(alpha = (effectiveRim * 0.76f).coerceIn(0f, 1f)),
                        tertiaryColor.copy(alpha = (effectiveRim * 0.64f).coerceIn(0f, 1f)),
                        Color.White.copy(alpha = (effectiveRim * 0.85f).coerceIn(0f, 1f))
                    )

                    val rimBrush = Brush.linearGradient(
                        colors = rimColors,
                        start = gradStart,
                        end = gradEnd
                    )

                    val haloW = strokeW * 2.5f
                    val haloBrush = Brush.linearGradient(
                        colors = rimColors.map { it.copy(alpha = (it.alpha * 0.28f).coerceIn(0f, 1f)) },
                        start = gradStart,
                        end = gradEnd
                    )

                    drawRect(brush = bgBrush)
                    if (opacityFactor > 0.01f) {
                        drawRect(brush = sheenBrush)
                    }
                    drawContent()
                    drawRoundRect(
                        brush = haloBrush,
                        topLeft = Offset(haloW / 2f, haloW / 2f),
                        size = Size((size.width - haloW).coerceAtLeast(0f), (size.height - haloW).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(rPx, rPx),
                        style = Stroke(width = haloW)
                    )
                    drawRoundRect(
                        brush = rimBrush,
                        topLeft = Offset(strokeW / 2f, strokeW / 2f),
                        size = Size((size.width - strokeW).coerceAtLeast(0f), (size.height - strokeW).coerceAtLeast(0f)),
                        cornerRadius = CornerRadius(rPx, rPx),
                        style = Stroke(width = strokeW)
                    )
                }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        dockInnerWidthPx.floatValue = coords.size.width.toFloat()
                        dockInnerOriginRef.value = coords.positionInWindow()
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                // Sliding optical droplet bubble lens behind active tab (5th & 6th optical themes ONLY)
                if (isOpticalFluidDock && dockInnerWidthPx.floatValue > 0f && animatedBubbleCenterX > 0f) {
                    Canvas(
                        modifier = Modifier
                            .width(62.dp)
                            .height(48.dp)
                            .graphicsLayer {
                                translationX = animatedBubbleCenterX - size.width * 0.5f
                                scaleX = 1f + bubbleStretchImpulse
                                scaleY = 1f - bubbleStretchImpulse * (if (isH2O) 0.14f else 0.20f)
                            }
                            .testTag("liquid_nav_sliding_bubble")
                    ) {
                        if (isH2O) {
                            drawH2OBubbleDropletLens(
                                accentColor = accentColor,
                                stretchImpulse = bubbleStretchImpulse
                            )
                        } else {
                            drawTrueLiquidGlassBubbleLens(
                                accentColor = accentColor,
                                stretchImpulse = bubbleStretchImpulse
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEach { screen ->
                        val selected = currentRoute == screen.route
                        if (screen == Screen.Search) {
                            if (searchSlotWidth > 1.dp || !isOnHome) {
                                Box(
                                    modifier = Modifier
                                        .width(searchSlotWidth)
                                        .height(48.dp)
                                        .onGloballyPositioned { coords ->
                                            if (coords.size.width > 12) {
                                                tabCentersPx[screen.route] = coords.boundsInParent().center.x
                                            }
                                        }
                                        .graphicsLayer {
                                            translationY = searchVerticalOffsetDp.toPx()
                                            scaleX = searchDockScale
                                            scaleY = searchDockScale
                                            alpha = searchDockAlpha
                                        }
                                        .testTag("dock_search_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    IconOnlyDockItem(
                                        screen = screen,
                                        selected = selected,
                                        isTrueLiquidGlass = isOpticalFluidDock,
                                        accentColor = accentColor,
                                        secondaryColor = secondaryColor,
                                        sweepAngleDeg = sweepAngleDeg,
                                        breathPulse = breathPulse,
                                        opacityFactor = opacityFactor,
                                        rimFactor = rimFactor,
                                        onClick = { onNavigate(screen.route) }
                                    )
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier.onGloballyPositioned { coords ->
                                    tabCentersPx[screen.route] = coords.boundsInParent().center.x
                                }
                            ) {
                                IconOnlyDockItem(
                                    screen = screen,
                                    selected = selected,
                                    isTrueLiquidGlass = isOpticalFluidDock,
                                    accentColor = accentColor,
                                    secondaryColor = secondaryColor,
                                    sweepAngleDeg = sweepAngleDeg,
                                    breathPulse = breathPulse,
                                    opacityFactor = opacityFactor,
                                    rimFactor = rimFactor,
                                    onClick = { onNavigate(screen.route) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IconOnlyDockItem(
    screen: Screen,
    selected: Boolean,
    isTrueLiquidGlass: Boolean,
    accentColor: Color,
    secondaryColor: Color,
    sweepAngleDeg: Float,
    breathPulse: Float,
    opacityFactor: Float,
    rimFactor: Float,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = com.example.ui.theme.LocalHapticsEnabled.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed) {
            if (isTrueLiquidGlass) 1.12f else 0.88f
        } else if (selected) {
            1.08f
        } else {
            1f
        },
        animationSpec = if (isTrueLiquidGlass) {
            spring(dampingRatio = 0.56f, stiffness = 420f)
        } else {
            spring(dampingRatio = 0.65f, stiffness = 500f)
        },
        label = "nav_dock_scale"
    )

    val baseIconColor by animateColorAsState(
        targetValue = if (isTrueLiquidGlass) {
            if (selected) Color.White else Color.White.copy(alpha = 0.78f)
        } else {
            if (selected) accentColor else SteelBlue
        },
        label = "nav_dock_color"
    )

    Box(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(if (isTrueLiquidGlass) RoundedCornerShape(percent = 50) else RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                if (hapticsEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            }
            .testTag("nav_tab_${screen.route}"),
        contentAlignment = Alignment.Center
    ) {
        if (selected && !isTrueLiquidGlass) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accentColor.copy(alpha = (0.24f * opacityFactor * breathPulse).coerceIn(0f, 1f)))
                    .drawWithContent {
                        val bAlpha = (0.86f * rimFactor * breathPulse).coerceIn(0f, 1f)
                        val rPx = 14.dp.toPx()
                        val strokeW = 1.45.dp.toPx()

                        val rad = Math.toRadians((sweepAngleDeg * 1.4f).toDouble())
                        val cosA = cos(rad).toFloat()
                        val sinA = sin(rad).toFloat()
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val reach = size.maxDimension * 0.78f

                        val borderBrush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = bAlpha),
                                accentColor.copy(alpha = bAlpha),
                                secondaryColor.copy(alpha = (bAlpha * 0.82f).coerceIn(0f, 1f)),
                                Color.White.copy(alpha = (bAlpha * 0.65f).coerceIn(0f, 1f))
                            ),
                            start = Offset(cx - cosA * reach, cy - sinA * reach),
                            end = Offset(cx + cosA * reach, cy + sinA * reach)
                        )
                        drawContent()
                        drawRoundRect(
                            brush = borderBrush,
                            topLeft = Offset(strokeW / 2f, strokeW / 2f),
                            size = Size((size.width - strokeW).coerceAtLeast(0f), (size.height - strokeW).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(rPx, rPx),
                            style = Stroke(width = strokeW)
                        )
                    }
            )
        }

        Icon(
            imageVector = screen.icon,
            contentDescription = screen.description,
            tint = baseIconColor,
            modifier = Modifier.size(23.dp)
        )
    }
}
