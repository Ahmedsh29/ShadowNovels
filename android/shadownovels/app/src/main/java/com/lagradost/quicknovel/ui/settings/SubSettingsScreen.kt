package com.lagradost.quicknovel.ui.settings

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
@Composable
fun SubSettingsScreen(
    xmlRes: Int,
    iconRes: Int,
    titleRes: Int,
    onBack: () -> Unit,
    onPreferenceClick: (key: String) -> Unit,
    onPreferenceChange: (key: String, value: Any) -> Unit
) {
    val context = LocalContext.current
    val title = stringResource(id = titleRes)

    // Observe SharedPreferences
    val sharedPrefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var changeTrigger by remember { mutableStateOf(0) }

    // Watch folder pick (spec #48): SAF tree with persistable read permission.
    val watchFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            sharedPrefs.edit().putString(
                com.lagradost.quicknovel.shadowsync.FolderWatchWorker.PREF_URI, uri.toString()
            ).apply()
            com.lagradost.quicknovel.shadowsync.FolderWatchWorker.schedule(context)
            com.lagradost.quicknovel.shadowsync.FolderWatchWorker.enqueueOnce(context)
            changeTrigger++
        }
    }

    // Cache all preferences in memory, refreshed ONLY when changeTrigger is incremented.
    // This prevents slow disk lookups/mutex locking on sharedPrefs inside scrolling compositions!
    val cachedPrefs = remember(changeTrigger) {
        sharedPrefs.all.toMap()
    }

    // Unified helper to read preference values dynamically from memory cache
    fun getBoolean(key: String, default: Boolean): Boolean {
        return try {
            cachedPrefs[key] as? Boolean ?: default
        } catch (e: Exception) {
            default
        }
    }

    fun getInt(key: String, default: Int): Int {
        val raw = cachedPrefs[key] ?: return default
        if (raw is Int) return raw
        if (raw is Float) return raw.toInt()
        if (raw is Long) return raw.toInt()
        if (raw is String) return raw.toIntOrNull() ?: default
        return default
    }

    fun getString(key: String, default: String): String {
        return cachedPrefs[key] as? String ?: default
    }

    QuickNovelTheme {
        val imageUri = remember(cachedPrefs) { getString(context.getString(R.string.background_image_key), "") }
        val hasBackground = !imageUri.isNullOrBlank()
        val containerColor = if (hasBackground) Color.Transparent else MaterialTheme.colorScheme.background

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = iconRes),
                                contentDescription = title,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_baseline_arrow_back_24),
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                )
            },
            containerColor = containerColor,
            modifier = Modifier.fillMaxSize()
        ) { paddingValues ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Render specific section items based on xmlRes
                when (xmlRes) {
                    R.xml.settings_appearance -> {
                        subSettingsAppearanceItems(
                            sharedPrefs = sharedPrefs,
                            context = context,
                            getBoolean = { k, d -> getBoolean(k, d) },
                            getInt = { k, d -> getInt(k, d) },
                            getString = { k, d -> getString(k, d) },
                            onPreferenceClick = onPreferenceClick,
                            onPreferenceChange = onPreferenceChange,
                            bump = { changeTrigger++ }
                        )
                    }
                    R.xml.settings_vibe -> {
                        subSettingsVibeItems(
                            sharedPrefs = sharedPrefs,
                            context = context,
                            getBoolean = { k, d -> getBoolean(k, d) },
                            getInt = { k, d -> getInt(k, d) },
                            getString = { k, d -> getString(k, d) },
                            onPreferenceClick = onPreferenceClick,
                            onPreferenceChange = onPreferenceChange,
                            bump = { changeTrigger++ }
                        )
                    }
                    R.xml.settings_general -> {
                        subSettingsGeneralItems(
                            sharedPrefs = sharedPrefs,
                            context = context,
                            getBoolean = { k, d -> getBoolean(k, d) },
                            getInt = { k, d -> getInt(k, d) },
                            getString = { k, d -> getString(k, d) },
                            onPreferenceClick = onPreferenceClick,
                            onPreferenceChange = onPreferenceChange,
                            bump = { changeTrigger++ }
                        )
                    }
                    R.xml.settings_sync -> {
                        subSettingsSyncItems(
                            sharedPrefs = sharedPrefs,
                            context = context,
                            getBoolean = { k, d -> getBoolean(k, d) },
                            getInt = { k, d -> getInt(k, d) },
                            getString = { k, d -> getString(k, d) },
                            onPreferenceClick = onPreferenceClick,
                            onPreferenceChange = onPreferenceChange,
                            bump = { changeTrigger++ },
                            onWatchFolderClick = { watchFolderLauncher.launch(null) }
                        )
                    }
                    R.xml.settings_storage -> {
                        subSettingsStorageItems(
                            sharedPrefs = sharedPrefs,
                            context = context,
                            getBoolean = { k, d -> getBoolean(k, d) },
                            getInt = { k, d -> getInt(k, d) },
                            getString = { k, d -> getString(k, d) },
                            onPreferenceClick = onPreferenceClick,
                            onPreferenceChange = onPreferenceChange,
                            bump = { changeTrigger++ }
                        )
                    }
                    R.xml.settings_dev -> {
                        subSettingsDevItems(
                            sharedPrefs = sharedPrefs,
                            context = context,
                            getBoolean = { k, d -> getBoolean(k, d) },
                            getInt = { k, d -> getInt(k, d) },
                            getString = { k, d -> getString(k, d) },
                            onPreferenceClick = onPreferenceClick,
                            onPreferenceChange = onPreferenceChange,
                            bump = { changeTrigger++ }
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(80.dp)) }
            }
        }
    }
}

