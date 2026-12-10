package com.lagradost.quicknovel

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.Voice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.TextView
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.EditText
import android.widget.LinearLayout
import android.net.Uri
import androidx.preference.PreferenceManager
import com.facebook.shimmer.ShimmerFrameLayout
import com.lagradost.quicknovel.ui.roundedbg.RoundedBgTextView
import com.lagradost.quicknovel.util.UsageStatsManager
import com.lagradost.quicknovel.util.DrawerHelper
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.animation.doOnEnd
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.children
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.jaredrummler.android.colorpicker.ColorPickerDialog
import com.jaredrummler.android.colorpicker.ColorPickerDialogListener
import com.lagradost.quicknovel.CommonActivity.showToast
import com.lagradost.quicknovel.DataStore.getKey
import com.lagradost.quicknovel.DataStore.setKey
import com.lagradost.quicknovel.TTSNotifications.TTS_NOTIFICATION_ID
import com.lagradost.quicknovel.databinding.ColorRoundCheckmarkBinding
import com.lagradost.quicknovel.databinding.DialogMlDownloadBinding
import com.lagradost.quicknovel.databinding.ReadBottomSettingsBinding
import com.lagradost.quicknovel.util.UIHelper.colorFromAttribute
import com.lagradost.quicknovel.shadowsync.ShadowSync
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.lagradost.quicknovel.util.UIHelper.fixPaddingStatusbar
import com.lagradost.quicknovel.util.UIHelper.getStatusBarHeight
import com.lagradost.quicknovel.util.UIHelper.popupMenu
import com.lagradost.quicknovel.util.getSafeInt
import com.lagradost.quicknovel.util.getSafeFloat
import com.lagradost.quicknovel.util.UIHelper.systemFonts
import com.lagradost.quicknovel.databinding.ReadMainBinding
import com.lagradost.quicknovel.databinding.SingleOverscrollChapterBinding
import com.lagradost.quicknovel.util.bindBackgroundEffects
import com.lagradost.quicknovel.util.getBackgroundEffectState
import com.lagradost.quicknovel.mvvm.Resource
import com.lagradost.quicknovel.mvvm.observe
import com.lagradost.quicknovel.mvvm.observeNullable
import android.widget.Toast
import com.lagradost.quicknovel.ui.CONFIG_COLOR
import com.lagradost.quicknovel.ui.CONFIG_FONT
import com.lagradost.quicknovel.ui.CONFIG_FONT_BOLD
import com.lagradost.quicknovel.databinding.ReadThemePickerBinding
import com.lagradost.quicknovel.ui.OrientationType
import com.lagradost.quicknovel.ui.ReadingType
import com.lagradost.quicknovel.ui.ScrollIndex
import com.lagradost.quicknovel.ui.ScrollVisibilityIndex
import com.lagradost.quicknovel.ui.ScrollVisibilityItem
import com.lagradost.quicknovel.ui.TextAdapter
import com.lagradost.quicknovel.ui.TextConfig
import com.lagradost.quicknovel.ui.TextVisualLine
import com.lagradost.quicknovel.ui.DictionaryBottomSheet
import com.lagradost.quicknovel.ui.TranslationBottomSheet
import com.lagradost.quicknovel.ui.ViewHolderState
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.lagradost.quicknovel.util.Coroutines.ioSafe
import com.lagradost.quicknovel.util.SingleSelectionHelper.showDialog
import com.lagradost.quicknovel.util.applyGlassStyle
import com.lagradost.quicknovel.util.divCeil
import com.lagradost.quicknovel.util.toPx
import com.lagradost.quicknovel.util.AuraTransparencyHelper
import java.lang.Integer.max
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlin.properties.Delegates



internal fun ReadActivity2.setBackgroundColor(color: Int) {
    viewModel.backgroundColor = color
}


internal fun ReadActivity2.updateGlobalBackground() {
    val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
    val imageUri = settingsManager.getString(getString(R.string.background_image_key), null)
    val isEnabled = settingsManager.getBoolean(getString(R.string.reader_background_key), false)

    binding.apply {
        if (!isEnabled || imageUri.isNullOrBlank()) {
            readerBackgroundImage.isVisible = false
            readerBackgroundDim.isVisible = false
            readerBackgroundLightScrim.isVisible = false
            readerBackgroundGrain.isVisible = false
            readerBackgroundVignette.isVisible = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                readerBackgroundImage.setRenderEffect(null)
            }
            readerBackgroundImage.colorFilter = null
            // Restore solid background ONLY if no immersive mode is active
            val auraEnabled = settingsManager.getBoolean(LIVING_GLASS, false)
            if (!auraEnabled) {
                root.setBackgroundColor(viewModel.backgroundColor)
            }
            return@apply
        }

        // Make actual containers transparent so background shows through
        root.setBackgroundColor(Color.TRANSPARENT)
        readOverlay.setBackgroundColor(Color.TRANSPARENT)
        bindBackgroundEffects(
            context = this@updateGlobalBackground,
            imageView = readerBackgroundImage,
            dimView = readerBackgroundDim,
            lightScrimView = readerBackgroundLightScrim,
            grainView = readerBackgroundGrain,
            vignetteView = readerBackgroundVignette,
            imageUri = imageUri,
            enabled = true,
            state = settingsManager.getBackgroundEffectState(this@updateGlobalBackground),
        )
    }
}


internal fun ReadActivity2.applyLuminescenceToView(view: View, enabled: Boolean, intensity: Int, auraEnabled: Boolean) {
    val target = if (view is RoundedBgTextView) view else view.findViewById<RoundedBgTextView>(R.id.real_text_item) ?: return
    
    if (!enabled) {
        target.setShadowLayer(0f, 0f, 0f, 0)
        return
    }

    val auraColor = if (auraEnabled) {
        binding.readerLivingGlass.getAuraColorOpaque()
    } else {
        Color.parseColor("#FFE8B5") // Amber Warm
    }

    val blurRadius = (intensity / 100f) * 15f
    val alphaFactor = (intensity / 100f) * 0.8f

    val glowColor = Color.argb(
        (255 * alphaFactor).toInt().coerceIn(0, 255),
        Color.red(auraColor),
        Color.green(auraColor),
        Color.blue(auraColor)
    )
    target.setShadowLayer(blurRadius, 0f, 0f, glowColor)
}


internal fun ReadActivity2.applyTextLuminescence(enabled: Boolean, intensity: Int, auraEnabled: Boolean) {
    binding.realText.children.forEach { view ->
        applyLuminescenceToView(view, enabled, intensity, auraEnabled)
    }
}


internal fun ReadActivity2.updateLuminescentEffects() {
    val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
    val performanceMode = settingsManager.getBoolean("performance_mode_enabled", false)
    val lEnabled = !performanceMode && settingsManager.getBoolean(getString(R.string.luminescent_reader_key), false)
    val lIntensity = settingsManager.getSafeInt(getString(R.string.luminescent_intensity_key), 50)
    val gEnabled = !performanceMode && settingsManager.getBoolean(getString(R.string.living_glass_key), false)

    binding.readerHalo.apply {
        if (lEnabled) {
            visibility = android.view.View.VISIBLE
            val baseAlpha = (lIntensity / 100f) * 0.5f

            val auraColor = if (gEnabled) {
                binding.readerLivingGlass.getCurrentAuraColor()
            } else {
                Color.parseColor("#FFE8B5") // Amber Warm
            }

            (background as? android.graphics.drawable.GradientDrawable)?.let { gd ->
                val glowColor = Color.argb(
                    (baseAlpha * 255).toInt().coerceIn(0, 255),
                    Color.red(auraColor),
                    Color.green(auraColor),
                    Color.blue(auraColor)
                )
                gd.colors = intArrayOf(Color.TRANSPARENT, glowColor)
            }

            if (haloAnimator == null) {
                haloAnimator = ObjectAnimator.ofFloat(this, "alpha", 0.4f, 1.0f).apply {
                    duration = 5000
                    repeatMode = ObjectAnimator.REVERSE
                    repeatCount = ObjectAnimator.INFINITE
                    interpolator = AccelerateDecelerateInterpolator()
                    start()
                }
            } else {
            }
        } else {
            visibility = android.view.View.GONE
            haloAnimator?.cancel()
            haloAnimator = null
        }
    }

    applyTextLuminescence(lEnabled, lIntensity, gEnabled)
}


internal fun ReadActivity2.updateGlobalAura() {
    val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
    val enabled = settingsManager.getBoolean(getString(R.string.living_glass_key), false)
    val intensity = settingsManager.getSafeInt(getString(R.string.aura_intensity_key), 70)
    val palette = settingsManager.getString(getString(R.string.aura_palette_key), "nebula") ?: "nebula"
    val speed = settingsManager.getSafeInt(getString(R.string.aura_speed_key), 100)

    binding.apply {
        readerLivingGlass.apply {
            if (enabled) {
                visibility = android.view.View.VISIBLE
                setAuraIntensity(intensity)
                setAuraPalette(palette)
                setAuraSpeed(speed)
                
                // Recursive structural cleaning to expose the visualizer
                try {
                    AuraTransparencyHelper.forceTransparent(root)
                    // Also clear the overlay containers specifically
                    readNormalLayout.setBackgroundColor(Color.TRANSPARENT)
                    readOverlay.setBackgroundColor(Color.TRANSPARENT)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            } else {
                visibility = android.view.View.GONE
                // Restore background color if Aura is OFF and no image is set
                val bgImageEnabled = settingsManager.getBoolean(getString(R.string.reader_background_key), false)
                if (!bgImageEnabled) {
                    root.setBackgroundColor(viewModel.backgroundColor)
                    // Reset other layouts to default (usually transparent but safety first)
                    readNormalLayout.setBackground(null)
                    realText.setBackground(null)
                }
            }
        }
        updateLuminescentEffects()
    }
}


internal fun ReadActivity2.setTextColor(color: Int) {
    viewModel.textColor = color
}


internal fun ReadActivity2.updateImages() {
    val bgColors = resources.getIntArray(R.array.readerBgColors)
    val textColors = resources.getIntArray(R.array.readerTextColors)
    val themeNames = resources.getStringArray(R.array.reader_theme_names)
    val color = viewModel.backgroundColor
    val colorPrimary = colorFromAttribute(R.attr.colorPrimary)
    val colorPrim = ColorStateList.valueOf(colorPrimary)
    val colorTrans = ColorStateList.valueOf(Color.TRANSPARENT)
    var foundCurrentColor = false
    val fullAlpha = 200
    val fadedAlpha = 50

    for ((index, imgHolder) in imageHolder?.children?.withIndex() ?: return) {
        val img = imgHolder.findViewById<ImageView>(R.id.image1) ?: return

        if (index < themeNames.size) {
            img.contentDescription = getString(R.string.a11y_theme_format, themeNames[index])
        }

        if (index == bgColors.size) { // CUSTOM COLOR
            img.contentDescription = getString(R.string.a11y_theme_format, "Custom")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                img.foregroundTintList = colorPrim
                img.foreground = ContextCompat.getDrawable(
                    this,
                    if (foundCurrentColor) R.drawable.ic_baseline_add_24 else R.drawable.ic_baseline_check_24
                )
            }
            img.imageAlpha = if (foundCurrentColor) fadedAlpha else fullAlpha
            img.backgroundTintList =
                ColorStateList.valueOf(if (foundCurrentColor) Color.parseColor("#161616") else color)
            continue
        }

        if ((color == bgColors[index] && viewModel.textColor == textColors[index])) {
            foundCurrentColor = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                img.foregroundTintList = colorPrim
            }
            img.imageAlpha = fullAlpha
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                img.foregroundTintList = colorTrans
            }
            img.imageAlpha = fadedAlpha
        }
    }
}


