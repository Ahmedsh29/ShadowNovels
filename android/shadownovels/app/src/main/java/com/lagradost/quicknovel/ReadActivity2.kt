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
import androidx.activity.OnBackPressedCallback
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
import com.lagradost.quicknovel.ui.reader.applyChapterPaneMargin
import com.lagradost.quicknovel.ui.reader.hideChapterPane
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


class ReadActivity2 : AppCompatActivity(), ColorPickerDialogListener {
    companion object {
        private var _readActivity: WeakReference<ReadActivity2>? = null
        var readActivity
            get() = _readActivity?.get()
            private set(value) {
                _readActivity = WeakReference(value)
            }
    }

    lateinit var binding: ReadMainBinding

    internal var batteryReceiver: BroadcastReceiver? = null

    val viewModel: ReadActivityViewModel by viewModels()

    internal var _imageHolder: WeakReference<LinearLayout>? = null
    var imageHolder
        get() = _imageHolder?.get()
        set(value) {
            _imageHolder = WeakReference(value)
        }

    override fun onColorSelected(dialogId: Int, color: Int) {
        val activity = this ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        
        try {
            when (dialogId) {
                0 -> setBackgroundColor(color)
                1 -> setTextColor(color)
            }
        } catch (e: Exception) {
            com.lagradost.quicknovel.mvvm.logError(e)
        }
    }

    internal var readingSessionStartTime: Long = 0L

    internal var haloAnimator: ObjectAnimator? = null

    override fun onDialogDismissed(dialog: Int) {
        updateImages()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Back is handled by the OnBackPressedCallback registered in onCreate
        // (predictive back at target 36 no longer dispatches KEYCODE_BACK).
        if ((keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && keyCode != KeyEvent.KEYCODE_VOLUME_UP)) return false

        // if we have the bottom bar up then we ignore the override functionality
        if (viewModel.bottomVisibility.isInitialized && viewModel.bottomVisibility.value == true) return false

        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (viewModel.isTTSRunning()) {
                    viewModel.forwardsTTS()
                    return true
                } else if (viewModel.scrollWithVolume) {
                    val bottomY = getBottomY()
                    val lines = getAllLines()
                    val line = lines.firstOrNull {
                        it.bottom >= bottomY
                    } ?: lines.lastOrNull() ?: return true
                    binding.realText.scrollBy(0, line.top - getTopY())

                    return true
                }
            }

            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (viewModel.isTTSRunning()) {
                    viewModel.backwardsTTS()
                    return true
                } else if (viewModel.scrollWithVolume) {
                    binding.realText.scrollBy(0, getTopY() - getBottomY())
                    binding.realText.post {
                        val lines = getAllLines()
                        val topY = getTopY()
                        val line = lines.firstOrNull {
                            it.top >= topY
                        } ?: return@post
                        binding.realText.scrollBy(0, line.top - getTopY())
                    }

                    return true
                }
            }
        }

        return false
    }

    internal val selectFontLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            saveCustomFont(uri)
        }
    }

    internal lateinit var textAdapter: TextAdapter
    internal lateinit var textLayoutManager: LinearLayoutManager

    internal var cachedChapter: List<SpanDisplay> = emptyList()
    private fun View.fixLine(offset: Int) {
        // this.setPadding(0, 200, 0, 0)
        val layoutParams =
            this.layoutParams as FrameLayout.LayoutParams// FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,offset)
        layoutParams.setMargins(0, offset, 0, 0)
        this.layoutParams = layoutParams
    }

    var lockTop: Int? = null
    var lockBottom: Int? = null
    var currentScroll: Int = 0

    override fun onConfigurationChanged(newConfig: Configuration) {
        // we save this just in case the user fucks it up somehow
        postDesired(binding.realText)
        super.onConfigurationChanged(newConfig)
        // Adaptive chapter pane (spec #52): leaving wide mode hides it.
        if (chapterPaneView?.visibility == android.view.View.VISIBLE) {
            if (resources.configuration.screenWidthDp < 600) hideChapterPane() else applyChapterPaneMargin()
        }
    }

    override fun onResume() {
        viewModel.resumedApp()
        super.onResume()
        readingSessionStartTime = android.os.SystemClock.elapsedRealtime()
        pullShadowProgressOnce()
        applyShadowTargetHrefOnce()
        applyShadowTargetIndexOnce()
        ensureShadowBookUploaded()
        shadowPushJob?.cancel()
        shadowPushJob = lifecycleScope.launch {
            while (true) {
                kotlinx.coroutines.delay(8000)
                pushShadowProgress()
            }
        }
    }

    internal var lastShadowPushKey: String? = null
    internal var lastShadowPullAtMs: Long = 0L
    /** True while a resume pull is in flight; restore scrolls during it
     * must not stamp READ_AT (see suppressScrollStampsUntilMs). */
    internal var shadowPullInFlight: Boolean = false
    /** True while a sync-driven seek is pending; the loading observer keeps
     *  the page concealed so the user never sees the restore-then-seek jump. */
    internal var shadowPositionPending: Boolean = false
    internal var shadowOpeningAnimator: android.animation.Animator? = null
    internal var shadowPushJob: kotlinx.coroutines.Job? = null
    internal var didUploadShadowBook = false

    /** Adaptive chapter pane (wide windows only, spec #52); created lazily. */
    internal var chapterPaneView: android.widget.FrameLayout? = null
    override fun onPause() {
        viewModel.leftApp()
        super.onPause()
        shadowPushJob?.cancel()
        shadowPushJob = null
        pushShadowProgress()
        if (readingSessionStartTime != 0L) {
            val sessionTime = android.os.SystemClock.elapsedRealtime() - readingSessionStartTime
            // Safety cap: No reading session can be > 12 hours (43,200,000 ms)
            // This prevents massive outliers if the activity isn't paused correctly for days
            // or if the system clock jumps.
            if (sessionTime > 0) {
                val cappedSessionTime = minOf(sessionTime, 12 * 60 * 60 * 1000L)
                UsageStatsManager.addReadingTime(this, cappedSessionTime)
            }
            readingSessionStartTime = 0L
        }
    }

    /*private fun pendingPost() {
        binding.readToolbarHolder.post {
            val height = binding.readToolbarHolder.height
            // height cant be 0
            if(height == 0) {
                pendingPost()
                return@post
            }

            if(textAdapter.changeHeight(binding.readToolbarHolder.height + getStatusBarHeight())) {
                updateTextAdapterConfig()
            }
        }
    }*/
    internal var topBarHeight by Delegates.notNull<Int>()


    internal var currentOverScrollValue = 0.0f

    internal var currentOverScroll: Float
        get() = currentOverScrollValue
        set(value) {
            currentOverScrollValue = if (viewModel.readerType != ReadingType.OVERSCROLL_SCROLL) {
                0.0f
            } else {
                val setTo = value.coerceIn(-1.0f, 1.0f)
                if (setTo == 0.0f) {
                    setProgressOfOverscroll(viewModel.currentIndex + 1, setTo)
                    setProgressOfOverscroll(viewModel.currentIndex - 1, setTo)
                    if (currentOverScrollValue > 0.9) {
                        viewModel.seekToChapter(viewModel.currentIndex - 1)
                    } else if (currentOverScrollValue < -0.9) {
                        viewModel.seekToChapter(viewModel.currentIndex + 1)
                    }
                } else {
                    setProgressOfOverscroll(
                        viewModel.currentIndex + if (setTo < 0.0f) 1 else -1,
                        setTo
                    )
                }
                setTo
            }
            // binding.realText.alpha = (1.0f - currentOverScrollValue.absoluteValue)


            //  val nextId = generateId(5, viewModel.currentIndex+1,0,0)
            //  val prevId = generateId(5, viewModel.currentIndex-1,0,0)


            // binding.realText.translationY =
            //     overscrollMaxTranslation * currentOverScrollValue //alpha = (1.0f - currentOverScrollValue.absoluteValue)
        }



    override fun onDestroy() {
        viewModel.stopTTS()
        batteryReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (e: Exception) {
                // ignore
            }
            batteryReceiver = null
        }
        super.onDestroy()
    }

    fun Slider.setValueRounded(value: Float) {
        this.value = (value.coerceIn(this.valueFrom, this.valueTo) / this.stepSize).roundToInt()
            .toFloat() * this.stepSize
    }




    internal var downloadProgressDialog: AlertDialog? = null
    internal var downloadProgressBinding: DialogMlDownloadBinding? = null

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        CommonActivity.loadThemes(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        super.onCreate(savedInstanceState)
        readActivity = this
        binding = ReadMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Predictive back (default at target 36) no longer dispatches
        // KEYCODE_BACK to onKeyDown; route Back through the dispatcher so
        // kill() (TTS notification cancel + finish) always runs.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                kill()
            }
        })

        updateGlobalBackground()
        updateGlobalAura()
        updateReaderInkFlow(0f)
        setupGlobalPreferenceListener()
        registerBattery()
        readingSessionStartTime = android.os.SystemClock.elapsedRealtime()

        viewModel.init(intent, this)
        // Dynamic Slotting: Set topBarHeight based on a slim 64dp standard + the system safe area
        topBarHeight = (64 * resources.displayMetrics.density).toInt() + getStatusBarHeight()
        textAdapter = createTextAdapter()
        binding.readToolbar.apply {
            setNavigationIcon(R.drawable.ic_baseline_arrow_back_24)
            setNavigationOnClickListener {
                this@ReadActivity2.onBackPressed()
            }
        }

        // Pixel-Perfect Refinement: Dynamically slot the header below the status bar
        setupReaderInsets()
        setupReaderPreferenceObservers()
        textLayoutManager = LinearLayoutManager(binding.realText.context)

        setupReaderTtsObservers()
        setupReaderChromeObservers()
        setupLoadingStatusObserver()
        setupReaderText()
        //here inserted novel chapter text into recyclerview
        setupChapterObserver()

}
}
