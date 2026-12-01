package com.example.ui.components

import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import com.example.ui.theme.LocalThemeMode
import com.example.ui.theme.ThemeMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Represents a single scattered, smaller soft-breathing light popup that breathes in and out at a
 * random screen position, then relocates to a new random coordinate and theme color whenever its
 * breath fades completely to 0.
 */
private class AmbientBreathingNode(
    var normalizedX: Float,
    var normalizedY: Float,
    var radiusFraction: Float,
    var colorIndex: Int,
    var secondaryColorIndex: Int,
    val phaseOffsetRad: Float,
    val speedMultiplier: Float,
    var lastCycleIndex: Int = 0
)

/**
 * Dynamic 90fps+ Multicolour Breathing Background Engine (`LiquidGlassAtmosphere`):
 * 1. Smaller, less-spreading multicolour breathing light popups inspired by the active `ThemeMode` +
 *    `accentColor`, scattered all around the screen. Whenever a popup finishes a breath cycle (at zero
 *    opacity), it seamlessly relocates to a new random screen coordinate and theme palette color.
 * 2. Interactive Soft Touch Breathing Ripple (+25% visibility & responsiveness, zero hard lines):
 *    Touching or gliding across the screen produces a responsive, soft multi-layered breathing ripple
 *    that follows and expands smoothly without any hard ring strokes.
 */
@Composable
fun LiquidGlassAtmosphere(
    modifier: Modifier = Modifier,
    accentColor: Color = Color(0xFF54C8F5),
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable () -> Unit
) {
    val themeMode = LocalThemeMode.current
    val context = LocalContext.current
    val reducedMotion = remember(context) { isReducedMotionEnabled(context) }

    // Theme-inspired multicolour palette (6 harmonic colours per theme mode)
    val themePalette: List<Color> = remember(themeMode, accentColor) {
        when (themeMode) {
            ThemeMode.LIQUID_GLASS -> listOf(
                accentColor,
                Color(0xFF7B2CBF), // Deep Amethyst Violet
                Color(0xFF00E5FF), // Liquid Cyan
                Color(0xFFE040FB), // Luminous Orchid
                Color(0xFF3A86FF), // Azure Sapphire
                Color(0xFF00F5D4)  // Mint Aqua
            )
            ThemeMode.PRISM_GLASS -> listOf(
                Color(0xFFFF007F), // Prism Rose Magenta
                Color(0xFF00F5D4), // Prism Cyan
                Color(0xFF4361EE), // Electric Indigo
                Color(0xFFFFB703), // Refracted Gold
                Color(0xFF9D4EDD), // Spectral Violet
                accentColor
            )
            ThemeMode.BIOLUMINESCENT_NEON -> listOf(
                Color(0xFF00FFA3), // Bioluminescent Seafoam
                Color(0xFF00E5FF), // Deep Abyssal Cyan
                Color(0xFF7209B7), // Ultraviolet Jellyfish
                Color(0xFFFF2A85), // Bioluminescent Coral
                Color(0xFF0096C7), // Pelagic Blue
                accentColor
            )
            ThemeMode.SMOKY_OBSIDIAN -> listOf(
                accentColor,
                Color(0xFF94A3B8), // Smoky Frosted Silver
                Color(0xFF6D28D9), // Obsidian Amethyst Smoke
                Color(0xFF0F766E), // Deep Smoky Teal
                Color(0xFFD97706), // Warm Amber Ember
                Color(0xFF475569)  // Slate Mist
            )
            ThemeMode.TRUE_LIQUID_GLASS -> listOf(
                accentColor,
                Color(0xFF00F5D4), // Crystal Caustic Aqua
                Color(0xFF38BDF8), // Optical Sky Prism
                Color(0xFFFF4D9D), // Spectral Dispersion Rose
                Color(0xFFFFD166), // Refracted Solar Gold
                Color(0xFFA855F7)  // Thin-Film Violet
            )
            ThemeMode.H2O -> listOf(
                accentColor,
                Color(0xFF38BDF8), // Clear Ocean Sky
                Color(0xFF60A5FA), // Optical Sapphire
                Color(0xFF22D3EE), // Pure H2O Aqua
                Color(0xFFC084FC), // Subtle Prismatic Violet
                Color(0xFFFB7185)  // Warm Refracted Coral
            )
        }
    }

    // 16 smaller, less-spreading breathing light popups scattered across a stratified random grid
    // so they appear all around the screen rather than merging into a single giant blob.
    val randomGen = remember { Random(System.currentTimeMillis()) }
    val breathingNodes = remember {
        val count = 16
        List(count) { idx ->
            val gridCol = idx % 4
            val gridRow = idx / 4
            val baseX = (gridCol + 0.15f + randomGen.nextFloat() * 0.70f) / 4f
            val baseY = (gridRow + 0.15f + randomGen.nextFloat() * 0.70f) / 4f
            AmbientBreathingNode(
                normalizedX = baseX.coerceIn(0.05f, 0.95f),
                normalizedY = baseY.coerceIn(0.05f, 0.95f),
                // Smaller, tighter spread so individual random popups are clearly distinct around the screen
                radiusFraction = 0.16f + randomGen.nextFloat() * 0.14f,
                colorIndex = idx % 6,
                secondaryColorIndex = (idx + 2) % 6,
                phaseOffsetRad = (idx * (2.0 * PI / count.toDouble())).toFloat(),
                speedMultiplier = 0.82f + (idx % 5) * 0.14f
            )
        }
    }

    // Continuous master phase clock driving the asynchronous breathing cycles
    val infiniteTransition = rememberInfiniteTransition(label = "multicolour_random_breathing")
    val masterPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (20.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 48000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "master_breathing_phase"
    )

    // Touch state: keeps the background breathing AND drives a 25% more visible & interactive soft touch breathing ripple
    var isFingerTouching by remember { mutableStateOf(false) }
    var touchEnergyAccumulator by remember { mutableFloatStateOf(0f) }
    var targetTouchPoint by remember { mutableStateOf(Offset(540f, 960f)) }
    var targetTouchVelocity by remember { mutableStateOf(Offset.Zero) }
    var touchColorSeed by remember { mutableIntStateOf(0) }

    val smoothTouchVelocity by animateOffsetAsState(
        targetValue = if (isFingerTouching) targetTouchVelocity else Offset.Zero,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 110f
        ),
        label = "smooth_touch_velocity"
    )

    val touchBreathingAwakening by animateFloatAsState(
        targetValue = if (isFingerTouching) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isFingerTouching) 500 else 1500,
            easing = FastOutSlowInEasing
        ),
        label = "touch_breathing_awakening"
    )

    val smoothTouchPhaseShift by animateFloatAsState(
        targetValue = touchEnergyAccumulator,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 34f
        ),
        label = "smooth_touch_phase_shift"
    )

    // Smoothly interpolated touch center, mid wake & trailing bloom for interactive responsiveness
    val smoothTouchCenter by animateOffsetAsState(
        targetValue = targetTouchPoint,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 165f
        ),
        label = "smooth_touch_ripple_center"
    )

    val smoothTouchWake by animateOffsetAsState(
        targetValue = smoothTouchCenter,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 75f
        ),
        label = "smooth_touch_ripple_wake"
    )

    val smoothTouchTail by animateOffsetAsState(
        targetValue = smoothTouchWake,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 38f
        ),
        label = "smooth_touch_ripple_tail"
    )

    // Soft touch ripple alpha & outward breathing expansion (zero hard lines, pure radial gradient)
    val touchRippleAlpha by animateFloatAsState(
        targetValue = if (isFingerTouching) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (isFingerTouching) 260 else 1350,
            easing = FastOutSlowInEasing
        ),
        label = "touch_ripple_alpha"
    )

    val touchRippleSpread by animateFloatAsState(
        targetValue = if (isFingerTouching) 1.0f else 1.42f,
        animationSpec = tween(
            durationMillis = if (isFingerTouching) 440 else 1350,
            easing = FastOutSlowInEasing
        ),
        label = "touch_ripple_spread"
    )

    val touchBreathWave by infiniteTransition.animateFloat(
        initialValue = 0.84f,
        targetValue = 1.20f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "touch_breath_wave"
    )

    // Shared optical field published ONLY when 5th (TRUE_LIQUID_GLASS) or 6th (H2O) theme is active
    val opticalField = remember { LiquidGlassOpticalField() }
    val isOpticalLensTheme = themeMode == ThemeMode.TRUE_LIQUID_GLASS || themeMode == ThemeMode.H2O
    val contentOriginRef = remember { mutableStateOf(Offset.Zero) }
    val glycerinContentShader = remember(themeMode) {
        if (themeMode == ThemeMode.TRUE_LIQUID_GLASS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            createGlycerinContentRenderShader()
        } else {
            null
        }
    }
    val h2oContentShader = remember(themeMode) {
        if (themeMode == ThemeMode.H2O && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            createH2OContentRenderShader()
        } else {
            null
        }
    }

    DisposableEffect(isOpticalLensTheme, reducedMotion) {
        opticalField.reducedMotion = reducedMotion
        if (!isOpticalLensTheme) {
            opticalField.navActive = false
            opticalField.touchEnergy = 0f
        }
        onDispose {
            if (!isOpticalLensTheme) {
                opticalField.navActive = false
                opticalField.touchEnergy = 0f
            }
        }
    }

    CompositionLocalProvider(LocalLiquidGlassOpticalField provides opticalField) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val activeChange = event.changes.firstOrNull { it.pressed }
                            if (activeChange != null) {
                                if (!isFingerTouching) {
                                    touchEnergyAccumulator = (touchEnergyAccumulator + 0.65f) % 62.8f
                                    touchColorSeed = (touchColorSeed + 1) % 6
                                    targetTouchVelocity = Offset.Zero
                                } else {
                                    touchEnergyAccumulator = (touchEnergyAccumulator + 0.024f) % 62.8f
                                    val delta = activeChange.position - targetTouchPoint
                                    targetTouchVelocity = Offset(
                                        x = delta.x.coerceIn(-48f, 48f),
                                        y = delta.y.coerceIn(-48f, 48f)
                                    )
                                }
                                targetTouchPoint = activeChange.position
                                isFingerTouching = true
                            } else {
                                isFingerTouching = false
                                targetTouchVelocity = Offset.Zero
                            }
                        }
                    }
                }
        ) {
            // Composited background + screen content layer: when 5th (TRUE_LIQUID_GLASS) or 6th (H2O)
            // theme is active on Android 13+, applies live GPU RenderEffect so the floating nav bar
            // capsule, sliding droplet, and touch lens physically refract, magnify, and bend real
            // movie posters, cards, text, and background lights underneath!
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isOpticalLensTheme && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Modifier
                                .onGloballyPositioned { coords ->
                                    contentOriginRef.value = coords.positionInWindow()
                                }
                                .graphicsLayer {
                                    @Suppress("UNUSED_VARIABLE")
                                    val tick = opticalField.frameTick
                                    renderEffect = when (themeMode) {
                                        ThemeMode.TRUE_LIQUID_GLASS -> glycerinContentShader?.let { shader ->
                                            buildGlycerinContentRenderEffect(
                                                shader = shader,
                                                widthPx = size.width,
                                                heightPx = size.height,
                                                contentOriginInWindow = contentOriginRef.value,
                                                opticalField = opticalField
                                            )
                                        }
                                        ThemeMode.H2O -> h2oContentShader?.let { shader ->
                                            buildH2OContentRenderEffect(
                                                shader = shader,
                                                widthPx = size.width,
                                                heightPx = size.height,
                                                contentOriginInWindow = contentOriginRef.value,
                                                opticalField = opticalField
                                            )
                                        }
                                        else -> null
                                    }
                                }
                        } else {
                            Modifier
                        }
                    )
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val width = size.width.coerceAtLeast(1f)
                    val height = size.height.coerceAtLeast(1f)
                    val maxDim = size.maxDimension.coerceAtLeast(1f)

                    val isOpticalTheme = themeMode == ThemeMode.TRUE_LIQUID_GLASS || themeMode == ThemeMode.H2O
                    val baseColor = when (themeMode) {
                        ThemeMode.LIQUID_GLASS -> Color(0xFF04070D)
                        ThemeMode.PRISM_GLASS -> Color(0xFF050811)
                        ThemeMode.BIOLUMINESCENT_NEON -> Color(0xFF02060D)
                        ThemeMode.SMOKY_OBSIDIAN -> Color(0xFF06080C)
                        ThemeMode.TRUE_LIQUID_GLASS -> Color(0xFF04070D)
                        ThemeMode.H2O -> Color(0xFF04070D)
                    }
                    drawRect(color = baseColor)

                    if (isOpticalTheme) {
                        for (slot in opticalField.orbs) {
                            slot.alpha = 0f
                        }
                    }

            // 1. Scattered Smaller Multicolour Breathing Light Popups all around the screen
            val intensityMultiplier = 1f + 0.45f * touchBreathingAwakening
            val radiusExpansion = 1f + 0.10f * touchBreathingAwakening

            breathingNodes.forEachIndexed { index, node ->
                val totalPhase =
                    masterPhase * node.speedMultiplier + node.phaseOffsetRad + smoothTouchPhaseShift * (0.35f + (index % 5) * 0.07f)

                // Each full breath cycle is 2π: when sin(totalPhase) is at -π/2 (breath = 0),
                // pick a new scattered random coordinate on the screen & fresh theme palette colors!
                val currentCycle = ((totalPhase + (PI / 2.0)) / (2.0 * PI)).toInt()
                if (currentCycle != node.lastCycleIndex) {
                    node.lastCycleIndex = currentCycle
                    // Keep popups well-scattered across all quadrants of the screen
                    val targetQuadrant = (index + currentCycle) % 16
                    val qCol = targetQuadrant % 4
                    val qRow = targetQuadrant / 4
                    node.normalizedX = ((qCol + 0.12f + randomGen.nextFloat() * 0.76f) / 4f).coerceIn(0.05f, 0.95f)
                    node.normalizedY = ((qRow + 0.12f + randomGen.nextFloat() * 0.76f) / 4f).coerceIn(0.05f, 0.95f)
                    node.radiusFraction = 0.16f + randomGen.nextFloat() * 0.14f
                    node.colorIndex = randomGen.nextInt(themePalette.size)
                    node.secondaryColorIndex =
                        (node.colorIndex + 1 + randomGen.nextInt(themePalette.size - 1)) % themePalette.size
                }

                // Smooth 0.0 -> 1.0 -> 0.0 sinusoidal breathing envelope
                val rawBreath = ((sin(totalPhase.toDouble()) + 1.0) * 0.5).toFloat()
                // Smoothstep curve so each popup fades in and out organically
                val smoothBreath = rawBreath * rawBreath * (3f - 2f * rawBreath)

                val effectiveBreath = (smoothBreath * intensityMultiplier).coerceIn(0f, 1.35f)
                if (effectiveBreath > 0.01f) {
                    val primaryColor = themePalette[node.colorIndex % themePalette.size]
                    val secondaryColor = themePalette[node.secondaryColorIndex % themePalette.size]

                    // Gentle local drift while breathing in place
                    val driftX = cos((totalPhase * 0.5f).toDouble()).toFloat() * width * 0.022f
                    val driftY = sin((totalPhase * 0.5f).toDouble()).toFloat() * height * 0.022f

                    val center = Offset(
                        x = (width * node.normalizedX + driftX).coerceIn(0f, width),
                        y = (height * node.normalizedY + driftY).coerceIn(0f, height)
                    )

                    // Smaller, tighter radius so individual popups are distinct and scattered around the screen
                    val radius = (maxDim * node.radiusFraction * (0.78f + 0.26f * smoothBreath) * radiusExpansion)
                        .coerceAtLeast(32f)

                    val coreAlpha = (0.165f * effectiveBreath).coerceIn(0f, 0.28f)
                    val midAlpha = (0.092f * effectiveBreath).coerceIn(0f, 0.17f)
                    val outerAlpha = (0.032f * effectiveBreath).coerceIn(0f, 0.07f)

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = coreAlpha),
                                secondaryColor.copy(alpha = midAlpha),
                                primaryColor.copy(alpha = outerAlpha),
                                Color.Transparent
                            ),
                            center = center,
                            radius = radius
                        ),
                        center = center,
                        radius = radius
                    )

                    if (isOpticalTheme) {
                        // Keep the 6 brightest live breathing orbs in opticalField for real-time edge refraction
                        var minSlotIdx = 0
                        var minSlotAlpha = opticalField.orbs[0].alpha
                        for (s in 1 until opticalField.orbs.size) {
                            if (opticalField.orbs[s].alpha < minSlotAlpha) {
                                minSlotAlpha = opticalField.orbs[s].alpha
                                minSlotIdx = s
                            }
                        }
                        if (coreAlpha > minSlotAlpha) {
                            val slot = opticalField.orbs[minSlotIdx]
                            slot.x = center.x
                            slot.y = center.y
                            slot.radius = radius
                            slot.r = primaryColor.red
                            slot.g = primaryColor.green
                            slot.b = primaryColor.blue
                            slot.alpha = coreAlpha
                        }
                    }
                }
            }

            if (isOpticalTheme) {
                val ripplePrimary = themePalette[touchColorSeed % themePalette.size]
                opticalField.screenW = width
                opticalField.screenH = height
                opticalField.touchX = smoothTouchCenter.x
                opticalField.touchY = smoothTouchCenter.y
                opticalField.touchVelX = smoothTouchVelocity.x
                opticalField.touchVelY = smoothTouchVelocity.y
                opticalField.touchEnergy = touchRippleAlpha
                opticalField.touchSpread = touchRippleSpread
                opticalField.touchPrimaryR = ripplePrimary.red
                opticalField.touchPrimaryG = ripplePrimary.green
                opticalField.touchPrimaryB = ripplePrimary.blue
                opticalField.waveTime = masterPhase * 0.48f + smoothTouchPhaseShift * 0.65f
                opticalField.reducedMotion = reducedMotion
                opticalField.frameTick = opticalField.frameTick + 1
            }

            // 2. Interactive Soft Touch Breathing Ripple (25% more visible & interactive, zero hard lines)
            if (touchRippleAlpha > 0.005f) {
                val ripplePrimary = themePalette[touchColorSeed % themePalette.size]
                val rippleSecondary = themePalette[(touchColorSeed + 2) % themePalette.size]

                // Layer A: Trailing soft ambient ripple tail for fluid motion interactivity
                val tailRippleRadius =
                    (width * 0.56f * touchRippleSpread * touchBreathWave).coerceAtLeast(36f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            rippleSecondary.copy(alpha = 0.095f * touchRippleAlpha),
                            accentColor.copy(alpha = 0.055f * touchRippleAlpha),
                            Color.Transparent
                        ),
                        center = smoothTouchTail,
                        radius = tailRippleRadius
                    ),
                    center = smoothTouchTail,
                    radius = tailRippleRadius
                )

                // Layer B: Mid expanding soft breathing ripple wave (+25% visibility)
                val outerRippleRadius =
                    (width * 0.46f * touchRippleSpread * touchBreathWave).coerceAtLeast(32f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            rippleSecondary.copy(alpha = 0.125f * touchRippleAlpha),
                            accentColor.copy(alpha = 0.085f * touchRippleAlpha),
                            ripplePrimary.copy(alpha = 0.038f * touchRippleAlpha),
                            Color.Transparent
                        ),
                        center = smoothTouchWake,
                        radius = outerRippleRadius
                    ),
                    center = smoothTouchWake,
                    radius = outerRippleRadius
                )

                // Layer C: Inner soft breathing ripple bloom (+25% visibility, zero hard lines)
                val innerRippleRadius =
                    (width * 0.34f * touchRippleSpread * (2.04f - touchBreathWave)).coerceAtLeast(24f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.075f * touchRippleAlpha),
                            accentColor.copy(alpha = 0.185f * touchRippleAlpha),
                            ripplePrimary.copy(alpha = 0.125f * touchRippleAlpha),
                            rippleSecondary.copy(alpha = 0.058f * touchRippleAlpha),
                            Color.Transparent
                        ),
                        center = smoothTouchCenter,
                        radius = innerRippleRadius
                    ),
                    center = smoothTouchCenter,
                    radius = innerRippleRadius
                )
            }
        }

                content()
            }

            overlay()
        }
    }
}
