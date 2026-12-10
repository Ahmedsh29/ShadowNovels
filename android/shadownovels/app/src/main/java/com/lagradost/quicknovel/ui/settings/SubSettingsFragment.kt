package com.lagradost.quicknovel.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.lagradost.quicknovel.API_VERSION
import com.lagradost.quicknovel.CommonActivity
import com.lagradost.quicknovel.CommonActivity.showToast
import com.lagradost.quicknovel.MainAPI
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.util.BackupUtils.backup
import com.lagradost.quicknovel.util.BackupUtils.restorePrompt
import com.lagradost.quicknovel.util.Coroutines.ioSafe
import com.lagradost.quicknovel.util.InAppUpdater.Companion.runAutoUpdate
import com.lagradost.quicknovel.util.PluginItem
import com.lagradost.quicknovel.util.PluginManager
import com.lagradost.quicknovel.util.SubtitleHelper
import com.lagradost.quicknovel.util.SubtitleFlags
import com.lagradost.quicknovel.util.UIHelper.clipboardHelper
import com.lagradost.quicknovel.util.UIHelper.dismissSafe
import com.lagradost.quicknovel.util.backgroundEffectLabels
import com.lagradost.quicknovel.util.SingleSelectionHelper.showBottomDialog
import com.lagradost.quicknovel.util.SingleSelectionHelper.showDialog
import com.lagradost.quicknovel.ui.txt
import com.lagradost.safefile.SafeFile
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

class SubSettingsFragment : Fragment() {

    companion object {
        const val XML_RES_ID = "xml_res"
        const val ICON_RES_ID = "icon_res"
        const val TITLE_RES_ID = "title_res"
    }

    // Path Picker Activity Callback
    internal val pathPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri == null) return@registerForActivityResult
            val context = context ?: return@registerForActivityResult
            
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
            } catch (e: Exception) {
                com.lagradost.quicknovel.mvvm.logError(e)
            }

            val file = SafeFile.fromUri(context, uri)
            val filePath = file?.filePath()
            
            PreferenceManager.getDefaultSharedPreferences(context)
                .edit { putString(getString(R.string.download_path_key), uri.toString()) }

            (filePath ?: uri.toString()).let {
                PreferenceManager.getDefaultSharedPreferences(context)
                    .edit { putString(getString(R.string.download_path_pref), it) }
            }
        }

    // Image Background Picker Callback
    internal val imagePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val context = context ?: return@registerForActivityResult
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
            PreferenceManager.getDefaultSharedPreferences(context)
                .edit { putString(getString(R.string.background_image_key), uri.toString()) }
            // Dynamic theme recreation on image change
            CommonActivity.recreateWithSmoothTransition(activity)
        }

    // Manual Plugin Picker Callback
    internal val pluginPicker =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
             if (uris.isNullOrEmpty()) return@registerForActivityResult
             val context = context ?: return@registerForActivityResult
             ioSafe {
                 try {
                     val pluginsDir = PluginManager.getPluginsDir(context)
                     val apkUris = mutableListOf<Uri>()
                     uris.forEach { uri ->
                         val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                             val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                             cursor.moveToFirst()
                             cursor.getString(nameIndex)
                         } ?: uri.lastPathSegment ?: "unknown"

                         if (name.endsWith(".apk", true) || name.endsWith(".dex", true)) {
                             if (PluginManager.verifyApkSignature(context, uri)) apkUris.add(uri)
                             else activity?.runOnUiThread { showToast("Rejected signature: $name") }
                         }
                     }
                     
                     apkUris.forEach { uri ->
                         val fileName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                             val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                             cursor.moveToFirst()
                             cursor.getString(nameIndex)
                         } ?: "plugin.apk"
                         context.contentResolver.openInputStream(uri)?.use { input ->
                             val target = File(pluginsDir, fileName)
                             if (target.exists()) target.delete()
                             target.outputStream().use { output -> input.copyTo(output) }
                         }
                     }
                     PluginManager.loadAllPlugins(context)
                     activity?.runOnUiThread { showToast("Plugins updated!") }
                  } catch (e: Exception) {
                     com.lagradost.quicknovel.mvvm.logError(e)
                 }
             }
        }

    // Provider APK Manual Import Picker Callback
    internal val providerApkPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val ctx = context ?: return@registerForActivityResult
            ioSafe {
                try {
                    if (!PluginManager.verifyApkSignature(ctx, uri)) {
                        activity?.runOnUiThread { showToast(getString(R.string.import_provider_apk_bad_sig)) }
                        return@ioSafe
                    }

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

                    // Legacy cleanup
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
                            }
                        } catch (_: Exception) {}
                    }

                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        destApk.outputStream().use { out -> input.copyTo(out) }
                    }
                    destApk.setReadOnly()

                    PluginManager.removeCachesForPath(destApk.absolutePath)

                    val foundClasses = mutableListOf<String>()
                    try {
                        @Suppress("DEPRECATION")
                        val dex = dalvik.system.DexFile(destApk.absolutePath)
                        val loader = dalvik.system.DexClassLoader(
                            destApk.absolutePath,
                            ctx.codeCacheDir.absolutePath,
                            null,
                            ctx.classLoader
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
                                    foundClasses.add(className)
                                }
                            } catch (_: Throwable) {}
                        }
                        dex.close()
                    } catch (e: Exception) {
                        com.lagradost.quicknovel.mvvm.logError(e)
                    }

                    if (foundClasses.isEmpty()) {
                        destApk.delete()
                        activity?.runOnUiThread { showToast(getString(R.string.import_provider_apk_none_found)) }
                        return@ioSafe
                    }

                    val meta = PluginItem(
                        pluginId      = bundleId,
                        name          = bundleId,
                        version       = 1,
                        minApiVersion = API_VERSION,
                        mainClasses   = foundClasses,
                        url           = "local://$bundleId",
                        isManualImport = true
                    )
                    destJson.writeText(jacksonObjectMapper().writeValueAsString(meta))

                    PluginManager.loadAllPlugins(ctx)
                    activity?.runOnUiThread {
                        showToast(getString(R.string.import_provider_apk_success_format, foundClasses.size))
                    }
                } catch (e: Exception) {
                    com.lagradost.quicknovel.mvvm.logError(e)
                    activity?.runOnUiThread { showToast("Import failed: ${e.message}") }
                }
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val xmlRes = arguments?.getInt(XML_RES_ID) ?: R.xml.settings_appearance
        val titleRes = arguments?.getInt(TITLE_RES_ID) ?: R.string.appearance
        val iconRes = arguments?.getInt(ICON_RES_ID) ?: R.drawable.ic_baseline_color_lens_24

        return ComposeView(requireContext()).apply {
            setContent {
                SubSettingsScreen(
                    xmlRes = xmlRes,
                    iconRes = iconRes,
                    titleRes = titleRes,
                    onBack = { findNavController().popBackStack() },
                    onPreferenceClick = { key -> triggerPreferenceClick(key) },
                    onPreferenceChange = { key, value -> triggerPreferenceChange(key, value) }
                )
            }
        }
    }

    // Handles all click preferences dynamically
    private fun triggerPreferenceChange(key: String, value: Any) {
        val act = activity ?: return
        
        when (key) {
            "app_font_scale" -> {
                // Triggers immediate app-wide UI text scaling recompose!
            }
            "background_blur", "background_dim", "background_grain", "background_vignette" -> {
                // Dynamically updates local activities in case we need active canvas updates
            }
            "library_bento_3x3" -> {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(act, R.style.AlertDialogCustom)
                    .setTitle("Restart Required")
                    .setMessage("The 3×3 Bento Grid layout change takes effect after restarting the app.")
                    .setCancelable(true)
                    .setPositiveButton("Restart Now") { dialog, _ ->
                        dialog.dismiss()
                        val intent = act.packageManager.getLaunchIntentForPackage(act.packageName)
                            ?.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        act.finishAffinity()
                        if (intent != null) act.startActivity(intent)
                    }
                    .setNegativeButton("Later") { dialog, _ -> dialog.dismiss() }
                    .show()
            }
        }
    }
}
