package com.lagradost.quicknovel.ui.settings

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.shadowsync.FolderWatchWorker
import com.lagradost.quicknovel.shadowsync.FontSync
import com.lagradost.quicknovel.shadowsync.HighlightExport
import com.lagradost.quicknovel.shadowsync.HighlightSync
import com.lagradost.quicknovel.shadowsync.ShadowSync
import com.lagradost.quicknovel.shadowsync.ShadowSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun LazyListScope.subSettingsSyncItems(
    sharedPrefs: SharedPreferences,
    context: Context,
    getBoolean: (String, Boolean) -> Boolean,
    getInt: (String, Int) -> Int,
    getString: (String, String) -> String,
    onPreferenceClick: (String) -> Unit,
    onPreferenceChange: (String, Any) -> Unit,
    bump: () -> Unit,
    onWatchFolderClick: () -> Unit
) {
    item { PreferenceHeader("PC companion") }

    item {
        SwitchPreferenceCard(
            title = "PC sync",
            summary = "Sync reading position and books with the ShadowNovels PC companion over LAN, including automatic sync when connectivity returns",
            checked = getBoolean("shadow_sync_enabled", false),
            iconRes = R.drawable.ic_shadow_mark_24,
            onCheckedChange = { checked ->
                sharedPrefs.edit().putBoolean("shadow_sync_enabled", checked).apply()
                if (checked) {
                    ShadowSyncWorker.schedule(context)
                    ShadowSyncWorker.enqueueReconnectSync(context)
                } else {
                    ShadowSyncWorker.cancel(context)
                }
                onPreferenceChange("shadow_sync_enabled", checked)
                bump()
            }
        )
    }

    item {
        ActionPreferenceCard(
            title = "PC companion URL",
            summary = getString("shadow_pc_sync_url", "").ifBlank { "Example: http://192.168.x.x:8765" },
            iconRes = R.drawable.ic_baseline_language_24,
            onClick = { onPreferenceClick("shadow_pc_sync_url") }
        )
    }

    item {
        ActionPreferenceCard(
            title = "PC pairing token",
            summary = if (ShadowSync.pcToken(context).isNotBlank()) {
                "Set — sent with every PC sync request"
            } else {
                "Not set — scan the PC QR or paste the token from 'Connect phone'"
            },
            iconRes = R.drawable.ic_shadow_mark_24,
            onClick = { onPreferenceClick("shadow_pc_sync_token") }
        )
    }

    item {
        ActionPreferenceCard(
            title = "Scan QR to connect",
            summary = "Scan the QR code shown on the PC companion",
            iconRes = R.drawable.ic_baseline_language_24,
            onClick = { onPreferenceClick("shadow_sync_scan_qr") }
        )
    }

    item {
        ActionPreferenceCard(
            title = "Test PC connection",
            summary = "Check whether the PC companion is reachable on this network",
            iconRes = R.drawable.ic_baseline_autorenew_24,
            onClick = { onPreferenceClick("shadow_sync_test") }
        )
    }

    item {
        ActionPreferenceCard(
            title = "Sync books with PC",
            summary = "Upload phone EPUBs to the PC and download new PC books (series folders stay a single book)",
            iconRes = R.drawable.ic_baseline_arrow_downward_24,
            onClick = { onPreferenceClick("shadow_sync_upload_books") }
        )
    }

    item { PreferenceHeader("Status") }

    item {
        val lastAt = sharedPrefs.getLong(ShadowSync.PREF_LAST_SYNC_AT, 0L)
        val lastOk = sharedPrefs.getBoolean(ShadowSync.PREF_LAST_SYNC_OK, false)
        val lastMsg = sharedPrefs.getString(ShadowSync.PREF_LAST_SYNC_MSG, null)
        val timeText = if (lastAt > 0L) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(lastAt))
        } else null
        ActionPreferenceCard(
            title = "Last sync",
            summary = when {
                lastMsg == null -> "No sync yet"
                lastOk -> "OK · $lastMsg" + (timeText?.let { " · $it" } ?: "")
                else -> "Failed · $lastMsg" + (timeText?.let { " · $it" } ?: "")
            },
            iconRes = R.drawable.ic_shadow_mark_24,
            onClick = { onPreferenceClick("shadow_sync_now") }
        )
    }

    item {
        ActionPreferenceCard(
            title = "Progress backups",
            summary = "Restore reading progress from a PC snapshot",
            iconRes = R.drawable.ic_shadow_mark_24,
            onClick = { onPreferenceClick("shadow_progress_backups") }
        )
    }

    item {
        ActionPreferenceCard(
            title = "Export highlights",
            summary = "Share all highlights as a markdown file",
            iconRes = R.drawable.ic_shadow_mark_24,
            onClick = {
                val md = HighlightExport.allHighlightsToMarkdown(
                    HighlightSync.loadLocal(context).values.toList()
                )
                if (md.isBlank()) {
                    Toast.makeText(context, "No highlights to export", Toast.LENGTH_SHORT).show()
                } else {
                    HighlightExport.shareMarkdown(context, md)
                }
            }
        )
    }

    item {
        var sending by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        ActionPreferenceCard(
            title = "Send fonts to PC",
            summary = if (sending) "Sending…" else "Upload this phone's custom fonts to the PC companion",
            iconRes = R.drawable.ic_shadow_mark_24,
            onClick = {
                if (!sending) {
                    sending = true
                    scope.launch {
                        val pushed = withContext(Dispatchers.IO) { FontSync.pushFonts(context) }
                        sending = false
                        Toast.makeText(
                            context,
                            if (pushed > 0) "$pushed font(s) sent to PC" else "No new fonts to send",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        )
    }

    item { PreferenceHeader("Watch folder") }

    item {
        val watchUri = getString(FolderWatchWorker.PREF_URI, "")
        var pending by remember { mutableIntStateOf(0) }
        LaunchedEffect(watchUri) {
            pending = if (watchUri.isBlank()) 0 else withContext(Dispatchers.IO) {
                FolderWatchWorker.pendingImportCount(context)
            }
        }
        val folderName = remember(watchUri) {
            if (watchUri.isBlank()) null else runCatching {
                DocumentFile.fromTreeUri(context, Uri.parse(watchUri))?.name
            }.getOrNull()
        }
        ActionPreferenceCard(
            title = "Watch folder",
            summary = when {
                watchUri.isBlank() -> "Not set — EPUBs dropped in a folder import automatically"
                else -> (folderName ?: "Folder set") +
                    if (pending > 0) " · $pending importing…" else " · new EPUBs import automatically"
            },
            iconRes = R.drawable.ic_shadow_mark_24,
            onClick = onWatchFolderClick
        )
    }

    if (getString(FolderWatchWorker.PREF_URI, "").isNotBlank()) {
        item {
            ActionPreferenceCard(
                title = "Stop watching folder",
                summary = "Books already imported stay in your library",
                iconRes = R.drawable.ic_shadow_mark_24,
                onClick = {
                    sharedPrefs.edit().remove(FolderWatchWorker.PREF_URI).apply()
                    FolderWatchWorker.cancel(context)
                    bump()
                }
            )
        }
    }
}
