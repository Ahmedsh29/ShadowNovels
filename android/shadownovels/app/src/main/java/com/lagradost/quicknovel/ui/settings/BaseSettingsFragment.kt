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
abstract class BaseSettingsFragment : PreferenceFragmentCompat() {
    
    // Pickers moved from SettingsFragment to Base
    internal val pathPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri == null) return@registerForActivityResult
            val context = context ?: return@registerForActivityResult
            
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
            } catch (e: Exception) {
                logError(e)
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

    internal val imagePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val context = context ?: return@registerForActivityResult
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
            PreferenceManager.getDefaultSharedPreferences(context)
                .edit { putString(getString(R.string.background_image_key), uri.toString()) }
        }

    internal val pluginPicker =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
             if (uris.isNullOrEmpty()) return@registerForActivityResult
             val context = context ?: return@registerForActivityResult
             ioSafe {
                 try {
                     val pluginsDir = PluginManager.getPluginsDir(context)
                     val apkUris = mutableListOf<Uri>()
                     val jsonUris = mutableListOf<Uri>()
                     
                     uris.forEach { uri ->
                         val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                             val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                             cursor.moveToFirst()
                             cursor.getString(nameIndex)
                         } ?: uri.lastPathSegment ?: "unknown"

                         if (name.endsWith(".apk", true) || name.endsWith(".dex", true)) {
                             if (PluginManager.verifyApkSignature(context, uri)) apkUris.add(uri)
                             else activity?.runOnUiThread { showToast("Rejected signature: $name") }
                         } else if (name.endsWith(".json", true)) {
                             jsonUris.add(uri)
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
                     // Simplification: set isManualImport in JSON if provided or just load all
                     PluginManager.loadAllPlugins(context)
                     activity?.runOnUiThread { showToast("Plugins updated!") }
                  } catch (e: Exception) {
                     logError(e)
                 }
             }
        }

    /**
     * User-facing picker: select a single provider APK from storage.
     * No JSON required — metadata is auto-synthesised by scanning the DEX.
     * Works identically to the sync system under-the-hood; providers load right away.
     */
    internal val providerApkPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) handleProviderApkImport(uri)
        }

    fun PreferenceFragmentCompat?.getPref(id: Int): Preference? {
        if (this == null) return null
        return try {
            findPreference(getString(id))
        } catch (e: Exception) {
            logError(e)
            null
        }
    }

    fun PreferenceFragmentCompat?.getPref(key: String): Preference? {
        if (this == null) return null
        return findPreference(key)
    }

    /**
     * Centralized logic for all preference listeners.
     */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        activity?.fixPaddingStatusbar(view)
        listView.layoutManager = LinearLayoutManager(context)
        listView.clipChildren = false
    }

    companion object {
        fun getCurrentLocale(context: Context): String {
            val res = context.resources
            val conf = res.configuration
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                conf?.locales?.get(0)?.toString() ?: "en"
            } else {
                @Suppress("DEPRECATION")
                conf?.locale?.toString() ?: "en"
            }
        }

        val appLanguages = arrayListOf(
            Triple("", "English", "en"),
            Triple("", "Türkçe", "tr"),
            Triple("", "Español", "es"),
        ).sortedBy { it.second.lowercase() }
    }
}
