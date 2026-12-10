package com.lagradost.quicknovel.ui.settings

import com.lagradost.quicknovel.MainActivity

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.lagradost.quicknovel.APIRepository.Companion.providersActive
import com.lagradost.quicknovel.CommonActivity
import com.lagradost.quicknovel.CommonActivity.showToast
import com.lagradost.quicknovel.ErrorLoadingException
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.databinding.LogcatBinding
import com.lagradost.quicknovel.mvvm.logError
import com.lagradost.quicknovel.mvvm.safe
import com.lagradost.quicknovel.ui.clear
import com.lagradost.quicknovel.ui.download.AnyAdapter
import com.lagradost.quicknovel.ui.txt
import com.lagradost.quicknovel.util.Apis.Companion.apis
import com.lagradost.quicknovel.util.Apis.Companion.getApiProviderLangSettings
import com.lagradost.quicknovel.util.Apis.Companion.getApiSettings
import com.lagradost.quicknovel.util.BackupUtils.backup
import com.lagradost.quicknovel.util.BackupUtils.restorePrompt
import com.lagradost.quicknovel.util.BackupUtils.setupStream
import com.lagradost.quicknovel.util.Coroutines.ioSafe
import com.lagradost.quicknovel.util.InAppUpdater.Companion.runAutoUpdate
import com.lagradost.quicknovel.util.SingleSelectionHelper.showBottomDialog
import com.lagradost.quicknovel.util.SingleSelectionHelper.showDialog
import com.lagradost.quicknovel.util.SingleSelectionHelper.showMultiDialog
import com.lagradost.quicknovel.util.PluginManager
import com.lagradost.quicknovel.util.SubtitleHelper
import com.lagradost.quicknovel.util.SubtitleFlags
import com.lagradost.quicknovel.util.UIHelper.clipboardHelper
import com.lagradost.quicknovel.util.UIHelper.dismissSafe
import com.lagradost.quicknovel.util.UIHelper.fixPaddingStatusbar
import com.lagradost.quicknovel.util.toPx
import com.lagradost.quicknovel.util.backgroundEffectDisplayLabel
import com.lagradost.quicknovel.util.backgroundEffectLabels
import com.lagradost.safefile.MediaFileContentType
import com.lagradost.safefile.SafeFile
import dalvik.system.DexClassLoader
import dalvik.system.DexFile
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.lang.System.currentTimeMillis
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.lagradost.quicknovel.util.TranslationEngineType
import androidx.preference.ListPreference
import androidx.preference.EditTextPreference
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.lagradost.quicknovel.API_VERSION
import com.lagradost.quicknovel.MainAPI
import com.lagradost.quicknovel.util.PluginItem

/**
 * Universal SafeFile Extensions for ShadowNovels storage management.
 */

internal fun BaseSettingsFragment.handleProviderApkImport(uri: android.net.Uri) {
        if (uri == null) return
        val ctx = context ?: return
        ioSafe {
            try {
                // ── 1. Verify signature ─────────────────────────────────────────
                if (!PluginManager.verifyApkSignature(ctx, uri)) {
                    activity?.runOnUiThread { showToast(getString(R.string.import_provider_apk_bad_sig)) }
                    return@ioSafe
                }

                // ── 2. Resolve display name → stable bundle id ────────────────
                val displayName = ctx.contentResolver
                    .query(uri, null, null, null, null)?.use { cursor ->
                        val col = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        cursor.moveToFirst()
                        cursor.getString(col)
                    } ?: "provider.apk"

                val bundleId = displayName
                    .removeSuffix(".apk").removeSuffix(".dex")
                    .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")

                val timestamp = System.currentTimeMillis()
                val destFileName = "${bundleId}_$timestamp"
                val pluginsDir = PluginManager.getPluginsDir(ctx)
                val destApk   = File(pluginsDir, "$destFileName.apk")
                val destJson  = File(pluginsDir, "$destFileName.json")

                // ── 3. Legacy cleanup — remove stale bundles for these providers ──
                val mapper = jacksonObjectMapper()
                pluginsDir.listFiles { _, name -> name.endsWith(".json") }?.forEach { jsonFile ->
                    try {
                        val existingMeta = mapper.readValue(jsonFile.readText(), PluginItem::class.java)
                        val isStale = existingMeta.pluginId == bundleId || existingMeta.mainClasses?.any { oldClass ->
                            val newName = oldClass.split(".").last()
                            existingMeta.pluginId.replace("_", " ").equals(newName, ignoreCase = true)
                        } ?: false
                        if (isStale) {
                            val baseName = jsonFile.nameWithoutExtension
                            val staleApk = File(pluginsDir, "$baseName.apk")
                            val staleDex = File(pluginsDir, "$baseName.dex")
                            PluginManager.removeCachesForPath(staleApk.absolutePath)
                            staleApk.delete()
                            staleDex.delete()
                            jsonFile.delete()
                            android.util.Log.i("PluginImport", "Removed stale bundle: $baseName → replaced by $destFileName")
                        }
                    } catch (_: Exception) { /* corrupt json */ }
                }

                // ── 4. Copy APK bytes to plugins dir ─────────────────────────
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    destApk.outputStream().use { out -> input.copyTo(out) }
                }
                destApk.setReadOnly() // DexClassLoader requires read-only on API 26+

                // Clear old classloader caches so the new file loads fresh
                PluginManager.removeCachesForPath(destApk.absolutePath)

                // ── 5. Scan DEX for all concrete MainAPI subclasses ───────────
                val foundClasses = mutableListOf<String>()
                try {
                    @Suppress("DEPRECATION")
                    val dex = DexFile(destApk.absolutePath)
                    val loader = DexClassLoader(
                        destApk.absolutePath,
                        ctx.codeCacheDir.absolutePath,
                        null,
                        ctx.classLoader
                    )
                    val entries = dex.entries()
                    while (entries.hasMoreElements()) {
                        val className = entries.nextElement()
                        // Fast-skip framework packages to keep scan time low
                        if (className.startsWith("android.") ||
                            className.startsWith("kotlin.") ||
                            className.startsWith("kotlinx.") ||
                            className.startsWith("java.")) continue
                        try {
                            val clazz = loader.loadClass(className)
                            if (MainAPI::class.java.isAssignableFrom(clazz) &&
                                !java.lang.reflect.Modifier.isAbstract(clazz.modifiers) &&
                                !clazz.isInterface) {
                                foundClasses.add(className)
                                android.util.Log.d("ProviderApkImport", "Found provider: $className")
                            }
                        } catch (_: Throwable) { /* skip unloadable / abstract classes */ }
                    }
                    dex.close()
                } catch (e: Exception) {
                    logError(e)
                }

                // ── 6. Abort if nothing was found ─────────────────────────────
                if (foundClasses.isEmpty()) {
                    destApk.delete()
                    activity?.runOnUiThread { showToast(getString(R.string.import_provider_apk_none_found)) }
                    return@ioSafe
                }

                // ── 7. Write companion JSON  (isManualImport = true) ──────────
                //      Sync worker checks this flag and will SKIP auto-update for
                //      manually imported APKs, so the two paths never conflict.
                val meta = PluginItem(
                    pluginId      = bundleId,
                    name          = bundleId,
                    version       = 1,
                    minApiVersion = API_VERSION,
                    mainClasses   = foundClasses,
                    url           = "local://$bundleId",  // placeholder; sync skips isManualImport
                    isManualImport = true
                )
                destJson.writeText(jacksonObjectMapper().writeValueAsString(meta))

                // ── 8. Hot-reload so providers appear immediately ──────────────
                PluginManager.loadAllPlugins(ctx)
                activity?.runOnUiThread {
                    showToast(getString(R.string.import_provider_apk_success_format, foundClasses.size))
                }
            } catch (e: Exception) {
                logError(e)
                activity?.runOnUiThread { showToast("Import failed: ${e.message}") }
            }
}
}
