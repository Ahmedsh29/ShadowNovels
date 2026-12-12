package com.lagradost.quicknovel

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Bundle
import android.os.Build
import androidx.core.content.FileProvider
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.IdRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.view.doOnPreDraw
import android.view.ViewGroup
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import android.animation.AnimatorListenerAdapter
import android.animation.Animator
import android.view.ViewAnimationUtils
import kotlin.math.hypot
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavOptions
import androidx.navigation.navOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.preference.PreferenceManager
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.lagradost.nicehttp.Requests
import com.lagradost.nicehttp.ResponseParser
import com.lagradost.nicehttp.ignoreAllSSLErrors
import com.lagradost.quicknovel.APIRepository.Companion.providersActive
import com.lagradost.quicknovel.openQuickStream
import com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE
import com.lagradost.quicknovel.ui.mainpage.MainPageFragment
import com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE_PDF
import com.lagradost.quicknovel.checkWrite
import com.lagradost.quicknovel.createQuickStream
import com.lagradost.quicknovel.requestRW
import com.lagradost.quicknovel.CommonActivity.activity
import com.lagradost.quicknovel.CommonActivity.showToast
import com.lagradost.quicknovel.CommonActivity.updateLocale
import com.lagradost.quicknovel.DataStore.getKey
import com.lagradost.quicknovel.DataStore.getKeys
import com.lagradost.quicknovel.NotificationHelper.requestNotifications
import com.lagradost.quicknovel.databinding.ActivityMainBinding
import com.lagradost.quicknovel.databinding.BottomPreviewBinding
import com.lagradost.quicknovel.mvvm.Resource
import com.lagradost.quicknovel.mvvm.logError
import com.lagradost.quicknovel.mvvm.observe
import com.lagradost.quicknovel.mvvm.observeNullable
import com.lagradost.quicknovel.mvvm.safe
import com.lagradost.quicknovel.ui.ReadType
import com.lagradost.quicknovel.ui.download.DownloadFragment
import com.lagradost.quicknovel.ui.result.ResultFragment
import com.lagradost.quicknovel.ui.result.ResultViewModel
import com.lagradost.quicknovel.ui.result.bookmark
import com.lagradost.quicknovel.ui.result.clear
import com.lagradost.quicknovel.ui.result.deleteAlert
import com.lagradost.quicknovel.ui.result.initState
import com.lagradost.quicknovel.util.Apis.Companion.apis
import com.lagradost.quicknovel.util.Apis.Companion.getApiSettings
import com.lagradost.quicknovel.util.Apis.Companion.printProviders
import com.lagradost.quicknovel.util.BackupUtils.setUpBackup
import com.lagradost.quicknovel.util.Coroutines
import com.lagradost.quicknovel.util.Coroutines.ioSafe
import com.lagradost.quicknovel.util.Coroutines.main
import com.lagradost.quicknovel.util.InAppUpdater.Companion.runAutoUpdate
import com.lagradost.quicknovel.util.ResultCached
import com.lagradost.quicknovel.util.SettingsHelper.getLibraryNavStyle
import com.lagradost.quicknovel.util.SettingsHelper.getRating
import com.lagradost.quicknovel.util.bindBackgroundEffects
import com.lagradost.quicknovel.util.getBackgroundEffectState
import com.lagradost.quicknovel.util.UIHelper.colorFromAttribute
import com.lagradost.quicknovel.util.UIHelper.dismissSafe
import com.lagradost.quicknovel.util.UIHelper.getResourceColor
import com.lagradost.quicknovel.util.UIHelper.html
import com.lagradost.quicknovel.util.UIHelper.popupMenu
import com.lagradost.quicknovel.util.setImage
import com.lagradost.quicknovel.util.toPx
import com.lagradost.quicknovel.util.DrawerHelper
import com.lagradost.safefile.SafeFile
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.bottomnavigation.BottomNavigationItemView
import com.google.android.material.bottomnavigation.BottomNavigationMenuView
import com.lagradost.quicknovel.ui.history.HistoryFragment
import com.lagradost.quicknovel.ui.settings.SettingsFragment
import com.lagradost.quicknovel.util.getSafeInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.SharedPreferences
import okhttp3.Protocol
import okhttp3.OkHttpClient
import okhttp3.ConnectionPool
import java.util.concurrent.TimeUnit
import java.lang.ref.WeakReference
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.reflect.KClass
import android.net.Uri
import coil3.asDrawable
import com.lagradost.quicknovel.ui.TabNavigator
import com.lagradost.quicknovel.util.PluginManager
import com.lagradost.quicknovel.util.PluginItem
import com.lagradost.quicknovel.API_VERSION
import com.lagradost.quicknovel.MainAPI
import dalvik.system.DexClassLoader
import dalvik.system.DexFile
import java.io.File

import android.view.HapticFeedbackConstants
import android.view.animation.OvershootInterpolator
import android.animation.ValueAnimator
import android.widget.LinearLayout

class MainActivity : AppCompatActivity(), TabNavigator {
    override fun switchToMainTab(index: Int) {
        binding?.mainViewpager?.setCurrentItem(index, true)
    }

    override fun moveToTab(index: Int) {
        switchToMainTab(index)
    }

    internal var lastPillX = 0f
    internal var lastPillWidth = 0
    internal var hapticTickDone = false

    // PRESS: one destination. History moved into Settings, so the pager holds
    // the shelf and nothing else.
    internal val tabIds = listOf(
        R.id.navigation_download,
    )
    
    internal var lastActiveTab: Int = 0

    internal val providerApkPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) handleProviderApkImport(uri)
        }


    private fun android.view.View.applySpringTouch() {
        val springInterpolator = android.view.animation.OvershootInterpolator(1.5f)
        this.setOnTouchListener { v, event ->
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(150).setInterpolator(springInterpolator).start()
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(250).setInterpolator(springInterpolator).start()
                }
            }
            false
        }
    }

    companion object {
        @JvmStatic
        var navOptions: androidx.navigation.NavOptions = androidx.navigation.navOptions {
            launchSingleTop = true
            restoreState = true
        }

        private var _mainActivity: WeakReference<MainActivity>? = null
        internal var mainActivity
            get() = _mainActivity?.get()
            internal set(value) {
                _mainActivity = WeakReference(value)
            }

        @JvmStatic
        fun loadPreviewPage(searchResponse: SearchResponse) {
            mainActivity?.loadPopup(searchResponse.url, searchResponse.apiName)
        }

        @JvmStatic
        fun loadPreviewPage(card: DownloadFragment.DownloadDataLoaded) {
            mainActivity?.loadPopup(card)
        }

        @JvmStatic
        fun loadPreviewPage(cached: ResultCached) {
            mainActivity?.loadPopup(cached)
        }

        @JvmStatic
        fun importEpub() {
            mainActivity?.openEpubPicker()
        }

        @JvmStatic
        fun pickCoverFor(card: DownloadFragment.DownloadDataLoaded) {
            mainActivity?.openCoverPicker(card)
        }

        @JvmStatic
        var app = Requests(
            OkHttpClient()
                .newBuilder()
                .ignoreAllSSLErrors()
                .addInterceptor(com.lagradost.quicknovel.network.CloudflareKiller())
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .connectionPool(ConnectionPool(64, 5, TimeUnit.MINUTES))
                .build(),
            responseParser = object : ResponseParser {
                val mapper: ObjectMapper = jacksonObjectMapper().configure(
                    DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                    false
                )

                override fun <T : Any> parse(text: String, kClass: KClass<T>): T {
                    return mapper.readValue(text, kClass.java)
                }

                override fun <T : Any> parseSafe(text: String, kClass: KClass<T>): T? {
                    return try {
                        mapper.readValue(text, kClass.java)
                    } catch (e: Exception) {
                        null
                    }
                }

                override fun writeValueAsString(obj: Any): String {
                    return mapper.writeValueAsString(obj)
                }
            }
        ).apply {
            defaultHeaders = mapOf("user-agent" to USER_AGENT)
        }


        // === API ===

        @JvmStatic
        fun loadResult(url: String, apiName: String, startAction: Int = 0, startChapterUrl: String? = null) {
            (activity as? AppCompatActivity)?.loadResult(url, apiName, startAction, startChapterUrl)
        }

        fun Activity?.navigate(@IdRes navigation: Int, arguments: Bundle? = null, options: NavOptions? = null, extras: androidx.navigation.Navigator.Extras? = null) {
            try {
                if (this is FragmentActivity) {
                    val navHostFragment =
                        supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment?


                    navHostFragment?.navController?.navigate(navigation, arguments, options, extras)
                }
            } catch (t: Throwable) {
                logError(t)
            }
        }

        fun FragmentActivity.loadResult(url: String, apiName: String, startAction: Int = 0, startChapterUrl: String? = null, extras: androidx.navigation.Navigator.Extras? = null) {
            runOnUiThread {
                this.navigate(
                    R.id.global_to_navigation_results,
                    ResultFragment.newInstance(url, apiName, startAction, startChapterUrl),
                    null,
                    extras
                )
            }
        }

        fun Activity?.loadSearchResult(card: SearchResponse, startAction: Int = 0) {
            (this as AppCompatActivity?)?.loadResult(card.url, card.apiName, startAction)
        }

        fun AppCompatActivity.loadResultFromUrl(url: String?): Boolean {
            if (url == null) return false
            for (api in apis) {
                if (url.contains(api.mainUrl)) {
                    loadResult(url, api.name)
                    return false
                }
            }

            return false
        }
    }

    internal fun NavDestination.matchDestination(@IdRes destId: Int): Boolean =
        hierarchy.any { it.id == destId }

    internal val viewModel: ResultViewModel by viewModels()

    internal val backgroundListener = SharedPreferences.OnSharedPreferenceChangeListener { _: SharedPreferences, key: String? ->
        if (key == getString(R.string.background_image_key) ||
            key == getString(R.string.background_effect_mode_key) ||
            key == getString(R.string.background_blur_key) ||
            key == getString(R.string.background_dim_key) ||
            key == getString(R.string.background_grain_key) ||
            key == getString(R.string.background_vignette_key)
        ) {
            updateGlobalBackground()
        }
        if (key == getString(R.string.living_glass_key) ||
            key == getString(R.string.aura_intensity_key) ||
            key == getString(R.string.aura_palette_key) ||
            key == getString(R.string.aura_speed_key)
        ) {
            updateGlobalAura()
        }
        if (key == "NEW_UPDATES_COUNT") {
            updateUpdatesBadge()
        }
        if (key == getString(R.string.library_nav_style_key)) {
            val currentPos = binding?.mainViewpager?.currentItem ?: 0
            updateSwipeLock(currentPos)
        }
    }

    @Volatile
    internal var pendingCoverCard: DownloadFragment.DownloadDataLoaded? = null

    internal val coverPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            safe {
                if (uri == null) return@safe
                val card = pendingCoverCard ?: return@safe
                pendingCoverCard = null
                val ctx = this
                ioSafe {
                    try {
                        val input = ctx.contentResolver.openInputStream(uri) ?: return@ioSafe
                        val bitmap = input.use { android.graphics.BitmapFactory.decodeStream(it) }
                        if (bitmap == null) {
                            withContext(kotlinx.coroutines.Dispatchers.Main) { showToast("Couldn't read image") }
                            return@ioSafe
                        }
                        val ok = BookDownloader2Helper.saveCoverBitmap(ctx, card.apiName, card.author, card.name, bitmap)
                        if (ok) {
                            // Touch the row so Room flow observers refresh the grid.
                            val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(ctx).novelDao()
                            dao.updatePosterUrl(card.id, "local-cover://${card.id}?v=${System.currentTimeMillis()}")
                            dao.updateName(card.id, card.name)
                            withContext(kotlinx.coroutines.Dispatchers.Main) {
                                showToast("Cover updated")
                            }
                        } else {
                            withContext(kotlinx.coroutines.Dispatchers.Main) { showToast("Couldn't save cover") }
                        }
                    } catch (t: Throwable) {
                        logError(t)
                        withContext(kotlinx.coroutines.Dispatchers.Main) { showToast(t.message) }
                    }
                }
            }
        }

    internal val epubPathPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            safe {
                // It lies, it can be null if file manager quits.
                if (uri == null) return@safe
                val ctx = this

                // RW perms for the path
                ctx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )

                val file = SafeFile.fromUri(ctx, uri)
                val fileName = file?.name()

                val mimeType = ctx.contentResolver.getType(uri)
                println("Loaded ebook file. Selected URI path: $uri - Name: $fileName")

                ioSafe {
                    try {
                        val inputData = androidx.work.Data.Builder()
                            .putString("uri", uri.toString())
                            .putString("fileName", fileName ?: "Unknown")
                            .putString("mimeType", mimeType ?: "")
                            .build()
                            
                        val request = androidx.work.OneTimeWorkRequestBuilder<com.lagradost.quicknovel.sync.MetadataExtractionWorker>()
                            .setInputData(inputData)
                            .build()
                            
                        androidx.work.WorkManager.getInstance(ctx).enqueue(request)
                            
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            showToast(getString(R.string.download_started))
                        }
                    } catch (t : Throwable) {
                        logError(t)
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            showToast(t.message)
                        }
                    }
                }
            }
        }

    var bottomPreviewBinding: BottomPreviewBinding? = null
    var bottomPreviewPopup: BottomSheetDialog? = null
    override fun onResume() {
        super.onResume()
        activity = this
        mainActivity = this
        updateGlobalBackground()
        updateGlobalAura()
        val currentPos = binding?.mainViewpager?.currentItem ?: 0
        updateSwipeLock(currentPos)
    }

    internal fun updateUpdatesBadge() {
        // updates badge logic disabled as tab is removed
    }

    override fun onNewIntent(intent: Intent) {
        handleIntent(intent)
        super.onNewIntent(intent)
    }


    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateLocale()
        
    }

    var binding: ActivityMainBinding? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        val settingsManager = initWindowAndDefaults()
        com.lagradost.quicknovel.shadowsync.ShadowSyncWorker.schedule(this)
        com.lagradost.quicknovel.shadowsync.FolderWatchWorker.schedule(this)
        com.lagradost.quicknovel.shadowsync.FolderWatchWorker.enqueueOnce(this)
        runCatching {
            val watchPrefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
            if (watchPrefs.getBoolean(com.lagradost.quicknovel.shadowsync.FolderWatchWorker.PREF_LOST, false)) {
                watchPrefs.edit()
                    .putBoolean(com.lagradost.quicknovel.shadowsync.FolderWatchWorker.PREF_LOST, false)
                    .apply()
                showToast("Watch folder is no longer available — pick it again in Settings")
            }
        }

        CommonActivity.loadThemes(this)
        CommonActivity.init(this)

        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setupThemeTransitionOverlay()
    updateGlobalBackground()
    updateGlobalAura()
    settingsManager.registerOnSharedPreferenceChangeListener(backgroundListener)
    updateUpdatesBadge()

    setUpBackup()

        val navController = setupMainNavigation()

        setupMainPagerCallback()

        val tabs = listOf(
            R.id.navigation_download,
        )


        setupHomeSyncFab(tabs = tabs, navController = navController)

        setupMainPager(tabs)

        setupPreviewObservers(settingsManager)
    }

    fun test() {
    }

}
