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



internal fun ReadActivity2.kill() {
    with(NotificationManagerCompat.from(this)) { // KILLS NOTIFICATION
        cancel(TTS_NOTIFICATION_ID)
    }
    finish()
}


internal fun ReadActivity2.registerBattery() {
    val receiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctxt: Context?, intent: Intent) {
            val batteryPct: Float = run {
                val level: Int = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale: Int = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                level * 100 / scale.toFloat()
            }
            binding.readBattery.text =
                getString(R.string.battery_format).format(batteryPct.toInt())
        }
    }
    batteryReceiver = receiver
    this.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
}


internal fun ReadActivity2.transformIndexToScrollVisibilityItem(adapterPosition: Int): ScrollVisibilityItem {
    return ScrollVisibilityItem(
        adapterPosition = adapterPosition,
        viewHolder = binding.realText.findViewHolderForAdapterPosition(adapterPosition),
    )
}


internal fun ReadActivity2.getTopY(): Int {
    val outLocation = IntArray(2)
    binding.readTopItem.getLocationInWindow(outLocation)
    val (_, topY) = outLocation
    return topY + binding.realText.paddingTop
}


internal fun ReadActivity2.getBottomY(): Int {
    val outLocation = IntArray(2)
    binding.readBottomItem.getLocationInWindow(outLocation)
    val (_, bottomY) = outLocation
    return bottomY - max(
        binding.realText.paddingBottom,
        if (viewModel.showTime || viewModel.showBattery) binding.readOverlay.height else 0
    )
}

/**

________________
[ hello ]
-- screen cut --
[ world ]
[ ! ]
[ From kotlin ]
________________

here the first index of "world" would be stored as it is the first whole line visible,
while "hello" would be stored as the first invisible line, this is used to scroll the exact char
you are on. so while rotating you would rotate to the first line that contains "world"

This is also used for TTS because TTS *must* start at the first visible whole sentence,
so in this case it would start at "From kotlin" because hello is not visible.
 */


internal fun ReadActivity2.getAllLines(): ArrayList<TextVisualLine> {
    val lines: ArrayList<TextVisualLine> = arrayListOf()

    for (i in textLayoutManager.findFirstVisibleItemPosition()..textLayoutManager.findLastVisibleItemPosition()) {
        lines.addAll(textAdapter.getLines(transformIndexToScrollVisibilityItem(i)))
    }
    return lines
}


internal fun ReadActivity2.postLines(lines: ArrayList<TextVisualLine>) {
    if (lines.isEmpty()) {
        return
    }

    val topY = getTopY()
    val bottomY = getBottomY()

    viewModel.onScroll(
        ScrollVisibilityIndex(
            firstInMemory = lines.first(),
            lastInMemory = lines.last(),
            firstFullyVisible = lines.firstOrNull {
                it.top >= topY
            },
            firstFullyVisibleUnderLine = lines.firstOrNull {
                it.top >= topBarHeight
            },
            lastHalfVisible = lines.firstOrNull {
                it.bottom >= bottomY
            },
        )
    )
}


internal fun ReadActivity2.onScroll() {
    postLines(getAllLines())
    updateReadingProgress()
}

/** Updates the chapter reading progress fill bar (0→1 via scaleX). Zero alloc per frame. */

internal fun ReadActivity2.updateReadingProgress() {
    val fill = binding.readerReadingProgressFill
    fill.pivotX = 0f
    
    val currentIdx = viewModel.currentIndex
    val items = textAdapter.immutableCurrentList
    if (items.isEmpty()) {
        fill.scaleX = 0f
        return
    }

    // Find the range of items belonging to the current chapter
    var firstPos = -1
    var lastPos = -1
    for (i in items.indices) {
        val item = items[i]
        if (item.index == currentIdx) {
            if (firstPos == -1) firstPos = i
            lastPos = i
        } else if (firstPos != -1) {
            // We've moved past the current chapter
            break
        }
    }

    if (firstPos == -1) {
        fill.scaleX = 0f
        return
    }
    val chapterItemCount = lastPos - firstPos + 1
    val lm = binding.realText.layoutManager as? LinearLayoutManager
    val firstVisible = lm?.findFirstVisibleItemPosition() ?: 0
    val lastVisible = lm?.findLastVisibleItemPosition() ?: firstVisible
    
    // Improved Progress Logic:
    // Calculation: (Current first visible - Chapter start) / (Max possible first visible - Chapter start)
    // This ensures progress reaches 100% when the user reaches the end of the scroll for this chapter.
    val visibleCount = (lastVisible - firstVisible).coerceAtLeast(0)
    val maxFirstVisible = (lastPos - visibleCount).coerceAtLeast(firstPos)
    val range = (maxFirstVisible - firstPos).coerceAtLeast(1)
    val progress = ((firstVisible - firstPos).toFloat() / range).coerceIn(0f, 1f)
    
    fill.scaleX = progress
    
    // Design Spell: Quantum Progress Trail (Color mapping based on progress)
    if (viewModel.premiumAnimations && this@updateReadingProgress.binding.readerLivingGlass.isVisible) {
        val auraColor = this@updateReadingProgress.binding.readerLivingGlass.getCurrentAuraColor()
        val trailColor = interpolateColor(Color.GRAY, auraColor, 0.4f + progress * 0.6f)
        fill.backgroundTintList = ColorStateList.valueOf(trailColor)
    }

    updateReaderInkFlow(progress)
}


internal fun ReadActivity2.updateReaderInkFlow(progress: Float) {
    val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
    val isPremium = settingsManager.getBoolean(com.lagradost.quicknovel.ui.theme.VibePrefs.PREMIUM_VISUALS_ENABLED, false)
    val isInkFlow = settingsManager.getBoolean(com.lagradost.quicknovel.ui.theme.VibePrefs.READER_INK_FLOW, false)
    
    val overlay = binding.readerInkFlowOverlay
    if (!isPremium || !isInkFlow) {
        overlay.visibility = View.GONE
        return
    }
    
    overlay.visibility = View.VISIBLE
    val clamped = progress.coerceIn(0f, 1f)
    
    // Cool top colors (semi-transparent)
    val startCool = intArrayOf(0x08, 0x10, 0x3A, 0x55)
    val endCool = intArrayOf(0x10, 0x08, 0x3A, 0x66)
    
    // Warm bottom colors
    val startWarm = intArrayOf(0x3A, 0x10, 0x08, 0x55)
    val endWarm = intArrayOf(0x3A, 0x20, 0x08, 0x66)
    
    // Interpolated argb colors
    val topR = (startCool[0] + (startWarm[0] - startCool[0]) * clamped).toInt()
    val topG = (startCool[1] + (startWarm[1] - startCool[1]) * clamped).toInt()
    val topB = (startCool[2] + (startWarm[2] - startCool[2]) * clamped).toInt()
    val topA = (startCool[3] + (startWarm[3] - startCool[3]) * clamped).toInt()
    
    val bottomR = (endCool[0] + (endWarm[0] - endCool[0]) * clamped).toInt()
    val bottomG = (endCool[1] + (endWarm[1] - endCool[1]) * clamped).toInt()
    val bottomB = (endCool[2] + (endWarm[2] - endCool[2]) * clamped).toInt()
    val bottomA = (endCool[3] + (endWarm[3] - endCool[3]) * clamped).toInt()
    
    val topColor = Color.argb(topA, topR, topG, topB)
    val bottomColor = Color.argb(bottomA, bottomR, bottomG, bottomB)
    
    val gd = android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(topColor, bottomColor)
    )
    overlay.background = gd
}


internal fun ReadActivity2.scrollToDesired() {
    val desired: ScrollIndex = viewModel.desiredIndex ?: return
    val adapterPosition =
        cachedChapter.indexOfFirst { display -> display.index == desired.index && display.innerIndex == desired.innerIndex }
    if (adapterPosition == -1) return

    // Restore/concealed scrolls must not stamp READ_AT (see ViewModel flag).
    if (shadowPositionPending || shadowPullInFlight) {
        viewModel.suppressScrollStampsUntilMs = System.currentTimeMillis() + 2500L
    }

    //val offset = 7.toPx
    textLayoutManager.scrollToPositionWithOffset(adapterPosition, 1)

    // don't inner-seek if zero because that is chapter break
    if (desired.innerIndex == 0) return

    binding.realText.post {
        getAllLines().also { postLines(it) }.firstOrNull { line ->
            line.index == desired.index && line.endChar >= desired.char
        }?.let { line ->
            //binding.tmpTtsStart2.fixLine(line.top)
            //binding.tmpTtsEnd2.fixLine(line.bottom)
            binding.realText.scrollBy(0, line.top - getTopY())
        }
    }

    /*desired.firstVisibleChar?.let { visible ->
            binding.realText.post {
                binding.realText.scrollBy(
                    0,
                    (textAdapter.getViewOffset(
                        transformIndexToScrollVisibilityItem(adapterPosition),
                        visible
                    ) ?: 0) + offset
                )
            }
        }*/

}


