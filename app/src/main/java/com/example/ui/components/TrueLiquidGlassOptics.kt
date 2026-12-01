package com.example.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Snapshot of one active ambient breathing light orb from the default `LiquidGlassAtmosphere`
 * background, passed into optical glycerin glass surfaces so curved lenses refract, magnify,
 * and invert the real lights drifting behind each component.
 */
@Stable
class OpticalLightOrb {
    var x: Float = 0f
    var y: Float = 0f
    var radius: Float = 240f
    var r: Float = 0.33f
    var g: Float = 0.78f
    var b: Float = 0.96f
    var alpha: Float = 0f
}

/**
 * Shared real-time physical glycerin optical field updated by `LiquidGlassAtmosphere` and
 * `CineverseBottomNavBar`, sampled in draw / RenderEffect phases ONLY when
 * `ThemeMode.TRUE_LIQUID_GLASS` is active (zero recomposition overhead).
 */
@Stable
class LiquidGlassOpticalField {
    var touchX by mutableFloatStateOf(540f)
    var touchY by mutableFloatStateOf(960f)
    var touchVelX by mutableFloatStateOf(0f)
    var touchVelY by mutableFloatStateOf(0f)
    var touchEnergy by mutableFloatStateOf(0f)
    var touchSpread by mutableFloatStateOf(1f)
    var touchPrimaryR by mutableFloatStateOf(0.33f)
    var touchPrimaryG by mutableFloatStateOf(0.78f)
    var touchPrimaryB by mutableFloatStateOf(0.96f)
    var waveTime by mutableFloatStateOf(0f)
    var screenW by mutableFloatStateOf(1080f)
    var screenH by mutableFloatStateOf(2400f)

    // Window-space geometry of the floating glycerin capsule navigation bar & its sliding/dragged droplet
    var navActive by mutableStateOf(false)
    var navLeft by mutableFloatStateOf(0f)
    var navTop by mutableFloatStateOf(0f)
    var navRight by mutableFloatStateOf(0f)
    var navBottom by mutableFloatStateOf(0f)
    var navBubbleCenterX by mutableFloatStateOf(0f)
    var navPrevBubbleCenterX by mutableFloatStateOf(0f)
    var navBubbleCenterY by mutableFloatStateOf(0f)
    var navBubbleHalfW by mutableFloatStateOf(88f)
    var navBubbleHalfH by mutableFloatStateOf(66f)
    var navBubbleStretch by mutableFloatStateOf(0f)
    var reducedMotion by mutableStateOf(false)

    // Monotonic frame counter read inside draw / graphicsLayer passes for 60-120fps physics sync
    var frameTick by mutableIntStateOf(0)

    // Top 6 brightest live ambient breathing lights from the default background
    val orbs: Array<OpticalLightOrb> = Array(6) { OpticalLightOrb() }
}

val LocalLiquidGlassOpticalField = compositionLocalOf { LiquidGlassOpticalField() }

/**
 * REAL PIXEL-REFRACTING GLYCERIN PHYSICS RENDER EFFECT SHADER (Android 13+ AGSL):
 * Operates directly on the actual rendered app content (`uniform shader uContent;` — movie
 * posters, titles, cards, lists, and breathing background lights) with pure glycerin optics
 * (IOR n = 1.473, Cauchy dispersion nR=1.466, nG=1.473, nB=1.484) and ZERO glowing borders:
 *
 * 1. Floating Glycerin Capsule Navigation Bar (`uNavRect`):
 *    - 100% transparent thick glycerin capsule.
 *    - Center magnifies underlying movie posters/text via spherical-cap convexity (~1.25x).
 *    - Steep curved meniscus perimeter bends rays via exact 3D Snell's Law and crosses the local
 *      optical focal axis to produce true curved edge bending & optical image inversion.
 * 2. Sliding / Dragged Glycerin Droplet Lens (`uBubble`):
 *    - Thick secondary convex glycerin droplet resting over the active or dragged navigation tab,
 *      magnifying (~1.45x), stretching along liquid motion, and inverting along its curved rim.
 * 3. Interactive Touch Viscous Glycerin Lens ANYWHERE in the App (`uTouch`, `uTouchVel`, `uTouchEnergy`):
 *    - Touching or dragging anywhere creates a 100% transparent viscous glycerin droplet under
 *      your finger that elongates along drag velocity, magnifies the pixels beneath it, ripples
 *      like thick liquid, and bends/inverts light at its meniscus edge.
 */
private const val GLYCERIN_CONTENT_RENDER_EFFECT_AGSL = """
uniform shader uContent;
uniform float2 uResolution;
uniform float uTime;
uniform float4 uNavRect;       // (left, top, right, bottom) in content-local px
uniform float uNavActive;      // 1.0 when bottom nav bar is visible
uniform float4 uBubble;        // (centerX, centerY, halfW, halfH) in content-local px
uniform float uBubbleStretch;  // velocity-linked liquid stretch
uniform float2 uTouch;         // finger position in content-local px
uniform float2 uTouchVel;      // finger drag velocity in px
uniform float uTouchEnergy;    // 0.0..1.0 presence of liquid touch droplet

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r, r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

// Exact 3D Snell's Law refraction ray for incident view vector I=(0,0,-1) entering glycerin (n)
float2 snellDisplace(float3 N, float nIor, float opticalThickness) {
    float eta = 1.0 / nIor;
    float cosI = clamp(N.z, 0.08, 1.0);
    float sinT2 = eta * eta * max(0.0, 1.0 - cosI * cosI);
    float cosT = sqrt(max(0.02, 1.0 - sinT2));
    // Transmitted ray R = eta*I + (eta*cosI - cosT)*N, with I = (0, 0, -1)
    float3 R = float3(
        (eta * cosI - cosT) * N.x,
        (eta * cosI - cosT) * N.y,
        -eta + (eta * cosI - cosT) * N.z
    );
    float rz = min(R.z, -0.14);
    return (R.xy / (-rz)) * opticalThickness;
}

half4 sampleGlycerinChromatics(
    float2 basePos,
    float2 magOffset,
    float3 N,
    float opticalThickness,
    float2 res
) {
    float2 dR = snellDisplace(N, 1.466, opticalThickness);
    float2 dG = snellDisplace(N, 1.473, opticalThickness);
    float2 dB = snellDisplace(N, 1.484, opticalThickness);

    float2 pR = clamp(basePos + magOffset + dR, float2(1.0, 1.0), res - float2(1.0, 1.0));
    float2 pG = clamp(basePos + magOffset + dG, float2(1.0, 1.0), res - float2(1.0, 1.0));
    float2 pB = clamp(basePos + magOffset + dB, float2(1.0, 1.0), res - float2(1.0, 1.0));

    half4 sR = uContent.eval(pR);
    half4 sG = uContent.eval(pG);
    half4 sB = uContent.eval(pB);
    return half4(sR.r, sG.g, sB.b, sG.a);
}

half4 main(float2 fragCoord) {
    float2 res = max(uResolution, float2(2.0, 2.0));
    float2 totalMag = float2(0.0, 0.0);
    float3 accumNormal = float3(0.0, 0.0, 1.0);
    float opticalThickness = 0.0;
    float inLiquid = 0.0;
    float tirDarken = 0.0;
    float specGlint = 0.0;

    // -------------------------------------------------------------------------
    // 1. FLOATING GLYCERIN CAPSULE NAVIGATION BAR (100% transparent optics)
    // -------------------------------------------------------------------------
    if (uNavActive > 0.5 && (uNavRect.z - uNavRect.x) > 10.0 && (uNavRect.w - uNavRect.y) > 10.0) {
        float2 navCenter = (uNavRect.xy + uNavRect.zw) * 0.5;
        float2 navHalf = (uNavRect.zw - uNavRect.xy) * 0.5;
        float navR = min(navHalf.x, navHalf.y);
        float2 localP = fragCoord - navCenter;
        float sdf = sdRoundBox(localP, navHalf, navR);

        if (sdf < 0.0) {
            inLiquid = 1.0;
            float edgeDist = -sdf;
            float meniscusW = clamp(navHalf.y * 0.85, 22.0, 56.0);
            float u = clamp(edgeDist / meniscusW, 0.0, 1.0);
            // Spherical-cap cross-section: flat-convex crown in center, steep curved edge at rim
            float radialFromRim = 1.0 - u; // 0 in center, 1 at outer liquid contact edge
            float domeH = sqrt(max(0.01, 1.0 - radialFromRim * radialFromRim));
            float slope = radialFromRim / max(0.22, domeH);

            float2 eps = float2(1.25, 0.0);
            float2 outN = normalize(float2(
                sdRoundBox(localP + eps.xy, navHalf, navR) - sdRoundBox(localP - eps.xy, navHalf, navR),
                sdRoundBox(localP + eps.yx, navHalf, navR) - sdRoundBox(localP - eps.yx, navHalf, navR)
            ) + float2(0.0001, 0.0001));

            // 3D convex glycerin surface normal
            float3 navN = normalize(float3(outN * slope * 0.92, 1.0));
            accumNormal = navN;

            // True convex optical magnification in the center (~1.24x) + vertical cylindrical lens pull
            float2 normCenter = localP / max(navHalf, float2(1.0, 1.0));
            totalMag += float2(-normCenter.x * 10.0, -normCenter.y * 14.0) * domeH;

            // Thick glycerin optical thickness: steep meniscus rays cross focal axis -> curved optical inversion!
            float inversionZone = pow(radialFromRim, 2.4);
            opticalThickness = 36.0 + 38.0 * inversionZone;
            // Additional real optical inversion fold strictly along the steep meniscus edge
            totalMag += -outN * (edgeDist * 2.15 + 24.0) * pow(radialFromRim, 3.2);

            // Physical Fresnel reflection & grazing-angle total-internal-reflection edge micro-contrast (NO glow)
            float3 lightDir = normalize(float3(-0.42, -0.68, 0.60));
            float3 halfVec = normalize(lightDir + float3(0.0, 0.0, 1.0));
            specGlint = max(specGlint, pow(clamp(dot(navN, halfVec), 0.0, 1.0), 42.0) * 0.58 * (0.25 + 0.75 * radialFromRim));
            tirDarken = max(tirDarken, smoothstep(0.84, 1.0, radialFromRim) * 0.22);
        }

        // ---------------------------------------------------------------------
        // 2. SLIDING / DRAGGED GLYCERIN DROPLET BUBBLE ON THE NAVIGATION BAR
        // ---------------------------------------------------------------------
        float2 bHalf = max(uBubble.zw, float2(16.0, 16.0));
        float2 stretchedHalf = float2(bHalf.x * (1.0 + uBubbleStretch), bHalf.y * (1.0 - uBubbleStretch * 0.18));
        float bR = min(stretchedHalf.x, stretchedHalf.y);
        float2 bLocal = fragCoord - uBubble.xy;
        float bSdf = sdRoundBox(bLocal, stretchedHalf, bR);

        if (bSdf < 0.0) {
            inLiquid = 1.0;
            float bEdge = -bSdf;
            float bMeniscusW = max(stretchedHalf.y * 0.95, 22.0);
            float bu = clamp(bEdge / bMeniscusW, 0.0, 1.0);
            float bRim = 1.0 - bu;
            float bDome = sqrt(max(0.01, 1.0 - bRim * bRim));
            float bSlope = bRim / max(0.18, bDome);

            float2 eps = float2(1.2, 0.0);
            float2 bOutN = normalize(float2(
                sdRoundBox(bLocal + eps.xy, stretchedHalf, bR) - sdRoundBox(bLocal - eps.xy, stretchedHalf, bR),
                sdRoundBox(bLocal + eps.yx, stretchedHalf, bR) - sdRoundBox(bLocal - eps.yx, stretchedHalf, bR)
            ) + float2(0.0001, 0.0001));

            float3 bN = normalize(float3(bOutN * bSlope * 1.15, 1.0));
            accumNormal = normalize(mix(accumNormal, bN, 0.85));

            // Strong spherical glycerin droplet magnification (~1.45x) in center + crisp edge inversion
            float2 bNorm = bLocal / max(stretchedHalf, float2(1.0, 1.0));
            totalMag += -bNorm * float2(22.0, 20.0) * bDome;
            totalMag += -bOutN * (bEdge * 2.4 + 28.0) * pow(bRim, 2.8);
            opticalThickness = max(opticalThickness, 48.0 + 42.0 * pow(bRim, 2.0));

            float3 lightDir = normalize(float3(-0.45, -0.72, 0.54));
            float3 halfVec = normalize(lightDir + float3(0.0, 0.0, 1.0));
            specGlint = max(specGlint, pow(clamp(dot(bN, halfVec), 0.0, 1.0), 34.0) * 0.72);
            tirDarken = max(tirDarken, smoothstep(0.82, 1.0, bRim) * 0.28);
        }
    }

    // -------------------------------------------------------------------------
    // 3. INTERACTIVE TOUCH VISCOUS GLYCERIN LIQUID DROPLET ANYWHERE IN THE APP
    // -------------------------------------------------------------------------
    if (uTouchEnergy > 0.008) {
        float2 dTouch = fragCoord - uTouch;
        // Elongate droplet organically along finger drag velocity (viscous surface tension)
        float velMag = clamp(length(uTouchVel), 0.0, 48.0);
        float2 velDir = velMag > 0.5 ? (uTouchVel / velMag) : float2(1.0, 0.0);
        float2 perpDir = float2(-velDir.y, velDir.x);
        float along = dot(dTouch, velDir);
        float across = dot(dTouch, perpDir);
        float stretch = 1.0 + (velMag / 48.0) * 0.36;
        float2 warpedD = float2(along / stretch, across * sqrt(stretch));

        float dropRadius = (118.0 + 26.0 * uTouchEnergy) * (0.55 + 0.45 * uTouchEnergy);
        float rNorm = length(warpedD) / max(dropRadius, 12.0);

        if (rNorm < 1.0) {
            inLiquid = 1.0;
            // Capillary surface ripple wave inside the viscous liquid drop
            float ripple = sin(rNorm * 14.0 - uTime * 8.5) * 0.055 * (1.0 - rNorm) * uTouchEnergy;
            float rEff = clamp(rNorm + ripple, 0.0, 0.998);
            float tDome = sqrt(max(0.015, 1.0 - rEff * rEff));
            float tSlope = (rEff / max(0.20, tDome)) * uTouchEnergy;

            float2 tOutN = length(dTouch) > 0.5 ? normalize(dTouch) : float2(0.0, -1.0);
            float3 tN = normalize(float3(tOutN * tSlope * 1.12, 1.0));
            accumNormal = normalize(mix(accumNormal, tN, clamp(uTouchEnergy * 0.92, 0.0, 1.0)));

            // Physical convex lens magnification in center + curved optical inversion near droplet rim
            totalMag += -dTouch * (0.34 * tDome * uTouchEnergy);
            totalMag += -tOutN * (dropRadius * 0.46 * pow(rEff, 3.0) * uTouchEnergy);
            opticalThickness = max(opticalThickness, (46.0 + 36.0 * pow(rEff, 2.0)) * uTouchEnergy);

            float3 lightDir = normalize(float3(-0.42, -0.68, 0.60));
            float3 halfVec = normalize(lightDir + float3(0.0, 0.0, 1.0));
            specGlint = max(specGlint, pow(clamp(dot(tN, halfVec), 0.0, 1.0), 38.0) * 0.65 * uTouchEnergy);
            tirDarken = max(tirDarken, smoothstep(0.82, 1.0, rEff) * 0.24 * uTouchEnergy);
        }
    }

    if (inLiquid < 0.5) {
        return uContent.eval(fragCoord);
    }

    half4 refracted = sampleGlycerinChromatics(fragCoord, totalMag, accumNormal, opticalThickness, res);
    // Apply ONLY subtle physical Fresnel grazing-angle shadow & crisp tiny overhead water specular glint
    half3 col = refracted.rgb * half(1.0 - tirDarken) + half3(specGlint);
    return half4(clamp(col, half3(0.0), half3(1.0)), refracted.a);
}
"""

/**
 * Pure 100% Transparent Glycerin Lens Surface Shader (Android 13+ AGSL) for GlassCard,
 * GlassPillButton, and GlassIconButton strictly when `ThemeMode.TRUE_LIQUID_GLASS` is active:
 * - ZERO glowing edges, ZERO neon strokes, ZERO colored borders!
 * - Pure physical glycerin refraction (n = 1.473) over the live default breathing lights:
 *   center magnifies transparently, thick curved meniscus bends & optically inverts the light
 *   passing behind its perimeter, with subtle Fresnel total-internal-reflection edge depth and
 *   crisp physical overhead water specular glint.
 */
private const val TRUE_LIQUID_GLASS_SURFACE_AGSL = """
uniform float2 uSize;
uniform float2 uCardOrigin;
uniform float2 uScreenSize;
uniform float uCornerRadius;
uniform float uTime;
uniform float2 uTouch;
uniform float uTouchEnergy;
uniform float uTouchSpread;
uniform float3 uTouchColor;
uniform float uPressProgress;
uniform float uOpacity;
uniform float3 uAccent;
uniform float4 uOrbPos0; uniform float4 uOrbCol0;
uniform float4 uOrbPos1; uniform float4 uOrbCol1;
uniform float4 uOrbPos2; uniform float4 uOrbCol2;
uniform float4 uOrbPos3; uniform float4 uOrbCol3;
uniform float4 uOrbPos4; uniform float4 uOrbCol4;
uniform float4 uOrbPos5; uniform float4 uOrbCol5;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r, r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

float3 evalOrb(float2 worldPx, float4 posRad, float4 colAlpha) {
    float rad = max(posRad.z, 24.0);
    float d = length(worldPx - posRad.xy) / rad;
    float falloff = clamp(1.0 - d, 0.0, 1.0);
    float soft = falloff * falloff * (3.0 - 2.0 * falloff);
    return colAlpha.rgb * (soft * colAlpha.a * 1.55);
}

float3 sampleDefaultBreathingBackdrop(float2 worldPx) {
    float3 col = float3(0.0157, 0.0275, 0.0510);
    col += evalOrb(worldPx, uOrbPos0, uOrbCol0);
    col += evalOrb(worldPx, uOrbPos1, uOrbCol1);
    col += evalOrb(worldPx, uOrbPos2, uOrbCol2);
    col += evalOrb(worldPx, uOrbPos3, uOrbCol3);
    col += evalOrb(worldPx, uOrbPos4, uOrbCol4);
    col += evalOrb(worldPx, uOrbPos5, uOrbCol5);

    if (uTouchEnergy > 0.005) {
        float touchR = max(uScreenSize.x * 0.42 * uTouchSpread, 48.0);
        float td = length(worldPx - uTouch) / touchR;
        float tFall = clamp(1.0 - td, 0.0, 1.0);
        float tSoft = tFall * tFall * (3.0 - 2.0 * tFall);
        col += mix(uAccent, uTouchColor, 0.45) * (tSoft * 0.34 * uTouchEnergy);
    }
    return col;
}

float2 snellDisplace(float3 N, float nIor, float opticalThickness) {
    float eta = 1.0 / nIor;
    float cosI = clamp(N.z, 0.08, 1.0);
    float sinT2 = eta * eta * max(0.0, 1.0 - cosI * cosI);
    float cosT = sqrt(max(0.02, 1.0 - sinT2));
    float3 R = float3(
        (eta * cosI - cosT) * N.x,
        (eta * cosI - cosT) * N.y,
        -eta + (eta * cosI - cosT) * N.z
    );
    float rz = min(R.z, -0.14);
    return (R.xy / (-rz)) * opticalThickness;
}

half4 main(float2 fragCoord) {
    float2 size = max(uSize, float2(2.0, 2.0));
    float2 halfSize = size * 0.5;
    float r = min(uCornerRadius, min(halfSize.x, halfSize.y));
    float2 localP = fragCoord - halfSize;
    float sdf = sdRoundBox(localP, halfSize, r);

    float edgeDist = max(-sdf, 0.0);
    float minSide = min(size.x, size.y);
    float meniscusW = clamp(minSide * 0.36, 16.0, 42.0);
    float u = clamp(edgeDist / meniscusW, 0.0, 1.0);
    float rim = 1.0 - u;
    float domeH = sqrt(max(0.015, 1.0 - rim * rim));
    float slope = rim / max(0.22, domeH);

    float2 eps = float2(1.4, 0.0);
    float2 outN = normalize(float2(
        sdRoundBox(localP + eps.xy, halfSize, r) - sdRoundBox(localP - eps.xy, halfSize, r),
        sdRoundBox(localP + eps.yx, halfSize, r) - sdRoundBox(localP - eps.yx, halfSize, r)
    ) + float2(0.0001, 0.0001));

    // Exact 3D glycerin dome normal
    float3 N = normalize(float3(outN * slope * (0.95 + 0.18 * uPressProgress), 1.0));
    float2 worldPos = uCardOrigin + fragCoord;

    // Convex center magnification + meniscus optical inversion via Snell's Law (n = 1.473)
    float2 normP = localP / max(halfSize, float2(1.0, 1.0));
    float2 magOffset = -normP * (minSide * 0.08) * domeH - outN * (edgeDist * 1.9 + 22.0) * pow(rim, 3.0);
    float thickness = 34.0 + 38.0 * pow(rim, 2.2) + 12.0 * uPressProgress;

    float3 cR = sampleDefaultBreathingBackdrop(worldPos + magOffset + snellDisplace(N, 1.466, thickness));
    float3 cG = sampleDefaultBreathingBackdrop(worldPos + magOffset + snellDisplace(N, 1.473, thickness));
    float3 cB = sampleDefaultBreathingBackdrop(worldPos + magOffset + snellDisplace(N, 1.484, thickness));
    float3 col = float3(cR.r, cG.g, cB.b);

    // Real Fresnel optics ONLY (zero neon glow, zero painted colored borders!)
    float3 lightDir = normalize(float3(-0.45, -0.70, 0.56));
    float3 halfVec = normalize(lightDir + float3(0.0, 0.0, 1.0));
    float specGlint = pow(clamp(dot(N, halfVec), 0.0, 1.0), 40.0) * (0.55 + 0.18 * uPressProgress);
    float tirEdgeDark = smoothstep(0.84, 1.0, rim) * 0.30;

    // Subtle internal caustic brightness where curved glycerin focuses ambient rays
    col *= (1.0 + 0.28 * pow(rim, 2.2) * (1.0 - tirEdgeDark));
    col *= (1.0 - tirEdgeDark);
    col += float3(1.0, 1.0, 1.0) * specGlint;

    // 100% crystal-clear transparent glycerin body (ultra-low tint so background shines straight through)
    float surfaceAlpha = clamp(0.42 + 0.44 * pow(rim, 1.6) + 0.10 * uOpacity, 0.36, 0.90);
    return half4(clamp(col, 0.0, 1.0) * surfaceAlpha, surfaceAlpha);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun createGlycerinContentRenderShader(): RuntimeShader? = try {
    RuntimeShader(GLYCERIN_CONTENT_RENDER_EFFECT_AGSL)
} catch (_: Throwable) {
    null
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun createTrueLiquidGlassSurfaceShader(): RuntimeShader? = try {
    RuntimeShader(TRUE_LIQUID_GLASS_SURFACE_AGSL)
} catch (_: Throwable) {
    null
}

/**
 * Updates the screen-wide glycerin `RuntimeShader` uniforms and builds a live Compose `RenderEffect`
 * that physically refracts, magnifies, bends, and inverts the actual app pixels underneath the
 * floating glycerin navigation bar, its sliding/dragged droplet, and the user's touch anywhere!
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun buildGlycerinContentRenderEffect(
    shader: RuntimeShader,
    widthPx: Float,
    heightPx: Float,
    contentOriginInWindow: Offset,
    opticalField: LiquidGlassOpticalField
): androidx.compose.ui.graphics.RenderEffect? {
    if (widthPx < 2f || heightPx < 2f) return null
    val hasNav = opticalField.navActive &&
        (opticalField.navRight - opticalField.navLeft) > 10f &&
        (opticalField.navBottom - opticalField.navTop) > 10f
    val hasTouch = opticalField.touchEnergy > 0.008f
    if (!hasNav && !hasTouch) return null

    return try {
        val ox = contentOriginInWindow.x
        val oy = contentOriginInWindow.y
        shader.setFloatUniform("uResolution", widthPx, heightPx)
        shader.setFloatUniform("uTime", opticalField.waveTime)
        shader.setFloatUniform(
            "uNavRect",
            opticalField.navLeft - ox,
            opticalField.navTop - oy,
            opticalField.navRight - ox,
            opticalField.navBottom - oy
        )
        shader.setFloatUniform("uNavActive", if (hasNav) 1f else 0f)
        shader.setFloatUniform(
            "uBubble",
            opticalField.navBubbleCenterX - ox,
            opticalField.navBubbleCenterY - oy,
            opticalField.navBubbleHalfW.coerceAtLeast(18f),
            opticalField.navBubbleHalfH.coerceAtLeast(18f)
        )
        shader.setFloatUniform("uBubbleStretch", opticalField.navBubbleStretch.coerceIn(0f, 0.45f))
        shader.setFloatUniform("uTouch", opticalField.touchX - ox, opticalField.touchY - oy)
        shader.setFloatUniform("uTouchVel", opticalField.touchVelX, opticalField.touchVelY)
        shader.setFloatUniform("uTouchEnergy", opticalField.touchEnergy.coerceIn(0f, 1f))
        RenderEffect.createRuntimeShaderEffect(shader, "uContent").asComposeRenderEffect()
    } catch (_: Throwable) {
        null
    }
}

/**
 * Draws the 100% transparent physical glycerin surface (before drawContent) for
 * `ThemeMode.TRUE_LIQUID_GLASS` with ZERO glowing borders.
 */
internal fun DrawScope.drawTrueLiquidGlassSurfaceBackdrop(
    cornerRadiusPx: Float,
    opacityFactor: Float,
    accentColor: Color,
    opticalField: LiquidGlassOpticalField,
    cardOriginInWindow: Offset,
    cachedShader: Any?,
    isEmphasized: Boolean = false,
    pressProgress: Float = 0f,
    isNavBarOverlay: Boolean = false
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = opticalField.frameTick

    val w = size.width.coerceAtLeast(1f)
    val h = size.height.coerceAtLeast(1f)
    val clampedRadius = cornerRadiusPx.coerceAtMost(minOf(w, h) * 0.5f)
    val effectivePress = if (isEmphasized) maxOf(pressProgress, 0.45f) else pressProgress

    // On Android 13+, when this surface is the floating BottomNavBar, the real pixel-refracting
    // RenderEffect underneath ALREADY draws the 100% transparent refracted, magnified, and
    // inverted glycerin capsule! Keep the overlay completely crystal-clear so real refracted
    // posters/text shine straight through with zero haze or glow.
    if (isNavBarOverlay && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.08f),
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.06f)
                )
            ),
            cornerRadius = CornerRadius(clampedRadius, clampedRadius)
        )
        return
    }

    var drewGpuShader = false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cachedShader is RuntimeShader) {
        try {
            cachedShader.setFloatUniform("uSize", w, h)
            cachedShader.setFloatUniform("uCardOrigin", cardOriginInWindow.x, cardOriginInWindow.y)
            cachedShader.setFloatUniform(
                "uScreenSize",
                opticalField.screenW.coerceAtLeast(1f),
                opticalField.screenH.coerceAtLeast(1f)
            )
            cachedShader.setFloatUniform("uCornerRadius", clampedRadius)
            cachedShader.setFloatUniform("uTime", opticalField.waveTime)
            cachedShader.setFloatUniform("uTouch", opticalField.touchX, opticalField.touchY)
            cachedShader.setFloatUniform("uTouchEnergy", opticalField.touchEnergy.coerceIn(0f, 1.2f))
            cachedShader.setFloatUniform("uTouchSpread", opticalField.touchSpread.coerceIn(0.6f, 1.8f))
            cachedShader.setFloatUniform(
                "uTouchColor",
                opticalField.touchPrimaryR,
                opticalField.touchPrimaryG,
                opticalField.touchPrimaryB
            )
            cachedShader.setFloatUniform("uPressProgress", effectivePress.coerceIn(0f, 1f))
            cachedShader.setFloatUniform("uOpacity", opacityFactor.coerceIn(0f, 1f))
            cachedShader.setFloatUniform("uAccent", accentColor.red, accentColor.green, accentColor.blue)

            for (i in 0 until 6) {
                val orb = opticalField.orbs[i]
                cachedShader.setFloatUniform("uOrbPos$i", orb.x, orb.y, orb.radius.coerceAtLeast(24f), 0f)
                cachedShader.setFloatUniform("uOrbCol$i", orb.r, orb.g, orb.b, orb.alpha.coerceIn(0f, 1f))
            }

            drawRoundRect(
                brush = ShaderBrush(cachedShader),
                cornerRadius = CornerRadius(clampedRadius, clampedRadius)
            )
            drewGpuShader = true
        } catch (_: Throwable) {
            drewGpuShader = false
        }
    }

    if (!drewGpuShader) {
        // API < 33 / Robolectric fallback: 100% transparent crystal glycerin lens (zero milky haze)
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.08f + 0.04f * effectivePress),
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.08f)
                )
            ),
            cornerRadius = CornerRadius(clampedRadius, clampedRadius)
        )
    }

    // Subtle localized overhead water-droplet specular crescent (pure physical light reflection, zero glow)
    val crescentH = (h * 0.34f).coerceIn(8f, 28.dp.toPx())
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.14f + 0.06f * effectivePress).coerceIn(0f, 0.22f)),
                Color.Transparent
            ),
            startY = 0f,
            endY = crescentH
        ),
        topLeft = Offset(2.dp.toPx(), 1.dp.toPx()),
        size = Size((w - 4.dp.toPx()).coerceAtLeast(0f), crescentH),
        cornerRadius = CornerRadius(clampedRadius, clampedRadius)
    )
}

/**
 * Draws ONLY a razor-subtle physical glycerin Fresnel contact rim (ZERO glowing edges, ZERO
 * neon strokes, ZERO colored rim halos!) strictly for `ThemeMode.TRUE_LIQUID_GLASS`.
 */
internal fun DrawScope.drawTrueLiquidGlassOpticalRim(
    cornerRadiusPx: Float,
    strokeWidthPx: Float,
    opacityFactor: Float,
    sweepAngleDeg: Float,
    breathPulse: Float,
    accentColor: Color,
    opticalField: LiquidGlassOpticalField,
    cardOriginInWindow: Offset,
    pressProgress: Float = 0f
) {
    val w = size.width.coerceAtLeast(1f)
    val h = size.height.coerceAtLeast(1f)
    val clampedRadius = cornerRadiusPx.coerceAtMost(minOf(w, h) * 0.5f)

    // Subtle directional overhead light vector that shifts slightly with finger proximity
    val touchLocal = Offset(
        x = opticalField.touchX - cardOriginInWindow.x,
        y = opticalField.touchY - cardOriginInWindow.y
    )
    val touchShift = (opticalField.touchEnergy * 0.24f + pressProgress * 0.20f).coerceIn(0f, 0.36f)
    val touchRad = atan2((touchLocal.y - h * 0.5f).toDouble(), (touchLocal.x - w * 0.5f).toDouble())
    val baseLightRad = Math.toRadians(-135.0)
    val lightRad = baseLightRad * (1.0 - touchShift) + touchRad * touchShift

    val cosL = cos(lightRad).toFloat()
    val sinL = sin(lightRad).toFloat()
    val cx = w * 0.5f
    val cy = h * 0.5f
    val reach = size.maxDimension * 0.72f
    val lightStart = Offset(cx + cosL * reach, cy + sinL * reach)
    val lightEnd = Offset(cx - cosL * reach, cy - sinL * reach)

    // 1. Physical total-internal-reflection dark meniscus contact shadow (hairline, zero glow)
    val darkRimW = 1.25.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.Transparent,
                Color.Black.copy(alpha = 0.16f),
                Color.Black.copy(alpha = 0.30f)
            ),
            start = lightStart,
            end = lightEnd
        ),
        topLeft = Offset(darkRimW * 0.5f, darkRimW * 0.5f),
        size = Size((w - darkRimW).coerceAtLeast(0f), (h - darkRimW).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(clampedRadius, clampedRadius),
        style = Stroke(width = darkRimW)
    )

    // 2. Crisp physical Fresnel light catch strictly along the curved top-left lip (no glow halo)
    val specW = 0.85.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.34f + 0.12f * pressProgress).coerceIn(0f, 0.48f)),
                Color.White.copy(alpha = 0.10f),
                Color.Transparent,
                Color.White.copy(alpha = 0.12f)
            ),
            start = lightStart,
            end = lightEnd
        ),
        topLeft = Offset(specW * 0.5f, specW * 0.5f),
        size = Size((w - specW).coerceAtLeast(0f), (h - specW).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(clampedRadius, clampedRadius),
        style = Stroke(width = specW)
    )
}

/**
 * Draws the 100% transparent physical glycerin sliding/dragged droplet overlay inside the floating
 * capsule navigation bar (ZERO glowing edges! Only pure Fresnel meniscus depth & crisp water glint,
 * letting the real GPU-refracted & magnified pixels underneath shine straight through).
 */
internal fun DrawScope.drawTrueLiquidGlassBubbleLens(
    accentColor: Color,
    stretchImpulse: Float
) {
    val w = size.width.coerceAtLeast(1f)
    val h = size.height.coerceAtLeast(1f)
    val rPx = h * 0.5f

    // 1. Ultra-clear transparent glycerin dome specular crescent (pure ceiling light catch, zero milky fill)
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.24f + 0.08f * stretchImpulse).coerceIn(0f, 0.34f)),
                Color.White.copy(alpha = 0.04f),
                Color.Transparent,
                Color.Black.copy(alpha = 0.10f)
            ),
            startY = 0f,
            endY = h
        ),
        topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
        size = Size((w - 2.dp.toPx()).coerceAtLeast(0f), (h - 2.dp.toPx()).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(rPx, rPx)
    )

    // 2. Subtle dark total-internal-reflection droplet contact perimeter (zero colored glow)
    val darkW = 1.2.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.Transparent,
                Color.Black.copy(alpha = 0.22f),
                Color.Black.copy(alpha = 0.32f)
            ),
            start = Offset(0f, 0f),
            end = Offset(w, h)
        ),
        topLeft = Offset(darkW * 0.5f, darkW * 0.5f),
        size = Size((w - darkW).coerceAtLeast(0f), (h - darkW).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(rPx, rPx),
        style = Stroke(width = darkW)
    )

    // 3. Razor-thin overhead Fresnel glint on top-left curve of the glycerin drop
    val specW = 0.9.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.54f),
                Color.White.copy(alpha = 0.14f),
                Color.Transparent,
                Color.White.copy(alpha = 0.22f)
            ),
            start = Offset(0f, 0f),
            end = Offset(w, h)
        ),
        topLeft = Offset(specW * 0.5f, specW * 0.5f),
        size = Size((w - specW).coerceAtLeast(0f), (h - specW).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(rPx, rPx),
        style = Stroke(width = specW)
    )
}
