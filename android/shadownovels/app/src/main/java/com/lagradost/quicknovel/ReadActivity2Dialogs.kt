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



internal fun ReadActivity2.showDictionary(word: String) {
    DictionaryBottomSheet.newInstance(word, binding.readNormalLayout.id).show(supportFragmentManager, "dictionary")
}


internal fun ReadActivity2.showTranslation(text: String) {
    TranslationBottomSheet(text, binding.readNormalLayout.id).show(supportFragmentManager, "dictionary")
}


internal fun ReadActivity2.showAliasManagementDialog() {
    val sheet = com.lagradost.quicknovel.ui.reader.AliasManagementBottomSheet.newInstance(
        binding.readNormalLayout.id
    )
    sheet.setViewModel(viewModel)
    sheet.show(supportFragmentManager, "alias_management")
}


internal fun ReadActivity2.showThemePicker() {
    val backgroundView = binding.readNormalLayout
    val bottomSheetDialog = com.google.android.material.bottomsheet.BottomSheetDialog(this, R.style.BottomSheetDrawerTheme)
    val dialogBinding = ReadThemePickerBinding.inflate(layoutInflater, null, false)
    bottomSheetDialog.setContentView(dialogBinding.root)

    // Set imageHolder so updateImages() can locate the checkmark views and custom color button
    imageHolder = dialogBinding.readThemeColorsContainer

    val bgColors = resources.getIntArray(R.array.readerBgColors)
    val textColors = resources.getIntArray(R.array.readerTextColors)

    for ((newBgColor, newTextColor) in bgColors zip textColors) {
        ColorRoundCheckmarkBinding.inflate(
            layoutInflater,
            dialogBinding.readThemeColorsContainer,
            true
        ).image1.apply {
            backgroundTintList = ColorStateList.valueOf(newBgColor)
            setOnClickListener {
                viewModel.backgroundColor = newBgColor
                viewModel.textColor = newTextColor
                updateImages()
            }
        }
    }

    // Add custom color button
    ColorRoundCheckmarkBinding.inflate(
        layoutInflater,
        dialogBinding.readThemeColorsContainer,
        true
    ).image1.apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            foreground = ContextCompat.getDrawable(this.context, R.drawable.ic_baseline_add_24)
        }

        setOnClickListener {
            val builder = MaterialAlertDialogBuilder(this.context, R.style.AlertDialogCustom)
            builder.setTitle(getString(R.string.reading_color))
            builder.setOnDismissListener {
                com.lagradost.quicknovel.util.DrawerHelper.resetScaling(backgroundView)
            }

            val colorAdapter = ArrayAdapter<String>(this.context, R.layout.chapter_select_dialog)
            colorAdapter.addAll(arrayListOf(getString(R.string.background_color), getString(R.string.text_color)))

            builder.setPositiveButton(R.string.ok) { dialog, _ ->
                dialog.dismiss()
                updateImages()
            }

            builder.setAdapter(colorAdapter) { _, which ->
                val readActivity = this@showThemePicker
                ColorPickerDialog.newBuilder()
                    .setDialogId(which)
                    .setColor(
                        when (which) {
                            0 -> viewModel.backgroundColor
                            1 -> viewModel.textColor
                            else -> 0
                        }
                    )
                    .show(readActivity)
            }

            builder.show().applyGlassStyle()
            updateImages()
        }
    }

    // Background scaling and blur animation
    val behavior = bottomSheetDialog.behavior
    bottomSheetDialog.setOnDismissListener {
        com.lagradost.quicknovel.util.DrawerHelper.resetScaling(backgroundView)
    }

    behavior.addBottomSheetCallback(object : com.google.android.material.bottomsheet.BottomSheetBehavior.BottomSheetCallback() {
        override fun onStateChanged(bottomSheet: android.view.View, newState: Int) {
            if (newState == com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_HIDDEN ||
                newState == com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED) {
                com.lagradost.quicknovel.util.DrawerHelper.resetScaling(backgroundView)
            }
        }
        override fun onSlide(bottomSheet: android.view.View, slideOffset: Float) {
            com.lagradost.quicknovel.util.DrawerHelper.applyScalingAnimation(backgroundView, slideOffset)
        }
    })

    updateImages() // Dynamic theme and checkmark initialization
    bottomSheetDialog.show()
    bottomSheetDialog.applyGlassStyle()
}


internal fun ReadActivity2.updateOverlayVisibility() {
    val showTime = viewModel.showTime
    val showBattery = viewModel.showBattery

    binding.apply {
        readTimeClock.isVisible = showTime
        readBattery.isVisible = showBattery
        readOverlay.isVisible = showTime || showBattery
    }

    if (viewModel.bottomVisibility.value != true) {
        hideSystemUI()
    }

    updateGlobalAura()
}

internal fun ReadActivity2.interpolateColor(a: Int, b: Int, proportion: Float): Int {
    val hsvA = FloatArray(3)
    val hsvB = FloatArray(3)
    Color.colorToHSV(a, hsvA)
    Color.colorToHSV(b, hsvB)
    for (i in 0..2) {
        hsvB[i] = hsvA[i] + (hsvB[i] - hsvA[i]) * proportion
    }
    return Color.HSVToColor(hsvB)
}

