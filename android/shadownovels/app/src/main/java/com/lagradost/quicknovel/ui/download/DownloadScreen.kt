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

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DownloadScreen(
    viewModel: DownloadViewModel,
    onBookClick: (ResultCached) -> Unit,
    onBookClickLoaded: (DownloadFragment.DownloadDataLoaded) -> Unit,
    onBookLongClick: (ResultCached) -> Unit,
    onBookLongClickLoaded: (DownloadFragment.DownloadDataLoaded) -> Unit,
    onImportEpubClick: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? android.app.Activity
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val pagerScrollJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }

    val isTactileEnabledState = rememberPreferenceBoolean("library_tactile_response", true)

    // Observe sorting, query, lists, categories
    // Observe sorting, query, lists, categories
    val cards by viewModel.cards.observeAsState(emptyList())
    val categories by viewModel.categories.observeAsState(emptyList<CategoryItem>())
    val pages by viewModel.pages.observeAsState(emptyList<com.lagradost.quicknovel.ui.download.Page>())
    val currentQuery by viewModel.searchQuery.observeAsState("")
    val isQuerying = currentQuery.isNotBlank()

    // Preferences & Layout modes
    val settings = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var isCompact by remember { mutableStateOf(settings.getBoolean("download_compact", false)) }
    var isBento3x3 by remember { mutableStateOf(settings.getBoolean("download_bento", false)) }
    var showToolsMenu by remember { mutableStateOf(false) }
    val navStyleState = rememberPreferenceString(context.getString(R.string.library_nav_style_key), "0")
    val isSwipeMode = navStyleState.value == "1"
    var isSwipingPage by remember { mutableStateOf(false) }
    var isScrollingList by remember { mutableStateOf(false) }

    // Hoist Noise texture states to the parent level to prevent per-card loading delays
    val performanceMode by rememberPreferenceBoolean(VibePrefs.PERFORMANCE_MODE_ENABLED, false)
    val isTactileEnabled = isTactileEnabledState.value && !performanceMode
    val aestheticPersonaEnabled by rememberPreferenceBoolean(VibePrefs.AESTHETIC_PERSONA_ENABLED, false)
    val noiseTextureEnabled by rememberPreferenceBoolean(VibePrefs.NOISE_TEXTURE_ENABLED, false)
    val noiseTextureIntensity by rememberPreferenceInt(VibePrefs.NOISE_TEXTURE_INTENSITY, 30)

    val isNoiseEnabled = !performanceMode && aestheticPersonaEnabled && noiseTextureEnabled
    val noiseIntensity = if (isNoiseEnabled) noiseTextureIntensity else 0
    var noiseBitmap by remember(noiseIntensity) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(noiseIntensity, isNoiseEnabled) {
        if (isNoiseEnabled && noiseIntensity > 0) {
            noiseBitmap = generateNoiseBitmap(noiseIntensity)
        } else {
            noiseBitmap = null
        }
    }

    // Dialog & Bottom Sheet triggers
    var showCategorySheet by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }

    // Set up tabs list directly from pages
    val allTabs = remember(pages) {
        pages?.map { page ->
            if (page.title == com.lagradost.quicknovel.ui.ReadType.NONE.name) {
                context.getString(R.string.title_download)
            } else {
                page.title
            }
        } ?: emptyList()
    }

    // Distribute cards per page directly from pages
    val cardsByPage = remember(pages) {
        val map = mutableMapOf<Int, List<Any>>()
        pages?.forEachIndexed { index, page ->
            map[index] = page.items
        }
        map
    }

    // ViewPager / HorizontalPager state
    val pagerState = rememberPagerState(pageCount = { allTabs.size })

    var activeTargetPage by remember { mutableStateOf(pagerState.currentPage) }
    LaunchedEffect(pagerState.currentPage) {
        activeTargetPage = pagerState.currentPage
    }

    val imageUri = remember(settings) { settings.getString(context.getString(R.string.background_image_key), null) }
    val hasBackground = !imageUri.isNullOrBlank()
    val containerColor = if (hasBackground) Color.Transparent else MaterialTheme.colorScheme.background

    Scaffold(
        modifier = Modifier
            .fillMaxSize(),
        containerColor = containerColor,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Transparent)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                DownloadImprintRow(
                    view = view, activity = activity, settings = settings, viewModel = viewModel,
                    isCompact = isCompact, onCompactChange = { isCompact = it },
                    isBento3x3 = isBento3x3, onBentoChange = { isBento3x3 = it },
                    showToolsMenu = showToolsMenu, onShowToolsMenuChange = { showToolsMenu = it },
                    onShowCategorySheet = { showCategorySheet = it }
                )

                DownloadMasthead(cardCount = cards.size)

                DownloadRuledSearchField(currentQuery = currentQuery, isQuerying = isQuerying, view = view, focusManager = focusManager, onSearch = { viewModel.search(it) })

                DownloadShelfLabels(
                    allTabs = allTabs, pagerState = pagerState, activeTargetPage = activeTargetPage,
                    onActiveTargetChange = { activeTargetPage = it }, view = view,
                    pagerScrollJob = pagerScrollJob, scope = scope
                )
            }
        },
        floatingActionButton = {
            Box(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp, end = 2.dp)
                    .size(48.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(percent = 50))
                    .clickable {
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        showSortSheet = true
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Sort,
                    contentDescription = "Sort the shelf",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    ) { innerPadding ->
        val bottomListPadding = 96.dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            // HorizontalPager hosting each Tab Content
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = if (allTabs.isNotEmpty()) allTabs.size else 0,
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds() // Crucial: clips all graphicsLayer translated pages to the viewport boundaries to prevent edge bleeding!
                    .lockGesturePriority(
                        enabled = isSwipeMode,
                        onHorizontalDragDetected = { isSwipingPage = true },
                        onVerticalDragDetected = { isScrollingList = true },
                        onRelease = {
                            isSwipingPage = false
                            isScrollingList = false
                        }
                    ),
                userScrollEnabled = isSwipeMode && !isScrollingList // Disable pager swipe when scrolling list
            ) { page ->
                DownloadPagerContent(
                    list = cardsByPage[page] ?: emptyList(),
                    isDownloadsPage = page == 0,
                    pagerState = pagerState,
                    isCompact = isCompact,
                    isBento3x3 = isBento3x3,
                    performanceMode = performanceMode,
                    aestheticPersonaEnabled = aestheticPersonaEnabled,
                    noiseBitmap = noiseBitmap,
                    page = page,
                    viewModel = viewModel,
                    isSwipingPage = isSwipingPage,
                    bottomListPadding = bottomListPadding,
                    isTactileEnabled = isTactileEnabled,
                    isNoiseEnabled = isNoiseEnabled,
                    onBookClick = onBookClick,
                    onBookClickLoaded = onBookClickLoaded,
                    onBookLongClick = onBookLongClick,
                    onBookLongClickLoaded = onBookLongClickLoaded,
                    onImportEpubClick = onImportEpubClick
                )
            }
            DownloadPillSlider(
                allTabs = allTabs,
                pagerState = pagerState,
                isSwipeMode = isSwipeMode,
                activeTargetPage = activeTargetPage,
                onActiveTargetChange = { activeTargetPage = it },
                view = view,
                pagerScrollJob = pagerScrollJob,
                scope = scope
            )
        }
    }

    DownloadShelfSheets(
        pagerState = pagerState,
        viewModel = viewModel,
        view = view,
        activity = activity,
        categories = categories,
        showSortSheet = showSortSheet,
        onShowSortSheetChange = { showSortSheet = it },
        showCategorySheet = showCategorySheet,
        onShowCategorySheetChange = { showCategorySheet = it }
    )
}
