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


internal fun MainActivity.handleProviderApkImport(uri: android.net.Uri) {
        ioSafe {
            val pluginsDir = PluginManager.getPluginsDir(this@handleProviderApkImport)
            val tempApk = File(pluginsDir, "_import_staging.apk")
            try {
                // ── 1. Verify signature ─────────────────────────────────────────
                if (!PluginManager.verifyApkSignature(this@handleProviderApkImport, uri)) {
                    runOnUiThread { showToast(getString(R.string.import_provider_apk_bad_sig)) }
                    return@ioSafe
                }

                // ── 2. Stage APK to a temp file ──────────────────────────────────
                // We inspect the APK before committing it to its final location so
                // we can derive the correct on-disk name from the provider's own identity.
                tempApk.delete() // clean up any leftover from a previous crashed import
                contentResolver.openInputStream(uri)?.use { input ->
                    tempApk.outputStream().use { out -> input.copyTo(out) }
                }
                if (tempApk.canWrite()) tempApk.setReadOnly()

                // ── 3. Scan DEX and instantiate each MainAPI class ────────────
                // Instantiating lets us read `instance.name` — the real provider name.
                // This is the source-of-truth we use to build a STABLE bundleId
                // (e.g. "Ranobes") that never changes across APK renames.
                data class FoundProvider(val className: String, val providerName: String)
                val foundProviders = mutableListOf<FoundProvider>()
                try {
                    @Suppress("DEPRECATION")
                    val dex = DexFile(tempApk.absolutePath)
                    val loader = DexClassLoader(
                        tempApk.absolutePath,
                        codeCacheDir.absolutePath,
                        null,
                        classLoader
                    )
                    val entries = dex.entries()
                    while (entries.hasMoreElements()) {
                        val className = entries.nextElement()
                        if (className.startsWith("android.") ||
                            className.startsWith("kotlin.") ||
                            className.startsWith("kotlinx.") ||
                            className.startsWith("java.")) continue
                        try {
                            val clazz = loader.loadClass(className)
                            if (MainAPI::class.java.isAssignableFrom(clazz) &&
                                !java.lang.reflect.Modifier.isAbstract(clazz.modifiers) &&
                                !clazz.isInterface) {
                                val instance = clazz.getDeclaredConstructor().newInstance() as MainAPI
                                foundProviders.add(FoundProvider(className, instance.name))
                            }
                        } catch (_: Throwable) {}
                    }
                    dex.close()
                } catch (e: Exception) {
                    logError(e)
                }

                // ── 4. Abort if no providers were found ───────────────────────
                if (foundProviders.isEmpty()) {
                    runOnUiThread { showToast(getString(R.string.import_provider_apk_none_found)) }
                    return@ioSafe
                }

                // ── 5. Derive a stable bundleId from the actual provider name(s) ──
                // "Ranobes_Fix_v2.apk" and "Ranobes.apk" will both produce bundleId="Ranobes"
                // if both contain a class whose name property returns "Ranobes".
                val providerNames = foundProviders.map { it.providerName }
                val bundleId = providerNames
                    .joinToString("_")
                    .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                    .take(128)

                val timestamp = System.currentTimeMillis()
                val destFileName = "${bundleId}_$timestamp"
                val destApk  = File(pluginsDir, "$destFileName.apk")
                val destJson = File(pluginsDir, "$destFileName.json")
                val mapper   = jacksonObjectMapper()

                // ── 6. Legacy cleanup — remove stale bundles for these providers ──
                // On existing installs, providers may be stored under an old filename-based
                // id (e.g. "Ranobes_v1"). We scan every JSON file and remove any that
                // cover the same provider names as the APK we are importing.
                // This is the silent fix that saves users from having to clear app data.
                pluginsDir.listFiles { _, n -> n.endsWith(".json") }?.forEach { jsonFile ->
                    // Never delete the destination file we're about to write
                    if (jsonFile.absolutePath == destJson.absolutePath) return@forEach
                    try {
                        val existingMeta = mapper.readValue(jsonFile.readText(), PluginItem::class.java)
                        // Match: if the stored pluginId or name equals any new provider name
                        // (accounting for underscores used in old filename-based IDs)
                        val isStale = providerNames.any { newName ->
                            existingMeta.name.equals(newName, ignoreCase = true) ||
                            existingMeta.pluginId.equals(newName, ignoreCase = true) ||
                            existingMeta.pluginId.replace("_", " ").equals(newName, ignoreCase = true)
                        }
                        if (isStale) {
                            val baseName = jsonFile.nameWithoutExtension
                            val staleApk = File(pluginsDir, "$baseName.apk")
                            val staleDex = File(pluginsDir, "$baseName.dex")
                            PluginManager.removeCachesForPath(staleApk.absolutePath)
                            staleApk.delete()
                            staleDex.delete()
                            jsonFile.delete()
                            android.util.Log.i("PluginImport",
                                "Removed stale bundle: $baseName → replaced by $destFileName")
                        }
                    } catch (_: Exception) { /* corrupt json — leave it alone */ }
                }

                // ── 7. Notify if updating an already-installed same-id bundle ──
                // (Checked during the stale cleanup loop above, but we can just skip the explicit notification 
                // or it would be too complex to show the exact old version since we deleted it)

                // ── 8. Move staged APK to its final name-stable destination ───
                PluginManager.removeCachesForPath(destApk.absolutePath)
                if (destApk.exists()) destApk.delete()
                tempApk.renameTo(destApk)
                if (destApk.canWrite()) destApk.setReadOnly()

                // ── 9. Write companion JSON ───────────────────────────────────
                val meta = PluginItem(
                    pluginId      = bundleId,
                    name          = bundleId,
                    version       = 1,
                    minApiVersion = API_VERSION,
                    mainClasses   = foundProviders.map { it.className },
                    url           = "local://$bundleId",
                    isManualImport = true
                )
                destJson.writeText(mapper.writeValueAsString(meta))

                // ── 10. Hot-reload so providers appear immediately ─────────────
                PluginManager.loadAllPlugins(this@handleProviderApkImport)
                runOnUiThread {
                    showToast(getString(R.string.import_provider_apk_success_format, foundProviders.size))
                }
            } catch (e: Exception) {
                logError(e)
                runOnUiThread { showToast("Import failed: ${e.message}") }
            } finally {
                // Always clean up the staging file, even if we crashed mid-import
                if (tempApk.exists()) tempApk.delete()
            }
        }
}
