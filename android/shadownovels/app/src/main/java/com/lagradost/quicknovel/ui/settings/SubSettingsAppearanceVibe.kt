package com.lagradost.quicknovel.ui.settings
import androidx.compose.foundation.lazy.LazyListScope

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.preference.PreferenceManager
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ui.theme.QuickNovelTheme
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.ui.theme.VibePrefs
import com.lagradost.quicknovel.ui.theme.rememberAccentGradientBrush
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView

@OptIn(ExperimentalMaterial3Api::class)

internal fun LazyListScope.subSettingsAppearanceItems(
    sharedPrefs: android.content.SharedPreferences,
    context: android.content.Context,
    getBoolean: (String, Boolean) -> Boolean,
    getInt: (String, Int) -> Int,
    getString: (String, String) -> String,
    onPreferenceClick: (String) -> Unit,
    onPreferenceChange: (String, Any) -> Unit,
    bump: () -> Unit
) {
        // ─── Background Customizations Category ───
        item { PreferenceHeader("Background & treatment") }

        item {
            ActionPreferenceCard(
                title = "Custom Background Image",
                summary = getString("background_image", "Tap to pick a custom background image"),
                iconRes = R.drawable.ic_baseline_public_24,
                onClick = { onPreferenceClick("background_image") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Background Effect Preset",
                summary = getBackgroundEffectLabel(context, getString("background_effect_mode", "none")),
                iconRes = R.drawable.ic_baseline_tune_24,
                onClick = { onPreferenceClick("background_effect_mode") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Reset Background",
                summary = "Remove custom background and return to default",
                iconRes = R.drawable.baseline_restore_page_24,
                onClick = { onPreferenceClick("reset_background") }
            )
        }

        item {
            StepSelectorPreferenceCard(
                title = "Background Blur",
                value = getInt("background_blur", 0),
                min = 0,
                max = 100,
                step = 5,
                valueSuffix = "%",
                iconRes = R.drawable.ic_baseline_tune_24,
                presets = listOf(0, 10, 25, 50, 80),
                onValueChange = { value ->
                    sharedPrefs.edit().putInt("background_blur", value).apply()
                    onPreferenceChange("background_blur", value)
                    bump()
                }
            )
        }

        item {
            StepSelectorPreferenceCard(
                title = "Background Dim",
                value = getInt("background_dim", 0),
                min = 0,
                max = 100,
                step = 5,
                valueSuffix = "%",
                iconRes = R.drawable.ic_baseline_tune_24,
                presets = listOf(0, 10, 25, 50, 80),
                onValueChange = { value ->
                    sharedPrefs.edit().putInt("background_dim", value).apply()
                    onPreferenceChange("background_dim", value)
                    bump()
                }
            )
        }

        item {
            StepSelectorPreferenceCard(
                title = "Background Grain",
                value = getInt("background_grain", 0),
                min = 0,
                max = 100,
                step = 5,
                valueSuffix = "%",
                iconRes = R.drawable.ic_baseline_tune_24,
                presets = listOf(0, 10, 25, 50, 80),
                onValueChange = { value ->
                    sharedPrefs.edit().putInt("background_grain", value).apply()
                    onPreferenceChange("background_grain", value)
                    bump()
                }
            )
        }

        item {
            StepSelectorPreferenceCard(
                title = "Background Vignette",
                value = getInt("background_vignette", 0),
                min = 0,
                max = 100,
                step = 5,
                valueSuffix = "%",
                iconRes = R.drawable.ic_baseline_tune_24,
                presets = listOf(0, 10, 25, 50, 80),
                onValueChange = { value ->
                    sharedPrefs.edit().putInt("background_vignette", value).apply()
                    onPreferenceChange("background_vignette", value)
                    bump()
                }
            )
        }

        // ─── Theme & Branding Category ───
        item { PreferenceHeader("Theme & font layout") }

        item {
            ActionPreferenceCard(
                title = "Novel Detail Layout",
                summary = getDetailScreenStyleLabel(getString("detail_screen_style", "0")),
                iconRes = R.drawable.ic_baseline_menu_book_24,
                onClick = { onPreferenceClick("detail_screen_style") }
            )
        }

        item {
            val themeLabel = when (getString("theme_key", "Amoled")) {
                "Verdigris" -> "Verdigris — Night"
                "Light", "AmoledLight" -> "Press — Paper"
                else -> "Press — Ink"
            }
            ActionPreferenceCard(
                title = "App Theme",
                summary = themeLabel,
                iconRes = R.drawable.ic_baseline_color_lens_24,
                onClick = { onPreferenceClick("theme_key") }
            )
        }

        if (getBoolean(VibePrefs.ACCENT_GRADIENT_ENABLED, false)) {
            item {
                ActionPreferenceCard(
                    title = "Gradient End Color",
                    summary = "Tap to pick the second color of the accent gradient",
                    iconRes = R.drawable.ic_baseline_color_lens_24,
                    onClick = { onPreferenceClick("accent_gradient_end_color") }
                )
            }
        }

        item {
            ActionPreferenceCard(
                title = "App Font Style",
                summary = getFontLabel(getString("app_font_key", "default")),
                iconRes = R.drawable.ic_baseline_font_download_24,
                onClick = { onPreferenceClick("app_font_key") }
            )
        }

        // ─── Our NEW Premium Dynamic Font Size Step Selector! ───
        item {
            StepSelectorPreferenceCard(
                title = "Global Font Size Scale",
                value = getInt("app_font_scale", 100),
                min = 80,
                max = 130,
                step = 5,
                valueSuffix = "%",
                iconRes = R.drawable.ic_baseline_font_download_24,
                onValueChange = { value ->
                    sharedPrefs.edit().putInt("app_font_scale", value).apply()
                    onPreferenceChange("app_font_scale", value)
                    bump()
                }
            )
        }

        item {
            SwitchPreferenceCard(
                title = "Custom Background in Reader",
                summary = "Apply global background image and effect presets to the reader",
                checked = getBoolean("reader_background", false),
                iconRes = R.drawable.ic_baseline_menu_book_24,
                onCheckedChange = { checked ->
                    sharedPrefs.edit().putBoolean("reader_background", checked).apply()
                    onPreferenceChange("reader_background", checked)
                    bump()
                }
            )
        }

        item {
            SwitchPreferenceCard(
                title = "Tactile Cover Response",
                summary = "Enable premium 3D physical tilt effect when touching book covers",
                checked = getBoolean("library_tactile_response", true),
                iconRes = R.drawable.ic_baseline_stay_current_portrait_24,
                onCheckedChange = { checked ->
                    sharedPrefs.edit().putBoolean("library_tactile_response", checked).apply()
                    onPreferenceChange("library_tactile_response", checked)
                    bump()
                }
            )
        }
}

internal fun LazyListScope.subSettingsVibeItems(
    sharedPrefs: android.content.SharedPreferences,
    context: android.content.Context,
    getBoolean: (String, Boolean) -> Boolean,
    getInt: (String, Int) -> Int,
    getString: (String, String) -> String,
    onPreferenceClick: (String) -> Unit,
    onPreferenceChange: (String, Any) -> Unit,
    bump: () -> Unit
) {
        // ─── Vibe & Aura Settings ───────────────────────────────

        item { PreferenceHeader("Performance Settings") }

        item {
            SwitchPreferenceCard(
                title = "Performance Mode (Eco Mode)",
                summary = "Disable all visual shimmers, background blur, and spring animations to save battery and speed up older devices",
                checked = getBoolean(VibePrefs.PERFORMANCE_MODE_ENABLED, false),
                iconRes = R.drawable.ic_baseline_tune_24,
                onCheckedChange = { checked ->
                    sharedPrefs.edit().putBoolean(VibePrefs.PERFORMANCE_MODE_ENABLED, checked).apply()
                    onPreferenceChange(VibePrefs.PERFORMANCE_MODE_ENABLED, checked)
                    bump()
                }
            )
        }

        // ─ Experimental Aesthetics master gate
        item { PreferenceHeader("Experimental Aesthetics") }

        item {
            SwitchPreferenceCard(
                title = "Experimental Visuals",
                summary = "Enable premium generative visuals (Higher Power Consumption)",
                checked = getBoolean("experimental_visuals", false),
                iconRes = R.drawable.ic_baseline_star_24,
                onCheckedChange = { checked ->
                    sharedPrefs.edit().putBoolean("experimental_visuals", checked).apply()
                    onPreferenceChange("experimental_visuals", checked)
                    bump()
                }
            )
        }

        // ─ PREMIUM VISUALS GROUP ────────────────────────────
        item { PreferenceHeader("Premium Visuals") }

        item {
            SwitchPreferenceCard(
                title = "Premium Visuals",
                summary = "Unlock Cover Aura Glow & Reader Ink Flow — best on high-end devices",
                checked = getBoolean(VibePrefs.PREMIUM_VISUALS_ENABLED, false),
                iconRes = R.drawable.ic_baseline_star_24,
                onCheckedChange = { checked ->
                    sharedPrefs.edit().putBoolean(VibePrefs.PREMIUM_VISUALS_ENABLED, checked).apply()
                    onPreferenceChange(VibePrefs.PREMIUM_VISUALS_ENABLED, checked)
                    bump()
                }
            )
        }

        if (getBoolean(VibePrefs.PREMIUM_VISUALS_ENABLED, false)) {
            item {
                SwitchPreferenceCard(
                    title = "Cover Aura Glow",
                    summary = "Each book cover radiates its own unique dominant color glow",
                    checked = getBoolean(VibePrefs.COVER_AURA_GLOW, false),
                    iconRes = R.drawable.ic_baseline_color_lens_24,
                    onCheckedChange = { checked ->
                        sharedPrefs.edit().putBoolean(VibePrefs.COVER_AURA_GLOW, checked).apply()
                        onPreferenceChange(VibePrefs.COVER_AURA_GLOW, checked)
                        bump()
                    }
                )
            }

            item {
                SwitchPreferenceCard(
                    title = "Reader Ink Flow",
                    summary = "Reading surface shifts between cool and warm tones as you scroll",
                    checked = getBoolean(VibePrefs.READER_INK_FLOW, false),
                    iconRes = R.drawable.ic_baseline_menu_book_24,
                    onCheckedChange = { checked ->
                        sharedPrefs.edit().putBoolean(VibePrefs.READER_INK_FLOW, checked).apply()
                        onPreferenceChange(VibePrefs.READER_INK_FLOW, checked)
                        bump()
                    }
                )
            }
        }

        // ─ AESTHETIC PERSONALIZATION GROUP ─────────────────
        item { PreferenceHeader("Aesthetic Personalization") }

        item {
            SwitchPreferenceCard(
                title = "Aesthetic Personalization",
                summary = "Glass Opacity, Card Border Style & Noise Texture surface controls",
                checked = getBoolean(VibePrefs.AESTHETIC_PERSONA_ENABLED, false),
                iconRes = R.drawable.ic_baseline_tune_24,
                onCheckedChange = { checked ->
                    sharedPrefs.edit().putBoolean(VibePrefs.AESTHETIC_PERSONA_ENABLED, checked).apply()
                    onPreferenceChange(VibePrefs.AESTHETIC_PERSONA_ENABLED, checked)
                    bump()
                }
            )
        }

        if (getBoolean(VibePrefs.AESTHETIC_PERSONA_ENABLED, false)) {
            // Glass Opacity
            item {
                SwitchPreferenceCard(
                    title = "Glass Opacity Control",
                    summary = "Tune the transparency depth of all glass surfaces",
                    checked = getBoolean(VibePrefs.GLASS_OPACITY + "_enabled", false),
                    iconRes = R.drawable.ic_baseline_tune_24,
                    onCheckedChange = { checked ->
                        sharedPrefs.edit().putBoolean(VibePrefs.GLASS_OPACITY + "_enabled", checked).apply()
                        onPreferenceChange(VibePrefs.GLASS_OPACITY + "_enabled", checked)
                        bump()
                    }
                )
            }

            if (getBoolean(VibePrefs.GLASS_OPACITY + "_enabled", false)) {
                item {
                    ExpressiveSliderPreferenceCard(
                        title = "Glass Opacity",
                        value = getInt(VibePrefs.GLASS_OPACITY, 80),
                        min = 5,
                        max = 95,
                        valueSuffix = "%",
                        iconRes = R.drawable.ic_baseline_tune_24,
                        onValueChange = { value ->
                            sharedPrefs.edit().putInt(VibePrefs.GLASS_OPACITY, value).apply()
                            onPreferenceChange(VibePrefs.GLASS_OPACITY, value)
                            bump()
                        }
                    )
                }
            }

            // Card Border Style
            item {
                SwitchPreferenceCard(
                    title = "Card Border Style",
                    summary = "Add animated border accents to all glass cards",
                    checked = getBoolean(VibePrefs.CARD_BORDER_STYLE + "_enabled", false),
                    iconRes = R.drawable.ic_baseline_tune_24,
                    onCheckedChange = { checked ->
                        sharedPrefs.edit().putBoolean(VibePrefs.CARD_BORDER_STYLE + "_enabled", checked).apply()
                        onPreferenceChange(VibePrefs.CARD_BORDER_STYLE + "_enabled", checked)
                        bump()
                    }
                )
            }

            if (getBoolean(VibePrefs.CARD_BORDER_STYLE + "_enabled", false)) {
                item {
                    ActionPreferenceCard(
                        title = "Border Style",
                        summary = when (getString(VibePrefs.CARD_BORDER_STYLE, "none")) {
                            "glow" -> "Glow — soft accent halo"
                            "gradient" -> "Gradient — rotating sweep"
                            "neon" -> "Neon — electric pulse"
                            else -> "None"
                        },
                        iconRes = R.drawable.ic_baseline_color_lens_24,
                        onClick = { onPreferenceClick("card_border_style_picker") }
                    )
                }
            }

            // Noise Texture
            item {
                SwitchPreferenceCard(
                    title = "Noise Texture Overlay",
                    summary = "Subtle paper-like grain rendered once and cached — zero frame-rate impact",
                    checked = getBoolean(VibePrefs.NOISE_TEXTURE_ENABLED, false),
                    iconRes = R.drawable.ic_baseline_tune_24,
                    onCheckedChange = { checked ->
                        sharedPrefs.edit().putBoolean(VibePrefs.NOISE_TEXTURE_ENABLED, checked).apply()
                        onPreferenceChange(VibePrefs.NOISE_TEXTURE_ENABLED, checked)
                        bump()
                    }
                )
            }

            if (getBoolean(VibePrefs.NOISE_TEXTURE_ENABLED, false)) {
                item {
                    ExpressiveSliderPreferenceCard(
                        title = "Grain Intensity",
                        value = getInt(VibePrefs.NOISE_TEXTURE_INTENSITY, 30),
                        min = 5,
                        max = 80,
                        valueSuffix = "%",
                        iconRes = R.drawable.ic_baseline_tune_24,
                        onValueChange = { value ->
                            sharedPrefs.edit().putInt(VibePrefs.NOISE_TEXTURE_INTENSITY, value).apply()
                            onPreferenceChange(VibePrefs.NOISE_TEXTURE_INTENSITY, value)
                            bump()
                        }
                    )
                }
            }
        }

        // ─ LUMINESCENT ENGINE (existing) ──────────────────
        item { PreferenceHeader("Luminescent Engine") }

        item {
            SwitchPreferenceCard(
                title = "Luminescent Reader",
                summary = "Adds a soft atmospheric glow to text and screen edges",
                checked = getBoolean("luminescent_reader", false),
                iconRes = R.drawable.ic_baseline_menu_book_24,
                onCheckedChange = { checked ->
                    sharedPrefs.edit().putBoolean("luminescent_reader", checked).apply()
                    onPreferenceChange("luminescent_reader", checked)
                    bump()
                }
            )
        }

        if (getBoolean("luminescent_reader", false)) {
            item {
                ExpressiveSliderPreferenceCard(
                    title = "Glow Intensity",
                    value = getInt("luminescent_intensity", 50),
                    min = 0,
                    max = 100,
                    valueSuffix = "%",
                    iconRes = R.drawable.ic_baseline_tune_24,
                    onValueChange = { value ->
                        sharedPrefs.edit().putInt("luminescent_intensity", value).apply()
                        onPreferenceChange("luminescent_intensity", value)
                        bump()
                    }
                )
            }
        }
}
