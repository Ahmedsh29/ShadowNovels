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

    internal fun BaseSettingsFragment.setupPreferenceListeners() {
        val settingsManager = PreferenceManager.getDefaultSharedPreferences(requireContext())

        // Search Providers
        getPref(R.string.search_providers_list_key)?.setOnPreferenceClickListener {
            showSearchProviders(activity)
            true
        }

        // Locale
        getPref(R.string.locale_key)?.setOnPreferenceClickListener { pref ->
            val tempLangs = BaseSettingsFragment.appLanguages.toMutableList()
            val current = BaseSettingsFragment.getCurrentLocale(pref.context)
            val languageCodes = tempLangs.map { it.third }
            val languageNames = tempLangs.map { "${it.first.ifBlank { SubtitleFlags.getFlagFromIso(it.third) ?: "" }} ${it.second}" }
            val index = languageCodes.indexOf(current)

            activity?.showDialog(languageNames, index, getString(R.string.provider_lang_settings), true, {}) {
                val code = languageCodes[it]
                CommonActivity.setLocale(activity, code)
                settingsManager.edit { putString(getString(R.string.locale_key), code) }
                CommonActivity.recreateWithSmoothTransition(activity)
            }
            true
        }

        // Backup & Restore
        getPref(R.string.backup_key)?.setOnPreferenceClickListener {
            activity?.backup()
            true
        }
        getPref(R.string.restore_key)?.setOnPreferenceClickListener {
            activity?.restorePrompt()
            true
        }

        // Download Path
        getPref(R.string.download_path_key)?.setOnPreferenceClickListener {
            val dirs = getDownloadDirs(context)
            val currentDir = settingsManager.getString(getString(R.string.download_path_pref), null)
                ?: context?.let { getDefaultDir(it)?.filePath() }

            activity?.showBottomDialog(dirs + listOf("Custom"), dirs.indexOf(currentDir), getString(R.string.download_path_pref), true, {}) {
                if (it == dirs.size) pathPicker.launch(Uri.EMPTY)
                else settingsManager.edit {
                    putString(getString(R.string.download_path_key), dirs[it])
                    putString(getString(R.string.download_path_pref), dirs[it])
                }
            }
            true
        }

        // Updates
        getPref(R.string.manual_check_update_key)?.setOnPreferenceClickListener {
            ioSafe { if (activity?.runAutoUpdate(false) != true) showToast(R.string.no_update_found) }
            true
        }

        // Background Image
        getPref(R.string.background_image_key)?.setOnPreferenceClickListener {
            imagePicker.launch(arrayOf("image/*"))
            true
        }
        getPref(R.string.background_effect_mode_key)?.let { pref ->
            fun updateSummary() {
                val current = settingsManager.getString(getString(R.string.background_effect_mode_key), "none")
                pref.summary = backgroundEffectDisplayLabel(requireContext(), current)
            }

            updateSummary()

            pref.setOnPreferenceClickListener {
                val current = settingsManager.getString(getString(R.string.background_effect_mode_key), "none")
                val options = backgroundEffectLabels(requireContext())
                val names = options.map { it.first }
                val values = options.map { it.second }
                val index = values.indexOf(com.lagradost.quicknovel.util.BackgroundEffectMode.from(current).value).coerceAtLeast(0)
                activity?.showBottomDialog(names, index, getString(R.string.background_effect_mode), false, {}) {
                    settingsManager.edit { putString(getString(R.string.background_effect_mode_key), values[it]) }
                    updateSummary()
                }
                true
            }
        }
        getPref(R.string.reset_background_key)?.setOnPreferenceClickListener {
            val ctx = context ?: return@setOnPreferenceClickListener true
            com.lagradost.quicknovel.util.ComposeDialogHelper.showResetBackgroundDialog(ctx) {
                settingsManager.edit {
                    remove(getString(R.string.background_image_key))
                    remove(getString(R.string.background_effect_mode_key))
                    remove(getString(R.string.background_blur_key))
                    remove(getString(R.string.background_dim_key))
                    remove(getString(R.string.background_grain_key))
                    remove(getString(R.string.background_vignette_key))
                }
                showToast(R.string.background_reset_confirmed)
            }
            true
        }

        // Logcat
        getPref(R.string.show_logcat_key)?.setOnPreferenceClickListener { pref ->
            // Re-using the logic from SettingsFragment (simplified here)
            val builder = AlertDialog.Builder(pref.context, R.style.AlertDialogCustom)
            val binding = LogcatBinding.inflate(layoutInflater, null, false)
            builder.setView(binding.root)
            val dialog = builder.create()
            dialog.show()
            
            val logList = mutableListOf<String>()
            try {
                val process = Runtime.getRuntime().exec("logcat -d")
                val reader = BufferedReader(InputStreamReader(process.inputStream))
                reader.lineSequence().forEach { logList.add(it) }
            } catch (e: Exception) { logError(e) }
            
            binding.logcatRecyclerView.layoutManager = LinearLayoutManager(pref.context)
            binding.logcatRecyclerView.adapter = com.lagradost.quicknovel.ui.settings.LogcatAdapter().apply { submitList(logList) }
            binding.copyBtt.setOnClickListener { clipboardHelper(txt("Logcat"), logList.joinToString("\n")); dialog.dismissSafe(activity) }
            binding.clearBtt.setOnClickListener { Runtime.getRuntime().exec("logcat -c"); dialog.dismissSafe(activity) }
            binding.closeBtt.setOnClickListener { dialog.dismissSafe(activity) }
            true
        }

        // Plugins
        getPref(R.string.plugin_import_key)?.setOnPreferenceClickListener {
            pluginPicker.launch(arrayOf("*/*"))
            true
        }
        
        // Themes
        getPref(R.string.theme_key)?.applyAppThemeListener(this, settingsManager)

        // Accent Color
        getPref(R.string.primary_color_key)?.setOnPreferenceClickListener {
            val names = listOf("Normal", "Pink", "Dark Green", "Maroon", "Navy Blue", "Grey", "White", "Brown", "Purple", "Green", "Green Apple", "Red", "Banana", "Party", "Carnation Pink", "Monet", "Monet 2")
            val values = listOf("Normal", "Pink", "DarkGreen", "Maroon", "NavyBlue", "Grey", "White", "Brown", "Purple", "Green", "GreenApple", "Red", "Banana", "Party", "CarnationPink", "Monet", "Monet2")
            val current = settingsManager.getString(getString(R.string.primary_color_key), "Banana")
            
            activity?.showBottomDialog(names, values.indexOf(current), getString(R.string.primary_color_settings), false, {}) {
                settingsManager.edit { putString(getString(R.string.primary_color_key), values[it]) }
                CommonActivity.recreateWithSmoothTransition(activity)
            }
            true
        }

        // App Font Preference Selection
        getPref(R.string.app_font_key)?.let { pref ->
            val names = listOf(
                "System Default", "Alexandria FLF", "Product Sans", "Comico", "Instrument Serif", 
                "Manosque", "Nevis", "Nighty Demo", "Orbitron", 
                "Ostrich Sans Bold", "Ostrich Sans Inline", "Rude", "Shadow Hand",
                "Skyscapers", "Struggle", "Typefesse Claire-Obscure", "Typefesse Pleine", 
                "Unique"
            )
            val values = listOf(
                "default", "alexandriaflf", "productsans", "comico", "instrument_serif", 
                "manosque", "nevis", "nightydemo", "orbitron", 
                "ostrich_sans_bold", "ostrich_sans_inline", "rude", "shadowhand",
                "skyscapers", "struggle", "typefesse_claire_obscure", "typefesse_pleine", 
                "unique"
            )
            
            fun updateSummary() {
                val current = settingsManager.getString(getString(R.string.app_font_key), "default")
                val index = values.indexOf(current).coerceAtLeast(0)
                pref.summary = names[index]
            }
            
            updateSummary()
            
            pref.setOnPreferenceClickListener {
                val current = settingsManager.getString(getString(R.string.app_font_key), "default")
                activity?.showBottomDialog(names, values.indexOf(current).coerceAtLeast(0), getString(R.string.app_font), false, {}) { selectedIndex ->
                    settingsManager.edit { putString(getString(R.string.app_font_key), values[selectedIndex]) }
                    updateSummary()
                    CommonActivity.recreateWithSmoothTransition(activity)
                }
                true
            }
        }

        // Manage Data
        getPref(R.string.manage_data_key)?.setOnPreferenceClickListener {
            androidx.navigation.fragment.NavHostFragment.findNavController(this)
                .navigate(R.id.navigation_manage_data)
            true
        }

        // Library Display Mode
        getPref(R.string.download_format_key)?.let { pref ->
            val names = listOf("List View", "Grid View")
            val values = listOf("list", "grid")
            val current = settingsManager.getString(getString(R.string.download_format_key), "list")
            pref.summary = if (current == "list") names[0] else names[1]
            
            pref.setOnPreferenceClickListener {
                activity?.showBottomDialog(names, values.indexOf(current), getString(R.string.library_display_mode), false, {}) {
                    settingsManager.edit { putString(getString(R.string.download_format_key), values[it]) }
                    pref.summary = names[it]
                }
                true
            }
        }

        // Book Rating Format
        getPref(R.string.rating_format_key)?.let { pref ->
            val names = listOf("Star (1-5)", "Decimal (1-10)")
            val values = listOf("star", "decimal")
            val current = settingsManager.getString(getString(R.string.rating_format_key), "star")
            pref.summary = if (current == "star") names[0] else names[1]
            
            pref.setOnPreferenceClickListener {
                activity?.showBottomDialog(names, values.indexOf(current), getString(R.string.rating_format), false, {}) {
                    settingsManager.edit { putString(getString(R.string.rating_format_key), values[it]) }
                    pref.summary = names[it]
                }
                true
            }
        }

        // Cloudflare Resolver
        getPref(R.string.cloudflare_resolve_manual_key)?.setOnPreferenceClickListener {
            val apiNames = apis.map { it.name }
            activity?.showDialog(apiNames, -1, getString(R.string.cloudflare_resolve_manual_title), true, {}) { index ->
                val api = apis[index]
                ioSafe {
                    activity?.runOnUiThread { showToast("Starting Cloudflare check for ${api.name}...") }
                    com.lagradost.quicknovel.network.WebViewResolver(
                        Regex(".^"),
                        userAgent = null,
                        useOkhttp = false,
                        additionalUrls = listOf(Regex("."))
                    ).resolveUsingWebView(api.mainUrl, showDialog = true)
                    activity?.runOnUiThread { showToast("Finished checking ${api.name}") }
                }
            }
            true
        }

        // Clear Cookies
        getPref(R.string.clear_cookies_key)?.setOnPreferenceClickListener {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            showToast("Network cookies cleared")
            true
        }

        // Manual provider APK import
        getPref(R.string.provider_apk_import_key)?.setOnPreferenceClickListener {
            providerApkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
            true
        }

        // 3×3 Bento Grid — requires restart to take effect
        getPref("library_bento_3x3")?.setOnPreferenceChangeListener { _, _ ->
            val ctx = context ?: return@setOnPreferenceChangeListener true
            val act = activity ?: return@setOnPreferenceChangeListener true
            com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx, R.style.AlertDialogCustom)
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
            true // Allow the pref to be saved regardless
        }
    }

    internal fun Preference.applyAppThemeListener(fragment: BaseSettingsFragment, settingsManager: android.content.SharedPreferences) {
        this.setOnPreferenceClickListener {
            val names = fragment.resources.getStringArray(R.array.themes_names).toList()
            val values = fragment.resources.getStringArray(R.array.themes_names_values).toList()
            val current = settingsManager.getString(fragment.getString(R.string.theme_key), "Amoled")
            fragment.activity?.showBottomDialog(names, values.indexOf(current), fragment.getString(R.string.theme), false, {}) {
                settingsManager.edit { putString(fragment.getString(R.string.theme_key), values[it]) }
                CommonActivity.recreateWithSmoothTransition(fragment.activity)
            }
            true
        }
    }
