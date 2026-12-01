package com.example.ui.profile

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.MainActivity
import com.example.R
import com.example.ui.components.GlassCard
import com.example.ui.components.GlassPillButton
import com.example.ui.theme.DeepBlack
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.FrostWhite
import com.example.ui.theme.IcyBlue
import com.example.ui.theme.LocalHapticsEnabled
import com.example.ui.theme.MidnightNavy
import com.example.ui.theme.SteelBlue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

data class AppIconOption(
    val id: String,
    val label: String,
    val subtitle: String,
    val isPreloaded: Boolean,
    val drawableResId: Int? = null,
    val customFilePath: String? = null,
    val aliasClassName: String,
    val basePresetId: String = AppIconManager.DEFAULT_ICON_ID
)

/**
 * Curated color theme palette for customizing the 3 preset icons (C-Emblem + Background sections).
 * Every customized preset is saved as a separate icon in the collection without overwriting the 3 originals.
 */
data class PresetColorPalette(
    val id: String,
    val name: String,
    val subtitle: String,
    val emblemColorHex: Int,
    val secondaryEmblemHex: Int,
    val backgroundColorHex: Int,
    val aliasClassName: String
)

/**
 * Individual selectable color swatch for the C-Emblem section or Background section.
 */
data class PresetSectionColorOption(
    val id: String,
    val name: String,
    val colorHex: Int,
    val preferredAlias: String? = null
)

/**
 * Structured diagnostic record for tracking every ActivityAlias / PackageManager component state
 * transition, customized preset Bitmap delivery, and process termination / launcher refresh trigger.
 */
data class AppIconDiagnosticEntry(
    val timestamp: String,
    val iconId: String,
    val iconLabel: String,
    val isCustomGalleryBitmap: Boolean,
    val previousEnabledAlias: String,
    val targetAlias: String,
    val beforeComponentState: Int,
    val afterComponentState: Int,
    val packageManagerStateVerified: Boolean,
    val allOtherAliasesDisabledVerified: Boolean,
    val customBitmapDeliveryStatus: String,
    val processTerminationTriggered: Boolean,
    val terminationDetail: String
) {
    fun formatSummaryLine(): String {
        val beforeStr = stateCodeToString(beforeComponentState)
        val afterStr = stateCodeToString(afterComponentState)
        val pmCheck = if (packageManagerStateVerified && allOtherAliasesDisabledVerified) "PM_OK" else "PM_MISMATCH"
        val mode = if (isCustomGalleryBitmap) "CUSTOM_PRESET" else "PRELOADED_ALIAS"
        return "[$timestamp] $mode \"$iconLabel\" | Alias: ${targetAlias.substringAfterLast('.')} ($beforeStr -> $afterStr, $pmCheck) | Bitmap: $customBitmapDeliveryStatus | Exit/Refresh: $terminationDetail"
    }

    companion object {
        fun stateCodeToString(code: Int): String = when (code) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> "DEFAULT(0)"
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> "ENABLED(1)"
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> "DISABLED(2)"
            else -> "STATE($code)"
        }
    }
}

object AppIconManager {
    private const val DIAG_TAG = "ActivityAliasDiag"
    const val PREFS_NAME = "cineverse_vault"
    const val KEY_ACTIVE_ICON_ID = "active_app_icon_id"
    const val KEY_CUSTOM_ICONS_JSON = "custom_app_icons_json"
    const val KEY_DIAGNOSTIC_LOGS_JSON = "icon_switch_diagnostic_logs_json"
    const val DEFAULT_ICON_ID = "preloaded_ribbon_c"
    const val CUSTOM_SHORTCUT_ID = "cinemax_custom_app_icon"

    /**
     * Locked preloaded preset app icons (3 originals + 6 additional designs).
     * Preloaded icons are NEVER overwritten and NEVER show a delete button.
     */
    val preloadedIcons: List<AppIconOption> = listOf(
        AppIconOption(
            id = "preloaded_ribbon_c",
            label = "Purple & Cream Ribbon C",
            subtitle = "Default Smooth Ribbon Play",
            isPreloaded = true,
            drawableResId = R.drawable.ic_preloaded_ribbon_c,
            aliasClassName = "com.example.LauncherAliasRibbonC"
        ),
        AppIconOption(
            id = "preloaded_film_c",
            label = "Purple & Cream Film-Reel C",
            subtitle = "Cinema Sprocket Play",
            isPreloaded = true,
            drawableResId = R.drawable.ic_preloaded_film_c,
            aliasClassName = "com.example.LauncherAliasFilmReelC"
        ),
        AppIconOption(
            id = "preloaded_gold_c",
            label = "Gold & Blue Swirl C",
            subtitle = "Royal Gold & Navy Play",
            isPreloaded = true,
            drawableResId = R.drawable.ic_preloaded_gold_c,
            aliasClassName = "com.example.LauncherAliasGoldSwirlC"
        ),
        AppIconOption(
            id = "preloaded_prism_c",
            label = "Liquid Prism Glass C",
            subtitle = "Refractive Crystal Caustic C",
            isPreloaded = true,
            drawableResId = R.drawable.ic_preloaded_prism_c,
            aliasClassName = "com.example.LauncherAliasPresetPrismC"
        ),
        AppIconOption(
            id = "preloaded_cinema_lens",
            label = "Cinema Aperture Lens",
            subtitle = "35mm T2.2 Optical Lens",
            isPreloaded = true,
            drawableResId = R.drawable.ic_preloaded_cinema_lens,
            aliasClassName = "com.example.LauncherAliasPresetLens"
        ),
        AppIconOption(
            id = "preloaded_clapper",
            label = "Gold Director Clapper",
            subtitle = "Obsidian & Champagne Gold",
            isPreloaded = true,
            drawableResId = R.drawable.ic_preloaded_clapper,
            aliasClassName = "com.example.LauncherAliasPresetClapper"
        ),
        AppIconOption(
            id = "preloaded_neon_reel",
            label = "Neon Cyber Film Reel",
            subtitle = "Bioluminescent Cyan & Magenta",
            isPreloaded = true,
            drawableResId = R.drawable.ic_preloaded_neon_reel,
            aliasClassName = "com.example.LauncherAliasPresetNeonReel"
        ),
        AppIconOption(
            id = "preloaded_crimson_ticket",
            label = "Crimson VIP Premiere",
            subtitle = "Velvet & Brushed Gold Ticket",
            isPreloaded = true,
            drawableResId = R.drawable.ic_preloaded_crimson_ticket,
            aliasClassName = "com.example.LauncherAliasPresetTicket"
        ),
        AppIconOption(
            id = "preloaded_obsidian_play",
            label = "Obsidian Platinum Play",
            subtitle = "Diamond-Cut Silver Ring",
            isPreloaded = true,
            drawableResId = R.drawable.ic_preloaded_obsidian_play,
            aliasClassName = "com.example.LauncherAliasPresetObsidian"
        )
    )

    val preloadedAliasClassNames: List<String> = preloadedIcons.map { it.aliasClassName }

    /**
     * Deterministically resolves the exact preloaded `<activity-alias>` for a base preset ID.
     * Custom icons ALWAYS inherit their chosen base preset's alias rather than unrelated legacy
     * aliases (such as camera/medallion/reel) so no random logo ever affixes itself.
     */
    fun resolvePresetAlias(basePresetId: String?): String {
        return preloadedIcons.find { it.id == basePresetId }?.aliasClassName
            ?: preloadedIcons.first().aliasClassName
    }

    /**
     * Infers the base preset ID for previously saved custom icons (from stored `basePresetId`,
     * custom ID prefix, or subtitle/label) so legacy custom entries migrate cleanly off random aliases.
     */
    fun inferBasePresetId(
        storedBasePresetId: String?,
        iconId: String,
        subtitle: String,
        label: String
    ): String {
        if (!storedBasePresetId.isNullOrBlank() && preloadedIcons.any { it.id == storedBasePresetId }) {
            return storedBasePresetId
        }
        preloadedIcons.forEach { preset ->
            if (iconId.contains(preset.id, ignoreCase = true)) return preset.id
        }
        val combined = "$subtitle $label".lowercase(Locale.US)
        return when {
            combined.contains("film-reel") || combined.contains("film reel") -> "preloaded_film_c"
            combined.contains("swirl") || combined.contains("gold") -> "preloaded_gold_c"
            combined.contains("prism") -> "preloaded_prism_c"
            combined.contains("lens") -> "preloaded_cinema_lens"
            combined.contains("clapper") -> "preloaded_clapper"
            combined.contains("neon reel") -> "preloaded_neon_reel"
            combined.contains("ticket") -> "preloaded_crimson_ticket"
            combined.contains("obsidian") -> "preloaded_obsidian_play"
            else -> DEFAULT_ICON_ID
        }
    }

    /**
     * Rich Color Theme Palettes for customizing any of the 3 preset icons.
     */
    val presetColorPalettes: List<PresetColorPalette> = listOf(
        PresetColorPalette(
            id = "cherry_crimson",
            name = "Cherry",
            subtitle = "Cherry Crimson C & Obsidian Velvet",
            emblemColorHex = 0xFFE0115F.toInt(),
            secondaryEmblemHex = 0xFFFF758F.toInt(),
            backgroundColorHex = 0xFF14060D.toInt(),
            aliasClassName = "com.example.LauncherAliasCustomCrimson"
        ),
        PresetColorPalette(
            id = "jade_emerald",
            name = "Jade",
            subtitle = "Jade Emerald C & Deep Forest",
            emblemColorHex = 0xFF2ECC71.toInt(),
            secondaryEmblemHex = 0xFFA3F7BF.toInt(),
            backgroundColorHex = 0xFF061810.toInt(),
            aliasClassName = "com.example.LauncherAliasCustomEmerald"
        ),
        PresetColorPalette(
            id = "saffron_blaze",
            name = "Saffron",
            subtitle = "Royal Saffron C & Midnight Indigo",
            emblemColorHex = 0xFFF49F0A.toInt(),
            secondaryEmblemHex = 0xFFFFE066.toInt(),
            backgroundColorHex = 0xFF160D04.toInt(),
            aliasClassName = "com.example.LauncherAliasCustomSunset"
        ),
        PresetColorPalette(
            id = "citrine_gold",
            name = "Citrine",
            subtitle = "Citrine Gold C & Royal Navy",
            emblemColorHex = 0xFFFFD60A.toInt(),
            secondaryEmblemHex = 0xFFFFF3B0.toInt(),
            backgroundColorHex = 0xFF081226.toInt(),
            aliasClassName = "com.example.LauncherAliasGoldMedallion"
        ),
        PresetColorPalette(
            id = "mulberry_violet",
            name = "Mulberry",
            subtitle = "Dark Mulberry C & Rose Silk",
            emblemColorHex = 0xFF8E24AA.toInt(),
            secondaryEmblemHex = 0xFFF3C4FB.toInt(),
            backgroundColorHex = 0xFF12051A.toInt(),
            aliasClassName = "com.example.LauncherAliasCustomRose"
        ),
        PresetColorPalette(
            id = "alabaster_silver",
            name = "Alabaster",
            subtitle = "Alabaster White C & Slate Frost",
            emblemColorHex = 0xFFF8F9FA.toInt(),
            secondaryEmblemHex = 0xFFADB5BD.toInt(),
            backgroundColorHex = 0xFF10151C.toInt(),
            aliasClassName = "com.example.LauncherAliasCustomSilver"
        ),
        PresetColorPalette(
            id = "obsidian_noir",
            name = "Obsidian",
            subtitle = "Smoky Silver C & Pure Obsidian",
            emblemColorHex = 0xFF94A3B8.toInt(),
            secondaryEmblemHex = 0xFFE2E8F0.toInt(),
            backgroundColorHex = 0xFF05070B.toInt(),
            aliasClassName = "com.example.LauncherAliasClassicReel"
        ),
        PresetColorPalette(
            id = "neon_prism",
            name = "Neon",
            subtitle = "Bioluminescent Cyan C & Deep Abyss",
            emblemColorHex = 0xFF00F5D4.toInt(),
            secondaryEmblemHex = 0xFF9BF6FF.toInt(),
            backgroundColorHex = 0xFF04141C.toInt(),
            aliasClassName = "com.example.LauncherAliasCustomCyan"
        )
    )

    /**
     * Customizable C-Emblem section colors for mix-and-match preset customization.
     */
    val emblemSectionColors: List<PresetSectionColorOption> = listOf(
        PresetSectionColorOption("emblem_cherry", "Cherry", 0xFFE0115F.toInt(), "com.example.LauncherAliasCustomCrimson"),
        PresetSectionColorOption("emblem_jade", "Jade", 0xFF2ECC71.toInt(), "com.example.LauncherAliasCustomEmerald"),
        PresetSectionColorOption("emblem_saffron", "Saffron", 0xFFF49F0A.toInt(), "com.example.LauncherAliasCustomSunset"),
        PresetSectionColorOption("emblem_citrine", "Citrine", 0xFFFFD60A.toInt(), "com.example.LauncherAliasGoldMedallion"),
        PresetSectionColorOption("emblem_mulberry", "Mulberry", 0xFF8E24AA.toInt(), "com.example.LauncherAliasCustomRose"),
        PresetSectionColorOption("emblem_alabaster", "Alabaster", 0xFFF8F9FA.toInt(), "com.example.LauncherAliasCustomSilver"),
        PresetSectionColorOption("emblem_obsidian", "Obsidian", 0xFF64748B.toInt(), "com.example.LauncherAliasClassicReel"),
        PresetSectionColorOption("emblem_neon", "Neon", 0xFF00F5D4.toInt(), "com.example.LauncherAliasCustomCyan")
    )

    /**
     * Customizable Background section colors for mix-and-match preset customization.
     */
    val backgroundSectionColors: List<PresetSectionColorOption> = listOf(
        PresetSectionColorOption("bg_obsidian", "Obsidian", 0xFF07090F.toInt()),
        PresetSectionColorOption("bg_velvet_crimson", "Crimson Night", 0xFF1A0710.toInt()),
        PresetSectionColorOption("bg_forest_jade", "Jade Abyss", 0xFF071B12.toInt()),
        PresetSectionColorOption("bg_royal_navy", "Royal Navy", 0xFF09152B.toInt()),
        PresetSectionColorOption("bg_mulberry_plum", "Deep Plum", 0xFF160722.toInt()),
        PresetSectionColorOption("bg_amber_bronze", "Bronze Dusk", 0xFF1C1105.toInt()),
        PresetSectionColorOption("bg_cream_ivory", "Warm Cream", 0xFFF4EFE6.toInt()),
        PresetSectionColorOption("bg_frost_slate", "Frost Slate", 0xFF1C2533.toInt())
    )

    /**
     * All custom `<activity-alias>` components available for customized preset icons.
     */
    val customAliasClassNames: List<String> = listOf(
        "com.example.LauncherAliasCustomRibbonZoom",
        "com.example.LauncherAliasCustomRibbonB",
        "com.example.LauncherAliasCustomRibbonRot",
        "com.example.LauncherAliasCustomFilmZoom",
        "com.example.LauncherAliasCustomFilmB",
        "com.example.LauncherAliasCustomGoldZoom",
        "com.example.LauncherAliasCustomGoldB",
        "com.example.LauncherAliasCustomCrimson",
        "com.example.LauncherAliasCustomEmerald",
        "com.example.LauncherAliasCustomSunset",
        "com.example.LauncherAliasGoldMedallion",
        "com.example.LauncherAliasCustomRose",
        "com.example.LauncherAliasCustomSilver",
        "com.example.LauncherAliasClassicReel",
        "com.example.LauncherAliasCustomCyan",
        "com.example.LauncherAliasCustomCamera",
        "com.example.LauncherAliasNeonReel"
    )

    val allAliasClassNames: List<String> =
        (preloadedAliasClassNames + customAliasClassNames).distinct()

    private fun getTwinCustomAlias(alias: String): String = when (alias) {
        "com.example.LauncherAliasCustomRibbonZoom" -> "com.example.LauncherAliasCustomRibbonB"
        "com.example.LauncherAliasCustomRibbonB" -> "com.example.LauncherAliasCustomRibbonZoom"
        "com.example.LauncherAliasCustomFilmZoom" -> "com.example.LauncherAliasCustomFilmB"
        "com.example.LauncherAliasCustomFilmB" -> "com.example.LauncherAliasCustomFilmZoom"
        "com.example.LauncherAliasCustomGoldZoom" -> "com.example.LauncherAliasCustomGoldB"
        "com.example.LauncherAliasCustomGoldB" -> "com.example.LauncherAliasCustomGoldZoom"
        "com.example.LauncherAliasCustomCyan" -> "com.example.LauncherAliasNeonReel"
        "com.example.LauncherAliasNeonReel" -> "com.example.LauncherAliasCustomCyan"
        else -> "com.example.LauncherAliasCustomRibbonB"
    }

    /**
     * Resolves the closest `<activity-alias>` component for a bitmap.
     */
    fun resolveClosestLauncherAlias(
        bitmap: Bitmap,
        context: Context? = null,
        avoidAliases: Set<String> = emptySet(),
        rotationDegrees: Int = 0
    ): String {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) {
            return customAliasClassNames.firstOrNull { it !in avoidAliases }
                ?: customAliasClassNames.first()
        }

        var purpleCount = 0
        var goldCount = 0
        var centerPurple = 0
        var centerCream = 0

        val hsv = FloatArray(3)
        val gridN = 32
        for (gy in 0 until gridN) {
            val y = ((gy + 0.5f) * h / gridN).toInt().coerceIn(0, h - 1)
            for (gx in 0 until gridN) {
                val x = ((gx + 0.5f) * w / gridN).toInt().coerceIn(0, w - 1)
                val px = bitmap.getPixel(x, y)
                val r = android.graphics.Color.red(px)
                val g = android.graphics.Color.green(px)
                val b = android.graphics.Color.blue(px)
                android.graphics.Color.RGBToHSV(r, g, b, hsv)
                val hue = hsv[0]
                val sat = hsv[1]
                val v = hsv[2]
                val inCenter = gx in 11..20 && gy in 11..20

                if (v > 0.30f && sat > 0.30f && hue in 240f..308f) {
                    purpleCount++
                    if (inCenter) centerPurple++
                }
                if (v > 0.30f && sat > 0.25f && hue in 20f..58f) {
                    goldCount++
                }
                if (v > 0.72f && sat < 0.24f && inCenter) {
                    centerCream++
                }
            }
        }

        if (goldCount > purpleCount && goldCount >= 12) {
            val goldCandidates = listOf(
                "com.example.LauncherAliasCustomGoldZoom",
                "com.example.LauncherAliasCustomGoldB"
            )
            return goldCandidates.firstOrNull { it !in avoidAliases } ?: goldCandidates.first()
        }

        if (purpleCount >= 12 && centerPurple > centerCream + 4) {
            val filmCandidates = listOf(
                "com.example.LauncherAliasCustomFilmZoom",
                "com.example.LauncherAliasCustomFilmB"
            )
            return filmCandidates.firstOrNull { it !in avoidAliases } ?: filmCandidates.first()
        }

        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        if (normalizedRot != 0 && purpleCount >= 12) {
            val rotCandidates = listOf(
                "com.example.LauncherAliasCustomRibbonRot",
                "com.example.LauncherAliasCustomRibbonZoom",
                "com.example.LauncherAliasCustomRibbonB"
            )
            return rotCandidates.firstOrNull { it !in avoidAliases } ?: rotCandidates.first()
        }

        return customAliasClassNames.firstOrNull { it !in avoidAliases }
            ?: customAliasClassNames.first()
    }

    /**
     * Renders a customized 512x512 icon bitmap from one of the 3 locked presets (`preloaded_ribbon_c`,
     * `preloaded_film_c`, or `preloaded_gold_c`), recoloring the C-Emblem section and the Background
     * section to the user's chosen colors without modifying the original preset resource.
     */
    fun renderCustomizedPresetBitmap(
        context: Context,
        basePresetId: String,
        emblemColorHex: Int,
        secondaryEmblemHex: Int = emblemColorHex,
        backgroundColorHex: Int,
        targetSizePx: Int = 512
    ): Bitmap {
        val basePreset = preloadedIcons.find { it.id == basePresetId } ?: preloadedIcons.first()
        val rawSource = basePreset.drawableResId?.let {
            try {
                BitmapFactory.decodeResource(context.resources, it)
            } catch (_: Exception) {
                null
            }
        }

        val scaled = if (rawSource != null) {
            cropBitmapToSquare512(rawSource, scale = 1f, targetSizePx = targetSizePx)
        } else {
            Bitmap.createBitmap(targetSizePx, targetSizePx, Bitmap.Config.ARGB_8888)
        }

        val w = scaled.width
        val h = scaled.height
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)

        val embR = android.graphics.Color.red(emblemColorHex)
        val embG = android.graphics.Color.green(emblemColorHex)
        val embB = android.graphics.Color.blue(emblemColorHex)

        val secR = android.graphics.Color.red(secondaryEmblemHex)
        val secG = android.graphics.Color.green(secondaryEmblemHex)
        val secB = android.graphics.Color.blue(secondaryEmblemHex)

        val bgR = android.graphics.Color.red(backgroundColorHex)
        val bgG = android.graphics.Color.green(backgroundColorHex)
        val bgB = android.graphics.Color.blue(backgroundColorHex)

        // Exact 3-color flat 2D profiles ONLY for the 6 newly added flat 2D presets.
        // The 3 original presets (ribbon_c, film_c, gold_c) stay on the original 3D path below.
        val flat2DProfile = flat2DPresetColorProfiles[basePresetId]
        if (flat2DProfile != null) {
            val (srcBg, srcPri, srcSec) = flat2DProfile
            val sBgR = android.graphics.Color.red(srcBg).toFloat()
            val sBgG = android.graphics.Color.green(srcBg).toFloat()
            val sBgB = android.graphics.Color.blue(srcBg).toFloat()

            val sPriR = android.graphics.Color.red(srcPri).toFloat()
            val sPriG = android.graphics.Color.green(srcPri).toFloat()
            val sPriB = android.graphics.Color.blue(srcPri).toFloat()

            val sSecR = android.graphics.Color.red(srcSec).toFloat()
            val sSecG = android.graphics.Color.green(srcSec).toFloat()
            val sSecB = android.graphics.Color.blue(srcSec).toFloat()

            // Compute a crisp, flat 2D secondary accent that stays cleanly visible on every shade
            val embLum = (0.299f * embR + 0.587f * embG + 0.114f * embB) / 255f
            val flatSecR: Float
            val flatSecG: Float
            val flatSecB: Float
            if (embLum > 0.82f) {
                flatSecR = embR * 0.72f + bgR * 0.28f
                flatSecG = embG * 0.72f + bgG * 0.28f
                flatSecB = embB * 0.72f + bgB * 0.28f
            } else {
                flatSecR = (embR + (255 - embR) * 0.58f).coerceIn(0f, 255f)
                flatSecG = (embG + (255 - embG) * 0.58f).coerceIn(0f, 255f)
                flatSecB = (embB + (255 - embB) * 0.58f).coerceIn(0f, 255f)
            }

            // Precompute segment vectors for exact anti-aliased linear unmixing
            val bpR = sPriR - sBgR; val bpG = sPriG - sBgG; val bpB = sPriB - sBgB
            val bpLenSq = (bpR * bpR + bpG * bpG + bpB * bpB).coerceAtLeast(1f)

            val bsR = sSecR - sBgR; val bsG = sSecG - sBgG; val bsB = sSecB - sBgB
            val bsLenSq = (bsR * bsR + bsG * bsG + bsB * bsB).coerceAtLeast(1f)

            val psR = sSecR - sPriR; val psG = sSecG - sPriG; val psB = sSecB - sPriB
            val psLenSq = (psR * psR + psG * psG + psB * psB).coerceAtLeast(1f)

            for (i in pixels.indices) {
                val px = pixels[i]
                val pr = android.graphics.Color.red(px).toFloat()
                val pg = android.graphics.Color.green(px).toFloat()
                val pb = android.graphics.Color.blue(px).toFloat()

                // Segment 1: BG -> PRI
                val tBP = (((pr - sBgR) * bpR + (pg - sBgG) * bpG + (pb - sBgB) * bpB) / bpLenSq).coerceIn(0f, 1f)
                val eBP = (pr - (sBgR + tBP * bpR)).let { it * it } +
                    (pg - (sBgG + tBP * bpG)).let { it * it } +
                    (pb - (sBgB + tBP * bpB)).let { it * it }

                // Segment 2: BG -> SEC
                val tBS = (((pr - sBgR) * bsR + (pg - sBgG) * bsG + (pb - sBgB) * bsB) / bsLenSq).coerceIn(0f, 1f)
                val eBS = (pr - (sBgR + tBS * bsR)).let { it * it } +
                    (pg - (sBgG + tBS * bsG)).let { it * it } +
                    (pb - (sBgB + tBS * bsB)).let { it * it }

                // Segment 3: PRI -> SEC
                val tPS = (((pr - sPriR) * psR + (pg - sPriG) * psG + (pb - sPriB) * psB) / psLenSq).coerceIn(0f, 1f)
                val ePS = (pr - (sPriR + tPS * psR)).let { it * it } +
                    (pg - (sPriG + tPS * psG)).let { it * it } +
                    (pb - (sPriB + tPS * psB)).let { it * it }

                val nr: Int
                val ng: Int
                val nb: Int
                if (eBP <= eBS && eBP <= ePS) {
                    nr = (bgR + (embR - bgR) * tBP).toInt().coerceIn(0, 255)
                    ng = (bgG + (embG - bgG) * tBP).toInt().coerceIn(0, 255)
                    nb = (bgB + (embB - bgB) * tBP).toInt().coerceIn(0, 255)
                } else if (eBS <= ePS) {
                    nr = (bgR + (flatSecR - bgR) * tBS).toInt().coerceIn(0, 255)
                    ng = (bgG + (flatSecG - bgG) * tBS).toInt().coerceIn(0, 255)
                    nb = (bgB + (flatSecB - bgB) * tBS).toInt().coerceIn(0, 255)
                } else {
                    nr = (embR + (flatSecR - embR) * tPS).toInt().coerceIn(0, 255)
                    ng = (embG + (flatSecG - embG) * tPS).toInt().coerceIn(0, 255)
                    nb = (embB + (flatSecB - embB) * tPS).toInt().coerceIn(0, 255)
                }
                pixels[i] = android.graphics.Color.argb(255, nr, ng, nb)
            }

            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            return out
        }

        // Sample the outer corner background color of the original preset so we can accurately
        // separate the Background section from the C-Emblem & Play-Ribbon sections.
        val cornerPx = pixels[0]
        val cornerR = android.graphics.Color.red(cornerPx)
        val cornerG = android.graphics.Color.green(cornerPx)
        val cornerB = android.graphics.Color.blue(cornerPx)

        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            val px = pixels[i]
            val r = android.graphics.Color.red(px)
            val g = android.graphics.Color.green(px)
            val b = android.graphics.Color.blue(px)

            val distToCorner = kotlin.math.sqrt(
                ((r - cornerR) * (r - cornerR) +
                    (g - cornerG) * (g - cornerG) +
                    (b - cornerB) * (b - cornerB)).toDouble()
            ).toFloat()

            android.graphics.Color.RGBToHSV(r, g, b, hsv)
            val sat = hsv[1]
            val value = hsv[2]

            if (distToCorner < 62f) {
                // Background section: map smoothly to chosen background color while preserving subtle vignette depth
                val shade = (value / 0.92f).coerceIn(0.65f, 1.18f)
                val nr = (bgR * shade).toInt().coerceIn(0, 255)
                val ng = (bgG * shade).toInt().coerceIn(0, 255)
                val nb = (bgB * shade).toInt().coerceIn(0, 255)
                pixels[i] = android.graphics.Color.argb(255, nr, ng, nb)
            } else if (sat > 0.35f) {
                // Primary C-Emblem & ribbon body section: tint with chosen C-Emblem color preserving 3D specular shading
                val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                val highlightBoost = ((lum - 0.5f) * 0.55f).coerceIn(-0.25f, 0.35f)
                val nr = (embR * (0.75f + lum * 0.55f) + 255f * highlightBoost.coerceAtLeast(0f)).toInt().coerceIn(0, 255)
                val ng = (embG * (0.75f + lum * 0.55f) + 255f * highlightBoost.coerceAtLeast(0f)).toInt().coerceIn(0, 255)
                val nb = (embB * (0.75f + lum * 0.55f) + 255f * highlightBoost.coerceAtLeast(0f)).toInt().coerceIn(0, 255)
                pixels[i] = android.graphics.Color.argb(255, nr, ng, nb)
            } else {
                // Secondary inner accent / play triangle / border transition
                val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                val nr = (secR * (0.65f + lum * 0.5f)).toInt().coerceIn(0, 255)
                val ng = (secG * (0.65f + lum * 0.5f)).toInt().coerceIn(0, 255)
                val nb = (secB * (0.65f + lum * 0.5f)).toInt().coerceIn(0, 255)
                pixels[i] = android.graphics.Color.argb(255, nr, ng, nb)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Exact (Background, Primary 2D Emblem, Secondary 2D Detail) color profiles ONLY for the 6
     * newly added flat 2D preset icons, enabling crisp anti-aliased flat recoloring with zero noise.
     */
    private val flat2DPresetColorProfiles: Map<String, Triple<Int, Int, Int>> = mapOf(
        "preloaded_prism_c" to Triple(0xFF0B132B.toInt(), 0xFF38BDF8.toInt(), 0xFFE0F7FF.toInt()),
        "preloaded_cinema_lens" to Triple(0xFF111827.toInt(), 0xFF60A5FA.toInt(), 0xFFE0F2FE.toInt()),
        "preloaded_clapper" to Triple(0xFF161221.toInt(), 0xFFF4B942.toInt(), 0xFFFFF6D6.toInt()),
        "preloaded_neon_reel" to Triple(0xFF09101D.toInt(), 0xFF00E5C3.toInt(), 0xFFC8FFF6.toInt()),
        "preloaded_crimson_ticket" to Triple(0xFF1A0912.toInt(), 0xFFF43F5E.toInt(), 0xFFFFE4EC.toInt()),
        "preloaded_obsidian_play" to Triple(0xFF0F141E.toInt(), 0xFFCBD5E1.toInt(), 0xFFFFFFFF.toInt())
    )

    /**
     * Saves a customized preset icon as a NEW, SEPARATE deletable icon in the collection.
     * NEVER overwrites any of the 3 locked original presets (`preloadedIcons`).
     */
    fun saveCustomizedPresetIcon(
        context: Context,
        basePresetId: String,
        paletteId: String? = null,
        customLabel: String? = null,
        customEmblemColorHex: Int? = null,
        customBackgroundColorHex: Int? = null
    ): AppIconOption {
        val basePreset = preloadedIcons.find { it.id == basePresetId } ?: preloadedIcons.first()
        val matchedPalette = presetColorPalettes.find { it.id == paletteId } ?: presetColorPalettes.first()

        val emblemHex = customEmblemColorHex ?: matchedPalette.emblemColorHex
        val secondaryHex = if (customEmblemColorHex != null) {
            // Compute a lighter harmonic highlight from customEmblemColorHex
            val r = (android.graphics.Color.red(customEmblemColorHex) + 75).coerceAtMost(255)
            val g = (android.graphics.Color.green(customEmblemColorHex) + 75).coerceAtMost(255)
            val b = (android.graphics.Color.blue(customEmblemColorHex) + 75).coerceAtMost(255)
            android.graphics.Color.rgb(r, g, b)
        } else {
            matchedPalette.secondaryEmblemHex
        }
        val bgHex = customBackgroundColorHex ?: matchedPalette.backgroundColorHex

        val customizedBitmap = renderCustomizedPresetBitmap(
            context = context,
            basePresetId = basePreset.id,
            emblemColorHex = emblemHex,
            secondaryEmblemHex = secondaryHex,
            backgroundColorHex = bgHex,
            targetSizePx = 512
        )

        val dir = File(context.filesDir, "custom_icons")
        if (!dir.exists()) dir.mkdirs()

        val now = System.currentTimeMillis()
        val existingCustom = getCustomIcons(context)
        val indexNumber = existingCustom.size + 1
        val id = "custom_preset_${basePreset.id}_${now}_$indexNumber"

        val shortPresetName = when (basePreset.id) {
            "preloaded_ribbon_c" -> "Ribbon C"
            "preloaded_film_c" -> "Film-Reel C"
            "preloaded_gold_c" -> "Swirl C"
            "preloaded_prism_c" -> "Prism C"
            "preloaded_cinema_lens" -> "Cinema Lens"
            "preloaded_clapper" -> "Clapper"
            "preloaded_neon_reel" -> "Neon Reel"
            "preloaded_crimson_ticket" -> "VIP Ticket"
            "preloaded_obsidian_play" -> "Obsidian Play"
            else -> "Preset C"
        }
        val resolvedLabel = customLabel?.trim()?.takeIf { it.isNotBlank() }
            ?: "${matchedPalette.name} $shortPresetName #$indexNumber"

        val file = File(dir, "$id.png")
        FileOutputStream(file).use { fos ->
            customizedBitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            fos.flush()
        }

        // Always bind customized preset icons deterministically to their chosen base preset's
        // launcher alias so an unrelated legacy logo (camera/medallion/reel) can NEVER affix itself.
        val mappedAlias = resolvePresetAlias(basePreset.id)

        val newOption = AppIconOption(
            id = id,
            label = resolvedLabel,
            subtitle = "Customized $shortPresetName (${matchedPalette.name})",
            isPreloaded = false,
            drawableResId = null,
            customFilePath = file.absolutePath,
            aliasClassName = mappedAlias,
            basePresetId = basePreset.id
        )

        val updatedList = existingCustom + newOption
        persistCustomIconsList(context, updatedList)
        return newOption
    }

    fun getActiveIconId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_ACTIVE_ICON_ID, DEFAULT_ICON_ID) ?: DEFAULT_ICON_ID
        val all = getAllIcons(context)
        return if (all.any { it.id == saved }) saved else DEFAULT_ICON_ID
    }

    fun getCustomIcons(context: Context): List<AppIconOption> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_CUSTOM_ICONS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<AppIconOption>()
            var needsMigrationPersist = false

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                val label = obj.optString("label", "Customized Preset #${i + 1}")
                val subtitle = obj.optString("subtitle", "Customized Preset Icon")
                val path = obj.optString("filePath", "")
                val storedAlias = obj.optString("aliasClassName", "")
                val storedBasePresetId = obj.optString("basePresetId", "")

                if (id.isNotBlank() && path.isNotBlank() && File(path).exists()) {
                    val resolvedBasePresetId = inferBasePresetId(
                        storedBasePresetId = storedBasePresetId,
                        iconId = id,
                        subtitle = subtitle,
                        label = label
                    )
                    val expectedAlias = resolvePresetAlias(resolvedBasePresetId)
                    // Auto-migrate any saved custom icon away from legacy random aliases onto its exact base preset alias
                    if (storedAlias != expectedAlias || storedBasePresetId != resolvedBasePresetId) {
                        needsMigrationPersist = true
                    }

                    result.add(
                        AppIconOption(
                            id = id,
                            label = label,
                            subtitle = subtitle,
                            isPreloaded = false,
                            drawableResId = null,
                            customFilePath = path,
                            aliasClassName = expectedAlias,
                            basePresetId = resolvedBasePresetId
                        )
                    )
                }
            }

            if (needsMigrationPersist && result.isNotEmpty()) {
                persistCustomIconsList(context, result)
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getAllIcons(context: Context): List<AppIconOption> {
        return preloadedIcons + getCustomIcons(context)
    }

    /**
     * Strict deletion rule:
     * 1. Preloaded icons NEVER have a delete option (`isPreloaded == true` -> `false`).
     * 2. Saved customized preset icons have a delete button ONLY when not currently in use (`icon.id != activeIconId`).
     * 3. Currently active custom icon cannot be deleted while in use.
     */
    fun canDeleteIcon(icon: AppIconOption, activeIconId: String): Boolean {
        if (icon.isPreloaded) return false
        if (icon.id == activeIconId) return false
        return true
    }

    /**
     * Crops a source [Bitmap] into a 1:1 square (512x512).
     */
    fun cropBitmapToSquare512(
        source: Bitmap,
        scale: Float = 1f,
        offsetXNormalized: Float = 0f,
        offsetYNormalized: Float = 0f,
        rotationDegrees: Int = 0,
        flipHorizontal: Boolean = false,
        flipVertical: Boolean = false,
        targetSizePx: Int = 512
    ): Bitmap {
        val out = Bitmap.createBitmap(targetSizePx, targetSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.BLACK)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val srcW = source.width.toFloat().coerceAtLeast(1f)
        val srcH = source.height.toFloat().coerceAtLeast(1f)

        val baseScale = max(targetSizePx / srcW, targetSizePx / srcH)
        val clampedZoom = scale.coerceIn(1f, 6f)
        val finalScale = baseScale * clampedZoom

        val matrix = Matrix()
        matrix.postTranslate(-srcW / 2f, -srcH / 2f)
        val sx = if (flipHorizontal) -1f else 1f
        val sy = if (flipVertical) -1f else 1f
        matrix.postScale(sx, sy)
        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        if (normalizedRot != 0) {
            matrix.postRotate(normalizedRot.toFloat())
        }
        matrix.postScale(finalScale, finalScale)
        matrix.postTranslate(
            targetSizePx / 2f + offsetXNormalized * targetSizePx,
            targetSizePx / 2f + offsetYNormalized * targetSizePx
        )

        canvas.drawBitmap(source, matrix, paint)
        return out
    }

    /**
     * Saves a 1:1 custom bitmap into the ICON collection (`filesDir/custom_icons/`) as a separate icon.
     */
    fun saveCustomCroppedIcon(
        context: Context,
        croppedBitmap: Bitmap,
        customLabel: String? = null,
        rotationDegrees: Int = 0
    ): AppIconOption {
        val squareBitmap = if (croppedBitmap.width == croppedBitmap.height && croppedBitmap.width == 512) {
            croppedBitmap
        } else {
            cropBitmapToSquare512(croppedBitmap, scale = 1f)
        }

        val dir = File(context.filesDir, "custom_icons")
        if (!dir.exists()) dir.mkdirs()

        val now = System.currentTimeMillis()
        val existingCustom = getCustomIcons(context)
        val indexNumber = existingCustom.size + 1
        val id = "custom_icon_${now}_$indexNumber"
        val label = customLabel?.trim()?.takeIf { it.isNotBlank() } ?: "Custom Preset #$indexNumber"
        val file = File(dir, "$id.png")

        FileOutputStream(file).use { fos ->
            squareBitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            fos.flush()
        }

        val mappedAlias = resolvePresetAlias(DEFAULT_ICON_ID)

        val newOption = AppIconOption(
            id = id,
            label = label,
            subtitle = "Customized Preset Icon",
            isPreloaded = false,
            drawableResId = null,
            customFilePath = file.absolutePath,
            aliasClassName = mappedAlias,
            basePresetId = DEFAULT_ICON_ID
        )

        val updatedList = existingCustom + newOption
        persistCustomIconsList(context, updatedList)
        return newOption
    }

    private fun persistCustomIconsList(context: Context, list: List<AppIconOption>) {
        val arr = JSONArray()
        list.forEach { item ->
            if (!item.isPreloaded && !item.customFilePath.isNullOrBlank()) {
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("label", item.label)
                        put("subtitle", item.subtitle)
                        put("filePath", item.customFilePath)
                        put("aliasClassName", item.aliasClassName)
                        put("basePresetId", item.basePresetId)
                    }
                )
            }
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_ICONS_JSON, arr.toString())
            .commit()
    }

    /**
     * Deletes a saved custom icon from the ICON collection ONLY if:
     * - It is NOT a preloaded icon (`!icon.isPreloaded`)
     * - It is NOT the currently active icon (`icon.id != getActiveIconId(context)`)
     */
    fun deleteCustomIcon(context: Context, iconId: String): Boolean {
        val activeId = getActiveIconId(context)
        if (iconId == activeId) return false
        if (preloadedIcons.any { it.id == iconId }) return false

        val currentCustom = getCustomIcons(context)
        val target = currentCustom.find { it.id == iconId } ?: return false
        if (target.isPreloaded) return false

        target.customFilePath?.let { path ->
            try {
                File(path).delete()
            } catch (_: Exception) { }
        }

        val remaining = currentCustom.filterNot { it.id == iconId }
        persistCustomIconsList(context, remaining)
        return true
    }

    /**
     * Returns all recorded `AppIconDiagnosticEntry` logs in newest-first order.
     */
    fun getDiagnosticLogs(context: Context): List<AppIconDiagnosticEntry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_DIAGNOSTIC_LOGS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<AppIconDiagnosticEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    AppIconDiagnosticEntry(
                        timestamp = obj.optString("timestamp", ""),
                        iconId = obj.optString("iconId", ""),
                        iconLabel = obj.optString("iconLabel", ""),
                        isCustomGalleryBitmap = obj.optBoolean("isCustomGalleryBitmap", false),
                        previousEnabledAlias = obj.optString("previousEnabledAlias", "none"),
                        targetAlias = obj.optString("targetAlias", ""),
                        beforeComponentState = obj.optInt("beforeComponentState", 0),
                        afterComponentState = obj.optInt("afterComponentState", 0),
                        packageManagerStateVerified = obj.optBoolean("packageManagerStateVerified", false),
                        allOtherAliasesDisabledVerified = obj.optBoolean("allOtherAliasesDisabledVerified", false),
                        customBitmapDeliveryStatus = obj.optString("customBitmapDeliveryStatus", ""),
                        processTerminationTriggered = obj.optBoolean("processTerminationTriggered", false),
                        terminationDetail = obj.optString("terminationDetail", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clearDiagnosticLogs(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_DIAGNOSTIC_LOGS_JSON)
            .commit()
    }

    private fun recordDiagnosticLog(context: Context, entry: AppIconDiagnosticEntry) {
        try {
            Log.i(DIAG_TAG, entry.formatSummaryLine())
        } catch (_: Exception) { }

        val existing = getDiagnosticLogs(context)
        val updated = (listOf(entry) + existing).take(25)
        val arr = JSONArray()
        updated.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("timestamp", item.timestamp)
                    put("iconId", item.iconId)
                    put("iconLabel", item.iconLabel)
                    put("isCustomGalleryBitmap", item.isCustomGalleryBitmap)
                    put("previousEnabledAlias", item.previousEnabledAlias)
                    put("targetAlias", item.targetAlias)
                    put("beforeComponentState", item.beforeComponentState)
                    put("afterComponentState", item.afterComponentState)
                    put("packageManagerStateVerified", item.packageManagerStateVerified)
                    put("allOtherAliasesDisabledVerified", item.allOtherAliasesDisabledVerified)
                    put("customBitmapDeliveryStatus", item.customBitmapDeliveryStatus)
                    put("processTerminationTriggered", item.processTerminationTriggered)
                    put("terminationDetail", item.terminationDetail)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DIAGNOSTIC_LOGS_JSON, arr.toString())
            .commit()
    }

    /**
     * Synchronizes the enabled `<activity-alias>` in `PackageManager` with the currently saved
     * active icon ID on app startup without closing the app.
     */
    fun syncLauncherComponentState(context: Context) {
        val allIcons = getAllIcons(context)
        val activeId = getActiveIconId(context)
        val activeIcon = allIcons.find { it.id == activeId } ?: preloadedIcons.first()
        applyLauncherIcon(
            context = context,
            icon = activeIcon,
            closeAndRefreshLauncher = false
        )
    }

    /**
     * Applies the chosen [icon] via `PackageManager.setComponentEnabledSetting` and records a full
     * `AppIconDiagnosticEntry`.
     */
    fun applyLauncherIcon(
        context: Context,
        icon: AppIconOption,
        closeAndRefreshLauncher: Boolean = false
    ): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_ACTIVE_ICON_ID, icon.id).commit()

        val pm = context.packageManager
        val pkg = context.packageName

        val previousEnabledAlias = allAliasClassNames.firstOrNull { aliasName ->
            try {
                val state = pm.getComponentEnabledSetting(ComponentName(pkg, aliasName))
                state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                    (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && aliasName == "com.example.LauncherAliasRibbonC")
            } catch (_: Exception) {
                false
            }
        } ?: "com.example.LauncherAliasRibbonC"

        val customBmp = if (!icon.isPreloaded) loadIconBitmap(context, icon) else null

        // Always resolve to an exact preloaded preset alias so no random legacy logo ever affixes itself.
        val resolvedTargetAlias = if (icon.isPreloaded) {
            icon.aliasClassName.takeIf { it in preloadedAliasClassNames }
                ?: resolvePresetAlias(DEFAULT_ICON_ID)
        } else {
            val inferredBaseId = inferBasePresetId(
                storedBasePresetId = icon.basePresetId,
                iconId = icon.id,
                subtitle = icon.subtitle,
                label = icon.label
            )
            resolvePresetAlias(inferredBaseId)
        }

        if (!icon.isPreloaded && resolvedTargetAlias != icon.aliasClassName) {
            val updatedCustom = getCustomIcons(context).map { item ->
                if (item.id == icon.id) item.copy(aliasClassName = resolvedTargetAlias) else item
            }
            persistCustomIconsList(context, updatedCustom)
        }

        val targetComponent = ComponentName(pkg, resolvedTargetAlias)
        val beforeState = try {
            pm.getComponentEnabledSetting(targetComponent)
        } catch (_: Exception) {
            -1
        }

        // Toggle ActivityAlias in PackageManager: enable target FIRST, then disable all others
        // (including every legacy customAliasClassName so no stale random logo ever remains enabled)
        try {
            pm.setComponentEnabledSetting(
                targetComponent,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )

            allAliasClassNames.forEach { aliasName ->
                if (aliasName != resolvedTargetAlias) {
                    pm.setComponentEnabledSetting(
                        ComponentName(pkg, aliasName),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            }
        } catch (_: Exception) { }

        val afterState = try {
            pm.getComponentEnabledSetting(targetComponent)
        } catch (_: Exception) {
            -1
        }
        val pmTargetVerified = (afterState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        val pmOthersDisabledVerified = allAliasClassNames
            .filter { it != resolvedTargetAlias }
            .all { aliasName ->
                try {
                    pm.getComponentEnabledSetting(ComponentName(pkg, aliasName)) ==
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                } catch (_: Exception) {
                    false
                }
            }

        var bitmapDeliveryStatus = if (icon.isPreloaded) {
            "Preloaded APK Mipmap (${resolvedTargetAlias.substringAfterLast('.')})"
        } else {
            "Exact Base Preset Alias (${resolvedTargetAlias.substringAfterLast('.')})"
        }

        var pinPromptRequested = false
        if (!icon.isPreloaded && customBmp != null) {
            val w = customBmp.width
            val h = customBmp.height
            var shortcutStatus = "Custom Adaptive Bitmap ${w}x${h} + ${resolvedTargetAlias.substringAfterLast('.')}"
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val sm = context.getSystemService(ShortcutManager::class.java)
                    if (sm != null) {
                        val launchIntent = Intent(context, MainActivity::class.java).apply {
                            action = Intent.ACTION_MAIN
                            addCategory(Intent.CATEGORY_LAUNCHER)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                        val adaptiveIcon = Icon.createWithAdaptiveBitmap(customBmp)
                        val dynamicShortcut = ShortcutInfo.Builder(context, CUSTOM_SHORTCUT_ID)
                            .setShortLabel("CineMax")
                            .setLongLabel("CineMax")
                            .setIcon(adaptiveIcon)
                            .setIntent(launchIntent)
                            .build()

                        sm.setDynamicShortcuts(listOf(dynamicShortcut))
                        val updatedInPlace = sm.updateShortcuts(listOf(dynamicShortcut))

                        if (closeAndRefreshLauncher && sm.isRequestPinShortcutSupported) {
                            val pinShortcutId = "cinemax_pin_${icon.id.takeLast(24)}"
                            val pinnedShortcut = ShortcutInfo.Builder(context, pinShortcutId)
                                .setShortLabel("CineMax")
                                .setLongLabel("CineMax")
                                .setIcon(adaptiveIcon)
                                .setIntent(launchIntent)
                                .build()
                            pinPromptRequested = sm.requestPinShortcut(pinnedShortcut, null)
                            shortcutStatus = "Custom Adaptive Bitmap ${w}x${h} pinned (pinPrompt=$pinPromptRequested, updated=$updatedInPlace)"
                        } else {
                            shortcutStatus = "Custom Adaptive Bitmap ${w}x${h} synced (updated=$updatedInPlace)"
                        }
                    }
                }
            } catch (e: Exception) {
                shortcutStatus = "Custom Adaptive Bitmap ${w}x${h} (${e.javaClass.simpleName})"
            }
            bitmapDeliveryStatus = shortcutStatus
        }

        try {
            val bmp = customBmp ?: loadIconBitmap(context, icon)
            if (bmp != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                val taskDesc = ActivityManager.TaskDescription("CineMax", bmp, android.graphics.Color.BLACK)
                context.findActivity()?.setTaskDescription(taskDesc)
            }
        } catch (_: Exception) { }

        val activity = context.findActivity()
        // Keep activity alive if the Android system "Add to Home Screen" pin shortcut prompt is showing
        val willTerminateOrRefresh = closeAndRefreshLauncher && activity != null && !pinPromptRequested
        val terminationDetail = when {
            !closeAndRefreshLauncher -> "StartupSyncOnly (No process exit)"
            pinPromptRequested -> "System Home Screen Pin Prompt shown for exact custom bitmap"
            activity != null -> "HOME_INTENT launched + finishAndRemoveTask() executed"
            else -> "RefreshRequested (Headless/Test context — Activity not attached)"
        }

        val timestampStr = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        val diagEntry = AppIconDiagnosticEntry(
            timestamp = timestampStr,
            iconId = icon.id,
            iconLabel = icon.label,
            isCustomGalleryBitmap = !icon.isPreloaded,
            previousEnabledAlias = previousEnabledAlias,
            targetAlias = resolvedTargetAlias,
            beforeComponentState = beforeState,
            afterComponentState = afterState,
            packageManagerStateVerified = pmTargetVerified,
            allOtherAliasesDisabledVerified = pmOthersDisabledVerified,
            customBitmapDeliveryStatus = bitmapDeliveryStatus,
            processTerminationTriggered = willTerminateOrRefresh,
            terminationDetail = terminationDetail
        )
        recordDiagnosticLog(context, diagEntry)

        if (willTerminateOrRefresh) {
            try {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(homeIntent)
                activity?.finishAndRemoveTask()
            } catch (_: Exception) { }
        }

        return if (pinPromptRequested) {
            "Applied \"${icon.label}\" — confirm the Home Screen prompt to pin your exact custom-colored icon."
        } else {
            "Applied \"${icon.label}\" (${if (pmTargetVerified) "PM Verified ENABLED" else "PM State $afterState"})."
        }
    }

    fun loadIconBitmap(context: Context, icon: AppIconOption): Bitmap? {
        return try {
            when {
                icon.drawableResId != null -> BitmapFactory.decodeResource(context.resources, icon.drawableResId)
                !icon.customFilePath.isNullOrBlank() -> BitmapFactory.decodeFile(icon.customFilePath)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }
}

private tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Dedicated Settings Card named "ICON" that opens the ICON folder containing the 3 locked original
 * presets, the Preset Color Customizer Studio (which saves every customized preset as a separate
 * deletable icon without overwriting the originals), and the ActivityAlias Diagnostic Log.
 */
@Composable
fun IconFolderSettingsCard(
    accentColor: Color,
    opacityFactor: Float
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalHapticsEnabled.current

    var activeIconId by remember { mutableStateOf(AppIconManager.getActiveIconId(context)) }
    var customIcons by remember { mutableStateOf(AppIconManager.getCustomIcons(context)) }
    var diagnosticLogs by remember { mutableStateOf(AppIconManager.getDiagnosticLogs(context)) }
    var showIconFolderDialog by remember { mutableStateOf(false) }
    var customizingBasePresetId by remember { mutableStateOf<String?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val allIcons = remember(customIcons) { AppIconManager.preloadedIcons + customIcons }
    val activeIcon = remember(allIcons, activeIconId) {
        allIcons.find { it.id == activeIconId } ?: AppIconManager.preloadedIcons.first()
    }

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_icon_folder_card"),
        cornerRadius = 24.dp
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(accentColor.copy(alpha = 0.16f))
                            .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = "ICON Folder",
                            tint = accentColor,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "ICON",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.2.sp
                            ),
                            color = FrostWhite
                        )
                        Text(
                            text = "${AppIconManager.preloadedIcons.size} Locked Presets + ${customIcons.size} Customized Icons",
                            style = MaterialTheme.typography.bodySmall,
                            color = SteelBlue
                        )
                    }
                }

                GlassPillButton(
                    text = "Open ICON",
                    icon = Icons.Default.FolderOpen,
                    isActive = true,
                    compact = true,
                    onClick = {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        customIcons = AppIconManager.getCustomIcons(context)
                        activeIconId = AppIconManager.getActiveIconId(context)
                        diagnosticLogs = AppIconManager.getDiagnosticLogs(context)
                        showIconFolderDialog = true
                    },
                    modifier = Modifier.testTag("open_icon_folder_btn")
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Active Launcher Icon Summary Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MidnightNavy.copy(alpha = (0.72f * opacityFactor).coerceIn(0.15f, 0.95f)))
                    .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .clickable {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        customIcons = AppIconManager.getCustomIcons(context)
                        activeIconId = AppIconManager.getActiveIconId(context)
                        diagnosticLogs = AppIconManager.getDiagnosticLogs(context)
                        showIconFolderDialog = true
                    }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    AppIconThumbnail(
                        icon = activeIcon,
                        size = 52.dp,
                        cornerRadius = 14.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Current App Icon",
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor
                        )
                        Text(
                            text = activeIcon.label,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = FrostWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (activeIcon.isPreloaded) "Original Preset App Icon (Locked)" else "Customized Preset Icon (Saved Separately)",
                            style = MaterialTheme.typography.labelSmall,
                            color = SteelBlue
                        )
                    }
                }

                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Open ICON Folder",
                    tint = IcyBlue
                )
            }
        }
    }

    if (showIconFolderDialog) {
        IconFolderVaultDialog(
            preloadedIcons = AppIconManager.preloadedIcons,
            customIcons = customIcons,
            activeIconId = activeIconId,
            diagnosticLogs = diagnosticLogs,
            accentColor = accentColor,
            statusBanner = statusBanner,
            onDismissStatusBanner = { statusBanner = null },
            onSelectIcon = { chosen ->
                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                activeIconId = chosen.id
                statusBanner = AppIconManager.applyLauncherIcon(
                    context = context,
                    icon = chosen,
                    closeAndRefreshLauncher = true
                )
                customIcons = AppIconManager.getCustomIcons(context)
                diagnosticLogs = AppIconManager.getDiagnosticLogs(context)
            },
            onDeleteCustomIcon = { target ->
                if (AppIconManager.canDeleteIcon(target, activeIconId)) {
                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val deleted = AppIconManager.deleteCustomIcon(context, target.id)
                    if (deleted) {
                        customIcons = AppIconManager.getCustomIcons(context)
                        statusBanner = "Deleted customized icon \"${target.label}\"."
                    }
                } else {
                    statusBanner = "Currently active icon cannot be deleted while in use."
                }
            },
            onClearDiagnosticLogs = {
                AppIconManager.clearDiagnosticLogs(context)
                diagnosticLogs = emptyList()
            },
            onOpenPresetCustomizer = { initialPresetId ->
                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                customizingBasePresetId = initialPresetId
            },
            onDismiss = { showIconFolderDialog = false }
        )
    }

    if (customizingBasePresetId != null) {
        PresetIconCustomizerDialog(
            initialBasePresetId = customizingBasePresetId!!,
            accentColor = accentColor,
            onCancel = { customizingBasePresetId = null },
            onSaveCustomizedPreset = { basePresetId, paletteId, customName, customEmblemHex, customBgHex, applyImmediately ->
                val savedOption = AppIconManager.saveCustomizedPresetIcon(
                    context = context,
                    basePresetId = basePresetId,
                    paletteId = paletteId,
                    customLabel = customName,
                    customEmblemColorHex = customEmblemHex,
                    customBackgroundColorHex = customBgHex
                )
                customIcons = AppIconManager.getCustomIcons(context)
                customizingBasePresetId = null
                if (applyImmediately) {
                    activeIconId = savedOption.id
                    statusBanner = AppIconManager.applyLauncherIcon(
                        context = context,
                        icon = savedOption,
                        closeAndRefreshLauncher = true
                    )
                    diagnosticLogs = AppIconManager.getDiagnosticLogs(context)
                } else {
                    statusBanner = "Saved \"${savedOption.label}\" as a separate icon! Original preset remains untouched."
                }
            }
        )
    }
}

@Composable
private fun AppIconThumbnail(
    icon: AppIconOption,
    size: androidx.compose.ui.unit.Dp,
    cornerRadius: androidx.compose.ui.unit.Dp,
    isCircular: Boolean = false
) {
    val shape = if (isCircular) CircleShape else RoundedCornerShape(cornerRadius)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(DeepBlack)
            .border(1.dp, FrostWhite.copy(alpha = 0.18f), shape),
        contentAlignment = Alignment.Center
    ) {
        if (icon.drawableResId != null) {
            Image(
                painter = painterResource(id = icon.drawableResId),
                contentDescription = icon.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (!icon.customFilePath.isNullOrBlank()) {
            val bitmap = remember(icon.customFilePath) {
                try {
                    BitmapFactory.decodeFile(icon.customFilePath)
                } catch (_: Exception) {
                    null
                }
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = icon.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Palette,
                    contentDescription = icon.label,
                    tint = ElectricCyan
                )
            }
        }
    }
}

@Composable
private fun IconFolderVaultDialog(
    preloadedIcons: List<AppIconOption>,
    customIcons: List<AppIconOption>,
    activeIconId: String,
    diagnosticLogs: List<AppIconDiagnosticEntry>,
    accentColor: Color,
    statusBanner: String?,
    onDismissStatusBanner: () -> Unit,
    onSelectIcon: (AppIconOption) -> Unit,
    onDeleteCustomIcon: (AppIconOption) -> Unit,
    onClearDiagnosticLogs: () -> Unit,
    onOpenPresetCustomizer: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var showDiagnosticPanel by remember { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 24.dp)
                .testTag("icon_folder_vault_dialog"),
            shape = RoundedCornerShape(28.dp),
            color = MidnightNavy.copy(alpha = 0.98f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = "ICON Studio",
                            tint = accentColor,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "ICON VAULT & STUDIO",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 1.2.sp
                                ),
                                color = FrostWhite
                            )
                            Text(
                                text = "${preloadedIcons.size} Locked Preset Designs • Customize Colors & Save as Separate Icons",
                                style = MaterialTheme.typography.bodySmall,
                                color = SteelBlue
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_icon_folder_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close ICON Folder",
                            tint = FrostWhite
                        )
                    }
                }

                if (statusBanner != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(accentColor.copy(alpha = 0.16f))
                            .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusBanner,
                            style = MaterialTheme.typography.labelMedium,
                            color = FrostWhite,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismissStatusBanner) {
                            Text("OK", color = accentColor)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Primary Action: Customize Preset Icon Colors (saves as a new separate icon without overwriting originals)
                GlassPillButton(
                    text = "Customize Preset Colors (Save as New Icon)",
                    icon = Icons.Default.ColorLens,
                    isActive = true,
                    onClick = { onOpenPresetCustomizer(AppIconManager.DEFAULT_ICON_ID) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("icon_customize_preset_btn")
                )

                Spacer(modifier = Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    // SECTION 1: 3 ORIGINAL LOCKED PRESET ICONS (Never overwritten, never deletable)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "ORIGINAL PRESET ICONS (${preloadedIcons.size} • LOCKED)",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.1.sp
                            ),
                            color = accentColor
                        )
                        Text(
                            text = "Tap any original preset to apply it, or tap \"Customize\" under a preset to style its C-emblem & background colors and save a new separate icon.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SteelBlue
                        )

                        val preloadedRows = preloadedIcons.chunked(3)
                        preloadedRows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowItems.forEach { icon ->
                                    val isSelected = icon.id == activeIconId
                                    Box(modifier = Modifier.weight(1f)) {
                                        IconGridTile(
                                            icon = icon,
                                            isActive = isSelected,
                                            showDeleteButton = false, // NEVER show delete option for original presets
                                            accentColor = accentColor,
                                            onSelect = { onSelectIcon(icon) },
                                            onDelete = {},
                                            onCustomizePreset = { onOpenPresetCustomizer(icon.id) }
                                        )
                                    }
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = SteelBlue.copy(alpha = 0.24f))

                    // SECTION 2: SAVED CUSTOMIZED PRESET ICONS (Each saved as a separate deletable icon)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "SAVED CUSTOMIZED PRESETS (${customIcons.size})",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.1.sp
                            ),
                            color = accentColor
                        )
                        Text(
                            text = "Every color-customized preset is saved here as a separate icon without overwriting the locked originals. Inactive custom icons can be deleted.",
                            style = MaterialTheme.typography.labelSmall,
                            color = SteelBlue
                        )

                        if (customIcons.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(DeepBlack.copy(alpha = 0.55f))
                                    .border(1.dp, SteelBlue.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                                    .clickable { onOpenPresetCustomizer(AppIconManager.DEFAULT_ICON_ID) }
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Default.ColorLens,
                                        contentDescription = "Customize Preset Colors",
                                        tint = accentColor,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "No customized preset icons saved yet",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = FrostWhite
                                    )
                                    Text(
                                        text = "Tap \"Customize Preset Colors\" above to customize the emblem and background colors of any preset and save it as a separate icon.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SteelBlue,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else {
                            val customRows = customIcons.chunked(3)
                            customRows.forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    rowItems.forEach { icon ->
                                        val isSelected = icon.id == activeIconId
                                        val canDelete = AppIconManager.canDeleteIcon(icon, activeIconId)
                                        Box(modifier = Modifier.weight(1f)) {
                                            IconGridTile(
                                                icon = icon,
                                                isActive = isSelected,
                                                showDeleteButton = canDelete,
                                                accentColor = accentColor,
                                                onSelect = { onSelectIcon(icon) },
                                                onDelete = { onDeleteCustomIcon(icon) }
                                            )
                                        }
                                    }
                                    repeat(3 - rowItems.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = SteelBlue.copy(alpha = 0.24f))

                    // SECTION 3: ACTIVITYALIAS & PACKAGEMANAGER DIAGNOSTIC LOG
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(DeepBlack.copy(alpha = 0.72f))
                            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                            .padding(14.dp)
                            .testTag("icon_diagnostic_log_panel"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Terminal,
                                    contentDescription = "Diagnostic Log",
                                    tint = accentColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "ACTIVITYALIAS SWITCHING DIAGNOSTIC LOG (${diagnosticLogs.size})",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.8.sp
                                    ),
                                    color = accentColor
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (diagnosticLogs.isNotEmpty()) {
                                    TextButton(
                                        onClick = onClearDiagnosticLogs,
                                        modifier = Modifier.testTag("clear_icon_diag_logs_btn")
                                    ) {
                                        Text("Clear", color = SteelBlue, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                TextButton(onClick = { showDiagnosticPanel = !showDiagnosticPanel }) {
                                    Text(
                                        text = if (showDiagnosticPanel) "Hide" else "Show",
                                        color = FrostWhite,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }

                        if (showDiagnosticPanel) {
                            if (diagnosticLogs.isEmpty()) {
                                Text(
                                    text = "No icon switch diagnostic events recorded yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SteelBlue
                                )
                            } else {
                                diagnosticLogs.take(6).forEach { entry ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MidnightNavy.copy(alpha = 0.85f))
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "${entry.timestamp} • ${entry.iconLabel}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = FrostWhite
                                            )
                                            Text(
                                                text = if (entry.packageManagerStateVerified && entry.allOtherAliasesDisabledVerified) {
                                                    "PM VERIFIED"
                                                } else {
                                                    "PM CHECK"
                                                },
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                                color = if (entry.packageManagerStateVerified) Color(0xFF00F5D4) else Color(0xFFFFB703)
                                            )
                                        }
                                        Text(
                                            text = "Alias: ${entry.previousEnabledAlias.substringAfterLast('.')} -> ${entry.targetAlias.substringAfterLast('.')} (${AppIconDiagnosticEntry.stateCodeToString(entry.beforeComponentState)} -> ${AppIconDiagnosticEntry.stateCodeToString(entry.afterComponentState)})",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp
                                            ),
                                            color = IcyBlue
                                        )
                                        Text(
                                            text = "Icon Delivery: ${entry.customBitmapDeliveryStatus}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp
                                            ),
                                            color = SteelBlue
                                        )
                                        Text(
                                            text = "Process/Refresh: ${entry.terminationDetail}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp
                                            ),
                                            color = accentColor
                                        )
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
private fun IconGridTile(
    icon: AppIconOption,
    isActive: Boolean,
    showDeleteButton: Boolean,
    accentColor: Color,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    onCustomizePreset: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (isActive) accentColor.copy(alpha = 0.18f)
                else DeepBlack.copy(alpha = 0.65f)
            )
            .border(
                width = if (isActive) 2.dp else 1.dp,
                color = if (isActive) accentColor else SteelBlue.copy(alpha = 0.28f),
                shape = RoundedCornerShape(18.dp)
            )
            .clickable { onSelect() }
            .padding(10.dp)
            .testTag("icon_tile_${icon.id}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            contentAlignment = Alignment.Center
        ) {
            AppIconThumbnail(
                icon = icon,
                size = 82.dp,
                cornerRadius = 20.dp
            )

            if (!icon.isPreloaded && showDeleteButton) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFD90429).copy(alpha = 0.92f))
                        .clickable { onDelete() }
                        .testTag("delete_custom_icon_btn_${icon.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete ${icon.label}",
                        tint = FrostWhite,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else if (!icon.isPreloaded && isActive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(RoundedCornerShape(8.dp))
                        .background(accentColor.copy(alpha = 0.92f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                        .testTag("active_custom_icon_locked_${icon.id}")
                ) {
                    Text(
                        text = "IN USE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = DeepBlack
                    )
                }
            } else if (icon.isPreloaded && isActive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(accentColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Active Icon",
                        tint = DeepBlack,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = icon.label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.sp,
                lineHeight = 13.5.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
            ),
            color = FrostWhite,
            textAlign = TextAlign.Center,
            maxLines = 2,
            softWrap = true,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = if (isActive) "Applied" else "Tap to Apply",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = if (isActive) accentColor else SteelBlue,
            maxLines = 1
        )

        if (icon.isPreloaded && onCustomizePreset != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentColor.copy(alpha = 0.16f))
                    .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .clickable { onCustomizePreset() }
                    .padding(vertical = 4.dp, horizontal = 6.dp)
                    .testTag("customize_preset_btn_${icon.id}"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.ColorLens,
                    contentDescription = "Customize ${icon.label}",
                    tint = accentColor,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Customize",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = FrostWhite
                )
            }
        }
    }
}

/**
 * Interactive Preset Color & Section Customizer Studio:
 * - Pick any of the 3 locked base presets (Ribbon C, Film-Reel C, Gold Swirl C)
 * - Choose a full Color Theme Palette OR independently customize the C-Emblem Color Section and Background Color Section
 * - Enter a custom name label
 * - Always saves the customized icon as a NEW SEPARATE deletable icon in the collection without overwriting the 3 originals
 */
@Composable
fun PresetIconCustomizerDialog(
    initialBasePresetId: String,
    accentColor: Color,
    onCancel: () -> Unit,
    onSaveCustomizedPreset: (
        basePresetId: String,
        paletteId: String,
        customName: String?,
        customEmblemHex: Int,
        customBgHex: Int,
        applyImmediately: Boolean
    ) -> Unit
) {
    val context = LocalContext.current
    var selectedBasePresetId by remember { mutableStateOf(initialBasePresetId) }
    var selectedPalette by remember { mutableStateOf(AppIconManager.presetColorPalettes.first()) }
    var selectedEmblemColorHex by remember { mutableIntStateOf(selectedPalette.emblemColorHex) }
    var selectedBgColorHex by remember { mutableIntStateOf(selectedPalette.backgroundColorHex) }
    var customIconName by remember { mutableStateOf("") }

    val previewBitmap = remember(selectedBasePresetId, selectedEmblemColorHex, selectedBgColorHex) {
        val r = (android.graphics.Color.red(selectedEmblemColorHex) + 75).coerceAtMost(255)
        val g = (android.graphics.Color.green(selectedEmblemColorHex) + 75).coerceAtMost(255)
        val b = (android.graphics.Color.blue(selectedEmblemColorHex) + 75).coerceAtMost(255)
        val secondaryHex = android.graphics.Color.rgb(r, g, b)
        AppIconManager.renderCustomizedPresetBitmap(
            context = context,
            basePresetId = selectedBasePresetId,
            emblemColorHex = selectedEmblemColorHex,
            secondaryEmblemHex = secondaryHex,
            backgroundColorHex = selectedBgColorHex,
            targetSizePx = 256
        )
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 20.dp)
                .testTag("preset_icon_customizer_dialog"),
            shape = RoundedCornerShape(28.dp),
            color = MidnightNavy
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CUSTOMIZE PRESET ICON",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.1.sp
                            ),
                            color = FrostWhite
                        )
                        Text(
                            text = "Saves as a new separate icon — original preset is never overwritten",
                            style = MaterialTheme.typography.bodySmall,
                            color = SteelBlue
                        )
                    }
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = "Close Customizer", tint = FrostWhite)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Live Preview Card (Square 1:1 & Round 1:1 Adaptive Previews)
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                bitmap = previewBitmap.asImageBitmap(),
                                contentDescription = "Square Customized Preset Preview",
                                modifier = Modifier
                                    .size(88.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .border(2.dp, accentColor, RoundedCornerShape(20.dp))
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Square Launcher", style = MaterialTheme.typography.labelSmall, color = FrostWhite)
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                bitmap = previewBitmap.asImageBitmap(),
                                contentDescription = "Round Customized Preset Preview",
                                modifier = Modifier
                                    .size(88.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, accentColor, CircleShape)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Round Launcher", style = MaterialTheme.typography.labelSmall, color = FrostWhite)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 1. Choose Base Preset Design (All preloaded presets)
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "1. BASE PRESET EMBLEM (${AppIconManager.preloadedIcons.size} DESIGNS)",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp
                        ),
                        color = accentColor
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppIconManager.preloadedIcons.forEach { preset ->
                            val isSelected = preset.id == selectedBasePresetId
                            val shortTitle = when (preset.id) {
                                "preloaded_ribbon_c" -> "Ribbon C"
                                "preloaded_film_c" -> "Film-Reel C"
                                "preloaded_gold_c" -> "Swirl C"
                                "preloaded_prism_c" -> "Prism C"
                                "preloaded_cinema_lens" -> "Lens"
                                "preloaded_clapper" -> "Clapper"
                                "preloaded_neon_reel" -> "Neon Reel"
                                "preloaded_crimson_ticket" -> "VIP Ticket"
                                "preloaded_obsidian_play" -> "Obsidian"
                                else -> preset.label
                            }
                            Column(
                                modifier = Modifier
                                    .width(86.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isSelected) accentColor.copy(alpha = 0.22f) else DeepBlack.copy(alpha = 0.6f))
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) accentColor else SteelBlue.copy(alpha = 0.3f),
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .clickable { selectedBasePresetId = preset.id }
                                    .padding(vertical = 8.dp, horizontal = 6.dp)
                                    .testTag("select_base_preset_${preset.id}"),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                AppIconThumbnail(
                                    icon = preset,
                                    size = 38.dp,
                                    cornerRadius = 10.dp
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = shortTitle,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = FrostWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 2. Curated Color Theme Palettes
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "2. COLOR THEME PALETTES",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp
                        ),
                        color = accentColor
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppIconManager.presetColorPalettes.forEach { palette ->
                            val isSelected = selectedPalette.id == palette.id &&
                                selectedEmblemColorHex == palette.emblemColorHex &&
                                selectedBgColorHex == palette.backgroundColorHex
                            Column(
                                modifier = Modifier
                                    .width(105.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (isSelected) accentColor.copy(alpha = 0.2f) else DeepBlack.copy(alpha = 0.65f))
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) accentColor else SteelBlue.copy(alpha = 0.3f),
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable {
                                        selectedPalette = palette
                                        selectedEmblemColorHex = palette.emblemColorHex
                                        selectedBgColorHex = palette.backgroundColorHex
                                    }
                                    .padding(10.dp)
                                    .testTag("preset_palette_${palette.id}"),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy((-8).dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color(palette.emblemColorHex))
                                            .border(1.5.dp, FrostWhite, CircleShape)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color(palette.backgroundColorHex))
                                            .border(1.5.dp, FrostWhite.copy(alpha = 0.7f), CircleShape)
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = palette.name,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = FrostWhite,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 3. C-Emblem Color Section Override
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "3. C-EMBLEM COLOR SECTION",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp
                        ),
                        color = accentColor
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppIconManager.emblemSectionColors.forEach { option ->
                            val isSelected = selectedEmblemColorHex == option.colorHex
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clickable { selectedEmblemColorHex = option.colorHex }
                                    .testTag("emblem_color_${option.id}")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(option.colorHex))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) FrostWhite else SteelBlue.copy(alpha = 0.4f),
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = option.name,
                                            tint = DeepBlack,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = option.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) FrostWhite else SteelBlue
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    IconColorSliderPanel(
                        selectedColorHex = selectedEmblemColorHex,
                        accentColor = accentColor,
                        sectionPrefix = "emblem",
                        onColorChange = { selectedEmblemColorHex = it }
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 4. Background Color Section Override
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "4. BACKGROUND COLOR SECTION",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp
                        ),
                        color = accentColor
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppIconManager.backgroundSectionColors.forEach { option ->
                            val isSelected = selectedBgColorHex == option.colorHex
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clickable { selectedBgColorHex = option.colorHex }
                                    .testTag("bg_color_${option.id}")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(option.colorHex))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) accentColor else SteelBlue.copy(alpha = 0.4f),
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = option.name,
                                            tint = accentColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = option.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) FrostWhite else SteelBlue
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    IconColorSliderPanel(
                        selectedColorHex = selectedBgColorHex,
                        accentColor = accentColor,
                        sectionPrefix = "bg",
                        onColorChange = { selectedBgColorHex = it }
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 5. Custom Icon Name Label Input
                OutlinedTextField(
                    value = customIconName,
                    onValueChange = { customIconName = it },
                    label = { Text("Custom Icon Name (Optional)") },
                    placeholder = { Text("e.g., Cherry Ribbon C") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accentColor,
                        unfocusedBorderColor = SteelBlue.copy(alpha = 0.4f),
                        focusedTextColor = FrostWhite,
                        unfocusedTextColor = FrostWhite,
                        focusedLabelColor = accentColor,
                        unfocusedLabelColor = SteelBlue
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("preset_custom_name_input")
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Save Actions (Always saves as a separate icon without overwriting the original preset)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassPillButton(
                        text = "Save as New Icon & Apply Now",
                        icon = Icons.Default.CheckCircle,
                        isActive = true,
                        onClick = {
                            onSaveCustomizedPreset(
                                selectedBasePresetId,
                                selectedPalette.id,
                                customIconName,
                                selectedEmblemColorHex,
                                selectedBgColorHex,
                                true
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("preset_save_and_apply_btn")
                    )

                    GlassPillButton(
                        text = "Save as Separate Icon in Collection",
                        icon = Icons.Default.Save,
                        isActive = false,
                        onClick = {
                            onSaveCustomizedPreset(
                                selectedBasePresetId,
                                selectedPalette.id,
                                customIconName,
                                selectedEmblemColorHex,
                                selectedBgColorHex,
                                false
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("preset_save_only_btn")
                    )
                }
            }
        }
    }
}
