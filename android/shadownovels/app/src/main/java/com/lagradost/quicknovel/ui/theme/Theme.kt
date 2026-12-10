package com.lagradost.quicknovel.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.preference.PreferenceManager
import com.lagradost.quicknovel.R

// ─────────────────────────────────────────────────────────────────────────────
// PRESS theme.
//
// One deterministic palette in two polarities. Every colour below is a tonal
// step of the same warm ink/paper world, so no screen can drift back into the
// old black-plus-indigo-plus-blur look. The user's "theme" setting now only
// chooses polarity (ink or paper); it no longer repaints the app in arbitrary
// hues, because the identity is the point.
// ─────────────────────────────────────────────────────────────────────────────

private val PressDarkScheme = darkColorScheme(
    primary = PressOxide,
    onPrimary = Color(0xFF1A100B),
    primaryContainer = PressOxideDeep,
    onPrimaryContainer = PressBone,
    secondary = PressBrass,
    onSecondary = Color(0xFF241B08),
    tertiary = PressBrass,
    onTertiary = Color(0xFF241B08),
    background = PressInkGround,
    onBackground = PressBone,
    surface = PressInkSurface,
    onSurface = PressBone,
    surfaceVariant = PressInkRaised,
    onSurfaceVariant = PressBoneMuted,
    outline = PressInkHairline,
    outlineVariant = Color(0xFF1D1916),
    error = Color(0xFFD4573A),
    onError = Color(0xFF1A100B),
    inverseSurface = PressBone,
    inverseOnSurface = PressInkGround,
    surfaceTint = PressOxide
)

private val PressLightScheme = lightColorScheme(
    primary = PressPaperOxide,
    onPrimary = Color(0xFFFFF8EC),
    primaryContainer = Color(0xFFF0C8B6),
    onPrimaryContainer = Color(0xFF3A1508),
    secondary = Color(0xFF7F6222),
    onSecondary = Color(0xFFFFF8EC),
    tertiary = Color(0xFF7F6222),
    onTertiary = Color(0xFFFFF8EC),
    background = PressPaperGround,
    onBackground = PressPaperInk,
    surface = PressPaperSurface,
    onSurface = PressPaperInk,
    surfaceVariant = PressPaperRaised,
    onSurfaceVariant = PressPaperMuted,
    outline = PressPaperHairline,
    outlineVariant = Color(0xFFE3D8C3),
    error = Color(0xFF9E2B10),
    onError = Color(0xFFFFF8EC),
    inverseSurface = PressPaperInk,
    inverseOnSurface = PressPaperGround,
    surfaceTint = PressPaperOxide
)

private val VerdigrisDarkScheme = darkColorScheme(
    primary = VerdPatina,
    onPrimary = VerdOnPatina,
    primaryContainer = VerdPatinaDeep,
    onPrimaryContainer = VerdText,
    secondary = VerdCopper,
    onSecondary = Color(0xFF22150C),
    tertiary = VerdCopper,
    onTertiary = Color(0xFF22150C),
    background = VerdGround,
    onBackground = VerdText,
    surface = VerdSurface,
    onSurface = VerdText,
    surfaceVariant = VerdRaised,
    onSurfaceVariant = VerdMuted,
    outline = VerdHairline,
    outlineVariant = Color(0xFF1B2A25),
    error = Color(0xFFE0715A),
    onError = Color(0xFF22100C),
    inverseSurface = VerdText,
    inverseOnSurface = VerdGround,
    surfaceTint = VerdPatina
)

// PC corner scale (pc/web Tailwind radii): stamps 8dp, covers/inputs/menu
// items 12dp (rounded-xl), rows/cards/menus/modals 16dp (rounded-2xl),
// reader panel 24dp (rounded-3xl). Phone and PC corners now match.
private val PressShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun QuickNovelTheme(
    darkTheme: Boolean = run {
        val context = LocalContext.current
        val settingsManager = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
        val themeKey = remember(settingsManager) {
            settingsManager.getString(context.getString(R.string.theme_key), "Amoled")
        }
        when (themeKey) {
            "Light", "AmoledLight" -> false
            "Black", "Amoled" -> true
            else -> isSystemInDarkTheme()
        }
    },
    // Kept for call-site compatibility. Wallpaper-derived palettes are not used:
    // the press palette is the brand.
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val settingsManager = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }

    // The palette choice is live: switching it in settings repaints without a
    // restart, the same way the font choice does.
    var themeKey by remember {
        mutableStateOf(
            settingsManager.getString(context.getString(R.string.theme_key), "Amoled") ?: "Amoled"
        )
    }
    DisposableEffect(settingsManager) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == context.getString(R.string.theme_key)) {
                themeKey = settingsManager.getString(key, "Amoled") ?: "Amoled"
            }
        }
        settingsManager.registerOnSharedPreferenceChangeListener(listener)
        onDispose { settingsManager.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val isVerdigris = themeKey == "Verdigris"
    val effectiveDark = isVerdigris || darkTheme

    val colorScheme = when {
        isVerdigris -> VerdigrisDarkScheme
        effectiveDark -> PressDarkScheme
        else -> PressLightScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !effectiveDark
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !effectiveDark
        }
    }

    var fontKey by remember {
        mutableStateOf(
            try {
                settingsManager.getString(context.getString(R.string.app_font_key), "default") ?: "default"
            } catch (e: Exception) {
                "default"
            }
        )
    }

    var fontScaleInt by remember {
        mutableStateOf(
            try {
                settingsManager.getInt("app_font_scale", 100)
            } catch (e: Exception) {
                100
            }
        )
    }

    DisposableEffect(settingsManager) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == context.getString(R.string.app_font_key)) {
                fontKey = settingsManager.getString(key, "default") ?: "default"
            } else if (key == "app_font_scale") {
                fontScaleInt = settingsManager.getInt(key, 100)
            }
        }
        settingsManager.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            settingsManager.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    val resolvedFontFamily = remember(fontKey) {
        when (fontKey) {
            "productsans" -> ProductSansFontFamily
            "comico" -> ComicoFontFamily
            "instrument_serif" -> InstrumentSerifFontFamily
            "manosque" -> ManosqueFontFamily
            "orbitron" -> OrbitronFontFamily
            "skyscapers" -> SkyscapersFontFamily
            "struggle" -> StruggleFontFamily
            "typefesse_claire_obscure" -> TypefesseClaireObscureFontFamily
            "typefesse_pleine" -> TypefessePleineFontFamily
            "unique" -> UniqueFontFamily
            "nevis" -> NevisFontFamily
            "nightydemo" -> NightyDemoFontFamily
            "ostrich_sans_bold" -> OstrichSansBoldFontFamily
            "ostrich_sans_inline" -> OstrichSansInlineFontFamily
            "rude" -> RudeFontFamily
            "shadowhand" -> ShadowHandFontFamily
            "alexandriaflf" -> AlexandriaFlfFontFamily
            "newsreader" -> NewsreaderFontFamily
            else -> NewsreaderFontFamily
        }
    }

    val fontScale = fontScaleInt / 100f

    val dynamicTypography = remember(resolvedFontFamily, fontScale) {
        getTypography(resolvedFontFamily, fontScale)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = dynamicTypography,
        shapes = PressShapes,
        content = content
    )
}
