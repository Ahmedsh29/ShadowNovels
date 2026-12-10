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



internal fun ReadActivity2.hideSystemUI() {
    WindowInsetsControllerCompat(window, binding.readerContainer).let { controller ->
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        window.attributes.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    fun lowerBottomNav(v: View) {
        v.translationY = 0f
        val params = v.layoutParams as? android.view.ViewGroup.MarginLayoutParams
        val margin = params?.bottomMargin?.toFloat() ?: 0f
        ObjectAnimator.ofFloat(v, "translationY", v.height.toFloat() + margin).apply {
            duration = 200
            start()
        }.doOnEnd {
            v.isVisible = false
        }
    }

    lowerBottomNav(binding.readerBottomViewHolder)
    
    // Design Spell: Synchronize Progress Bar (Return to baseline in full-screen)
    ObjectAnimator.ofFloat(binding.readerProgressContainer, "translationY", 0f).apply {
        duration = if (viewModel.premiumAnimations) 600L else 300L
        start()
    }

    // Pixel-Perfect Translation: Pull actual dynamic margin to ensure it clears the notch/status bar
    val params = binding.readToolbarHolder.layoutParams as? android.view.ViewGroup.MarginLayoutParams
    val topMargin = params?.topMargin?.toFloat() ?: (12 * resources.displayMetrics.density)
    binding.readToolbarHolder.translationY = 0f
    ObjectAnimator.ofFloat(
        binding.readToolbarHolder,
        "translationY",
        -(binding.readToolbarHolder.height.toFloat() + topMargin)
    ).apply {
        duration = 200
        start()
    }.doOnEnd {
        binding.readToolbarHolder.isVisible = false
    }
}


internal fun ReadActivity2.showSystemUI() {
    WindowInsetsControllerCompat(
        window,
        binding.readerContainer
    ).show(WindowInsetsCompat.Type.systemBars())

    binding.readToolbarHolder.isVisible = true

    val isPremium = viewModel.premiumAnimations
    val entranceDuration = if (isPremium) 600L else 300L

    fun higherBottomNavView(v: View) {
        v.isVisible = true
        v.post {
            val params = v.layoutParams as? android.view.ViewGroup.MarginLayoutParams
            val margin = params?.bottomMargin?.toFloat() ?: 0f
            v.translationY = v.height.toFloat() + margin
            ObjectAnimator.ofFloat(v, "translationY", 0f).apply {
                duration = entranceDuration
                if (isPremium) interpolator = android.view.animation.OvershootInterpolator(1.1f)
                start()
            }

            // Design Spell: Synchronize Progress Bar (Move above settings bar)
            ObjectAnimator.ofFloat(binding.readerProgressContainer, "translationY", -(v.height.toFloat() + margin)).apply {
                duration = entranceDuration
                if (isPremium) interpolator = android.view.animation.OvershootInterpolator(1.1f)
                start()
            }
        }
    }

    higherBottomNavView(binding.readerBottomViewHolder)

    // Pixel-Perfect Reset: Start from offset that clears the notch/status bar
    val params = binding.readToolbarHolder.layoutParams as? android.view.ViewGroup.MarginLayoutParams
    val topMargin = params?.topMargin?.toFloat() ?: (12 * resources.displayMetrics.density)
    binding.readToolbarHolder.translationY = -(binding.readToolbarHolder.height.toFloat() + topMargin)

    ObjectAnimator.ofFloat(binding.readToolbarHolder, "translationY", 0f).apply {
        duration = entranceDuration
        if (isPremium) interpolator = android.view.animation.OvershootInterpolator(1.1f)
        start()
    }

    // Kinetic Stagger: Animate children of toolbar for "burst" entrance
    if (isPremium) {
        binding.readToolbar.children.forEachIndexed { index, child ->
            child.alpha = 0f
            child.translationX = -20f
            child.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(300)
                .setStartDelay(100 + index * 30L)
                .start()
        }
    }
}


