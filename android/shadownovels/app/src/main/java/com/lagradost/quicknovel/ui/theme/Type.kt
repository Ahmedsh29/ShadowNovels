package com.lagradost.quicknovel.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.lagradost.quicknovel.R

// Curated font families loaded dynamically from standard /res/font resources
val ProductSansFontFamily = FontFamily(
    Font(R.font.productsans_bold, FontWeight.Normal),
    Font(R.font.productsans_bold, FontWeight.Medium),
    Font(R.font.productsans_bold, FontWeight.SemiBold),
    Font(R.font.productsans_bold, FontWeight.Bold),
    Font(R.font.productsans_black, FontWeight.Black)
)

// PRESS display face. Everything structural — masthead, section heads, card
// titles — is set in Bricolage Grotesque; body copy stays in the reader's own
// chosen family so the app still reads as a book rather than a poster.
val BricolageFontFamily = FontFamily(
    Font(R.font.bricolage_regular, FontWeight.Normal),
    Font(R.font.bricolage_semibold, FontWeight.Medium),
    Font(R.font.bricolage_semibold, FontWeight.SemiBold),
    Font(R.font.bricolage_extrabold, FontWeight.Bold),
    Font(R.font.bricolage_extrabold, FontWeight.ExtraBold)
)

// Newsreader — the PC companion's face (pc/web --font-serif). Same family on
// both platforms closes the biggest type-divergence: mastheads, titles and
// the default body font now read identically on phone and PC.
val NewsreaderFontFamily = FontFamily(
    Font(R.font.newsreader_regular, FontWeight.Normal),
    Font(R.font.newsreader_semibold, FontWeight.SemiBold),
    Font(R.font.newsreader_bold, FontWeight.Bold),
    Font(R.font.newsreader_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.newsreader_italic_semibold, FontWeight.SemiBold, FontStyle.Italic)
)

val ComicoFontFamily = FontFamily(Font(R.font.comico_regular, FontWeight.Normal))
val InstrumentSerifFontFamily = FontFamily(Font(R.font.instrument_serif_regular, FontWeight.Normal))
val ManosqueFontFamily = FontFamily(Font(R.font.manosque_regular, FontWeight.Normal))
val OrbitronFontFamily = FontFamily(Font(R.font.orbitron_bold, FontWeight.Bold))
val SkyscapersFontFamily = FontFamily(Font(R.font.skyscapers, FontWeight.Normal))
val TypefesseClaireObscureFontFamily = FontFamily(Font(R.font.typefesse_claire_obscure, FontWeight.Normal))
val TypefessePleineFontFamily = FontFamily(Font(R.font.typefesse_pleine, FontWeight.Normal))
val UniqueFontFamily = FontFamily(
    Font(R.font.unique_bold, FontWeight.Normal),
    Font(R.font.unique_bold, FontWeight.Bold)
)
val StruggleFontFamily = FontFamily(Font(R.font.struggle_regular, FontWeight.Normal))

val NevisFontFamily = FontFamily(Font(R.font.nevis, FontWeight.Normal))
val NightyDemoFontFamily = FontFamily(Font(R.font.nightydemo, FontWeight.Normal))
val OstrichSansBoldFontFamily = FontFamily(Font(R.font.ostrich_sans_bold, FontWeight.Bold))
val OstrichSansInlineFontFamily = FontFamily(Font(R.font.ostrich_sans_inline_regular, FontWeight.Normal))
val RudeFontFamily = FontFamily(Font(R.font.rude, FontWeight.Normal))
val ShadowHandFontFamily = FontFamily(Font(R.font.shadowhand, FontWeight.Normal))
val AlexandriaFlfFontFamily = FontFamily(Font(R.font.alexandriaflf, FontWeight.Normal))

/**
 * Returns a dynamically themed Typography based on a selected FontFamily and optional scale.
 *
 * PRESS: the display/headline/title tiers are pinned to Newsreader with
 * tight negative tracking (large sizes) and heavy weight, so every screen has a
 * masthead voice. Body and label tiers follow the reader's chosen family.
 */
fun getTypography(fontFamily: FontFamily, fontScale: Float = 1.0f): Typography {
    val display = NewsreaderFontFamily
    return Typography(
        bodyLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = (16 * fontScale).sp,
            lineHeight = (26 * fontScale).sp,
            letterSpacing = 0.1.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = (14 * fontScale).sp,
            lineHeight = (21 * fontScale).sp,
            letterSpacing = 0.1.sp
        ),
        bodySmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = (12 * fontScale).sp,
            lineHeight = (17 * fontScale).sp,
            letterSpacing = 0.2.sp
        ),
        titleLarge = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.SemiBold,
            fontSize = (22 * fontScale).sp,
            lineHeight = (26 * fontScale).sp,
            letterSpacing = (-0.3).sp
        ),
        titleMedium = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.SemiBold,
            fontSize = (16 * fontScale).sp,
            lineHeight = (21 * fontScale).sp,
            letterSpacing = (-0.1).sp
        ),
        titleSmall = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.Medium,
            fontSize = (14 * fontScale).sp,
            lineHeight = (18 * fontScale).sp,
            letterSpacing = 0.sp
        ),
        labelLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (13 * fontScale).sp,
            lineHeight = (18 * fontScale).sp,
            letterSpacing = 0.8.sp
        ),
        labelMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (11 * fontScale).sp,
            lineHeight = (15 * fontScale).sp,
            letterSpacing = 1.4.sp
        ),
        labelSmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (10 * fontScale).sp,
            lineHeight = (14 * fontScale).sp,
            letterSpacing = 1.6.sp
        ),
        headlineLarge = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.Bold,
            fontSize = (38 * fontScale).sp,
            lineHeight = (40 * fontScale).sp,
            letterSpacing = (-1.4).sp
        ),
        headlineMedium = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.Bold,
            fontSize = (30 * fontScale).sp,
            lineHeight = (33 * fontScale).sp,
            letterSpacing = (-1.0).sp
        ),
        headlineSmall = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.SemiBold,
            fontSize = (24 * fontScale).sp,
            lineHeight = (27 * fontScale).sp,
            letterSpacing = (-0.6).sp
        ),
        displayLarge = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.Bold,
            fontSize = (57 * fontScale).sp,
            lineHeight = (58 * fontScale).sp,
            letterSpacing = (-2.2).sp
        ),
        displayMedium = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.Bold,
            fontSize = (45 * fontScale).sp,
            lineHeight = (46 * fontScale).sp,
            letterSpacing = (-1.6).sp
        ),
        displaySmall = TextStyle(
            fontFamily = display,
            fontWeight = FontWeight.Bold,
            fontSize = (36 * fontScale).sp,
            lineHeight = (38 * fontScale).sp,
            letterSpacing = (-1.2).sp
        )
    )
}

// Small-caps rule used for section eyebrows and metadata rails. Mirrors the
// PC label spec (pc/web --text-label 11px mono uppercase, tracking 0.08em);
// uppercase applied by the call site.
val PressEyebrow = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    lineHeight = 15.sp,
    letterSpacing = 0.9.sp
)

// Keep the standard Typography compatible as System Default
val Typography = getTypography(FontFamily.Default)

