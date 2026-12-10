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


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactCardItem(
    card: Any,
    isTactileEnabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }

    val title = remember(card) {
        when (card) {
            is ResultCached -> card.name
            is DownloadFragment.DownloadDataLoaded -> card.name
            else -> ""
        }
    }

    val posterUrl = remember(card) {
        when (card) {
            is ResultCached -> card.poster
            is DownloadFragment.DownloadDataLoaded -> card.posterUrl
            else -> ""
        }
    }

    val progressText = remember(card) {
        when (card) {
            is ResultCached -> {
                ""
            }
            is DownloadFragment.DownloadDataLoaded -> {
                "${card.downloadedCount}/${card.downloadedTotal}${if (card.ETA == "") "" else " - ${card.ETA}"}"
            }
            else -> ""
        }
    }

    val diffCount = remember(card, com.lagradost.quicknovel.DataStore.mutationCounter.value) {
        if (card is DownloadFragment.DownloadDataLoaded) {
            val realReadCount = com.lagradost.quicknovel.BaseApplication.getKey<Int>(
                com.lagradost.quicknovel.EPUB_CURRENT_POSITION,
                card.name
            )?.let { it + 1 } ?: 0
            (card.downloadedCount - realReadCount).coerceAtLeast(0).toInt()
        } else {
            0
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    onClick()
                },
                onLongClick = {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    onLongClick()
                }
            )
            .tactileResponse(isTactileEnabled, interactionSource)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Thumbnail
        Box(
            modifier = Modifier
                .size(width = 52.dp, height = 74.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                .clickable {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    onLongClick()
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            AsyncImage(
                model = rememberImageRequest(data = card),
                contentDescription = null,
                imageLoader = SingletonImageLoader.get(LocalContext.current),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            if (diffCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(percent = 50))
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "+$diffCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold,
                        fontSize = 8.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(14.dp))

        // Titles and reading progress status
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            val counts = remember(card, com.lagradost.quicknovel.DataStore.mutationCounter.value) {
                when (card) {
                    is ResultCached -> {
                        card.lastChapterRead to card.currentTotalChapters
                    }
                    is DownloadFragment.DownloadDataLoaded -> {
                        val realReadCount = com.lagradost.quicknovel.BaseApplication.getKey<Int>(
                            com.lagradost.quicknovel.EPUB_CURRENT_POSITION,
                            card.name
                        )?.let { it + 1 } ?: 0
                        realReadCount to card.downloadedTotal.toInt()
                    }
                    else -> 0 to 0
                }
            }
            val (readCount, totalCount) = counts

            Spacer(modifier = Modifier.height(4.dp))

            val progressTextToShow = remember(readCount, totalCount) {
                if (totalCount > 0) {
                    "$readCount / $totalCount chapters read"
                } else if (readCount > 0) {
                    "$readCount chapters read"
                } else {
                    "Not started reading"
                }
            }

            Text(
                text = progressTextToShow,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )

            if (card is DownloadFragment.DownloadDataLoaded && progressText.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                val badgeColor = when (card.state) {
                    DownloadState.IsDownloading -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                    DownloadState.IsPaused, DownloadState.IsStopped -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                    DownloadState.IsDone -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                }

                val textTint = when (card.state) {
                    DownloadState.IsDownloading -> MaterialTheme.colorScheme.onSurfaceVariant
                    DownloadState.IsPaused, DownloadState.IsStopped -> MaterialTheme.colorScheme.secondary
                    DownloadState.IsDone -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.70f)
                }

                val showDownloadBadge = card.generating ||
                    card.state == DownloadState.IsDownloading ||
                    card.state == DownloadState.IsPaused ||
                    card.state == DownloadState.IsPending ||
                    card.state == DownloadState.IsStopped ||
                    (card.downloadedTotal > 0 && card.downloadedCount < card.downloadedTotal)

                if (showDownloadBadge) {
                    Box(
                        modifier = Modifier
                            .background(badgeColor, RoundedCornerShape(percent = 50))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (card.downloadedTotal > 0) "$progressText chapters" else "Working…",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = textTint,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else if (totalCount > 0) {
                    Text(
                        text = "$readCount / $totalCount chapters read",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Reading progress indicator
            val progressFraction = remember(readCount, totalCount) {
                if (totalCount > 0) readCount.toFloat() / totalCount.toFloat() else 0.0f
            }
            if (progressFraction > 0f) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .height(2.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                    trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                )
            }

            // Downloading status progress bar (secondary color)
            if (card is DownloadFragment.DownloadDataLoaded) {
                val showProgressbar = card.generating || (card.downloadedCount < card.downloadedTotal)
                if (showProgressbar) {
                    Spacer(modifier = Modifier.height(6.dp))
                    if (card.generating) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = MaterialTheme.colorScheme.secondary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    } else {
                        val dlProgress = if (card.downloadedTotal > 0) card.downloadedCount.toFloat() / card.downloadedTotal.toFloat() else 0.0f
                        LinearProgressIndicator(
                            progress = { dlProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = MaterialTheme.colorScheme.secondary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Action Buttons (Pause / Resume / Delete)
        if (card is DownloadFragment.DownloadDataLoaded) {
            val isDoneByCount = card.downloadedCount >= card.downloadedTotal && card.downloadedTotal > 0
            val realState = if (isDoneByCount && card.state != DownloadState.IsDownloading) DownloadState.IsDone else card.state

            val iconRes = when (realState) {
                DownloadState.IsDownloading -> Icons.Default.Pause
                DownloadState.IsPaused -> Icons.Default.PlayArrow
                DownloadState.IsStopped -> Icons.Default.Refresh
                DownloadState.IsFailed -> Icons.Default.Refresh
                DownloadState.IsDone -> Icons.Default.CheckCircle
                DownloadState.IsPending -> Icons.Default.Refresh
                DownloadState.Nothing -> Icons.Default.Refresh
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Action: Pause / Resume / Refresh
                IconButton(onClick = {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    when (realState) {
                        DownloadState.IsDownloading -> onPauseClick()
                        DownloadState.IsPaused -> onResumeClick()
                        DownloadState.IsStopped -> onResumeClick()
                        DownloadState.IsFailed -> onResumeClick()
                        DownloadState.IsPending -> {}
                        DownloadState.IsDone -> onRefreshClick()
                        else -> onRefreshClick()
                    }
                }) {
                    Icon(
                        imageVector = iconRes,
                        contentDescription = "Status action",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }

                // Delete Trash Alert
                IconButton(onClick = {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    onDeleteClick()
                }) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        } else if (card is ResultCached) {
            IconButton(onClick = {
                view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                onDeleteClick()
            }) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete bookmark",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}


