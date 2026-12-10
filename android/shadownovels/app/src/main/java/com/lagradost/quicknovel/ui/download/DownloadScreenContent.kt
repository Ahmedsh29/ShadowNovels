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


@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun DownloadPagerContent(
    list: List<Any>,
    isDownloadsPage: Boolean,
    pagerState: androidx.compose.foundation.pager.PagerState,
    isCompact: Boolean,
    isBento3x3: Boolean,
    performanceMode: Boolean,
    aestheticPersonaEnabled: Boolean,
    noiseBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    page: Int,
    viewModel: DownloadViewModel,
    isSwipingPage: Boolean,
    bottomListPadding: androidx.compose.ui.unit.Dp,
    isTactileEnabled: Boolean,
    isNoiseEnabled: Boolean,
    onBookClick: (ResultCached) -> Unit,
    onBookClickLoaded: (DownloadFragment.DownloadDataLoaded) -> Unit,
    onBookLongClick: (ResultCached) -> Unit,
    onBookLongClickLoaded: (DownloadFragment.DownloadDataLoaded) -> Unit,
    onImportEpubClick: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Skip placement animation for the recency reorder that lands when
    // returning from the reader: animating heavy cards over the resume
    // reload burst drops frames (measured ~9-16% janky). List changes
    // while resumed (sort/search) still animate.
    var skipPlacement by remember { mutableStateOf(false) }
    val activity = context as? androidx.activity.ComponentActivity
    DisposableEffect(activity) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) skipPlacement = true
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(list) {
        if (skipPlacement) skipPlacement = false
    }
    val placementSpring = spring<androidx.compose.ui.unit.IntOffset>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )
    Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // Calculate current page position offset relative to focus point
                    val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                            
                    // Apply custom depth fade & parallax scaling
                    if (pageOffset < 0) {
                        // Outgoing page: shrinks (to 90% scale), fades out, moves slowly (20% speed)
                        val fraction = 1f + pageOffset // goes from 1 to 0
                        alpha = fraction.coerceIn(0f, 1f)
                                
                        val scale = 0.9f + (fraction * 0.1f).coerceIn(0f, 0.1f)
                        scaleX = scale
                        scaleY = scale
                                
                        // Cancel 80% of default horizontal translation to make it feel stationary/sinking
                        translationX = -pageOffset * size.width * 0.8f
                    } else {
                        // Incoming page: slides in over it normally, fading in, full scale
                        val fraction = 1f - pageOffset.coerceIn(0f, 1f) // goes from 0 to 1
                        alpha = fraction
                                
                        scaleX = 1f
                        scaleY = 1f
                                
                        // Standard sliding translation
                        translationX = 0f
                    }
                }
        ) {
            if (list.isEmpty()) {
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

            } else {
                androidx.compose.runtime.key(isCompact, isBento3x3) {
                    if (isCompact) {
                        val listState = rememberLazyListState()
                                
                        // Prefetch cover images of the upcoming 12 novels as the user scrolls
                        LaunchedEffect(listState.firstVisibleItemIndex) {
                            val totalItems = list.size
                            val startIndex = (listState.firstVisibleItemIndex + 8).coerceAtMost(totalItems)
                            val endIndex = (startIndex + 12).coerceAtMost(totalItems)
                            for (i in startIndex until endIndex) {
                                val card = list.getOrNull(i) ?: continue
                                val posterUrl = when (card) {
                                    is ResultCached -> card.poster
                                    is DownloadFragment.DownloadDataLoaded -> card.posterUrl
                                    else -> null
                                } ?: continue
                                val req = ImageRequest.Builder(context)
                                    .data(posterUrl)
                                    .size(360, 360)
                                    .allowHardware(true)
                                    .build()
                                coil3.SingletonImageLoader.get(context).enqueue(req)
                            }
                        }
                                
                        LazyColumn(
                            state = listState,
                            userScrollEnabled = !isSwipingPage,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomListPadding),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = list,
                                key = { card ->
                                    val id = when (card) {
                                        is ResultCached -> "cached_${card.id}"
                                        is DownloadFragment.DownloadDataLoaded -> "loaded_${card.id}"
                                        else -> card.hashCode()
                                    }
                                    "list_$id"
                                },
                                contentType = { card ->
                                    when (card) {
                                        is ResultCached -> "cached_card"
                                        is DownloadFragment.DownloadDataLoaded -> "loaded_card"
                                        else -> "generic_card"
                                    }
                                }
                            ) { card ->
                                val currentOnClick = remember(card, onBookClick, onBookClickLoaded) {
                                    {
                                        if (card is ResultCached) onBookClick(card)
                                        else if (card is DownloadFragment.DownloadDataLoaded) onBookClickLoaded(card)
                                    }
                                }
                                val currentOnLongClick = remember(card, onBookLongClick, onBookLongClickLoaded) {
                                    {
                                        if (card is ResultCached) onBookLongClick(card)
                                        else if (card is DownloadFragment.DownloadDataLoaded) onBookLongClickLoaded(card)
                                    }
                                }
                                val onPauseClick = remember(card, viewModel) {
                                    {
                                        if (card is DownloadFragment.DownloadDataLoaded) viewModel.pause(card)
                                    }
                                }
                                val onResumeClick = remember(card, viewModel) {
                                    {
                                        if (card is DownloadFragment.DownloadDataLoaded) viewModel.resume(card)
                                    }
                                }
                                val onRefreshClick = remember(card, viewModel) {
                                    {
                                        if (card is DownloadFragment.DownloadDataLoaded) viewModel.refreshCard(card)
                                    }
                                }
                                val onDeleteClick = remember(card, viewModel) {
                                    {
                                        if (card is DownloadFragment.DownloadDataLoaded) {
                                            viewModel.deleteAlert(card)
                                        } else if (card is ResultCached) {
                                            viewModel.deleteAlert(card)
                                        }
                                    }
                                }

                                CompactCardItem(
                                    card = card,
                                    isTactileEnabled = isTactileEnabled,
                                    onClick = currentOnClick,
                                    onLongClick = currentOnLongClick,
                                    onPauseClick = onPauseClick,
                                    onResumeClick = onResumeClick,
                                    onRefreshClick = onRefreshClick,
                                    onDeleteClick = onDeleteClick,
                                    modifier = if (skipPlacement) Modifier else Modifier.animateItemPlacement(placementSpring)
                                )
                            }
                            // An empty slot at the end of the shelf.
                            if (isDownloadsPage) {
                                item(key = "import_item_column") {
                                    AddBookSlotCompact(onClick = onImportEpubClick)
                                }
                            }
                        }
                    } else {
                        // Grid layout (Pinterest/Bento style)
                        val totalCount = list.size + (if (isDownloadsPage) 1 else 0)
                        val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                                
                        // Prefetch cover images of the upcoming 18 novels as the user scrolls
                        LaunchedEffect(gridState.firstVisibleItemIndex) {
                            val totalItems = list.size
                            val startIndex = (gridState.firstVisibleItemIndex + 12).coerceAtMost(totalItems)
                            val endIndex = (startIndex + 18).coerceAtMost(totalItems)
                            for (i in startIndex until endIndex) {
                                val card = list.getOrNull(i) ?: continue
                                val posterUrl = when (card) {
                                    is ResultCached -> card.poster
                                    is DownloadFragment.DownloadDataLoaded -> card.posterUrl
                                    else -> null
                                } ?: continue
                                val req = ImageRequest.Builder(context)
                                    .data(posterUrl)
                                    .size(360, 360)
                                    .allowHardware(true)
                                    .build()
                                coil3.SingletonImageLoader.get(context).enqueue(req)
                            }
                        }

                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(3),
                            userScrollEnabled = !isSwipingPage,
                            modifier = Modifier
                                .fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomListPadding),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(
                                items = list,
                                key = { _, card ->
                                    val id = when (card) {
                                        is ResultCached -> "cached_${card.id}"
                                        is DownloadFragment.DownloadDataLoaded -> "loaded_${card.id}"
                                        else -> card.hashCode()
                                    }
                                    if (isBento3x3) "bento_$id" else "normal_$id"
                                },
                                span = { index, _ ->
                                    val spanSize = if (isBento3x3) {
                                        when (index % 7) {
                                            0, 5 -> 2
                                            else -> 1
                                        }
                                    } else 1
                                    GridItemSpan(spanSize)
                                },
                                contentType = { _, card ->
                                    when (card) {
                                        is ResultCached -> "cached_grid"
                                        is DownloadFragment.DownloadDataLoaded -> "loaded_grid"
                                        else -> "generic_grid"
                                    }
                                }
                            ) { index, card ->
                                val spanSize = if (isBento3x3) {
                                    when (index % 7) {
                                        0, 5 -> 2
                                        else -> 1
                                    }
                                } else 1
                                val currentOnClick = remember(card, onBookClick, onBookClickLoaded) {
                                    {
                                        if (card is ResultCached) onBookClick(card)
                                        else if (card is DownloadFragment.DownloadDataLoaded) onBookClickLoaded(card)
                                    }
                                }
                                val currentOnLongClick = remember(card, onBookLongClick, onBookLongClickLoaded) {
                                    {
                                        if (card is ResultCached) onBookLongClick(card)
                                        else if (card is DownloadFragment.DownloadDataLoaded) onBookLongClickLoaded(card)
                                    }
                                }
                                GridCardItem(
                                    card = card,
                                    isBento = isBento3x3,
                                    span = spanSize,
                                    isTactileEnabled = isTactileEnabled,
                                    noiseBitmap = noiseBitmap,
                                    isNoiseEnabled = isNoiseEnabled,
                                    onClick = currentOnClick,
                                    onLongClick = currentOnLongClick,
                                    modifier = if (skipPlacement) Modifier else Modifier.animateItemPlacement(placementSpring)
                                )
                            }
                            if (isDownloadsPage) {
                                item(key = if (isBento3x3) "import_item_bento" else "import_item_normal", span = { GridItemSpan(1) }) {
                                    AddBookSlot(
                                        onClick = onImportEpubClick,
                                        modifier = if (skipPlacement) Modifier else Modifier.animateItemPlacement(placementSpring)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
}
