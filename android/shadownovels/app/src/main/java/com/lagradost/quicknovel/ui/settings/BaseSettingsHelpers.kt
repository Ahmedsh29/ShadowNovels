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

fun SafeFile.findFileOrThrow(name: String): SafeFile {
    return findFile(name) ?: throw java.io.IOException("File not found: $name")
}


fun SafeFile.createFileOrThrow(name: String, mime: String = "application/epub+zip"): SafeFile {
    return createFile(name) ?: throw java.io.IOException("Could not create file: $name")
}


fun showSearchProviders(context: Context?) {
    if (context == null) return
    val apiNames = apis.map { it.name }

    context.apply {
        val active = getApiSettings()
        showMultiDialog(
            apiNames,
            apiNames.mapIndexed { index, s -> index to active.contains(s) }
                .filter { it.second }
                .map { it.first }.toList(),
            getString(R.string.search_providers),
            {}) { list ->
            val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
            settingsManager.edit {
                putStringSet(
                    getString(R.string.search_providers_list_key),
                    list.map { apiNames[it] }.toSet()
                )
            }
            val settings = getApiSettings()
            providersActive.clear()
            providersActive.addAll(settings)
        }
    }
}


fun getDefaultDir(context: Context): SafeFile? {
    val externalDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
    if (externalDir != null) {
         return SafeFile.fromUri(context, File(externalDir, "Epub").apply { mkdirs() }.toUri())
    }
    
    return SafeFile.fromMedia(
        context, MediaFileContentType.Downloads
    )?.gotoDirectory("Epub")
}


internal fun basePathToFile(context: Context, path: String?): SafeFile? {
    return when {
        path.isNullOrBlank() -> getDefaultDir(context)
        path.startsWith("content://") -> SafeFile.fromUri(context, path.toUri())
        else -> SafeFile.fromFilePath(
            context,
            path.removePrefix(Environment.getExternalStorageDirectory().path).removePrefix(
                File.separator
            ).removeSuffix(File.separator) + File.separator
        )
    }
}


fun Context.getBasePath(): Pair<SafeFile?, String?> {
    val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
    val basePathSetting =
        settingsManager.getString(getString(R.string.download_path_key), null)
    return basePathToFile(this, basePathSetting) to basePathSetting
}


fun getDownloadDirs(context: Context?): List<String> {
    return safe {
        context?.let { ctx ->
            val defaultDir = getDefaultDir(ctx)?.filePath()
            val first = listOf(defaultDir)
            (try {
                val currentDir = ctx.getBasePath().let { it.first?.filePath() ?: it.second }
                (first +
                        ctx.getExternalFilesDirs("").mapNotNull { it.path } +
                        currentDir)
            } catch (e: Exception) {
                first
            }).filterNotNull().distinct()
        }
    } ?: emptyList()
}


