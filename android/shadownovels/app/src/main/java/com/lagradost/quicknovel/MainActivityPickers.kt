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


internal fun MainActivity.showProviderImportWarning() {
    val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
    val skipWarning = settingsManager.getBoolean("SKIP_PROVIDER_IMPORT_WARNING", false)
    
    if (skipWarning) {
        providerApkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
        return
    }

    com.lagradost.quicknovel.util.ComposeDialogHelper.showImportProviderDialog(
        context = this,
        onConfirm = { doNotShowAgain ->
            if (doNotShowAgain) {
                settingsManager.edit().putBoolean("SKIP_PROVIDER_IMPORT_WARNING", true).apply()
            }
            providerApkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
        },
        onCancel = {}
    )
}


internal fun MainActivity.hidePreviewPopupDialog() {
    viewModel.clear()
    bottomPreviewPopup?.dismiss()
}


internal fun MainActivity.loadPopup(
    resultCached: ResultCached,
) {
    viewModel.initState(resultCached)
}


internal fun MainActivity.loadPopup(card: DownloadFragment.DownloadDataLoaded) {
    viewModel.initState(card)
}


internal fun MainActivity.loadPopup(
    url: String,
    apiName: String,
) {
    viewModel.initState(apiName, url)
}


//imports area -------------------------------

internal fun MainActivity.openEpubPicker() {
    try {
        epubPathPicker.launch(
            arrayOf(
                "application/pdf",
                "application/epub+zip",
                "application/x-mobipocket-ebook",
                "application/vnd.amazon.mobi8-ebook"
            )
        )
    } catch (e: Exception) {
        logError(e)
    }
}


internal fun MainActivity.openCoverPicker(card: DownloadFragment.DownloadDataLoaded) {
    pendingCoverCard = card
    try {
        coverPickerLauncher.launch(arrayOf("image/*"))
    } catch (e: Exception) {
        pendingCoverCard = null
        logError(e)
    }
}


internal fun MainActivity.showPreviewPopupDialog(): BottomPreviewBinding {
    val ret = (bottomPreviewBinding ?: run {
        val diag = BottomSheetDialog(this, R.style.BottomSheetDrawerTheme)
        val bottom = BottomPreviewBinding.inflate(layoutInflater, null, false)
        diag.setContentView(bottom.root)
        
        // Vaul-style scaling animation using DrawerHelper
        val backgroundView = binding?.mainContentWrapper
        val behavior = diag.behavior
        behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                if (newState == BottomSheetBehavior.STATE_HIDDEN || 
                    newState == BottomSheetBehavior.STATE_COLLAPSED) {
                    backgroundView?.let { DrawerHelper.resetScaling(it) }
                    if (newState == BottomSheetBehavior.STATE_HIDDEN) diag.dismiss()
                }
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                backgroundView?.let { DrawerHelper.applyScalingAnimation(it, slideOffset) }
            }
        })

        diag.setOnDismissListener {
            backgroundView?.let { DrawerHelper.resetScaling(it) }
            
            bottomPreviewBinding = null
            bottomPreviewPopup = null
            viewModel.clear()
        }
        diag.setCanceledOnTouchOutside(true)
        diag.show()
        bottomPreviewPopup = diag
        bottom
    })
    bottomPreviewBinding = ret
    return ret
}


