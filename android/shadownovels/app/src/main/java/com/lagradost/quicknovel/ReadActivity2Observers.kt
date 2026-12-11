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
import com.lagradost.quicknovel.ui.reader.hideChapterPane
import com.lagradost.quicknovel.ui.reader.isWideReader
import com.lagradost.quicknovel.ui.reader.showChapterPane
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

internal fun ReadActivity2.startOpeningPulse() {
    if (shadowOpeningAnimator?.isRunning == true) return
    val mark = binding.readOpeningMark
    val childAnims = listOf(
        android.animation.ObjectAnimator.ofFloat(mark, "alpha", 0.35f, 1f),
        android.animation.ObjectAnimator.ofFloat(mark, "scaleX", 0.94f, 1.05f),
        android.animation.ObjectAnimator.ofFloat(mark, "scaleY", 0.94f, 1.05f)
    )
    childAnims.forEach { anim ->
        anim.duration = 750
        anim.repeatCount = android.animation.ValueAnimator.INFINITE
        anim.repeatMode = android.animation.ValueAnimator.REVERSE
        anim.interpolator = android.view.animation.DecelerateInterpolator(1.2f)
    }
    val pulse = android.animation.AnimatorSet().apply {
        playTogether(childAnims)
    }
    shadowOpeningAnimator = pulse
    pulse.start()
}

internal fun ReadActivity2.stopOpeningPulse() {
    shadowOpeningAnimator?.cancel()
    shadowOpeningAnimator = null
    binding.readOpeningMark.alpha = 1f
    binding.readOpeningMark.scaleX = 1f
    binding.readOpeningMark.scaleY = 1f
}

internal fun ReadActivity2.setupLoadingStatusObserver() {
        var last: Resource<String>? = null // very dirty
        observe(viewModel.loadingStatus) { loading ->
            val different = last != loading
            last = loading
            when (loading) {
                is Resource.Success<String> -> {
                    binding.readLoading.isVisible = false
                    // Stay covered while a sync position is concealed (e.g.
                    // the PC is unreachable and the pull is still timing
                    // out): hiding the overlay here left a black screen
                    // until the pull settled.
                    binding.readOpeningOverlay.isVisible = shadowPositionPending
                    if (shadowPositionPending) startOpeningPulse() else stopOpeningPulse()
                    binding.readFail.isVisible = false
                    binding.readSkeletonShimmer.root.isVisible = false
                    (binding.readSkeletonShimmer.root as? ShimmerFrameLayout)?.stopShimmer()

                    binding.readNormalLayout.isVisible = true
                    binding.realText.isVisible = true
                    
                    // Force the toolbar title/subtitle refresh if needed
                    if (different) {
                        viewModel.updateReadArea(seekToDesired = false)
                    }

                    if (different) {
                        binding.readNormalLayout.alpha = 0f

                        // While a sync seek is pending, stay concealed so the
                        // restore-then-seek switch is never seen.
                        if (!shadowPositionPending) {
                            ObjectAnimator.ofFloat(binding.readNormalLayout, "alpha", 1f).apply {
                                duration = 400
                                interpolator = android.view.animation.DecelerateInterpolator(1.5f)
                                start()
                            }
                            // Reset progress bar on chapter change
                            binding.readerReadingProgressFill.pivotX = 0f
                            binding.readerReadingProgressFill.scaleX = 0f
                        }
                    } else if (!shadowPositionPending) {
                        binding.readNormalLayout.alpha = 1.0f
                    }
                }

                is Resource.Loading -> {
                    binding.readFail.isVisible = false
                    
                    // Chapter loading should use shimmer
                    binding.readLoading.isVisible = false
                    binding.readNormalLayout.isVisible = true
                    binding.readNormalLayout.alpha = if (shadowPositionPending) 0f else 1f

                    // First open (book still parsing): show the branded
                    // pulsing mark instead of the bare shimmer/dark screen.
                    // Also cover concealed sync seeks after initialization,
                    // where both overlay and shimmer would otherwise hide.
                    val openingBook = !viewModel.isBookInitialized
                    val showOpeningOverlay = openingBook || shadowPositionPending
                    binding.readOpeningOverlay.isVisible = showOpeningOverlay
                    if (showOpeningOverlay) startOpeningPulse() else stopOpeningPulse()

                    val shimmer = binding.readSkeletonShimmer.root as? ShimmerFrameLayout
                    // Shimmer returns for later chapter loads and stays
                    // suppressed during concealed sync seeks.
                    shimmer?.isVisible = !openingBook && !shadowPositionPending
                    if (shimmer?.isVisible == true) shimmer.startShimmer() else shimmer?.stopShimmer()
                    
                    // Ensure the real text is hidden while shimmering
                    binding.realText.isVisible = false

                    binding.loadingText.apply {
                        isGone = loading.url.isNullOrBlank()
                        text = loading.url ?: ""
                    }
                }

                is Resource.Failure -> {
                    binding.readLoading.isVisible = false
                    binding.readOpeningOverlay.isVisible = false
                    stopOpeningPulse()
                    binding.readSkeletonShimmer.root.isVisible = false
                    (binding.readSkeletonShimmer.root as? ShimmerFrameLayout)?.stopShimmer()
                    binding.readFail.isVisible = true
                    binding.failText.text = loading.errorString
                    binding.readNormalLayout.isVisible = false
                }
            }
        }
}

internal fun ReadActivity2.setupReaderChromeObservers() {
        binding.readActionColorPalette.setOnClickListener {
            showThemePicker()
        }

        observeNullable(viewModel.ttsLine) { line ->
            updateTTSLine(line)
        }

        observe(viewModel.title) { title ->
            binding.readToolbar.title = title
        }

        observe(viewModel.chapterTile) { title ->
            binding.readToolbar.subtitle = title.asString(binding.readToolbar.context)
        }

        binding.readActionChapters.setOnClickListener {
            val titles = viewModel.chaptersTitles.value ?: emptyList()
            val mapped = titles.map { it.asString(this) }
            val titlesList = ArrayList(if (mapped.isNotEmpty() && mapped.any { it.isNotBlank() }) {
                mapped.mapIndexed { i, t -> t.ifBlank { "Chapter ${i + 1}" } }
            } else {
                val n = runCatching { viewModel.book.size() }.getOrDefault(0)
                if (n <= 0) {
                    showToast("No chapters available")
                    return@setOnClickListener
                }
                (0 until n).map { "Chapter ${it + 1}" }
            })
            val currentChapter = viewModel.desiredIndex?.index ?: -1
            // Adaptive (spec #52): wide windows get the persistent side pane.
            if (isWideReader()) {
                if (chapterPaneView?.visibility == android.view.View.VISIBLE) {
                    hideChapterPane()
                } else {
                    showChapterPane(titlesList, currentChapter)
                }
                return@setOnClickListener
            }
            val sheet = com.lagradost.quicknovel.ui.reader.ChapterListBottomSheet.newInstance(
                titlesList,
                currentChapter,
                binding.readNormalLayout.id
            )
            sheet.setOnChapterSelectedListener { which ->
                viewModel.seekToChapter(which)
            }
            sheet.setOnSearchAllBooksListener {
                showLibraryChapterSearch()
            }
            sheet.show(supportFragmentManager, "chapter_list")
        }

        binding.readActionHighlights.setOnClickListener {
            showShadowHighlights()
        }


        /*binding.readToolbar.setOnMenuItemClickListener {
            TimePickerDialog(
                binding.readToolbar.context,
                { _, hourOfDay, minute -> println("TIME PICKED: $hourOfDay , $minute") },
                Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                Calendar.getInstance().get(Calendar.MINUTE),
                true
            )
            true
        }*/

        observe(viewModel.ttsStatus) { status ->
            val isTTSRunning = status != TTSHelper.TTSStatus.IsStopped

            /*if (isTTSRunning) {
                binding.readToolbar.inflateMenu(R.menu.sleep_timer)
            } else {
                binding.readToolbar.menu.clear()
            }*/

            binding.readerBottomView.isGone = isTTSRunning
            binding.readerBottomViewTts.isVisible = isTTSRunning
            binding.ttsActionPausePlay.setImageResource(
                when (status) {
                    TTSHelper.TTSStatus.IsPaused -> R.drawable.ic_baseline_play_arrow_24
                    TTSHelper.TTSStatus.IsRunning -> R.drawable.ic_baseline_pause_24
                    TTSHelper.TTSStatus.IsStopped -> R.drawable.ic_baseline_play_arrow_24
                }
            )
        }

        binding.apply {
            realText.setOnClickListener {
                viewModel.switchVisibility()
            }
            readToolbar.setOnClickListener {
                viewModel.switchVisibility()
            }
            readerLinContainer.setOnClickListener {
                viewModel.switchVisibility()
            }
        }

        observe(viewModel.bottomVisibility) { visibility ->
            if (visibility) {
                showSystemUI()
                // here we actually do not want to fix the tts bug, as it will cause a bad behavior
                // when the text is very low
            } else {
                hideSystemUI()
                // otherwise we have a shitty bug with tts locking range
                binding.root.post {
                    updateTTSLine(viewModel.ttsLine.value)
                }
            }
        }
}

internal fun ReadActivity2.setupReaderTtsObservers() {
        binding.ttsActionPausePlay.setOnClickListener {
            viewModel.pausePlayTTS()
        }

        binding.ttsActionStop.setOnClickListener {
            viewModel.stopTTS()
        }

        viewModel.isShowingOriginalLive.observe(this) { isOriginal ->
            binding.readTranslateToggle.setImageResource(
                if (isOriginal) R.drawable.ic_google_translate // Show "Translated" icon when showing original
                else R.drawable.translate_24px // Show "Translate" icon when showing translated
            )
        }

        // Null-filtering observe: translationLoadingStatus starts null, and a
        // null reaching the when below throws under Kotlin 2.x (statement
        // when over a sealed class throws on unmatched values).
        observe(viewModel.translationLoadingStatus) { resource ->
            when (resource) {
                is Resource.Failure -> {
                    if (resource.cause is java.util.concurrent.TimeoutException) {
                        CommonActivity.showToast(this, R.string.unable_to_download_language)
                    } else {
                        CommonActivity.showToast(this, "Download Failed: ${resource.errorString}")
                    }
                    downloadProgressDialog?.dismiss()
                    downloadProgressDialog = null
                }

                is Resource.Loading -> {
                    if (downloadProgressDialog == null) {
                        downloadProgressBinding = DialogMlDownloadBinding.inflate(layoutInflater)
                        downloadProgressDialog =
                            com.google.android.material.dialog.MaterialAlertDialogBuilder(
                                this,
                                R.style.AlertDialogCustom
                            )
                                .setView(downloadProgressBinding?.root)
                                .setCancelable(true)
                                .setOnDismissListener {
                                    com.lagradost.quicknovel.util.DrawerHelper.resetScaling(binding.readNormalLayout)
                                }
                                .create()
                        downloadProgressDialog?.show()
                    }
                    downloadProgressBinding?.mlDownloadStatus?.setText(
                        resource.url ?: getString(R.string.download_ml)
                    )
                }

                is Resource.Success<String> -> {
                    downloadProgressDialog?.dismiss()
                    downloadProgressDialog = null

                    if (resource.value == "Model applied") {
                        CommonActivity.showToast(this, "Translation model loaded successfully!")
                    }
                }
            }
        }

        viewModel.isTranslationActiveLive.observe(this) { active ->
            binding.readTranslateToggle.isVisible = active
        }

        binding.readTranslateToggle.setOnClickListener {
            val current = viewModel.isShowingOriginalLive.value ?: false
            viewModel.isShowingOriginalLive.postValue(!current)
            viewModel.updateReadArea() // Instant switch
        }

        binding.readActionTts.setOnClickListener {
            viewModel.startTTS()
        }

        binding.ttsActionForward.setOnClickListener {
            viewModel.forwardsTTS()
        }

        binding.ttsActionBack.setOnClickListener {
            viewModel.backwardsTTS()
        }
}
