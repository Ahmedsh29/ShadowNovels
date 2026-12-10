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


internal fun MainActivity.onNavDestinationSelected(item: MenuItem, navController: NavController): Boolean {
    val builder = NavOptions.Builder().setLaunchSingleTop(true).setRestoreState(true)
        .setEnterAnim(R.anim.enter_anim)
        .setExitAnim(R.anim.exit_anim)
        .setPopEnterAnim(R.anim.pop_enter)
        .setPopExitAnim(R.anim.pop_exit)
    if (item.order and Menu.CATEGORY_SECONDARY == 0) {
        builder.setPopUpTo(
            navController.graph.findStartDestination().id,
            inclusive = false,
            saveState = true
        )
    }
    val options = builder.build()
    return try {
        navController.navigate(item.itemId, null, options)
        navController.currentDestination?.matchDestination(item.itemId) == true
    } catch (e: IllegalArgumentException) {
        false
    }
}


internal fun MainActivity.updateNavBar(destinationId: Int) {
    val isTab = tabIds.contains(destinationId) || destinationId == R.id.navigation_dummy
    val selectedIndex = if (destinationId == R.id.navigation_dummy) lastActiveTab else tabIds.indexOf(destinationId)

    binding?.apply {
        val navHost = findViewById<android.view.View>(R.id.nav_host_fragment)
        val isMainBar = isTab || destinationId == R.id.navigation_mainpage || destinationId == R.id.navigation_settings
        

        val slideDistance = 400f 
        if (isTab) {
            // If mainViewpager is already visible and at full alpha, just ensure it's not stuck shrunken
            if (mainViewpager.visibility == android.view.View.VISIBLE && mainViewpager.alpha >= 1f) {
                mainViewpager.scaleX = 1f
                mainViewpager.scaleY = 1f
                mainViewpager.translationX = 0f
            } else {
                mainViewpager.animate().cancel()
                mainViewpager.alpha = 0f
                mainViewpager.scaleX = 0.95f
                mainViewpager.scaleY = 0.95f
                mainViewpager.translationX = -slideDistance 
                mainViewpager.visibility = android.view.View.VISIBLE
                
                // GPU Optimization: Enable hardware layer
                mainViewpager.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                mainViewpager.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationX(0f)
                    .setDuration(400)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .withEndAction {
                        // GPU Optimization: Disable hardware layer
                        mainViewpager.setLayerType(android.view.View.LAYER_TYPE_NONE, null)
                        mainViewpager.scaleX = 1f
                        mainViewpager.scaleY = 1f
                        mainViewpager.translationX = 0f
                    }
                    .start()
            }

            if (selectedIndex != -1 && mainViewpager.currentItem != selectedIndex) {
                mainViewpager.setCurrentItem(selectedIndex, false)
            }

            if (navHost?.visibility == android.view.View.VISIBLE) {
                navHost.animate().setListener(null)
                navHost.animate().cancel()
                
                // GPU Optimization: Enable hardware layer
                navHost.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                navHost.animate()
                    .alpha(0f)
                    .scaleX(0.95f)
                    .scaleY(0.95f)
                    .translationX(slideDistance) 
                    .setDuration(300)
                    .setInterpolator(android.view.animation.AccelerateInterpolator())
                    .withEndAction { 
                        // GPU Optimization: Disable hardware layer
                        navHost.setLayerType(android.view.View.LAYER_TYPE_NONE, null)
                        navHost.visibility = android.view.View.INVISIBLE 
                        navHost.translationX = 0f 
                        navHost.scaleX = 1f
                        navHost.scaleY = 1f
                    }.start()
            }
        } else {
            if (navHost?.visibility != android.view.View.VISIBLE || navHost?.alpha ?: 0f < 1f) {
                navHost?.animate()?.setListener(null)
                navHost?.animate()?.cancel()
                navHost?.alpha = 0f
                navHost?.scaleX = 0.95f
                navHost?.scaleY = 0.95f
                navHost?.translationX = slideDistance 
                navHost?.visibility = android.view.View.VISIBLE
                
                // GPU Optimization: Enable hardware layer
                navHost?.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                navHost?.animate()
                    ?.alpha(1f)
                    ?.scaleX(1f)
                    ?.scaleY(1f)
                    ?.translationX(0f)
                    ?.setDuration(400)
                    ?.setInterpolator(android.view.animation.DecelerateInterpolator())
                    ?.withEndAction {
                         // GPU Optimization: Disable hardware layer
                         navHost?.setLayerType(android.view.View.LAYER_TYPE_NONE, null)
                         navHost?.scaleX = 1f
                         navHost?.scaleY = 1f
                         navHost?.translationX = 0f
                    }
                    ?.start()
            }
            if (mainViewpager.visibility == android.view.View.VISIBLE) {
                mainViewpager.animate().setListener(null)
                mainViewpager.animate().cancel()
                
                // GPU Optimization: Enable hardware layer
                mainViewpager.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                mainViewpager.animate()
                    .alpha(0f)
                    .scaleX(0.95f)
                    .scaleY(0.95f)
                    .translationX(-slideDistance) 
                    .setDuration(300)
                    .setInterpolator(android.view.animation.AccelerateInterpolator())
                    .withEndAction { 
                        // GPU Optimization: Disable hardware layer
                        mainViewpager.setLayerType(android.view.View.LAYER_TYPE_NONE, null)
                        mainViewpager.visibility = android.view.View.INVISIBLE 
                        mainViewpager.translationX = 0f 
                        mainViewpager.scaleX = 1f
                        mainViewpager.scaleY = 1f
                    }.start()
            }
        }
    }
}


