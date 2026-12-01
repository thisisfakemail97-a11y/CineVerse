package com.example.ui.theme

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.roundToInt

enum class ThemeMode(val displayName: String, val subtitle: String) {
    LIQUID_GLASS(
        "Liquid Glass",
        "True optical glass with contour edge glow, specular lens refraction & multi-color breathing aura"
    ),
    PRISM_GLASS(
        "Prism Glass",
        "Chromatic dispersion, rainbow caustic edge refraction & crystal lens flare"
    ),
    BIOLUMINESCENT_NEON(
        "Bioluminescent Neon",
        "Pulsating electric contour auroras, glowing glass rims & deep ocean luminescence"
    ),
    SMOKY_OBSIDIAN(
        "Smoky Frosted Obsidian",
        "Satin smoked obsidian glass with sharp diamond specular rim & subtle carbon glow"
    ),
    TRUE_LIQUID_GLASS(
        "Liquid Glass (Optical)",
        "100% transparent physical glycerin refraction, optical magnification, meniscus bending & liquid touch physics"
    ),
    H2O(
        "H2O",
        "True optical liquid glass with Fresnel contours, curved refraction, magnification & elastic fluid touch"
    )
}

private val CineverseColorScheme =
    darkColorScheme(
        primary = ElectricCyan,
        onPrimary = DeepBlack,
        secondary = IcyBlue,
        onSecondary = DeepBlack,
        background = DeepBlack,
        onBackground = FrostWhite,
        surface = MidnightNavy,
        onSurface = FrostWhite,
        surfaceVariant = GlassSurfaceDark,
        onSurfaceVariant = SteelBlue,
        outline = GlassBorder
    )

val LocalThemeMode = staticCompositionLocalOf { ThemeMode.LIQUID_GLASS }
val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }
val LocalAccentColor = compositionLocalOf { ElectricCyan }

/**
 * Global Liquid Glass Transparency level:
 * 0.0f = 0% Transparent (100% Opaque / Solid Frosted Glass)
 * 0.40f = 40% Transparent (Default Floating Frosted Glass)
 * 1.0f = 100% Transparent (0% Fill Opacity / Completely Clear Glass)
 */
val LocalGlassTransparency = compositionLocalOf { 0.40f }
val LocalHapticsEnabled = compositionLocalOf { true }

/**
 * Global Haptic Feedback Strength (0.0f = 0% Off .. 1.0f = 100% Very Strong max motor output).
 */
val LocalHapticStrength = compositionLocalOf { 0.75f }

/**
 * Configurable "Hold to Select / Pick Up" duration in seconds (between 0.5s and 2.0s).
 */
val LocalHoldToSelectSeconds = compositionLocalOf { 0.8f }

/**
 * Computes hardware vibration `(durationMs, amplitude)` for a normalized strength `[0f..1f]`.
 * Returns `(0L, 0)` at 0% strength, scaling smoothly up to full `255` hardware motor amplitude
 * and heavy punchy duration at 100% ("Very Strong").
 */
fun computeHapticPulseParams(strength: Float, isLongPress: Boolean = false): Pair<Long, Int> {
    val s = strength.coerceIn(0f, 1f)
    if (s <= 0.005f) return 0L to 0
    return if (isLongPress) {
        val durationMs = (16L + (s * s * 64f).roundToInt().toLong()).coerceIn(16L, 80L)
        val amplitude = (45f + s * 210f).roundToInt().coerceIn(1, 255)
        durationMs to amplitude
    } else {
        val durationMs = (8L + (s * s * 44f).roundToInt().toLong()).coerceIn(8L, 52L)
        val amplitude = (28f + s * 227f).roundToInt().coerceIn(1, 255)
        durationMs to amplitude
    }
}

/**
 * Fires a direct hardware vibration pulse scaled by [strength] (`0f..1f`), using Android's
 * `VibratorManager` / `Vibrator` with `VibrationEffect.createOneShot(durationMs, amplitude)`.
 */
fun triggerScaledHapticPulse(
    context: Context,
    strength: Float,
    isLongPress: Boolean = false
): Boolean {
    val (durationMs, amplitude) = computeHapticPulseParams(strength, isLongPress)
    if (durationMs <= 0L || amplitude <= 0) return false
    return try {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator == null || !vibrator.hasVibrator()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createOneShot(durationMs, amplitude)
            } else {
                VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vibrator.vibrate(effect)
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(durationMs)
        }
        true
    } catch (_: Throwable) {
        false
    }
}

@Composable
fun CineverseTheme(
    themeMode: ThemeMode = ThemeMode.LIQUID_GLASS,
    liquidGlassEnabled: Boolean = true,
    glassTransparency: Float = 0.40f,
    accentColor: androidx.compose.ui.graphics.Color = ElectricCyan,
    hapticsEnabled: Boolean = true,
    hapticStrength: Float = 0.75f,
    holdToSelectSeconds: Float = 0.8f,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val fallbackPlatformHaptic = LocalHapticFeedback.current
    val effectiveStrength = if (hapticsEnabled) hapticStrength.coerceIn(0f, 1f) else 0f

    val strengthAwareHapticFeedback = remember(context, fallbackPlatformHaptic, effectiveStrength) {
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                if (effectiveStrength <= 0.005f) return
                val isLong = hapticFeedbackType == HapticFeedbackType.LongPress
                val fired = triggerScaledHapticPulse(
                    context = context,
                    strength = effectiveStrength,
                    isLongPress = isLong
                )
                if (!fired) {
                    fallbackPlatformHaptic.performHapticFeedback(hapticFeedbackType)
                }
            }
        }
    }

    val dynamicScheme = CineverseColorScheme.copy(
        primary = accentColor
    )
    CompositionLocalProvider(
        LocalThemeMode provides themeMode,
        LocalLiquidGlassEnabled provides true,
        LocalGlassTransparency provides glassTransparency.coerceIn(0f, 1f),
        LocalAccentColor provides accentColor,
        LocalHapticsEnabled provides (hapticsEnabled && effectiveStrength > 0.005f),
        LocalHapticStrength provides effectiveStrength,
        LocalHoldToSelectSeconds provides holdToSelectSeconds.coerceIn(0.5f, 2.0f),
        LocalHapticFeedback provides strengthAwareHapticFeedback
    ) {
        MaterialTheme(
            colorScheme = dynamicScheme,
            typography = Typography,
            content = content
        )
    }
}
