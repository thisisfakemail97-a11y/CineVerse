package com.example.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.DeepBlack
import com.example.ui.theme.FrostWhite
import com.example.ui.theme.SteelBlue

/**
 * Converts a Hue (`0f..360f`) and continuous Shade (`0f..1f`) into an opaque ARGB color Int:
 * - `0.00f` = Deep Black
 * - `0.00f..0.50f` = Dark shadow to pure vivid Hue (`S = 1f`, `V = shade * 2f`)
 * - `0.50f..1.00f` = Pure vivid Hue to pastel tint to Crisp White (`V = 1f`, `S = (1f - shade) * 2f`)
 */
fun hueAndShadeToColorHex(hue: Float, shade: Float): Int {
    val h = ((hue % 360f) + 360f) % 360f
    val sClamped = shade.coerceIn(0f, 1f)
    val hsv = FloatArray(3)
    hsv[0] = h
    if (sClamped <= 0.5f) {
        hsv[1] = 1f
        hsv[2] = (sClamped * 2f).coerceIn(0f, 1f)
    } else {
        hsv[1] = ((1f - sClamped) * 2f).coerceIn(0f, 1f)
        hsv[2] = 1f
    }
    return android.graphics.Color.HSVToColor(255, hsv)
}

/**
 * Extracts `(hue, shade)` from an ARGB color Int so curated palettes and quick swatches stay
 * synchronized with the Rainbow Hue bar and Shade slider.
 */
fun colorHexToHueAndShade(colorHex: Int, fallbackHue: Float = 200f): Pair<Float, Float> {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(colorHex, hsv)
    val h = if (hsv[1] < 0.02f) fallbackHue else hsv[0]
    val s = hsv[1].coerceIn(0f, 1f)
    val v = hsv[2].coerceIn(0f, 1f)
    val shade = when {
        v <= 0.01f -> 0f
        s <= 0.01f -> (0.5f + 0.5f * v).coerceIn(0f, 1f)
        v >= 0.96f -> (1f - s * 0.5f).coerceIn(0.5f, 1f)
        else -> (v * 0.5f).coerceIn(0f, 0.5f)
    }
    return h to shade
}

fun formatColorHex(colorHex: Int): String {
    return String.format("#%06X", 0xFFFFFF and colorHex)
}

/**
 * Reusable Rainbow Hue Bar + Shade Slider panel displayed directly below quick swatches in the
 * App Icon Customizer for both Emblem Color and Background Color.
 */
@Composable
fun IconColorSliderPanel(
    selectedColorHex: Int,
    accentColor: Color,
    sectionPrefix: String,
    onColorChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var currentHue by remember { mutableFloatStateOf(colorHexToHueAndShade(selectedColorHex).first) }
    var currentShade by remember { mutableFloatStateOf(colorHexToHueAndShade(selectedColorHex).second) }

    // Keep sliders synced when user taps a curated palette or quick swatch
    LaunchedEffect(selectedColorHex) {
        val currentProduced = hueAndShadeToColorHex(currentHue, currentShade)
        if (currentProduced != (selectedColorHex or 0xFF000000.toInt())) {
            val (h, s) = colorHexToHueAndShade(selectedColorHex, fallbackHue = currentHue)
            currentHue = h
            currentShade = s
        }
    }

    val pureHueColor = remember(currentHue) {
        Color(hueAndShadeToColorHex(currentHue, 0.5f))
    }
    val liveColor = Color(selectedColorHex)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DeepBlack.copy(alpha = 0.55f))
            .border(1.dp, SteelBlue.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header row: active color preview swatch + hex readout
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Custom Color & Shade",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = FrostWhite.copy(alpha = 0.90f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(liveColor)
                        .border(1.dp, FrostWhite.copy(alpha = 0.85f), CircleShape)
                )
                Text(
                    text = formatColorHex(selectedColorHex),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    ),
                    color = accentColor,
                    modifier = Modifier.testTag("${sectionPrefix}_hex_label")
                )
            }
        }

        // 1. Rainbow Hue Bar (0° .. 360°)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Hue",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = SteelBlue
                )
                Text(
                    text = "${currentHue.toInt()}°",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = SteelBlue
                )
            }
            GradientTrackSlider(
                fraction = (currentHue / 360f).coerceIn(0f, 1f),
                trackColors = listOf(
                    Color(0xFFFF0000),
                    Color(0xFFFFFF00),
                    Color(0xFF00FF00),
                    Color(0xFF00FFFF),
                    Color(0xFF0000FF),
                    Color(0xFFFF00FF),
                    Color(0xFFFF0000)
                ),
                thumbColor = pureHueColor,
                onFractionChange = { f ->
                    val newHue = (f.coerceIn(0f, 1f) * 360f).coerceIn(0f, 359.9f)
                    currentHue = newHue
                    onColorChange(hueAndShadeToColorHex(newHue, currentShade))
                },
                modifier = Modifier.testTag("${sectionPrefix}_hue_slider")
            )
        }

        // 2. Shade Slider (Deep Black -> Dark Tone -> Pure Color -> Pastel -> Crisp White)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Shade (Dark → Vivid → Light)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = SteelBlue
                )
                Text(
                    text = "${(currentShade * 100f).toInt()}%",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = SteelBlue
                )
            }
            GradientTrackSlider(
                fraction = currentShade.coerceIn(0f, 1f),
                trackColors = listOf(
                    Color.Black,
                    Color(hueAndShadeToColorHex(currentHue, 0.25f)),
                    pureHueColor,
                    Color(hueAndShadeToColorHex(currentHue, 0.75f)),
                    Color.White
                ),
                thumbColor = liveColor,
                onFractionChange = { f ->
                    val newShade = f.coerceIn(0f, 1f)
                    currentShade = newShade
                    onColorChange(hueAndShadeToColorHex(currentHue, newShade))
                },
                modifier = Modifier.testTag("${sectionPrefix}_shade_slider")
            )
        }
    }
}

@Composable
private fun GradientTrackSlider(
    fraction: Float,
    trackColors: List<Color>,
    thumbColor: Color,
    onFractionChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    val currentOnChange by rememberUpdatedState(onFractionChange)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val pad = 12.dp.toPx()
                    val usable = (widthPx - pad * 2f).coerceAtLeast(1f)
                    currentOnChange(((offset.x - pad) / usable).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val pad = 12.dp.toPx()
                    val usable = (widthPx - pad * 2f).coerceAtLeast(1f)
                    currentOnChange(((change.position.x - pad) / usable).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pad = 12.dp.toPx()
            val trackH = 11.dp.toPx()
            val trackW = (size.width - pad * 2f).coerceAtLeast(1f)
            val trackTop = (size.height - trackH) * 0.5f
            val cornerR = trackH * 0.5f

            // Gradient track fill
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = trackColors,
                    startX = pad,
                    endX = pad + trackW
                ),
                topLeft = Offset(pad, trackTop),
                size = Size(trackW, trackH),
                cornerRadius = CornerRadius(cornerR, cornerR)
            )

            // Crisp outer track outline
            drawRoundRect(
                color = Color.White.copy(alpha = 0.35f),
                topLeft = Offset(pad, trackTop),
                size = Size(trackW, trackH),
                cornerRadius = CornerRadius(cornerR, cornerR),
                style = Stroke(width = 1.dp.toPx())
            )

            // Circular color-filled glass thumb
            val thumbX = pad + fraction.coerceIn(0f, 1f) * trackW
            val thumbY = size.height * 0.5f
            val thumbR = 11.dp.toPx()

            drawCircle(
                color = Color.Black.copy(alpha = 0.45f),
                radius = thumbR + 1.5.dp.toPx(),
                center = Offset(thumbX, thumbY + 1.dp.toPx())
            )
            drawCircle(
                color = thumbColor,
                radius = thumbR,
                center = Offset(thumbX, thumbY)
            )
            drawCircle(
                color = Color.White,
                radius = thumbR,
                center = Offset(thumbX, thumbY),
                style = Stroke(width = 2.4.dp.toPx())
            )
        }
    }
}
