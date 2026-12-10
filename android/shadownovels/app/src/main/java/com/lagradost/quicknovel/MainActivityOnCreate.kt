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

internal fun MainActivity.initWindowAndDefaults(): android.content.SharedPreferences {
    if (CommonActivity.pendingThemeChangeScreenshot != null) {
        window?.setWindowAnimations(0)
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    MainActivity.mainActivity = this

    window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)

    val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)

    // Upgrade & Clean Install Safety: Initialize clean defaults ONLY on a fresh install
    if (settingsManager.all.isEmpty() && !settingsManager.contains("app_initialized_defaults")) {
        settingsManager.edit()
            .putString(getString(R.string.theme_key), "Amoled")
            .putString(getString(R.string.primary_color_key), "Monet")
            .putString(getString(R.string.app_font_key), "default")
            .putString("detail_screen_style", "0")
            .putString("library_nav_style", "1") // Swipe view
            .putString(getString(R.string.locale_key), "en")
            .putBoolean("app_initialized_defaults", true)
            .apply()
    } else if (!settingsManager.contains("app_initialized_defaults")) {
        // Upgrading user: Fully preserve all existing settings, simply mark as initialized
        settingsManager.edit().putBoolean("app_initialized_defaults", true).apply()
    }
    return settingsManager
}

internal fun MainActivity.setupMainPagerCallback() {
    binding?.mainViewpager?.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
        private var lastSelectedPos = -1
            
        override fun onPageSelected(position: Int) {
            if (lastSelectedPos == position) return
            lastSelectedPos = position
                
            updateSwipeLock(position)
                
            // Track last active tab only if ViewPager is visible
            if (binding?.mainViewpager?.isVisible == true) {
                lastActiveTab = position
            }
                
            val isDashboardVisible = binding?.mainViewpager?.isVisible == true
            binding?.homeSyncFab?.visibility = android.view.View.GONE
        }

        override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {}
    })
}

internal fun MainActivity.setupMainNavListener(navController: androidx.navigation.NavController) {
    navController.addOnDestinationChangedListener { _: NavController, navDestination: NavDestination, _: Bundle? ->
        // If return navigation lands on Dummy (startDestination) while viewpager is hidden, 
        // it means we are popping back from Results/Settings to the main UI.
        // We force it back to the lastActiveTab instead of defaulting to Tab 0.
        val targetNavId = if (navDestination.id == R.id.navigation_dummy && binding?.mainViewpager?.isVisible == false) {
            tabIds.getOrNull(lastActiveTab) ?: R.id.navigation_download
        } else {
            navDestination.id
        }
            
        updateNavBar(targetNavId)

        val hideBackgroundOn = listOf<Int>()
        val shouldHide = hideBackgroundOn.contains(navDestination.id)
            
        binding?.apply {
            val settingsManager = PreferenceManager.getDefaultSharedPreferences(this@setupMainNavListener)
            val imageUri = settingsManager.getString(getString(R.string.background_image_key), null)
            val hasBackground = !imageUri.isNullOrBlank()

            appBackgroundImage.isVisible = hasBackground && !shouldHide
            appBackgroundDim.isVisible = hasBackground && !shouldHide
            appBackgroundLightScrim.isVisible = hasBackground && !shouldHide
            appBackgroundGrain.isVisible = hasBackground && !shouldHide
            appBackgroundVignette.isVisible = hasBackground && !shouldHide
        }
    }
}

internal fun MainActivity.setupThemeTransitionOverlay() {
    if (CommonActivity.pendingThemeChangeScreenshot != null) {
        binding!!.root.alpha = 0f
    }
    setContentView(binding!!.root)

    ioSafe {
        com.lagradost.quicknovel.util.BookmarkMigrationManager.migrateIfNeeded(this@setupThemeTransitionOverlay)
    }

    if (CommonActivity.pendingThemeChangeScreenshot != null) {
        val screenshot = CommonActivity.pendingThemeChangeScreenshot
        val decorView = window.decorView as android.view.ViewGroup
        val overlay = android.widget.ImageView(this)
        overlay.setImageBitmap(screenshot)
        overlay.scaleType = android.widget.ImageView.ScaleType.FIT_XY
        val params = android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        decorView.addView(overlay, params)

        overlay.doOnPreDraw {
            if (CommonActivity.isFontChangeTransition) {
                // ─── Font Change: Dissolve Crossfade ───
                overlay.postDelayed({
                    binding?.root?.animate()
                        ?.alpha(1f)
                        ?.setDuration(300)
                        ?.setInterpolator(android.view.animation.DecelerateInterpolator())
                        ?.start()

                    overlay.animate()
                        .alpha(0f)
                        .setDuration(300)
                        .setInterpolator(android.view.animation.DecelerateInterpolator())
                        .withEndAction {
                            overlay.visibility = android.view.View.GONE
                            decorView.removeView(overlay)
                            overlay.setImageDrawable(null)
                            CommonActivity.pendingThemeChangeScreenshot = null
                            CommonActivity.themeCenterX = null
                            CommonActivity.themeCenterY = null
                            CommonActivity.isFontChangeTransition = false
                        }
                        .start()
                }, 100)
            } else {
                // ─── Theme / Accent Change: Premium Circular Ripple Reveal ───
                binding?.root?.alpha = 1f // Show the new theme instantly underneath the screenshot
                overlay.postDelayed({
                    if (isFinishing || isDestroyed) return@postDelayed
                    val width = overlay.width.toFloat()
                    val height = overlay.height.toFloat()
                    val cx = CommonActivity.themeCenterX ?: width
                    val cy = CommonActivity.themeCenterY ?: 0f
                    val finalRadius = kotlin.math.hypot(width.toDouble(), height.toDouble()).toFloat()

                    try {
                        overlay.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                        val anim = android.view.ViewAnimationUtils.createCircularReveal(overlay, cx.toInt(), cy.toInt(), finalRadius, 0f)
                        anim.duration = 600
                        anim.interpolator = androidx.interpolator.view.animation.FastOutSlowInInterpolator()
                        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
                            override fun onAnimationStart(animation: android.animation.Animator) {
                                @Suppress("DEPRECATION")
                                window?.setWindowAnimations(android.R.style.Animation_Activity)
                            }

                            override fun onAnimationEnd(animation: android.animation.Animator) {
                                overlay.visibility = android.view.View.GONE
                                overlay.setLayerType(android.view.View.LAYER_TYPE_NONE, null)
                                decorView.removeView(overlay)
                                overlay.setImageDrawable(null)
                                CommonActivity.pendingThemeChangeScreenshot = null
                                CommonActivity.themeCenterX = null
                                CommonActivity.themeCenterY = null
                            }
                        })
                        anim.start()
                    } catch (e: Exception) {
                        overlay.animate().alpha(0f).setDuration(250).withEndAction {
                            overlay.visibility = android.view.View.GONE
                            decorView.removeView(overlay)
                            CommonActivity.pendingThemeChangeScreenshot = null
                        }.start()
                    }
                }, 50)
            }
        }
    }


}

internal fun MainActivity.setupMainNavigation(): androidx.navigation.NavController {
    val navHostFragment =
        supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
    val navController = navHostFragment.navController

    setupMainNavListener(navController)

    handleIntent(intent)

    if (!checkWrite()) {
        requestRW()
    }
    requestNotifications()

    printProviders()
    return navController
}
