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


/** Import gate for shared files (spec #47): EPUB/PDF/MOBI/AZW3 by mime or name. */
internal fun isImportableBook(mime: String, name: String): Boolean {
    val m = mime.lowercase()
    val lower = name.lowercase()
    return m.contains("epub") || m.contains("pdf") || m.contains("mobi") ||
        lower.endsWith(".epub") || lower.endsWith(".pdf") ||
        lower.endsWith(".mobi") || lower.endsWith(".azw3")
}

internal fun MainActivity.importSharedFile(uri: android.net.Uri): Boolean {
    val ctx = this
    val resolver = ctx.contentResolver
    val mime = resolver.getType(uri) ?: ""
    var displayName: String? = null
    runCatching {
        resolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) displayName = c.getString(idx)
        }
    }
    val name = displayName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "shared-book.epub"
    val lower = name.lowercase()
    if (!isImportableBook(mime, name)) return false
    ioSafe {
        try {
            val dir = java.io.File(ctx.cacheDir, "shared-imports").apply { mkdirs() }
            val safeName = name.replace(Regex("[^A-Za-z0-9._ -]"), "_")
            val dest = java.io.File(dir, safeName)
            val input = resolver.openInputStream(uri) ?: return@ioSafe
            input.use { ins -> dest.outputStream().use { ins.copyTo(it) } }
            val inputData = androidx.work.Data.Builder()
                .putString("uri", FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", dest).toString())
                .putString("fileName", name)
                .putString("mimeType", mime.ifBlank { "application/epub+zip" })
                .build()
            val request = androidx.work.OneTimeWorkRequestBuilder<com.lagradost.quicknovel.sync.MetadataExtractionWorker>()
                .setInputData(inputData)
                .build()
            androidx.work.WorkManager.getInstance(ctx).enqueue(request)
            if (lower.endsWith(".epub")) {
                com.lagradost.quicknovel.shadowsync.ShadowSync.recordContinue(ctx, name.removeSuffix(".epub"), null, null, dest.absolutePath)
                com.lagradost.quicknovel.shadowsync.ShadowSync.uploadBook(ctx, dest, name)
            }
            withContext(kotlinx.coroutines.Dispatchers.Main) { showToast("Imported $name") }
        } catch (t: Throwable) {
            logError(t)
            withContext(kotlinx.coroutines.Dispatchers.Main) { showToast(t.message) }
        }
    }
    return true
}


internal fun MainActivity.loadResultFromUrlCompat(url: String?): Boolean =
    with(MainActivity.Companion) { loadResultFromUrl(url) }

internal fun MainActivity.handleIntent(intent: Intent?) {
    if (intent == null) return
    if (intent.getBooleanExtra("shadow_open_sync_settings", false)) {
        intent.removeExtra("shadow_open_sync_settings")
        window.decorView.post {
            runCatching {
                val nav = (supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment)?.navController
                    ?: return@post
                nav.navigate(R.id.navigation_settings)
                nav.navigate(
                    R.id.action_navigation_settings_to_subSettings,
                    Bundle().apply {
                        putInt(
                            com.lagradost.quicknovel.ui.settings.SubSettingsFragment.XML_RES_ID,
                            R.xml.settings_sync
                        )
                        putInt(
                            com.lagradost.quicknovel.ui.settings.SubSettingsFragment.ICON_RES_ID,
                            R.drawable.ic_shadow_mark_24
                        )
                        putInt(
                            com.lagradost.quicknovel.ui.settings.SubSettingsFragment.TITLE_RES_ID,
                            R.string.sync_settings_title
                        )
                    }
                )
            }
        }
        return
    }
    val data: String? = intent.data?.toString()
    if (data != null && data.startsWith("shadownovels://connect")) {
        val pcUrl = intent.data?.getQueryParameter("url")?.trim()?.trimEnd('/').orEmpty()
        val pcToken = intent.data?.getQueryParameter("token")?.trim().orEmpty()
        if (pcUrl.isNotBlank()) {
            val prefs = android.preference.PreferenceManager.getDefaultSharedPreferences(this)
            val edit = prefs.edit()
                .putString(com.lagradost.quicknovel.shadowsync.ShadowSync.PREF_PC_URL, pcUrl)
                .putBoolean(com.lagradost.quicknovel.shadowsync.ShadowSync.PREF_ENABLED, true)
            if (pcToken.isNotBlank()) {
                edit.putString(com.lagradost.quicknovel.shadowsync.ShadowSync.PREF_PC_TOKEN, pcToken)
            }
            edit.apply()
            showToast("PC sync URL saved. Testing connection…")
            ioSafe {
                val result = com.lagradost.quicknovel.shadowsync.ShadowSync.testConnection(this@handleIntent)
                if (result.ok) {
                    com.lagradost.quicknovel.shadowsync.ShadowSync.uploadMissingBooks(this@handleIntent)
                    com.lagradost.quicknovel.shadowsync.ShadowSync.downloadMissingBooks(this@handleIntent)
                }
                main { showToast(result.message) }
            }
        } else {
            showToast("Invalid ShadowNovels connect link")
        }
        return
    }
    if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
        @Suppress("DEPRECATION")
        val streamUris: List<android.net.Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM)
        } ?: emptyList()
        if (streamUris.isNotEmpty()) {
            var imported = 0
            var rejected = 0
            for (u in streamUris) {
                if (importSharedFile(u)) imported++ else rejected++
            }
            showToast(
                when {
                    imported > 0 && rejected == 0 -> "Imported $imported book(s)"
                    imported > 0 -> "Imported $imported book(s), skipped $rejected unsupported"
                    else -> "Only EPUB/PDF book files can be imported"
                }
            )
            return
        }
    }
    if (intent.action == Intent.ACTION_SEND) {
        val extraText = try {
            intent.getStringExtra(Intent.EXTRA_TEXT)
        } catch (e: Exception) {
            null
        }
        val cd = intent.clipData
        val item = if (cd != null && cd.itemCount > 0) cd.getItemAt(0) else null
        val url = item?.text?.toString()

        @Suppress("DEPRECATION")
        val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
        } ?: item?.uri
        if (streamUri != null && importSharedFile(streamUri)) {
            return
        }
        if (streamUri != null && (streamUri.scheme == "content" || streamUri.scheme == "file")) {
            showToast("Only EPUB/PDF book files can be imported")
            return
        }

        if (item?.uri != null && loadResultFromUrlCompat(item.uri?.toString())) {
            return
        }
        if (url != null && loadResultFromUrlCompat(url)) {
            return
        }
        if (extraText != null && loadResultFromUrlCompat(extraText)) {
            return
        }
    }
    loadResultFromUrlCompat(data)
}


