package com.lagradost.quicknovel.ui.download

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.platform.LocalViewConfiguration
import kotlin.math.abs
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import coil3.compose.AsyncImage
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lagradost.quicknovel.DownloadState
import com.lagradost.quicknovel.MainActivity
import com.lagradost.quicknovel.MainActivity.Companion.navigate
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ui.ReadType
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.ui.theme.PressEyebrow
import com.lagradost.quicknovel.ui.theme.rememberImageRequest
import com.lagradost.quicknovel.util.ResultCached
import kotlinx.coroutines.launch
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.LocalIndication
import androidx.compose.ui.graphics.luminance
import com.lagradost.quicknovel.ui.theme.coverAuraGlow
import com.lagradost.quicknovel.ui.theme.extractAuraColor
import com.lagradost.quicknovel.ui.theme.rememberAuraEnabled
import com.lagradost.quicknovel.ui.theme.VibePrefs
import com.lagradost.quicknovel.ui.theme.generateNoiseBitmap
import com.lagradost.quicknovel.ui.theme.noiseTextureOverlay
import com.lagradost.quicknovel.ui.theme.rememberPreferenceInt
import androidx.compose.ui.graphics.SolidColor
import coil3.request.allowHardware
import androidx.compose.ui.graphics.ImageBitmap


@Composable
internal fun DownloadImprintRow(
    view: android.view.View,
    activity: android.app.Activity?,
    settings: android.content.SharedPreferences,
    viewModel: DownloadViewModel,
    isCompact: Boolean,
    onCompactChange: (Boolean) -> Unit,
    isBento3x3: Boolean,
    onBentoChange: (Boolean) -> Unit,
    showToolsMenu: Boolean,
    onShowToolsMenuChange: (Boolean) -> Unit,
    onShowCategorySheet: (Boolean) -> Unit
) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SHADOWNOVELS",
                style = PressEyebrow,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.width(9.dp))
            Box(
                modifier = Modifier
                    .width(26.dp)
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline)
            )
            Spacer(modifier = Modifier.weight(1f))

            ModernIconButton(
                icon = if (isCompact) Icons.Default.GridView else Icons.Default.ViewAgenda,
                contentDescription = "Toggle grid or list",
                isActive = isCompact,
                onClick = {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    val nextVal = !isCompact
                    onCompactChange(nextVal)
                    settings.edit().putBoolean("download_compact", nextVal).apply()
                }
            )

            ModernIconButton(
                icon = Icons.Default.History,
                contentDescription = "Reading history",
                isActive = false,
                onClick = {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    activity.navigate(R.id.navigation_history)
                },
                modifier = Modifier.padding(start = 6.dp)
            )

            ModernIconButton(
                icon = Icons.Default.Settings,
                contentDescription = "Settings",
                isActive = false,
                onClick = {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    activity.navigate(R.id.navigation_settings)
                },
                modifier = Modifier.padding(start = 6.dp)
            )

            // The shelf tools that used to sit in a second toolbar row.
            Box {
                ModernIconButton(
                    icon = Icons.Default.MoreVert,
                    contentDescription = "Shelf tools",
                    isActive = showToolsMenu,
                    onClick = {
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        onShowToolsMenuChange(true)
                    },
                    modifier = Modifier.padding(start = 6.dp)
                )

                DropdownMenu(
                    expanded = showToolsMenu,
                    onDismissRequest = { onShowToolsMenuChange(false) }
                ) {
                    DropdownMenuItem(
                        text = { Text("Dense shelf", style = MaterialTheme.typography.bodyMedium) },
                        onClick = {
                            onShowToolsMenuChange(false)
                            val nextBento = !isBento3x3
                            onBentoChange(nextBento)
                            settings.edit().putBoolean("download_bento", nextBento).apply()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Rescan shelf", style = MaterialTheme.typography.bodyMedium) },
                        onClick = {
                            onShowToolsMenuChange(false)
                            viewModel.loadAllData(true)
                            com.lagradost.quicknovel.CommonActivity.showToast(activity, "Rescanning the shelf…")
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Shelf labels", style = MaterialTheme.typography.bodyMedium) },
                        onClick = {
                            onShowToolsMenuChange(false)
                            onShowCategorySheet(true)
                        }
                    )
                }
            }
        }
}

@Composable
internal fun DownloadMasthead(cardCount: Int) {
    val context = androidx.compose.ui.platform.LocalContext.current
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(52.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = context.getString(R.string.title_download).lowercase().replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.headlineLarge.copy(
                        letterSpacing = (-0.5).sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "keep reading where you left off",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box(
                modifier = Modifier
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = cardCount.toString().padStart(2, '0'),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "VOL.",
                        style = PressEyebrow.copy(fontSize = 8.sp, letterSpacing = 1.2.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline)
        )
}

@Composable
internal fun DownloadRuledSearchField(
    currentQuery: String,
    isQuerying: Boolean,
    view: android.view.View,
    focusManager: androidx.compose.ui.focus.FocusManager,
    onSearch: (String) -> Unit
) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            androidx.compose.foundation.text.BasicTextField(
                value = currentQuery,
                onValueChange = { onSearch(it) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onBackground
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.onBackground),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (currentQuery.isEmpty()) {
                            Text(
                                text = "Search this shelf",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                        innerTextField()
                    }
                }
            )
            if (isQuerying) {
                IconButton(onClick = {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    onSearch("")
                }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline)
        )
}

@Composable
internal fun DownloadShelfLabels(
    allTabs: List<String>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    activeTargetPage: Int,
    onActiveTargetChange: (Int) -> Unit,
    view: android.view.View,
    pagerScrollJob: Array<kotlinx.coroutines.Job?>,
    scope: kotlinx.coroutines.CoroutineScope
) {
        // ── Shelf labels: underlined text, sliding ink rule ─────────
        if (allTabs.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                allTabs.forEachIndexed { index, tabName ->
                    val isSelected = pagerState.currentPage == index

                    val labelColor by animateColorAsState(
                        targetValue = if (isSelected)
                            MaterialTheme.colorScheme.onBackground
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(durationMillis = 220),
                        label = "shelfLabelColor"
                    )
                    val ruleAlpha by animateFloatAsState(
                        targetValue = if (isSelected) 1f else 0f,
                        animationSpec = tween(durationMillis = 220),
                        label = "shelfLabelRule"
                    )

                    Column(
                        modifier = Modifier
                            .clickable {
                                if (activeTargetPage != index) {
                                    onActiveTargetChange(index)
                                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                    pagerScrollJob[0]?.cancel()
                                    pagerScrollJob[0] = scope.launch {
                                        pagerState.animateScrollToPage(
                                            page = index,
                                            animationSpec = spring(
                                                dampingRatio = 0.9f,
                                                stiffness = 700f
                                            )
                                        )
                                    }
                                }
                            }
                            // Symmetric horizontal padding (11dp each side; first
                            // label flush to the trim): the gap is shared around
                            // each word instead of trailing-only after it.
                            .padding(
                                start = if (index == 0) 0.dp else 11.dp,
                                end = 11.dp,
                                top = 12.dp,
                                bottom = 2.dp
                            ),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Text(
                            text = tabName.uppercase(),
                            style = PressEyebrow.copy(
                                fontSize = 11.sp,
                                letterSpacing = 1.5.sp
                            ),
                            color = labelColor
                        )
                        Spacer(modifier = Modifier.height(7.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(
                                    MaterialTheme.colorScheme.onBackground.copy(alpha = ruleAlpha)
                                )
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                    }
                }
                // Room to scroll the last label clear of the trim.
                Spacer(modifier = Modifier.width(6.dp))
            }
        }
}

@Composable
internal fun DownloadEmptyShelf(isDownloadsPage: Boolean, onImportEpubClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (isDownloadsPage) "THE SHELF IS EMPTY" else "NO PLATES HERE",
                style = PressEyebrow,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = if (isDownloadsPage)
                    "Nothing has been printed yet.\nImport an EPUB or PDF to begin."
                else
                    "This label holds no books yet.",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(26.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline)
            )
            Spacer(modifier = Modifier.height(22.dp))
            if (isDownloadsPage) {
                Box(modifier = Modifier.width(150.dp)) {
                    AddBookSlot(onClick = onImportEpubClick)
                }
            }
        }
    }
}
