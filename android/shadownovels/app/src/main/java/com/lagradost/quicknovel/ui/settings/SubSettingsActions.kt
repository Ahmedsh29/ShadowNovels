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


internal fun SubSettingsFragment.triggerPreferenceClick(key: String) {
    val context = context ?: return
    val sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context)
    
    when (key) {
        "shadow_pc_sync_url" -> {
            val ctx = context ?: return
            val current = com.lagradost.quicknovel.shadowsync.ShadowSync.pcUrl(ctx)
            val input = android.widget.EditText(ctx).apply {
                setText(current)
                hint = "http://192.168.x.x:8765"
                setSingleLine(true)
            }
            android.app.AlertDialog.Builder(ctx)
                .setTitle("PC companion URL")
                .setMessage("Enter the PC ShadowNovels address (Tailscale/LAN).")
                .setView(input)
                .setPositiveButton("Save") { _, _ ->
                    val v = input.text?.toString()?.trim().orEmpty().trimEnd('/')
                    sharedPrefs.edit().putString(com.lagradost.quicknovel.shadowsync.ShadowSync.PREF_PC_URL, v).apply()
                    showToast(if (v.isBlank()) "PC URL cleared" else "PC URL saved")
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        "shadow_pc_sync_token" -> {
            val ctx = context ?: return
            val current = com.lagradost.quicknovel.shadowsync.ShadowSync.pcToken(ctx)
            val input = android.widget.EditText(ctx).apply {
                setText(current)
                hint = "Shown in the PC 'Connect phone' drawer / QR"
                setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            android.app.AlertDialog.Builder(ctx)
                .setTitle("PC pairing token")
                .setMessage("Paste the token from the PC companion (or scan the QR, which carries it). Leave empty to clear.")
                .setView(input)
                .setPositiveButton("Save") { _, _ ->
                    val v = input.text?.toString()?.trim().orEmpty()
                    sharedPrefs.edit().putString(com.lagradost.quicknovel.shadowsync.ShadowSync.PREF_PC_TOKEN, v).apply()
                    showToast(if (v.isBlank()) "PC token cleared" else "PC token saved")
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        "shadow_sync_scan_qr" -> {
            val ctx = context ?: return
            val scanner = com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(ctx)
            scanner.startScan()
                .addOnSuccessListener { barcode ->
                    val raw = barcode.rawValue?.trim().orEmpty()
                    val scannedUrl = when {
                        raw.startsWith("shadownovels://connect") -> android.net.Uri.parse(raw).getQueryParameter("url")?.trim().orEmpty()
                        raw.startsWith("http://") || raw.startsWith("https://") -> raw
                        else -> ""
                    }.trim().trimEnd('/')
                    if (scannedUrl.isBlank()) {
                        showToast("QR did not contain a ShadowNovels PC URL")
                        return@addOnSuccessListener
                    }
                    val scannedToken = com.lagradost.quicknovel.shadowsync.ShadowSync
                        .tokenFromConnectLink(raw)
                    showToast("Testing scanned PC URL…")
                    ioSafe {
                        // Test with the scanned token in flight when present:
                        // save it before testing so applyAuth uses it.
                        if (!scannedToken.isNullOrBlank()) {
                            PreferenceManager.getDefaultSharedPreferences(ctx).edit()
                                .putString(com.lagradost.quicknovel.shadowsync.ShadowSync.PREF_PC_TOKEN, scannedToken)
                                .apply()
                        }
                        val result = com.lagradost.quicknovel.shadowsync.ShadowSync.testUrl(ctx, scannedUrl)
                        if (result.ok) {
                            val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
                            prefs.edit()
                                .putString(com.lagradost.quicknovel.shadowsync.ShadowSync.PREF_PC_URL, scannedUrl)
                                .putBoolean(com.lagradost.quicknovel.shadowsync.ShadowSync.PREF_ENABLED, true)
                                .apply()
                        }
                        if (result.ok) {
                            com.lagradost.quicknovel.shadowsync.ShadowSync.uploadMissingBooks(ctx)
                            com.lagradost.quicknovel.shadowsync.ShadowSync.downloadMissingBooks(ctx)
                        }
                        activity?.runOnUiThread { showToast(if (result.ok) "PC connected. ${result.message}" else result.message) }
                    }
                }
                .addOnFailureListener { e -> showToast(e.message ?: "Could not scan QR code") }
        }

        "shadow_progress_backups" -> {
            val ctx = context ?: return
            when {
                !com.lagradost.quicknovel.shadowsync.ShadowSync.isEnabled(ctx) ->
                    showToast("Turn on PC sync first")
                com.lagradost.quicknovel.shadowsync.ShadowSync.pcUrl(ctx).isBlank() ->
                    showToast("Set the PC companion URL first")
                else -> {
                    showToast("Loading backups…")
                    ioSafe {
                        val backups = com.lagradost.quicknovel.shadowsync.ShadowSync.listBackups(ctx)
                        activity?.runOnUiThread {
                            if (backups == null) {
                                showToast("Couldn't load backups — check the PC connection")
                            } else if (backups.isEmpty()) {
                                showToast("No progress backups yet")
                            } else {
                                val fmt = java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault())
                                val labels = backups.map {
                                    "${fmt.format(java.util.Date(it.savedAt))} · ${it.bookCount} book${if (it.bookCount == 1) "" else "s"}"
                                }.toTypedArray()
                                MaterialAlertDialogBuilder(ctx)
                                    .setTitle("Restore progress backup")
                                    .setItems(labels) { _, which ->
                                        val entry = backups[which]
                                        MaterialAlertDialogBuilder(ctx)
                                            .setTitle("Restore this backup?")
                                            .setMessage("Current progress is snapshotted first, so this can be undone by restoring that snapshot.")
                                            .setPositiveButton("Restore") { _, _ ->
                                                ioSafe {
                                                    val ok = com.lagradost.quicknovel.shadowsync.ShadowSync.restoreBackup(ctx, entry.name)
                                                    activity?.runOnUiThread {
                                                        showToast(if (ok) "Progress restored" else "Restore failed")
                                                    }
                                                }
                                            }
                                            .setNegativeButton("Cancel", null)
                                            .show()
                                    }
                                    .setNegativeButton("Cancel", null)
                                    .show()
                            }
                        }
                    }
                }
            }
        }

        "shadow_sync_now" -> {
            val ctx = context ?: return
            when {
                !com.lagradost.quicknovel.shadowsync.ShadowSync.isEnabled(ctx) ->
                    showToast("Turn on PC sync first")
                com.lagradost.quicknovel.shadowsync.ShadowSync.pcUrl(ctx).isBlank() ->
                    showToast("Set the PC companion URL first")
                else -> {
                    com.lagradost.quicknovel.shadowsync.ShadowSyncWorker.enqueueReconnectSync(ctx)
                    showToast("Syncing with PC…")
                }
            }
        }

        "shadow_sync_test" -> {
            val ctx = context ?: return
            showToast("Testing PC connection…")
            ioSafe {
                val result = com.lagradost.quicknovel.shadowsync.ShadowSync.testConnection(ctx)
                activity?.runOnUiThread { showToast(result.message) }
            }
        }

        "shadow_sync_upload_books" -> {
            val ctx = context ?: return
            if (!com.lagradost.quicknovel.shadowsync.ShadowSync.isEnabled(ctx)) {
                showToast("Turn on PC sync and set the PC URL first")
                return
            }
            showToast("Syncing books with PC…")
            ioSafe {
                val db = com.lagradost.quicknovel.db.AppDatabase.getDatabase(ctx)
                val novels = db.novelDao().getAll()
                val existing = com.lagradost.quicknovel.shadowsync.ShadowSync.listPcBookKeys(ctx)
                var uploaded = 0
                var failed = 0
                var skipped = 0
                for (n in novels) {
                    val syncId = com.lagradost.quicknovel.shadowsync.ShadowSync.syncIdForNovel(ctx, n)
                    if (existing.contains(syncId)) { skipped++; continue }
                    val path = n.filePath ?: continue
                    val file = java.io.File(path)
                    val epub = when {
                        file.isFile && file.name.endsWith(".epub", true) -> file
                        file.isDirectory -> file.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".epub", true) }
                        else -> null
                    } ?: continue
                    val ok = com.lagradost.quicknovel.shadowsync.ShadowSync.uploadBook(ctx, epub, n.name + ".epub")
                    if (ok) uploaded++ else failed++
                }
                val downloaded = com.lagradost.quicknovel.shadowsync.ShadowSync.downloadMissingBooks(ctx)
                activity?.runOnUiThread {
                    showToast("PC sync: $uploaded uploaded, $downloaded downloaded from PC, $skipped already on PC, $failed failed")
                }
            }
        }

        "background_image" -> {
            imagePicker.launch(arrayOf("image/*"))
        }

        "background_effect_mode" -> {
            val options = backgroundEffectLabels(context)
            val names = options.map { it.first }
            val values = options.map { it.second }
            val current = sharedPrefs.getString(getString(R.string.background_effect_mode_key), "none")
            val index = values.indexOf(com.lagradost.quicknovel.util.BackgroundEffectMode.from(current).value).coerceAtLeast(0)
            activity?.showBottomDialog(names, index, getString(R.string.background_effect_mode), false, {}) {
                sharedPrefs.edit().putString(getString(R.string.background_effect_mode_key), values[it]).apply()
                // Dynamic recreate for background refresh
                CommonActivity.recreateWithSmoothTransition(activity)
            }
        }

        "reset_background" -> {
            com.lagradost.quicknovel.util.ComposeDialogHelper.showResetBackgroundDialog(context) {
                sharedPrefs.edit {
                    remove(getString(R.string.background_image_key))
                    remove(getString(R.string.background_effect_mode_key))
                    remove(getString(R.string.background_blur_key))
                    remove(getString(R.string.background_dim_key))
                    remove(getString(R.string.background_grain_key))
                    remove(getString(R.string.background_vignette_key))
                }
                showToast(R.string.background_reset_confirmed)
                CommonActivity.recreateWithSmoothTransition(activity)
            }
        }

        "detail_screen_style" -> {
            val names = listOf("Default", "Classic", "Modern")
            val values = listOf("0", "2", "1")
            val currentRaw = sharedPrefs.getString("detail_screen_style", "0")
            val current = when (currentRaw) {
                "default" -> "0"
                "classic" -> "2"
                "modern" -> "1"
                else -> currentRaw ?: "0"
            }
            val index = values.indexOf(current).coerceAtLeast(0)
            activity?.showBottomDialog(names, index, "Novel Detail Layout", false, {}) {
                sharedPrefs.edit().putString("detail_screen_style", values[it]).apply()
            }
        }

        "theme_key" -> {
            val names = resources.getStringArray(R.array.themes_names).toList()
            val values = resources.getStringArray(R.array.themes_names_values).toList()
            val current = sharedPrefs.getString(getString(R.string.theme_key), "Amoled")
            activity?.showBottomDialog(names, values.indexOf(current), getString(R.string.theme), false, {}) {
                sharedPrefs.edit().putString(getString(R.string.theme_key), values[it]).apply()
                CommonActivity.recreateWithSmoothTransition(activity)
            }
        }

        "primary_color_key" -> {
            val names = listOf("Normal", "Pink", "Dark Green", "Maroon", "Navy Blue", "Grey", "White", "Brown", "Purple", "Green", "Green Apple", "Red", "Banana", "Party", "Carnation Pink", "Monet", "Monet 2")
            val values = listOf("Normal", "Pink", "DarkGreen", "Maroon", "NavyBlue", "Grey", "White", "Brown", "Purple", "Green", "GreenApple", "Red", "Banana", "Party", "CarnationPink", "Monet", "Monet2")
            val current = sharedPrefs.getString(getString(R.string.primary_color_key), "Banana")
            activity?.showBottomDialog(names, values.indexOf(current), getString(R.string.primary_color_settings), false, {}) {
                sharedPrefs.edit().putString(getString(R.string.primary_color_key), values[it]).apply()
                CommonActivity.recreateWithSmoothTransition(activity)
            }
        }

        "app_font_key" -> {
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
            val current = sharedPrefs.getString(getString(R.string.app_font_key), "default")
            activity?.showBottomDialog(names, values.indexOf(current).coerceAtLeast(0), getString(R.string.app_font), false, {}) { selectedIndex ->
                sharedPrefs.edit().putString(getString(R.string.app_font_key), values[selectedIndex]).apply()
                CommonActivity.isFontChangeTransition = true
                CommonActivity.recreateWithSmoothTransition(activity)
            }
        }

        "aura_palette" -> {
            val names = listOf("Deep Nebula (Original)", "Zen Garden (Relaxing)", "Minimalist Earth", "Shadow", "Browny")
            val values = listOf("nebula", "garden", "minimal", "shady", "browny")
            val current = sharedPrefs.getString("aura_palette_key", "nebula")
            activity?.showBottomDialog(names, values.indexOf(current), "Aura Color Palette", false, {}) {
                sharedPrefs.edit().putString("aura_palette_key", values[it]).apply()
            }
        }

        "locale_key" -> {
            val tempLangs = BaseSettingsFragment.appLanguages.toMutableList()
            val current = BaseSettingsFragment.getCurrentLocale(context)
            val languageCodes = tempLangs.map { it.third }
            val languageNames = tempLangs.map { "${it.first.ifBlank { SubtitleFlags.getFlagFromIso(it.third) ?: "" }} ${it.second}" }
            val index = languageCodes.indexOf(current)

            activity?.showDialog(languageNames, index, getString(R.string.provider_lang_settings), true, {}) {
                val code = languageCodes[it]
                CommonActivity.setLocale(activity, code)
                sharedPrefs.edit().putString(getString(R.string.locale_key), code).apply()
                CommonActivity.recreateWithSmoothTransition(activity)
            }
        }

        "rating_format" -> {
            val names = listOf("Star (1-5)", "Decimal (1-10)")
            val values = listOf("star", "decimal")
            val current = sharedPrefs.getString(getString(R.string.rating_format_key), "star")
            activity?.showBottomDialog(names, values.indexOf(current), getString(R.string.rating_format), false, {}) {
                sharedPrefs.edit().putString(getString(R.string.rating_format_key), values[it]).apply()
            }
        }

        "download_format" -> {
            val names = listOf("List View", "Grid View")
            val values = listOf("list", "grid")
            val current = sharedPrefs.getString(getString(R.string.download_format_key), "list")
            activity?.showBottomDialog(names, values.indexOf(current), getString(R.string.library_display_mode), false, {}) {
                sharedPrefs.edit().putString(getString(R.string.download_format_key), values[it]).apply()
            }
        }

        "library_nav_style" -> {
            val names = listOf("Pill Drawer", "Swipe View")
            val values = listOf("0", "1")
            val current = sharedPrefs.getString("library_nav_style", "0")
            activity?.showBottomDialog(names, values.indexOf(current), getString(R.string.library_nav_style), false, {}) {
                sharedPrefs.edit().putString("library_nav_style", values[it]).apply()
            }
        }

        "updates_sync_interval" -> {
            val names = listOf("Disabled", "Every hour", "Every 3 hours", "Every 6 hours", "Every 12 hours", "Every 24 hours")
            val values = listOf("0", "1", "3", "6", "12", "24")
            val current = sharedPrefs.getString("updates_sync_interval", "12")
            activity?.showBottomDialog(names, values.indexOf(current), "Updates Check Interval", false, {}) {
                sharedPrefs.edit().putString("updates_sync_interval", values[it]).apply()
            }
        }

        "manual_check_update" -> {
            ioSafe { if (activity?.runAutoUpdate(false) != true) showToast(R.string.no_update_found) }
        }

        "download_path_key" -> {
            val dirs = getDownloadDirs(context)
            val currentDir = sharedPrefs.getString(getString(R.string.download_path_pref), null)
                ?: getDefaultDir(context)?.filePath()

            activity?.showBottomDialog(dirs + listOf("Custom"), dirs.indexOf(currentDir), getString(R.string.download_path_pref), true, {}) {
                if (it == dirs.size) pathPicker.launch(Uri.EMPTY)
                else sharedPrefs.edit {
                    putString(getString(R.string.download_path_key), dirs[it])
                    putString(getString(R.string.download_path_pref), dirs[it])
                }
            }
        }

        "backup_key" -> {
            activity?.backup()
        }

        "restore_key" -> {
            activity?.restorePrompt()
        }

        "manage_data_key" -> {
            findNavController().navigate(R.id.navigation_manage_data)
        }

        "show_logcat_key" -> {
            val builder = androidx.appcompat.app.AlertDialog.Builder(context, R.style.AlertDialogCustom)
            val binding = com.lagradost.quicknovel.databinding.LogcatBinding.inflate(layoutInflater, null, false)
            builder.setView(binding.root)
            val dialog = builder.create()
            dialog.show()
            
            val logList = mutableListOf<String>()
            try {
                val process = Runtime.getRuntime().exec("logcat -d")
                val reader = BufferedReader(InputStreamReader(process.inputStream))
                reader.lineSequence().forEach { logList.add(it) }
            } catch (e: Exception) { com.lagradost.quicknovel.mvvm.logError(e) }
            
            binding.logcatRecyclerView.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
            binding.logcatRecyclerView.adapter = com.lagradost.quicknovel.ui.settings.LogcatAdapter().apply { submitList(logList) }
            binding.copyBtt.setOnClickListener { clipboardHelper(txt("Logcat"), logList.joinToString("\n")); dialog.dismissSafe(activity) }
            binding.clearBtt.setOnClickListener { Runtime.getRuntime().exec("logcat -c"); dialog.dismissSafe(activity) }
            binding.closeBtt.setOnClickListener { dialog.dismissSafe(activity) }
        }

        "plugin_sync_key" -> {
            // HOT-reloads plugins check
            ioSafe { PluginManager.loadAllPlugins(context); activity?.runOnUiThread { showToast("Plugins scanned & synced!") } }
        }

        "provider_apk_import_key" -> {
            providerApkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
        }

        "cloudflare_resolve_manual" -> {
            val apiNames = com.lagradost.quicknovel.util.Apis.apis.map { it.name }
            activity?.showDialog(apiNames, -1, getString(R.string.cloudflare_resolve_manual_title), true, {}) { index ->
                val api = com.lagradost.quicknovel.util.Apis.apis[index]
                ioSafe {
                    activity?.runOnUiThread { showToast("Starting Cloudflare WebView check for ${api.name}...") }
                    com.lagradost.quicknovel.network.WebViewResolver(
                        Regex(".^"),
                        userAgent = null,
                        useOkhttp = false,
                        additionalUrls = listOf(Regex("."))
                    ).resolveUsingWebView(api.mainUrl, showDialog = true)
                    activity?.runOnUiThread { showToast("Finished checking ${api.name}") }
                }
            }
        }

        "clear_cookies_key" -> {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            showToast("Network cookies cleared")
        }

        "card_border_style_picker" -> {
            val names = listOf("None", "Glow — soft accent halo", "Gradient — rotating sweep", "Neon — electric pulse")
            val values = listOf("none", "glow", "gradient", "neon")
            val current = sharedPrefs.getString(com.lagradost.quicknovel.ui.theme.VibePrefs.CARD_BORDER_STYLE, "none")
            activity?.showBottomDialog(names, values.indexOf(current).coerceAtLeast(0), "Card Border Style", false, {}) {
                sharedPrefs.edit().putString(com.lagradost.quicknovel.ui.theme.VibePrefs.CARD_BORDER_STYLE, values[it]).apply()
            }
        }

        "accent_gradient_end_color" -> {
            val currentArgb = sharedPrefs.getInt(com.lagradost.quicknovel.ui.theme.VibePrefs.ACCENT_GRADIENT_END_COLOR, 0xFF9C27B0.toInt())
            com.jaredrummler.android.colorpicker.ColorPickerDialog.newBuilder()
                .setColor(currentArgb)
                .setShowAlphaSlider(false)
                .setDialogTitle(R.string.primary_color_settings)
                .create()
                .also { dialog ->
                    dialog.setColorPickerDialogListener(object : com.jaredrummler.android.colorpicker.ColorPickerDialogListener {
                        override fun onColorSelected(dialogId: Int, color: Int) {
                            sharedPrefs.edit().putInt(com.lagradost.quicknovel.ui.theme.VibePrefs.ACCENT_GRADIENT_END_COLOR, color).apply()
                        }
                        override fun onDialogDismissed(dialogId: Int) {}
                    })
                    dialog.show(parentFragmentManager, "accent_gradient_color_picker")
                }
        }
    }
}

// Handles live preference slider changes

