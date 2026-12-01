package com.example.ui.components

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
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
 * Checks Android's system reduced-motion accessibility preference (`ANIMATOR_DURATION_SCALE == 0f`).
 */
internal fun isReducedMotionEnabled(context: Context): Boolean = try {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    ) == 0f
} catch (_: Throwable) {
    false
}

/**
 * APPLE WWDC25-INSPIRED "H2O" TRUE OPTICAL LIQUID GLASS SCREEN RENDER EFFECT (Android 13+ AGSL):
 * Operates directly on the live composited screen pixels (`uniform shader uContent;` — movie
 * posters, cards, titles, lists, and breathing background lights) strictly when `ThemeMode.H2O`
 * is active:
 *
 * 1. Floating H2O Capsule Navigation Bar (`uNavRect`):
 *    - Ultra-clear center with subtle adaptive convex lens magnification (~1.14x).
 *    - Realistic curved-bevel refraction around the rounded perimeter via 3D Snell's Law
 *      (n_H2O = 1.333 with crystal edge dispersion nR=1.324, nG=1.333, nB=1.348) so movie posters,
 *      gradients, and text visibly bend and curve cleanly around the rounded edges.
 *    - Physically-based Schlick Fresnel (transparent center -> luminous grazing-angle edge contour)
 *      with curved internal reflections and moving directional specular light.
 * 2. Gliding & Morphing H2O Droplet Indicator (`uBubble` + `uPrevBubble`):
 *    - Smooth-minimum (metaball) liquid fusion neck when transitioning or dragging between tabs,
 *      with localized convex magnification (~1.26x) and travelling specular highlight.
 * 3. Interactive Localized H2O Touch Lens (`uTouch`, `uTouchVel`, `uTouchEnergy`):
 *    - Subtle elastic liquid lens deformation and responsive moving specular reflection wherever
 *      the user touches or drags across the interface (gracefully simplified under reduced motion).
 */
internal const val H2O_CONTENT_RENDER_EFFECT_AGSL = """
uniform shader uContent;
uniform float2 uResolution;
uniform float uTime;
uniform float4 uNavRect;         // (left, top, right, bottom) in content-local px
uniform float uNavActive;        // 1.0 when bottom nav capsule is visible
uniform float4 uBubble;          // (centerX, centerY, halfW, halfH)
uniform float uPrevBubbleX;      // trailing droplet center X for liquid metaball morphing
uniform float uBubbleStretch;    // velocity-linked elastic stretch (0.0..0.38)
uniform float2 uTouch;           // finger position in content-local px
uniform float2 uTouchVel;        // finger drag velocity in px
uniform float uTouchEnergy;      // 0.0..1.0 touch presence
uniform float uReducedMotion;    // 1.0 when system reduced motion is active

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r, r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

// Polynomial smooth minimum for organic liquid droplet fusion neck (WWDC25 Liquid Glass morph)
float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / max(k, 0.001), 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

// 2D procedural FBM noise displacement map simulating viscous glycerin optical micro-undulations
float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float valueNoise2D(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbmNoise2D(float2 p) {
    float v = 0.0;
    float amp = 0.55;
    for (int k = 0; k < 3; k++) {
        v += amp * valueNoise2D(p);
        p = p * 2.03 + float2(17.1, 31.7);
        amp *= 0.5;
    }
    return v;
}

float2 glycerinNoiseDisplacement(float2 p, float t, float edgeWeight) {
    float2 flow = float2(t * 0.16, -t * 0.11);
    float2 q = p * 0.022 + flow;
    float e = 0.08;
    float n0 = fbmNoise2D(q);
    float nx = fbmNoise2D(q + float2(e, 0.0)) - n0;
    float ny = fbmNoise2D(q + float2(0.0, e)) - n0;
    float2 grad = float2(nx, ny) / e;
    return grad * (0.28 + 1.15 * edgeWeight);
}

// 3D Snell's Law transmitted displacement for thick optical glycerin (n = 1.473, incident I=(0,0,-1))
float2 snellOffset(float3 N, float ior, float depth) {
    float eta = 1.0 / ior;
    float cosI = clamp(N.z, 0.12, 1.0);
    float sinT2 = eta * eta * max(0.0, 1.0 - cosI * cosI);
    float cosT = sqrt(max(0.04, 1.0 - sinT2));
    float3 R = float3(
        (eta * cosI - cosT) * N.x,
        (eta * cosI - cosT) * N.y,
        -eta + (eta * cosI - cosT) * N.z
    );
    float rz = min(R.z, -0.18);
    return (R.xy / (-rz)) * depth;
}

// Schlick Fresnel approximation for dense optical glycerin (n = 1.473 -> F0 ~ 0.037)
float schlickFresnel(float cosTheta) {
    float x = clamp(1.0 - cosTheta, 0.0, 1.0);
    float x2 = x * x;
    return 0.037 + 0.963 * (x2 * x2 * x);
}

half4 sampleH2OOptical(
    float2 pos,
    float2 magOffset,
    float2 noiseDisp,
    float3 N,
    float depth,
    float dispersionWeight,
    float2 res
) {
    // Thick glycerin refractive index n = 1.473 with physical chromatic edge dispersion
    float2 dG = snellOffset(N, 1.473, depth) + noiseDisp;
    float2 dR = mix(dG, snellOffset(N, 1.462, depth * 1.10) + noiseDisp * 0.92, dispersionWeight);
    float2 dB = mix(dG, snellOffset(N, 1.488, depth * 1.10) + noiseDisp * 1.08, dispersionWeight);

    float2 pR = clamp(pos + magOffset + dR, float2(1.0, 1.0), res - float2(1.0, 1.0));
    float2 pG = clamp(pos + magOffset + dG, float2(1.0, 1.0), res - float2(1.0, 1.0));
    float2 pB = clamp(pos + magOffset + dB, float2(1.0, 1.0), res - float2(1.0, 1.0));

    half4 sR = uContent.eval(pR);
    half4 sG = uContent.eval(pG);
    half4 sB = uContent.eval(pB);
    return half4(sR.r, sG.g, sB.b, sG.a);
}

float evalBubbleMorphSdf(float2 p, float4 bubble, float prevX, float stretch) {
    float2 bHalf = max(bubble.zw, float2(16.0, 16.0));
    float2 mainHalf = float2(bHalf.x * (1.0 + stretch * 0.62), bHalf.y * (1.0 - stretch * 0.14));
    float mainR = min(mainHalf.x, mainHalf.y);
    float dMain = sdRoundBox(p - bubble.xy, mainHalf, mainR);

    float travelDist = abs(bubble.x - prevX);
    if (travelDist > 3.0) {
        float trailFrac = clamp(travelDist / 96.0, 0.0, 1.0);
        float2 trailCenter = float2(mix(bubble.x, prevX, 0.52), bubble.y);
        float2 trailHalf = float2(bHalf.x * (0.64 + 0.18 * trailFrac), bHalf.y * (0.74 + 0.10 * trailFrac));
        float trailR = min(trailHalf.x, trailHalf.y);
        float dTrail = sdRoundBox(p - trailCenter, trailHalf, trailR);
        return smin(dMain, dTrail, 14.0 + 10.0 * trailFrac);
    }
    return dMain;
}

half4 main(float2 fragCoord) {
    float2 res = max(uResolution, float2(2.0, 2.0));
    float2 totalMag = float2(0.0, 0.0);
    float3 accumN = float3(0.0, 0.0, 1.0);
    float opticalDepth = 0.0;
    float dispersionW = 0.0;
    float fresnelRim = 0.0;
    float specHighlight = 0.0;
    float innerShadow = 0.0;
    float inGlass = 0.0;

    // Overhead Apple studio directional light subtly attracted toward active touch/movement
    float2 touchNorm = (uTouch - res * 0.5) / max(res, float2(1.0, 1.0));
    float3 lightDir = normalize(float3(
        -0.38 + touchNorm.x * 0.22 * uTouchEnergy,
        -0.72 + touchNorm.y * 0.16 * uTouchEnergy,
        0.58
    ));
    float3 halfVec = normalize(lightDir + float3(0.0, 0.0, 1.0));

    // -------------------------------------------------------------------------
    // 1. FLOATING H2O LIQUID GLASS CAPSULE NAVIGATION BAR
    // -------------------------------------------------------------------------
    if (uNavActive > 0.5 && (uNavRect.z - uNavRect.x) > 10.0 && (uNavRect.w - uNavRect.y) > 10.0) {
        float2 navCenter = (uNavRect.xy + uNavRect.zw) * 0.5;
        float2 navHalf = (uNavRect.zw - uNavRect.xy) * 0.5;
        float navR = min(navHalf.x, navHalf.y);
        float2 localP = fragCoord - navCenter;
        float sdf = sdRoundBox(localP, navHalf, navR);

        if (sdf < 0.0) {
            inGlass = 1.0;
            float edgeDist = -sdf;
            float bevelW = clamp(navHalf.y * 0.56, 16.0, 38.0);
            float u = clamp(edgeDist / bevelW, 0.0, 1.0);
            // Smooth optical dome profile: crystal-clear flat-convex center, curved edge bevel
            float rim = 1.0 - u;
            float domeH = sqrt(max(0.02, 1.0 - rim * rim));
            float slope = (rim * rim) / max(0.28, domeH);

            float2 eps = float2(1.2, 0.0);
            float2 outN = normalize(float2(
                sdRoundBox(localP + eps.xy, navHalf, navR) - sdRoundBox(localP - eps.xy, navHalf, navR),
                sdRoundBox(localP + eps.yx, navHalf, navR) - sdRoundBox(localP - eps.yx, navHalf, navR)
            ) + float2(0.0001, 0.0001));

            float2 nGrad = glycerinNoiseDisplacement(fragCoord, uTime, pow(rim, 1.6));
            float3 navN = normalize(float3(outN * slope * 0.96 + nGrad * 0.14, 1.0));
            accumN = navN;

            // Thick glycerin convex magnification in center + strong curved-edge ray bending
            float2 normCenter = localP / max(navHalf, float2(1.0, 1.0));
            totalMag += float2(-normCenter.x * 7.5, -normCenter.y * 11.0) * domeH;
            totalMag += -outN * (edgeDist * 1.12 + 18.0) * pow(rim, 2.4);

            opticalDepth = 26.0 + 36.0 * pow(rim, 1.85);
            dispersionW = smoothstep(0.32, 0.98, rim) * 0.92;

            // Physically-based Schlick Fresnel grazing-angle rim & opposing internal caustic reflection (zero outer glow)
            float fVal = schlickFresnel(clamp(navN.z, 0.0, 1.0));
            float dirCatch = clamp(dot(outN, float2(-0.62, -0.78)), 0.0, 1.0);
            float oppBounce = clamp(dot(outN, float2(0.62, 0.78)), 0.0, 1.0);
            fresnelRim = max(fresnelRim, fVal * (0.16 + 0.48 * dirCatch + 0.28 * oppBounce) * smoothstep(0.46, 0.98, rim));
            specHighlight = max(specHighlight, pow(clamp(dot(navN, halfVec), 0.0, 1.0), 48.0) * 0.38);
            innerShadow = max(innerShadow, oppBounce * smoothstep(0.65, 1.0, rim) * 0.14);
        }

        // ---------------------------------------------------------------------
        // 2. FLUID MORPHING H2O DROPLET INDICATOR INSIDE THE NAVIGATION CAPSULE
        // ---------------------------------------------------------------------
        float bSdf = evalBubbleMorphSdf(fragCoord, uBubble, uPrevBubbleX, uBubbleStretch);
        if (bSdf < 0.0) {
            inGlass = 1.0;
            float bEdge = -bSdf;
            float bBevelW = max(uBubble.w * 0.72, 16.0);
            float bu = clamp(bEdge / bBevelW, 0.0, 1.0);
            float bRim = 1.0 - bu;
            float bDome = sqrt(max(0.02, 1.0 - bRim * bRim));
            float bSlope = (bRim * bRim) / max(0.24, bDome);

            float2 eps = float2(1.15, 0.0);
            float2 bOutN = normalize(float2(
                evalBubbleMorphSdf(fragCoord + eps.xy, uBubble, uPrevBubbleX, uBubbleStretch) -
                    evalBubbleMorphSdf(fragCoord - eps.xy, uBubble, uPrevBubbleX, uBubbleStretch),
                evalBubbleMorphSdf(fragCoord + eps.yx, uBubble, uPrevBubbleX, uBubbleStretch) -
                    evalBubbleMorphSdf(fragCoord - eps.yx, uBubble, uPrevBubbleX, uBubbleStretch)
            ) + float2(0.0001, 0.0001));

            float3 bN = normalize(float3(bOutN * bSlope * 1.02, 1.0));
            accumN = normalize(mix(accumN, bN, 0.80));

            // Refined lens magnification (~1.26x) inside active liquid glass pill
            float2 bLocal = fragCoord - uBubble.xy;
            float2 bNorm = bLocal / max(uBubble.zw, float2(1.0, 1.0));
            totalMag += -bNorm * float2(12.0, 10.5) * bDome;
            totalMag += -bOutN * (bEdge * 1.10 + 16.0) * pow(bRim, 2.6);
            opticalDepth = max(opticalDepth, 30.0 + 32.0 * pow(bRim, 1.9));
            dispersionW = max(dispersionW, smoothstep(0.32, 0.98, bRim) * 0.95);

            float bf = schlickFresnel(clamp(bN.z, 0.0, 1.0));
            float bTopCatch = clamp(dot(bOutN, float2(-0.55, -0.83)), 0.0, 1.0);
            float bBotBounce = clamp(dot(bOutN, float2(0.55, 0.83)), 0.0, 1.0);
            fresnelRim = max(fresnelRim, bf * (0.24 + 0.62 * bTopCatch + 0.36 * bBotBounce) * smoothstep(0.36, 0.98, bRim));
            specHighlight = max(specHighlight, pow(clamp(dot(bN, halfVec), 0.0, 1.0), 36.0) * 0.56);
        }
    }

    // -------------------------------------------------------------------------
    // 3. LOCALIZED INTERACTIVE H2O LIQUID TOUCH DEFORMATION (REFINED & ELASTIC)
    // -------------------------------------------------------------------------
    if (uTouchEnergy > 0.008 && uReducedMotion < 0.5) {
        float2 dTouch = fragCoord - uTouch;
        float velMag = clamp(length(uTouchVel), 0.0, 40.0);
        float2 velDir = velMag > 0.5 ? (uTouchVel / velMag) : float2(1.0, 0.0);
        float2 perpDir = float2(-velDir.y, velDir.x);
        float stretch = 1.0 + (velMag / 40.0) * 0.24;
        float2 warped = float2(dot(dTouch, velDir) / stretch, dot(dTouch, perpDir) * sqrt(stretch));

        float lensR = (96.0 + 18.0 * uTouchEnergy) * (0.62 + 0.38 * uTouchEnergy);
        float rNorm = length(warped) / max(lensR, 12.0);

        if (rNorm < 1.0) {
            inGlass = 1.0;
            // Subtle liquid capillary propagation wave (restrained, physically damped)
            float wave = sin(rNorm * 11.0 - uTime * 6.8) * 0.028 * (1.0 - rNorm) * uTouchEnergy;
            float rEff = clamp(rNorm + wave, 0.0, 0.996);
            float tDome = sqrt(max(0.02, 1.0 - rEff * rEff));
            float tSlope = (rEff * rEff / max(0.24, tDome)) * uTouchEnergy;
            float envelope = smoothstep(1.0, 0.12, rNorm);

            float2 tOutN = length(dTouch) > 0.5 ? normalize(dTouch) : float2(0.0, -1.0);
            float3 tN = normalize(float3(tOutN * tSlope * 0.86, 1.0));
            accumN = normalize(mix(accumN, tN, clamp(uTouchEnergy * 0.78 * envelope, 0.0, 1.0)));

            // Gentle convex magnification + smooth perimeter blending back into undistorted background
            totalMag += -dTouch * (0.20 * tDome * envelope * uTouchEnergy);
            opticalDepth = max(opticalDepth, (26.0 + 20.0 * pow(rEff, 2.0)) * envelope * uTouchEnergy);
            dispersionW = max(dispersionW, smoothstep(0.55, 0.95, rEff) * envelope * 0.65 * uTouchEnergy);

            float tf = schlickFresnel(clamp(tN.z, 0.0, 1.0));
            fresnelRim = max(fresnelRim, tf * 0.22 * smoothstep(0.58, 0.96, rEff) * (1.0 - smoothstep(0.95, 1.0, rEff)) * uTouchEnergy);
            specHighlight = max(specHighlight, pow(clamp(dot(tN, halfVec), 0.0, 1.0), 40.0) * 0.36 * envelope * uTouchEnergy);
        }
    }

    if (inGlass < 0.5) {
        return uContent.eval(fragCoord);
    }

    float2 noiseDisp = glycerinNoiseDisplacement(fragCoord, uTime, dispersionW) * (4.2 + 5.8 * dispersionW);
    half4 refracted = sampleH2OOptical(fragCoord, totalMag, noiseDisp, accumN, opticalDepth, dispersionW, res);
    // Pure optical glycerin refraction + subtle Fresnel contour (ZERO outer glow)
    half3 col = refracted.rgb * half(1.0 - innerShadow);
    half3 rimTint = mix(half3(1.0, 1.0, 1.0), clamp(refracted.rgb * half(1.55) + half3(0.20), half3(0.0), half3(1.0)), half(0.35));
    col += rimTint * half(fresnelRim) + half3(specHighlight);
    return half4(clamp(col, half3(0.0), half3(1.0)), refracted.a);
}
"""

/**
 * APPLE WWDC25-INSPIRED "H2O" OPTICAL COMPONENT SURFACE SHADER (Android 13+ AGSL):
 * Applied to `GlassCard`, `GlassPillButton`, and `GlassIconButton` strictly when `ThemeMode.H2O`
 * is active:
 * - Crystal-clear transparent optical center (NO milky frosting, NO thick white borders!).
 * - Real Snell's Law curved-bevel refraction & adaptive magnification over live ambient light orbs.
 * - Environmental color pickup: reflections subtly inherit colors from whatever sits behind the glass.
 * - Localized WWDC25 touch illumination & surface curvature response right at the user's touch point.
 * - Physically-based Schlick Fresnel grazing-angle luminous rim & internal caustic reflection.
 */
internal const val H2O_SURFACE_AGSL = """
uniform float2 uSize;
uniform float2 uCardOrigin;
uniform float2 uScreenSize;
uniform float uCornerRadius;
uniform float uTime;
uniform float2 uTouch;           // global finger position in window px
uniform float uTouchEnergy;
uniform float uTouchSpread;
uniform float3 uTouchColor;
uniform float2 uLocalTouch;      // exact localized touch coordinate inside this component (px)
uniform float uLocalTouchEnergy; // 0.0..1.0 localized elastic deformation & specular light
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

float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float valueNoise2D(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbmNoise2D(float2 p) {
    float v = 0.0;
    float amp = 0.55;
    for (int k = 0; k < 3; k++) {
        v += amp * valueNoise2D(p);
        p = p * 2.03 + float2(17.1, 31.7);
        amp *= 0.5;
    }
    return v;
}

float2 glycerinNoiseDisplacement(float2 p, float t, float edgeWeight) {
    float2 q = p * 0.020 + float2(t * 0.14, -t * 0.10);
    float e = 0.08;
    float n0 = fbmNoise2D(q);
    float nx = fbmNoise2D(q + float2(e, 0.0)) - n0;
    float ny = fbmNoise2D(q + float2(0.0, e)) - n0;
    return (float2(nx, ny) / e) * (0.25 + 1.10 * edgeWeight);
}

float3 evalOrb(float2 worldPx, float4 posRad, float4 colAlpha) {
    float rad = max(posRad.z, 24.0);
    float d = length(worldPx - posRad.xy) / rad;
    float falloff = clamp(1.0 - d, 0.0, 1.0);
    float soft = falloff * falloff * (3.0 - 2.0 * falloff);
    return colAlpha.rgb * (soft * colAlpha.a * 1.45);
}

float3 sampleEnvironment(float2 worldPx) {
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
        col += mix(uAccent, uTouchColor, 0.48) * (tSoft * 0.24 * uTouchEnergy);
    }
    return col;
}

float2 snellOffset(float3 N, float ior, float depth) {
    float eta = 1.0 / ior;
    float cosI = clamp(N.z, 0.12, 1.0);
    float sinT2 = eta * eta * max(0.0, 1.0 - cosI * cosI);
    float cosT = sqrt(max(0.04, 1.0 - sinT2));
    float3 R = float3(
        (eta * cosI - cosT) * N.x,
        (eta * cosI - cosT) * N.y,
        -eta + (eta * cosI - cosT) * N.z
    );
    float rz = min(R.z, -0.18);
    return (R.xy / (-rz)) * depth;
}

float schlickFresnel(float cosTheta) {
    float x = clamp(1.0 - cosTheta, 0.0, 1.0);
    float x2 = x * x;
    return 0.037 + 0.963 * (x2 * x2 * x);
}

half4 main(float2 fragCoord) {
    float2 size = max(uSize, float2(2.0, 2.0));
    float2 halfSize = size * 0.5;
    float r = min(uCornerRadius, min(halfSize.x, halfSize.y));
    float2 localP = fragCoord - halfSize;
    float sdf = sdRoundBox(localP, halfSize, r);

    float edgeDist = max(-sdf, 0.0);
    float minSide = min(size.x, size.y);
    float bevelW = clamp(minSide * 0.34, 14.0, 36.0);
    float u = clamp(edgeDist / bevelW, 0.0, 1.0);
    float rim = 1.0 - u;
    float domeH = sqrt(max(0.02, 1.0 - rim * rim));
    float slope = (rim * rim) / max(0.26, domeH);

    float2 eps = float2(1.3, 0.0);
    float2 outN = normalize(float2(
        sdRoundBox(localP + eps.xy, halfSize, r) - sdRoundBox(localP - eps.xy, halfSize, r),
        sdRoundBox(localP + eps.yx, halfSize, r) - sdRoundBox(localP - eps.yx, halfSize, r)
    ) + float2(0.0001, 0.0001));

    // Localized liquid deformation normal around finger contact point (WWDC25 interactive glass)
    float2 localTouchDelta = fragCoord - uLocalTouch;
    float localTouchR = clamp(minSide * 0.95, 54.0, 165.0);
    float tdNorm = length(localTouchDelta) / localTouchR;
    float touchEnv = smoothstep(1.0, 0.0, tdNorm) * uLocalTouchEnergy;
    float2 touchTilt = (length(localTouchDelta) > 0.5 ? normalize(localTouchDelta) : float2(0.0, -1.0)) *
        (sin(clamp(tdNorm, 0.0, 1.0) * 3.14159) * 0.32 * uLocalTouchEnergy);

    float2 worldPos = uCardOrigin + fragCoord;
    float2 noiseGrad = glycerinNoiseDisplacement(worldPos, uTime, pow(rim, 1.55));
    float3 N = normalize(float3(
        outN * slope * (0.94 + 0.16 * uPressProgress) + touchTilt + noiseGrad * 0.14,
        1.0
    ));

    // Thick glycerin adaptive magnification in center + curved bevel refraction + FBM noise displacement
    float2 normP = localP / max(halfSize, float2(1.0, 1.0));
    float2 magOffset = -normP * (minSide * 0.072) * domeH - outN * (edgeDist * 1.05 + 16.0) * pow(rim, 2.4);
    float depth = 26.0 + 36.0 * pow(rim, 1.95) + 9.0 * uPressProgress;
    float dispW = smoothstep(0.34, 0.98, rim) * 0.92;
    float2 noiseDisp = noiseGrad * (5.5 + 8.5 * pow(rim, 1.5));

    float2 dG = snellOffset(N, 1.473, depth) + noiseDisp;
    float2 dR = mix(dG, snellOffset(N, 1.462, depth * 1.10) + noiseDisp * 0.92, dispW);
    float2 dB = mix(dG, snellOffset(N, 1.488, depth * 1.10) + noiseDisp * 1.08, dispW);

    float3 cR = sampleEnvironment(worldPos + magOffset + dR);
    float3 cG = sampleEnvironment(worldPos + magOffset + dG);
    float3 cB = sampleEnvironment(worldPos + magOffset + dB);
    float3 col = float3(cR.r, cG.g, cB.b);

    // Dynamic directional studio light + moving light streak that responds to touch position
    float2 touchLightOffset = (uLocalTouch - halfSize) / max(halfSize, float2(1.0, 1.0));
    float3 lightDir = normalize(float3(
        -0.44 + touchLightOffset.x * 0.34 * uLocalTouchEnergy,
        -0.68 + touchLightOffset.y * 0.28 * uLocalTouchEnergy,
        0.58
    ));
    float3 halfVec = normalize(lightDir + float3(0.0, 0.0, 1.0));

    float fVal = schlickFresnel(clamp(N.z, 0.0, 1.0));
    float topCatch = clamp(dot(outN, float2(-0.60, -0.80)), 0.0, 1.0);
    float oppBounce = clamp(dot(outN, float2(0.60, 0.80)), 0.0, 1.0);
    float fresnelRim = fVal * (0.14 + 0.44 * topCatch + 0.26 * oppBounce) * smoothstep(0.48, 0.98, rim);
    float specGlint = pow(clamp(dot(N, halfVec), 0.0, 1.0), 46.0) * (0.36 + 0.20 * uPressProgress);

    // Restrained localized refractive highlight under finger contact (no outer glow)
    float localSpec = pow(touchEnv, 2.2) * 0.16;

    // Subtle internal curved light streak along top bevel
    float topArc = smoothstep(0.50, 0.96, rim) * topCatch * 0.12;

    // Subtle inner depth shadow on bottom-right edge
    float innerDepth = oppBounce * smoothstep(0.68, 1.0, rim) * 0.18;

    // Environmental tint pickup along Fresnel contour
    float3 envRimTint = mix(float3(1.0, 1.0, 1.0), clamp(col * 2.0 + float3(0.24), 0.0, 1.0), 0.35);

    col *= (1.0 - innerDepth);
    col += envRimTint * (fresnelRim + topArc);
    col += float3(1.0, 1.0, 1.0) * (specGlint + localSpec);

    // Crystal-clear glycerin transparency (NEVER milky, ZERO outer glow)
    float baseBodyAlpha = clamp(0.26 + 0.24 * uOpacity, 0.18, 0.56);
    float surfaceAlpha = clamp(baseBodyAlpha + 0.38 * pow(rim, 1.65) + localSpec * 0.35, 0.20, 0.88);
    return half4(clamp(col, 0.0, 1.0) * surfaceAlpha, surfaceAlpha);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun createH2OContentRenderShader(): RuntimeShader? = try {
    RuntimeShader(H2O_CONTENT_RENDER_EFFECT_AGSL)
} catch (_: Throwable) {
    null
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun createH2OSurfaceShader(): RuntimeShader? = try {
    RuntimeShader(H2O_SURFACE_AGSL)
} catch (_: Throwable) {
    null
}

/**
 * Builds the live GPU `RenderEffect` for `ThemeMode.H2O` (Apple WWDC25-inspired optical Liquid
 * Glass), refracting, magnifying, and bending real app pixels behind the floating capsule dock,
 * its morphing liquid droplet indicator, and the user's localized touch.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun buildH2OContentRenderEffect(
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
    val hasTouch = opticalField.touchEnergy > 0.008f && !opticalField.reducedMotion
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
        shader.setFloatUniform("uPrevBubbleX", opticalField.navPrevBubbleCenterX - ox)
        shader.setFloatUniform("uBubbleStretch", opticalField.navBubbleStretch.coerceIn(0f, 0.38f))
        shader.setFloatUniform("uTouch", opticalField.touchX - ox, opticalField.touchY - oy)
        shader.setFloatUniform("uTouchVel", opticalField.touchVelX, opticalField.touchVelY)
        shader.setFloatUniform("uTouchEnergy", opticalField.touchEnergy.coerceIn(0f, 1f))
        shader.setFloatUniform("uReducedMotion", if (opticalField.reducedMotion) 1f else 0f)
        RenderEffect.createRuntimeShaderEffect(shader, "uContent").asComposeRenderEffect()
    } catch (_: Throwable) {
        null
    }
}

/**
 * Draws the `ThemeMode.H2O` optical Liquid Glass surface backdrop (before `drawContent()`):
 * - On Android 13+ when `isNavBarOverlay = true`, leaves the interior ultra-clear so the live
 *   `H2O_CONTENT_RENDER_EFFECT_AGSL` refracted movie posters/cards/background shine cleanly through.
 * - For all other cards, search bars, pills, and circular icon buttons, runs `H2O_SURFACE_AGSL`
 *   (or a crisp multi-layered optical glass fallback on API < 33).
 */
internal fun DrawScope.drawH2OSurfaceBackdrop(
    cornerRadiusPx: Float,
    opacityFactor: Float,
    accentColor: Color,
    opticalField: LiquidGlassOpticalField,
    cardOriginInWindow: Offset,
    cachedShader: Any?,
    localTouchPos: Offset,
    localTouchEnergy: Float,
    isEmphasized: Boolean = false,
    pressProgress: Float = 0f,
    isNavBarOverlay: Boolean = false
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = opticalField.frameTick

    val w = size.width.coerceAtLeast(1f)
    val h = size.height.coerceAtLeast(1f)
    val clampedRadius = cornerRadiusPx.coerceAtMost(minOf(w, h) * 0.5f)
    val effectivePress = if (isEmphasized) maxOf(pressProgress, 0.38f) else pressProgress

    if (isNavBarOverlay && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        // Ultra-clear optical veil letting real GPU-refracted pixels shine straight through
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.11f),
                    Color.White.copy(alpha = 0.02f),
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.07f)
                )
            ),
            cornerRadius = CornerRadius(clampedRadius, clampedRadius)
        )
        return
    }

    var drewGpu = false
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
            cachedShader.setFloatUniform("uLocalTouch", localTouchPos.x, localTouchPos.y)
            cachedShader.setFloatUniform("uLocalTouchEnergy", localTouchEnergy.coerceIn(0f, 1f))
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
            drewGpu = true
        } catch (_: Throwable) {
            drewGpu = false
        }
    }

    if (!drewGpu) {
        // API < 33 / Robolectric optical fallback: crystal-clear dimensional glass (not milky frost)
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF1A283A).copy(alpha = (0.28f + 0.14f * opacityFactor).coerceIn(0.18f, 0.46f)),
                    Color(0xFF0A1220).copy(alpha = (0.22f + 0.16f * opacityFactor).coerceIn(0.14f, 0.42f)),
                    Color(0xFF060B14).copy(alpha = (0.34f + 0.18f * opacityFactor).coerceIn(0.22f, 0.54f))
                )
            ),
            cornerRadius = CornerRadius(clampedRadius, clampedRadius)
        )
    }

    // Restrained curved internal reflection crescent along top bevel (follows component geometry)
    val bevelArcH = (h * 0.28f).coerceIn(8f, 24.dp.toPx())
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.16f + 0.07f * effectivePress).coerceIn(0f, 0.24f)),
                Color.White.copy(alpha = 0.03f),
                Color.Transparent
            ),
            startY = 0f,
            endY = bevelArcH
        ),
        topLeft = Offset(1.5.dp.toPx(), 1.dp.toPx()),
        size = Size((w - 3.dp.toPx()).coerceAtLeast(0f), bevelArcH),
        cornerRadius = CornerRadius(clampedRadius, clampedRadius)
    )

    // Localized touch illumination bloom right under finger on API < 33 fallback (or subtle reinforcement)
    if (!drewGpu && localTouchEnergy > 0.02f) {
        val touchRad = minOf(w, h).coerceAtLeast(48f) * 0.85f
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.22f * localTouchEnergy),
                    accentColor.copy(alpha = 0.08f * localTouchEnergy),
                    Color.Transparent
                ),
                center = localTouchPos,
                radius = touchRad
            ),
            cornerRadius = CornerRadius(clampedRadius, clampedRadius)
        )
    }
}

/**
 * Draws physically-inspired Apple WWDC25 Fresnel optical edges for `ThemeMode.H2O`:
 * - Stronger luminous reflections strictly at opposing grazing-angle curved lips (-45° & +135°).
 * - Smooth transition to near-transparent along flat edges (NOT a uniform white stroke!).
 * - Subtle dark inner refractive depth & internal curved caustic bounce for convincing 3D thickness.
 * - Zero neon glows, zero thick white borders.
 */
internal fun DrawScope.drawH2OFresnelOpticalRim(
    cornerRadiusPx: Float,
    accentColor: Color,
    opticalField: LiquidGlassOpticalField,
    cardOriginInWindow: Offset,
    localTouchPos: Offset,
    localTouchEnergy: Float,
    pressProgress: Float = 0f
) {
    val w = size.width.coerceAtLeast(1f)
    val h = size.height.coerceAtLeast(1f)
    val clampedRadius = cornerRadiusPx.coerceAtMost(minOf(w, h) * 0.5f)

    // Light direction gently tracks localized finger position or global touch field
    val cx = w * 0.5f
    val cy = h * 0.5f
    val activeLocal = if (localTouchEnergy > 0.05f) {
        localTouchPos
    } else {
        Offset(opticalField.touchX - cardOriginInWindow.x, opticalField.touchY - cardOriginInWindow.y)
    }
    val pullWeight = maxOf(localTouchEnergy * 0.34f, opticalField.touchEnergy * 0.20f).coerceIn(0f, 0.38f)
    val touchRad = atan2((activeLocal.y - cy).toDouble(), (activeLocal.x - cx).toDouble())
    val baseRad = Math.toRadians(-135.0)
    val lightRad = baseRad * (1.0 - pullWeight) + touchRad * pullWeight

    val cosL = cos(lightRad).toFloat()
    val sinL = sin(lightRad).toFloat()
    val reach = hypot(w.toDouble(), h.toDouble()).toFloat() * 0.56f
    val lightStart = Offset(cx + cosL * reach, cy + sinL * reach)
    val lightEnd = Offset(cx - cosL * reach, cy - sinL * reach)

    // Pick up subtle environmental color from nearest bright breathing orb behind this glass element
    var envR = accentColor.red
    var envG = accentColor.green
    var envB = accentColor.blue
    var bestOrbScore = 0f
    val cardCenterX = cardOriginInWindow.x + cx
    val cardCenterY = cardOriginInWindow.y + cy
    for (orb in opticalField.orbs) {
        if (orb.alpha <= 0.01f) continue
        val dist = hypot((orb.x - cardCenterX).toDouble(), (orb.y - cardCenterY).toDouble()).toFloat()
        val score = orb.alpha / (1f + dist / orb.radius.coerceAtLeast(80f))
        if (score > bestOrbScore) {
            bestOrbScore = score
            envR = orb.r
            envG = orb.g
            envB = orb.b
        }
    }
    val envTint = Color(
        red = (envR * 0.55f + 0.45f).coerceIn(0f, 1f),
        green = (envG * 0.55f + 0.45f).coerceIn(0f, 1f),
        blue = (envB * 0.55f + 0.45f).coerceIn(0f, 1f),
        alpha = 1f
    )

    // 1. Subtle refractive inner depth shadow along the lower-right underside (3D glass thickness)
    val depthW = 1.6.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.Transparent,
                Color.Transparent,
                Color.Black.copy(alpha = 0.22f),
                Color.Black.copy(alpha = 0.34f)
            ),
            start = lightStart,
            end = lightEnd
        ),
        topLeft = Offset(depthW * 0.5f, depthW * 0.5f),
        size = Size((w - depthW).coerceAtLeast(0f), (h - depthW).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(clampedRadius, clampedRadius),
        style = Stroke(width = depthW)
    )

    // 2. Curved internal refractive bevel (clean inset optical lip, ZERO outer glow)
    val innerBevelInset = 1.4.dp.toPx()
    val innerW = 1.1.dp.toPx()
    val innerRadius = (clampedRadius - innerBevelInset).coerceAtLeast(0f)
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.18f + 0.08f * pressProgress).coerceIn(0f, 0.30f)),
                envTint.copy(alpha = 0.09f),
                Color.Transparent,
                envTint.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.16f)
            ),
            start = lightStart,
            end = lightEnd
        ),
        topLeft = Offset(innerBevelInset, innerBevelInset),
        size = Size((w - innerBevelInset * 2f).coerceAtLeast(0f), (h - innerBevelInset * 2f).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(innerRadius, innerRadius),
        style = Stroke(width = innerW)
    )

    // 3. Hairline grazing-angle Fresnel refractive contour (strictly inside boundary, zero outer glow)
    val fresnelW = (0.85f + 0.15f * pressProgress).dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = (0.58f + 0.12f * pressProgress).coerceIn(0f, 0.74f)),
                0.22f to envTint.copy(alpha = 0.20f),
                0.48f to Color.Transparent,
                0.76f to envTint.copy(alpha = 0.18f),
                1.00f to Color.White.copy(alpha = (0.44f + 0.10f * pressProgress).coerceIn(0f, 0.60f))
            ),
            start = lightStart,
            end = lightEnd
        ),
        topLeft = Offset(fresnelW * 0.5f, fresnelW * 0.5f),
        size = Size((w - fresnelW).coerceAtLeast(0f), (h - fresnelW).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(clampedRadius, clampedRadius),
        style = Stroke(width = fresnelW)
    )
}

/**
 * Draws the fluid gliding & morphing `ThemeMode.H2O` active navigation glass lens pill
 * (Apple WWDC25 style: crystal-clear lens interior, moving specular streak, opposing Fresnel edge
 * contours, subtle dark contact shadow).
 */
internal fun DrawScope.drawH2OBubbleDropletLens(
    accentColor: Color,
    stretchImpulse: Float
) {
    val w = size.width.coerceAtLeast(1f)
    val h = size.height.coerceAtLeast(1f)
    val rPx = h * 0.5f

    // 1. Crystal-clear curved dome specular reflection & internal bounce
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.30f + 0.10f * stretchImpulse).coerceIn(0f, 0.42f)),
                Color.White.copy(alpha = 0.08f),
                Color.Transparent,
                Color.White.copy(alpha = 0.06f),
                Color.Black.copy(alpha = 0.09f)
            ),
            startY = 0f,
            endY = h
        ),
        topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
        size = Size((w - 2.dp.toPx()).coerceAtLeast(0f), (h - 2.dp.toPx()).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(rPx, rPx)
    )

    // 2. Subtle dark bottom-right contact refraction edge
    val darkW = 1.25.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.Transparent,
                Color.Black.copy(alpha = 0.16f),
                Color.Black.copy(alpha = 0.28f)
            ),
            start = Offset(0f, 0f),
            end = Offset(w, h)
        ),
        topLeft = Offset(darkW * 0.5f, darkW * 0.5f),
        size = Size((w - darkW).coerceAtLeast(0f), (h - darkW).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(rPx, rPx),
        style = Stroke(width = darkW)
    )

    // 3. Sharp WWDC25 grazing Fresnel contour on opposing curved ends of the pill
    val rimW = 1.05.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.84f),
                0.24f to Color.White.copy(alpha = 0.24f),
                0.50f to Color.Transparent,
                0.78f to accentColor.copy(alpha = 0.22f),
                1.00f to Color.White.copy(alpha = 0.64f)
            ),
            start = Offset(0f, 0f),
            end = Offset(w, h)
        ),
        topLeft = Offset(rimW * 0.5f, rimW * 0.5f),
        size = Size((w - rimW).coerceAtLeast(0f), (h - rimW).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(rPx, rPx),
        style = Stroke(width = rimW)
    )
}
