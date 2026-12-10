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

internal fun ReadActivity2.setupChapterObserver() {
        observe(viewModel.chapter) { chapter ->
            cachedChapter = chapter.data

            if (chapter.seekToDesired) {
                textAdapter.submitIncomparableList(chapter.data) {
                    viewModel.postLoadingStatus(Resource.Success(""))
                    scrollToDesired()
                    onScroll()
                    UsageStatsManager.incrementChapterRead(this@setupChapterObserver)
                }
            } else {
                textAdapter.submitList(chapter.data) {
                    viewModel.postLoadingStatus(Resource.Success(""))
                    onScroll()
                    UsageStatsManager.incrementChapterRead(this@setupChapterObserver)
                }
            }
        }

        observeNullable(viewModel.ttsTimeRemaining) { time ->
            if (time == null) {
                binding.ttsStopTime.isVisible = false
            } else {
                binding.ttsStopTime.isVisible = true
                binding.ttsStopTime.text =
                    binding.ttsStopTime.context.getString(R.string.sleep_format_stop)
                        .format(time.divCeil(60_000L))
            }
        }

        binding.readActionSettings.setOnClickListener {
            // Fix: Hide the main reader controls to prevent overlap with settings
            hideSystemUI()
            
            val bottomSheetDialog = com.google.android.material.bottomsheet.BottomSheetDialog(this, R.style.BottomSheetDrawerTheme)
            bottomSheetDialog.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            bottomSheetDialog.behavior.isDraggable = false
            val composeView = androidx.compose.ui.platform.ComposeView(this).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    com.lagradost.quicknovel.ui.theme.QuickNovelTheme {
                        com.lagradost.quicknovel.ui.reader.ReaderSettingsSheet(
                            viewModel = viewModel,
                            onHardReset = {
                                showToast(getString(R.string.reload_chapter_format).format(""))
                                viewModel.reloadChapter()
                            },
                            onShowAliases = { showAliasManagementDialog() },
                            onReadingTypeClick = {
                                val items = ReadingType.entries.toTypedArray()
                                val displayItems = ArrayList(items.map { getString(it.stringRes) })
                                val currentIndex = items.indexOf(viewModel.readerType)

                                val sheet = com.lagradost.quicknovel.ui.reader.OptionsSelectionBottomSheet.newInstance(
                                    getString(R.string.scroll_type),
                                    displayItems,
                                    currentIndex,
                                    this@setupChapterObserver.binding.readNormalLayout.id
                                )
                                sheet.setOnItemSelectedListener { which ->
                                    viewModel.readerType = items[which]
                                }
                                sheet.show(supportFragmentManager, "reading_type")
                            },
                            onShowFonts = { showFonts() },
                            onLanguageClick = {
                                ioSafe {
                                    viewModel.ttsSession.requireEngine({ tts ->
                                        runOnUiThread {
                                            val voices = tts.getVoices()
                                            val languages = mutableListOf<java.util.Locale?>(null).apply {
                                                addAll(voices.map { it.locale }.distinct().sortedBy { it.displayName })
                                            }
                                            val currentVoiceName = tts.getCurrentVoiceName()
                                            val currentVoice = voices.find { it.name == currentVoiceName }
                                            val currentIndex = if (currentVoice != null) languages.indexOf(currentVoice.locale) else 0
                                            
                                            this@setupChapterObserver.showDialog(
                                                languages.map { it?.displayName ?: getString(R.string.default_text) },
                                                currentIndex,
                                                getString(R.string.tts_locale), false, {}
                                            ) { index ->
                                                viewModel.setTTSVoice(null)
                                            }
                                        }
                                    }, action = { false })
                                }
                            },
                            onVoiceClick = {
                                ioSafe {
                                    viewModel.ttsSession.requireEngine({ tts ->
                                        runOnUiThread {
                                            val allVoices = tts.getVoices()
                                            val currentVoiceName = tts.getCurrentVoiceName()
                                            val matchAgainst = allVoices.find { it.name == currentVoiceName }?.locale
                                            val voices = mutableListOf<Pair<String, com.lagradost.quicknovel.EngineVoice?>>(getString(R.string.default_text) to null).apply {
                                                val filtered = if (matchAgainst == null) allVoices else allVoices.filter { it.locale == matchAgainst }
                                                addAll(filtered.map { ("${it.name} ${if (it.isNetworkRequired) "(☁)" else ""}") to it }.sortedBy { (name, _) -> name })
                                            }
                                            val selectedIndex = if (currentVoiceName != null) voices.indexOfFirst { it.second?.name == currentVoiceName }.takeIf { it != -1 } ?: 0 else 0
                                            this@setupChapterObserver.showDialog(
                                                voices.map { it.first },
                                                selectedIndex,
                                                getString(R.string.tts_locale), false, {}
                                            ) { index ->
                                                val voice = voices.getOrNull(index)?.second
                                                viewModel.setTTSVoice(voice?.name)
                                            }
                                        }
                                    }, action = { false })
                                }
                            },
                            onSleepTimerClick = {
                                val items = mutableListOf(getString(R.string.default_text) to 0L)
                                for (i in 1L..120L) items.add(getString(R.string.sleep_format).format(i.toInt()) to (i * 60000L))
                                this@setupChapterObserver.showDialog(
                                    items.mapNotNull { it.first },
                                    items.map { it.second }.indexOf(viewModel.ttsTimer),
                                    getString(R.string.sleep_timer), false, {}
                                ) { index ->
                                    if (index >= 0 && index < items.size) viewModel.ttsTimer = items[index].second
                                }
                            },
                            onMlFromClick = {
                                val items = MLSettings.list
                                this@setupChapterObserver.showDialog(
                                    items.map { it.second },
                                    items.map { it.first }.indexOf(viewModel.mlFromLanguage),
                                    getString(R.string.sleep_timer), false, {}
                                ) { index ->
                                    viewModel.mlFromLanguage = items[index].first
                                }
                            },
                            onMlToClick = {
                                val items = MLSettings.list
                                this@setupChapterObserver.showDialog(
                                    items.map { it.second },
                                    items.map { it.first }.indexOf(viewModel.mlToLanguage),
                                    getString(R.string.sleep_timer), false, {}
                                ) { index ->
                                    viewModel.mlToLanguage = items[index].first
                                }
                            },
                            onApplyTranslationClick = {
                                viewModel.applyMLSettings(true)
                                bottomSheetDialog.dismiss()
                            },
                            onMlInfoClick = {
                                com.google.android.material.dialog.MaterialAlertDialogBuilder(this@setupChapterObserver, R.style.AlertDialogCustom)
                                    .setTitle(R.string.ml_info_title)
                                    .setMessage(R.string.ml_info_text)
                                    .setPositiveButton(android.R.string.ok, null)
                                    .show()
                            },
                            onColorCustomClick = {
                                val builder = com.google.android.material.dialog.MaterialAlertDialogBuilder(this@setupChapterObserver, R.style.AlertDialogCustom)
                                builder.setTitle(getString(R.string.reading_color))
                                val colorAdapter = ArrayAdapter<String>(this@setupChapterObserver, R.layout.chapter_select_dialog)
                                colorAdapter.addAll(arrayListOf(getString(R.string.background_color), getString(R.string.text_color)))
                                builder.setPositiveButton(R.string.ok) { dialog, _ -> dialog.dismiss(); updateImages() }
                                builder.setAdapter(colorAdapter) { _, which ->
                                    ColorPickerDialog.newBuilder()
                                        .setDialogId(which)
                                        .setColor(when (which) { 0 -> viewModel.backgroundColor; 1 -> viewModel.textColor; else -> 0 })
                                        .show(this@setupChapterObserver)
                                }
                                builder.show().applyGlassStyle()
                                updateImages()
                            },
                            onColorSelect = { bg, txt ->
                                viewModel.backgroundColor = bg
                                viewModel.textColor = txt
                                updateImages()
                                if (viewModel.premiumAnimations) this@setupChapterObserver.binding.readerLivingGlass.flare()
                            }
                        )
                    }
                }
            }
            composeView.setViewTreeLifecycleOwner(this@setupChapterObserver)
            composeView.setViewTreeViewModelStoreOwner(this@setupChapterObserver)
            composeView.setViewTreeSavedStateRegistryOwner(this@setupChapterObserver)
            bottomSheetDialog.setContentView(composeView)

            // Background scaling animation using activity outer binding
            val activityBinding = this@setupChapterObserver.binding
            val backgroundView = activityBinding.readNormalLayout
            val behavior = bottomSheetDialog.behavior
            
            // Crucial fix: Reset scaling when dismissed regardless of how it's closed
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

            bottomSheetDialog.show()
            bottomSheetDialog.applyGlassStyle()
        }
}

internal fun ReadActivity2.setupReaderText() {
        binding.realText.apply {
            addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) {
                    val settingsManager = PreferenceManager.getDefaultSharedPreferences(this@setupReaderText)
                    val performanceMode = settingsManager.getBoolean("performance_mode_enabled", false)
                    val lEnabled = !performanceMode && settingsManager.getBoolean(getString(R.string.luminescent_reader_key), false)
                    if (lEnabled) {
                        val lIntensity = settingsManager.getSafeInt(getString(R.string.luminescent_intensity_key), 50)
                        val gEnabled = !performanceMode && settingsManager.getBoolean(getString(R.string.living_glass_key), false)
                        applyLuminescenceToView(view, lEnabled, lIntensity, gEnabled)
                    }
                }

                override fun onChildViewDetachedFromWindow(view: View) {}
            })
            layoutManager = textLayoutManager
            adapter = textAdapter
            itemAnimator = null
            // testing overscroll
            setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_MOVE -> {
                        if (event.historySize <= 1) return@setOnTouchListener false
                        val start = event.getHistoricalY(0, event.historySize - 1)
                        val end = event.getY(0)
                        val dy = (end - start).div(Resources.getSystem().displayMetrics.density)
                            .coerceIn(-1.5f, 1.5f)
                        // if cant scroll in the direction then translate Y with the dy
                        val translated = !canScrollVertically(-1) || !canScrollVertically(1)
                        if (translated) {
                            // * (maxScrollOver - currentOverScroll.absoluteValue))
                            currentOverScroll += dy * 0.1f
                        }

                        // if we can scroll down then we cant translate down
                        if (canScrollVertically(1) && currentOverScroll < 0.0f) {
                            currentOverScroll = 0.0f
                            return@setOnTouchListener false
                        }

                        // if we can scroll up then we cant translate up
                        if (canScrollVertically(-1) && currentOverScroll > 0.0f) {
                            currentOverScroll = 0.0f
                            return@setOnTouchListener false
                        }

                        return@setOnTouchListener false
                    }

                    MotionEvent.ACTION_UP -> {
                        currentOverScroll = 0.0f
                    }

                    else -> {}
                }
                return@setOnTouchListener false
            }


            addOnScrollListener(object :
                RecyclerView.OnScrollListener() {
                var updateFromCode = false
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dy != 0 && !updateFromCode) {
                        var rdy = dy

                        lockTop?.let { lock ->
                            if (currentScroll + rdy > lock) {
                                rdy = lock - currentScroll
                                fling(0, 0)
                            }
                        }

                        lockBottom?.let { lock ->
                            if (currentScroll + rdy < lock) {
                                rdy = lock - currentScroll
                                fling(0, 0)
                            }
                        }

                        if (currentOverScroll < 0.0f && rdy < 0) {
                            rdy = 0
                        } else if (currentOverScroll > 0.0f && rdy > 0) {
                            rdy = 0
                        }
                        /*println("currentOverScrollTranslation=$currentOverScrollTranslation rdy=$rdy")
                        val dscroll = minOf(currentOverScrollTranslation.absoluteValue.toInt(), rdy.absoluteValue)
                        if(currentOverScrollTranslation < 0 && rdy < 0) {
                            currentOverScrollTranslation += dscroll
                            rdy += dscroll
                        }
                        if(currentOverScrollTranslation > 0 && rdy > 0) {
                            currentOverScrollTranslation -= dscroll
                            rdy -= dscroll
                        }*/

                        currentScroll += dy
                        val delta = rdy - dy
                        if (delta != 0 && canScrollVertically(delta)) {
                            //updateFromCode = true
                            scrollBy(0, delta)
                        }
                    } else {
                        updateFromCode = false
                    }

                    onScroll()
                    super.onScrolled(recyclerView, dx, dy)

                    // binding.tmpTtsEnd.fixLine((getBottomY()- remainingBottom) + 7.toPx)
                    // binding.tmpTtsStart.fixLine(remainingTop + 7.toPx)
                }
            })
        }
}
