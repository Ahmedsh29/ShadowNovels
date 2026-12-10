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



internal fun ReadActivity2.parseAction(input: TTSHelper.TTSActionType): Boolean {
    return viewModel.parseAction(input)
}


internal fun ReadActivity2.updateTTSLine(line: TTSHelper.TTSLine?, depth: Int = 0) {
    // update the visual component
    /*println("LINE: ${line?.speakOutMsg} =>")
    line?.speakOutMsg?.codePoints()?.forEachOrdered {
        println(">>" + String(intArrayOf(it), 0, 1) + "|" + it.toString())
    }*/

    textAdapter.updateTTSLine(line)
    val first = textLayoutManager.findFirstVisibleItemPosition()
    val last = textLayoutManager.findLastVisibleItemPosition()
    textAdapter.notifyItemRangeChanged(first, last + 1 - first)
    /*for (position in textLayoutManager.findFirstVisibleItemPosition()..textLayoutManager.findLastVisibleItemPosition()) {
        val viewHolder = binding.realText.findViewHolderForAdapterPosition(position)
        if (viewHolder !is TextAdapter.TextAdapterHolder) continue
        viewHolder.updateTTSLine(line)
    }*/

    // update the lock area
    if (line == null || !viewModel.ttsLock) {
        lockTop = null
        lockBottom = null
        return
    }

    val lines = getAllLines()
    postLines(lines)

    val top = lines.firstOrNull { it.index == line.index && it.endChar > line.startChar }
    val bottom =
        lines.firstOrNull { it.index == line.index && it.startChar <= line.endChar && line.endChar <= it.endChar }

    if (top == null || bottom == null) {
        lockTop = null
        lockBottom = null

        // this should never happened as tts line must be valid
        val innerIndex = viewModel.innerCharToIndex(line.index, line.startChar) ?: return

        // scroll to the top of that line, first search the adapter
        val adapterPosition =
            cachedChapter.indexOfFirst { display -> display.index == line.index && display.innerIndex == innerIndex }

        // if we tts out of bounds somehow? we scroll to that and refresh everything
        if (adapterPosition == -1) {
            viewModel.scrollToDesired(
                ScrollIndex(
                    index = line.index,
                    innerIndex = innerIndex,
                    line.startChar
                )
            )
            return
        }

        if (depth < 3) {
            textLayoutManager.scrollToPositionWithOffset(adapterPosition, 1)
            textLayoutManager.postOnAnimation {
                updateTTSLine(line, depth = depth + 1)
            }
        }

        return
    }

    val topScroll = top.top - getTopY()
    lockTop = currentScroll + topScroll
    val bottomScroll =
        bottom.bottom - getBottomY()
    lockBottom = currentScroll + bottomScroll

    // binding.tmpTtsStart.fixLine(top.top)
    //binding.tmpTtsEnd.fixLine(bottom.bottom)

    // we have reached the end, scroll to the top
    if (bottomScroll > 0) {
        binding.realText.scrollBy(0, topScroll)
    }
    // we have scrolled up while being on top
    else if (topScroll < 0) {
        binding.realText.scrollBy(0, topScroll)
    }
}


