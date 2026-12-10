package com.lagradost.quicknovel.ui.settings
import androidx.compose.foundation.lazy.LazyListScope

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.preference.PreferenceManager
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ui.theme.QuickNovelTheme
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.ui.theme.VibePrefs
import com.lagradost.quicknovel.ui.theme.rememberAccentGradientBrush
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView

@OptIn(ExperimentalMaterial3Api::class)

internal fun LazyListScope.subSettingsGeneralItems(
    sharedPrefs: android.content.SharedPreferences,
    context: android.content.Context,
    getBoolean: (String, Boolean) -> Boolean,
    getInt: (String, Int) -> Int,
    getString: (String, String) -> String,
    onPreferenceClick: (String) -> Unit,
    onPreferenceChange: (String, Any) -> Unit,
    bump: () -> Unit
) {
        // ─── Reader / General Settings Category ───
        item { PreferenceHeader("General preferences") }

        item {
            ActionPreferenceCard(
                title = "App Display Language",
                summary = "Change the application display language",
                iconRes = R.drawable.ic_baseline_language_24,
                onClick = { onPreferenceClick("locale_key") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Book Rating Format",
                summary = if (getString("rating_format", "star") == "star") "Star (1-5)" else "Decimal (1-10)",
                iconRes = R.drawable.ic_baseline_star_24,
                onClick = { onPreferenceClick("rating_format") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Library Display Mode",
                summary = if (getString("download_format", "list") == "list") "List View" else "Grid View",
                iconRes = R.drawable.ic_baseline_grid_view_24,
                onClick = { onPreferenceClick("download_format") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Library Navigation Style",
                summary = if (getString("library_nav_style", "0") == "0") "Pill Drawer" else "Swipe View",
                iconRes = R.drawable.ic_baseline_edit_24,
                onClick = { onPreferenceClick("library_nav_style") }
            )
        }

        item {
            SwitchPreferenceCard(
                title = "Show app updates",
                summary = "Automatically search for new updates on start",
                checked = getBoolean("auto_update", true),
                iconRes = R.drawable.ic_baseline_notifications_active_24,
                onCheckedChange = { checked ->
                    sharedPrefs.edit().putBoolean("auto_update", checked).apply()
                    onPreferenceChange("auto_update", checked)
                    bump()
                }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Updates Check Interval",
                summary = getIntervalLabel(getString("updates_sync_interval", "12")),
                iconRes = R.drawable.ic_baseline_autorenew_24,
                onClick = { onPreferenceClick("updates_sync_interval") }
            )
        }

        item {
            SwitchPreferenceCard(
                title = "Remove Bloat",
                summary = "Removes the title and translator from all pages, will cause longer generation time",
                checked = getBoolean("remove_bloat_key", true),
                iconRes = R.drawable.ic_baseline_delete_outline_24,
                onCheckedChange = { checked ->
                    sharedPrefs.edit().putBoolean("remove_bloat_key", checked).apply()
                    onPreferenceChange("remove_bloat_key", checked)
                    bump()
                }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Check for Update",
                summary = "Force scan GitHub for newer versions of the app",
                iconRes = R.drawable.ic_baseline_system_update_24,
                onClick = { onPreferenceClick("manual_check_update") }
            )
        }
}

internal fun LazyListScope.subSettingsStorageItems(
    sharedPrefs: android.content.SharedPreferences,
    context: android.content.Context,
    getBoolean: (String, Boolean) -> Boolean,
    getInt: (String, Int) -> Int,
    getString: (String, String) -> String,
    onPreferenceClick: (String) -> Unit,
    onPreferenceChange: (String, Any) -> Unit,
    bump: () -> Unit
) {
        // ─── Storage Settings Category ───
        item { PreferenceHeader("Backup & storage locations") }

        item {
            ActionPreferenceCard(
                title = "Download path",
                summary = getString("download_path_pref", "Downloads/Epub"),
                iconRes = R.drawable.netflix_download,
                onClick = { onPreferenceClick("download_path_key") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Backup data",
                summary = "Backup your library and settings locally",
                iconRes = R.drawable.baseline_save_as_24,
                onClick = { onPreferenceClick("backup_key") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Restore settings",
                summary = "Restore data from local backup file",
                iconRes = R.drawable.baseline_restore_page_24,
                onClick = { onPreferenceClick("restore_key") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Manage Notes & Aliases",
                summary = "View and delete saved notes and character renames",
                iconRes = R.drawable.ic_baseline_collections_bookmark_24,
                onClick = { onPreferenceClick("manage_data_key") }
            )
        }
}

internal fun LazyListScope.subSettingsDevItems(
    sharedPrefs: android.content.SharedPreferences,
    context: android.content.Context,
    getBoolean: (String, Boolean) -> Boolean,
    getInt: (String, Int) -> Int,
    getString: (String, String) -> String,
    onPreferenceClick: (String) -> Unit,
    onPreferenceChange: (String, Any) -> Unit,
    bump: () -> Unit
) {
        // ─── Advanced Developer Settings Category ───
        item { PreferenceHeader("Diagnostics & system overrides") }

        item {
            ActionPreferenceCard(
                title = "Show Logcat 🐈",
                summary = "View and copy real-time debug output logs",
                iconRes = R.drawable.baseline_description_24,
                onClick = { onPreferenceClick("show_logcat_key") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Check for Plugin Updates",
                summary = "Download and update novel providers from GitHub",
                iconRes = R.drawable.ic_baseline_autorenew_24,
                onClick = { onPreferenceClick("plugin_sync_key") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Import Provider APK",
                summary = "Pick a provider APK file directly — bypass GitHub sync",
                iconRes = R.drawable.ic_baseline_add_24,
                onClick = { onPreferenceClick("provider_apk_import_key") }
            )
        }

        item {
            SwitchPreferenceCard(
                title = "Automatic Cloudflare Solving",
                summary = "Automatically attempt to solve Cloudflare challenges using WebView",
                checked = getBoolean("cloudflare_auto_solve", false),
                iconRes = R.drawable.ic_baseline_cloud_24,
                onCheckedChange = { checked ->
                    sharedPrefs.edit().putBoolean("cloudflare_auto_solve", checked).apply()
                    onPreferenceChange("cloudflare_auto_solve", checked)
                    bump()
                }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Resolve Cloudflare Challenge",
                summary = "Manually open a WebView to solve a challenge for a specific site",
                iconRes = R.drawable.ic_baseline_public_24,
                onClick = { onPreferenceClick("cloudflare_resolve_manual") }
            )
        }

        item {
            ActionPreferenceCard(
                title = "Clear Network Cookies",
                summary = "Removes all stored Cloudflare and site cookies",
                iconRes = R.drawable.ic_baseline_warning_24,
                onClick = { onPreferenceClick("clear_cookies_key") }
            )
        }
}
