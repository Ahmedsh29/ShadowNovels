package com.lagradost.quicknovel.util

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.widget.ImageView
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.view.isVisible
import coil3.load
import coil3.request.crossfade
import coil3.request.transformations
import coil3.transform.Transformation
import com.lagradost.quicknovel.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt



enum class BackgroundEffectMode(val value: String) {
    NONE("none"),
    NOIR("noir"),
    SEPIA("sepia"),
    BLOCKIFY("blockify"),
    THRESHOLD("threshold"),
    EDGE_DETECTION("edge_detection"),
    DOTS("dots"),
    DITHERING("dithering"),
    VORONOI("voronoi"),
    CLASSIC("classic"),
    GRAIN("grain"),
    FILM("film"),
    DREAM("dream");

    companion object {
        fun from(value: String?): BackgroundEffectMode {
            return when (value) {
                NONE.value -> NONE
                NOIR.value -> NOIR
                SEPIA.value -> SEPIA
                BLOCKIFY.value -> BLOCKIFY
                THRESHOLD.value -> THRESHOLD
                EDGE_DETECTION.value -> EDGE_DETECTION
                DOTS.value -> DOTS
                DITHERING.value -> DITHERING
                VORONOI.value -> VORONOI
                CLASSIC.value,
                GRAIN.value,
                FILM.value,
                DREAM.value,
                null,
                "" -> NONE

                else -> NOIR
            }
        }

        fun activeModes(): List<BackgroundEffectMode> = listOf(
            NONE,
            NOIR,
            SEPIA,
            BLOCKIFY,
            THRESHOLD,
            EDGE_DETECTION,
            DOTS,
            DITHERING,
            VORONOI,
        )
    }
}

data class BackgroundEffectState(
    val mode: BackgroundEffectMode,
    val blur: Int,
    val dim: Int,
    val grain: Int,
    val vignette: Int,
)

fun SharedPreferences.getBackgroundEffectState(context: Context): BackgroundEffectState {
    return BackgroundEffectState(
        mode = BackgroundEffectMode.from(getString(context.getString(R.string.background_effect_mode_key), BackgroundEffectMode.NONE.value)),
        blur = getSafeInt(context.getString(R.string.background_blur_key), 0),
        dim = getSafeInt(context.getString(R.string.background_dim_key), 0),
        grain = getSafeInt(context.getString(R.string.background_grain_key), 0),
        vignette = getSafeInt(context.getString(R.string.background_vignette_key), 0),
    )
}

fun backgroundEffectLabels(context: Context): List<Pair<String, String>> {
    return BackgroundEffectMode.activeModes().map { mode ->
        mode.displayLabel(context) to mode.value
    }
}

fun backgroundEffectDisplayLabel(context: Context, rawValue: String?): String {
    return BackgroundEffectMode.from(rawValue).displayLabel(context)
}

fun bindBackgroundEffects(
    context: Context,
    imageView: ImageView,
    dimView: View,
    lightScrimView: View,
    grainView: View,
    vignetteView: View,
    imageUri: String?,
    enabled: Boolean,
    state: BackgroundEffectState,
) {
    if (!enabled || imageUri.isNullOrBlank()) {
        imageView.isVisible = false
        dimView.isVisible = false
        lightScrimView.isVisible = false
        grainView.isVisible = false
        vignetteView.isVisible = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            imageView.setRenderEffect(null)
        }
        imageView.colorFilter = null
        return
    }

    val activeMode = BackgroundEffectMode.from(state.mode.value)
    val requestTransformations = buildList {
        when (activeMode) {
            BackgroundEffectMode.NONE -> Unit
            BackgroundEffectMode.CLASSIC,
            BackgroundEffectMode.GRAIN,
            BackgroundEffectMode.FILM,
            BackgroundEffectMode.DREAM,
            BackgroundEffectMode.NOIR -> add(NoirTransformation())
            BackgroundEffectMode.SEPIA -> add(SepiaTransformation())
            BackgroundEffectMode.BLOCKIFY -> add(BlockifyTransformation())
            BackgroundEffectMode.THRESHOLD -> add(ThresholdTransformation())
            BackgroundEffectMode.EDGE_DETECTION -> add(EdgeDetectionTransformation())
            BackgroundEffectMode.DOTS -> add(DotsTransformation())
            BackgroundEffectMode.DITHERING -> add(DitheringTransformation())
            BackgroundEffectMode.VORONOI -> add(VoronoiTransformation())
        }

        if (state.grain > 0) {
            add(GrainTransformation(state.grain))
        }
    }

    imageView.isVisible = true
    dimView.isVisible = true
    lightScrimView.isVisible = true
    grainView.isVisible = false
    vignetteView.isVisible = state.vignette > 0

    imageView.load(imageUri) {
        crossfade(true)
        if (requestTransformations.isNotEmpty()) {
            transformations(*requestTransformations.toTypedArray())
        }
    }

    imageView.colorFilter = null

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        imageView.setRenderEffect(
            if (state.blur > 0) {
                RenderEffect.createBlurEffect(
                    state.blur.toFloat(),
                    state.blur.toFloat(),
                    Shader.TileMode.CLAMP
                )
            } else {
                null
            }
        )
    }

    dimView.alpha = state.dim / 100f
    lightScrimView.alpha = 0f

    // The vignette is intentionally much stronger than the previous pass.
    vignetteView.alpha = vignetteAlpha(state.vignette)
}

private fun BackgroundEffectMode.displayLabel(context: Context): String {
    val res = context.resources
    return when (this) {
        BackgroundEffectMode.NONE -> res.getString(R.string.background_effect_none)
        BackgroundEffectMode.NOIR -> res.getString(R.string.background_effect_noir)
        BackgroundEffectMode.SEPIA -> res.getString(R.string.background_effect_sepia)
        BackgroundEffectMode.BLOCKIFY -> res.getString(R.string.background_effect_blockify)
        BackgroundEffectMode.THRESHOLD -> res.getString(R.string.background_effect_threshold)
        BackgroundEffectMode.EDGE_DETECTION -> res.getString(R.string.background_effect_edge_detection)
        BackgroundEffectMode.DOTS -> res.getString(R.string.background_effect_dots)
        BackgroundEffectMode.DITHERING -> res.getString(R.string.background_effect_dithering)
        BackgroundEffectMode.VORONOI -> res.getString(R.string.background_effect_voronoi)
        BackgroundEffectMode.CLASSIC -> res.getString(R.string.background_effect_none)
        BackgroundEffectMode.GRAIN -> res.getString(R.string.background_effect_none)
        BackgroundEffectMode.FILM -> res.getString(R.string.background_effect_none)
        BackgroundEffectMode.DREAM -> res.getString(R.string.background_effect_none)
    }
}

private fun vignetteAlpha(vignette: Int): Float {
    if (vignette <= 0) return 0f
    return (0.18f + (vignette / 100f) * 0.82f).coerceIn(0f, 1f)
}

