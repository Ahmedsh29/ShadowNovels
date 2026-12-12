package com.lagradost.quicknovel.ui.result

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.request.bitmapConfig
import com.lagradost.quicknovel.BaseApplication
import com.lagradost.quicknovel.ChapterData
import com.lagradost.quicknovel.DOWNLOAD_SETTINGS
import com.lagradost.quicknovel.EPUB_CURRENT_POSITION_READ_AT
import com.lagradost.quicknovel.LoadResponse
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.RESULT_BOOKMARK_STATE
import com.lagradost.quicknovel.StreamResponse
import com.lagradost.quicknovel.mvvm.Resource
import com.lagradost.quicknovel.ui.download.CategoryItem
import com.lagradost.quicknovel.ui.download.DownloadViewModel
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.ui.theme.rememberImageRequest
import com.lagradost.quicknovel.ui.theme.rememberAccentGradientBrush
import com.lagradost.quicknovel.ui.ReadType
import com.lagradost.quicknovel.util.SettingsHelper.getRating

// ─── Hero dimensions ──────────────────────────────────────────────────────────
internal val HERO_HEIGHT  = 380.dp
internal val CARD_OVERLAP = 0.dp
internal val HERO_CORNER  = 48.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultDetailModernScreen(
    viewModel: ResultViewModel,
    apiName: String,
    url: String,
    activity: Activity,
    chapterAdapter: ChapterAdapter,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onShare: () -> Unit,
    onToggleSync: () -> Unit,
    onContinueReading: () -> Unit,
    onShowFilterSort: () -> Unit,
    onScrollToLatestChapter: () -> Unit,
    onScrollToLastRead: () -> Unit,
    onChapterRecyclerReady: (RecyclerView) -> Unit,
) {
    val loadResponse     by viewModel.loadResponse.observeAsState()
    val isSyncEnabled    by viewModel.isSyncEnabledDisplay.observeAsState(false)
    val isSelectionMode  by viewModel.isInSelectionMode.observeAsState(false)
    val selectedChapters by viewModel.selectedChapters.observeAsState(emptySet())
    val readState        by viewModel.readState.observeAsState()
    val duplicateBookmark by viewModel.duplicateBookmarkState.observeAsState()
    val chapters         by viewModel.chapters.observeAsState(emptyList())
    val currentId        by viewModel.id.observeAsState(-1)
    val bookmarkState    by viewModel.bookmarkState.observeAsState(-1)

    var selectedTab          by remember { mutableIntStateOf(0) }

    LaunchedEffect(selectedTab) {
        viewModel.switchTab(selectedTab, if (selectedTab == 0) 0 else 3)
    }

    var bookmarkMenuExpanded by remember { mutableStateOf(false) }

    var chaptersMenuExpanded by remember { mutableStateOf(false) }
    val haptic  = LocalHapticFeedback.current
    val context = LocalContext.current

    val defaultBookmarkLabel = stringResource(R.string.bookmark)
    val bookmarkLabel = remember(currentId, readState, duplicateBookmark, bookmarkState) {
        resolveBookmarkTitle(context, viewModel, currentId, readState)
    }
    val hasBookmark = bookmarkLabel != defaultBookmarkLabel

    // ── Root box fills entire screen ──────────────────────────────────────────
    Box(modifier = Modifier.fillMaxSize()) {

        when (val state = loadResponse) {

            // ── Loading ───────────────────────────────────────────────────────
            null, is Resource.Loading -> {
                ShimmerSkeletonScreen()
            }

            // ── Error ─────────────────────────────────────────────────────────
            is Resource.Failure -> {
                ModernErrorState(state.errorString, onReload, onOpenInBrowser)
            }

            // ── Success ───────────────────────────────────────────────────────
            is Resource.Success -> {
                val res        = state.value
                val ratingText = res.rating?.let { context.getRating(it) }
                val chapterCount = (res as? StreamResponse)?.data?.size

                var showPosterViewer by remember { mutableStateOf(false) }

                // Responsive hero height calculation based on available screen space to prevent clipping on small/folded screens
                val configuration = androidx.compose.ui.platform.LocalConfiguration.current
                val screenHeight = configuration.screenHeightDp.dp
                val dynamicHeroHeight = remember(screenHeight) {
                    if (screenHeight < 720.dp) {
                        screenHeight * 0.42f
                    } else {
                        380.dp
                    }
                }

                // Full-screen dialog viewer for the cover poster
                if (showPosterViewer) {
                    ModernPosterViewer(res.image) { showPosterViewer = false }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    // The static poster image background layer
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(dynamicHeroHeight)
                    ) {
                        AsyncImage(
                            model = rememberHighQualityRequest(res.image, context),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(
                                    RoundedCornerShape(
                                        bottomStart = HERO_CORNER,
                                        bottomEnd   = HERO_CORNER
                                    )
                                )
                                .clickable {
                                    showPosterViewer = true
                                }
                        )

                        // Gradient scrim / Full bg dim for text readability
                        val scrimBrush = Brush.verticalGradient(
                            0.0f  to Color.Transparent,
                            0.40f to Color.Transparent,
                            1.0f  to Color(0xD5000000)
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(
                                    RoundedCornerShape(
                                        bottomStart = HERO_CORNER,
                                        bottomEnd   = HERO_CORNER
                                    )
                                )
                                .background(scrimBrush)
                        )
                    }

                    // Foreground layout containing the overlays and detail content card
                    Column(modifier = Modifier.fillMaxSize()) {

                        // ── Hero overlay region (fixed height, matches background poster size when not slid down) ──────
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(dynamicHeroHeight)
                        ) {
                            ModernBackPill(onBack = onBack)

                            ModernActionPills(
                                haptic = haptic,
                                isSyncEnabled = isSyncEnabled,
                                onShare = onShare,
                                onOpenInBrowser = onOpenInBrowser,
                                onToggleSync = onToggleSync
                            )

                            // ── Title + author overlay (bottom of hero) ───────────
                            // Tap title → copy, tap author → copy
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp)
                        ) {
                            Text(
                                text = res.name,
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 22.sp,
                                lineHeight = 28.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable {
                                    copyToClipboard(context, "Novel Title", res.name)
                                }
                            )
                            Spacer(Modifier.height(4.dp))
                            val authorVal = res.author
                            val authorText = authorVal ?: stringResource(R.string.no_author)
                            Text(
                                text = authorText,
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable {
                                    if (authorVal != null) {
                                        copyToClipboard(context, "Author", authorVal)
                                    }
                                }
                            )
                        }
                    } // end Hero Box

                    // ── Content card — fills ALL remaining space ──────────────
                    // offset upward by CARD_OVERLAP so it overlaps the hero bottom
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .offset(y = -CARD_OVERLAP)
                            .glassCard(
                                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                                strokeWidth = 0.dp
                            )
                    ) {
                        // ── Pill stat chips ───────────────────────────────────
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PillChip(
                                icon = {
                                    Icon(Icons.Default.Public, null,
                                        Modifier.size(13.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                },
                                text = apiName
                            )
                            if (!ratingText.isNullOrBlank()) {
                                PillChip(
                                    icon = {
                                        Icon(Icons.Default.Star, null,
                                            Modifier.size(13.dp),
                                            tint = Color(0xFFFFC107))
                                    },
                                    text = ratingText
                                )
                            }
                            if (chapterCount != null) {
                                PillChip(
                                    icon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_baseline_list_24),
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    text = "$chapterCount ch"
                                )
                            }
                        }

                        // ── Pill tab row ──────────────────────────────────────
                        PremiumTabRow(
                            selectedTab = selectedTab,
                            tabs = listOf(
                                stringResource(R.string.novel),
                                stringResource(R.string.read_action_chapters)
                            ),
                            onSelect = { selectedTab = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 8.dp)
                        )

                        // ── Tab content fills ALL remaining height ────────────
                        // Novel tab scrolls via its own verticalScroll.
                        // Chapters tab: RecyclerView gets full height — no nesting!
                        Box(modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .imePadding()
                        ) {
                            when (selectedTab) {
                                0 -> {
                                    // Novel tab — scrollable column
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        NovelTabScreen(viewModel, res, activity)
                                        // Extra bottom padding for action bar
                                        Spacer(Modifier.height(100.dp))
                                    }
                                }
                                1 -> {
                                    // Chapters tab — RecyclerView owns its own scroll,
                                    // no wrapping scroll → all chapters accessible
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        // Chapter toolbar (sort/filter)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 2.dp),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box {
                                                TextButton(
                                                    onClick = { chaptersMenuExpanded = true }
                                                ) {
                                                    Icon(Icons.Default.MoreVert, null,
                                                        modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(
                                                        text = stringResource(R.string.mainpage_sort_by_button_text),
                                                        fontSize = 13.sp
                                                    )
                                                }
                                                DropdownMenu(
                                                    expanded = chaptersMenuExpanded,
                                                    onDismissRequest = { chaptersMenuExpanded = false }
                                                ) {
                                                    DropdownMenuItem(
                                                        text = { Text("Filter & Sort") },
                                                        onClick = {
                                                            chaptersMenuExpanded = false
                                                            onShowFilterSort()
                                                        }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text("Go to Latest Chapter") },
                                                        onClick = {
                                                            chaptersMenuExpanded = false
                                                            onScrollToLatestChapter()
                                                        }
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text("Go to Last Read") },
                                                        onClick = {
                                                            chaptersMenuExpanded = false
                                                            onScrollToLastRead()
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                        // RecyclerView — fillMaxSize, no height cap, no nested scroll
                                        AndroidView(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .weight(1f),
                                            factory = { ctx ->
                                                RecyclerView(ctx).apply {
                                                    layoutParams = android.view.ViewGroup.LayoutParams(
                                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT
                                                    )
                                                    
                                                    // Add bottom padding to allow scrolling past the floating action bar
                                                    val padBottom = (96 * ctx.resources.displayMetrics.density).toInt()
                                                    setPadding(paddingLeft, paddingTop, paddingRight, padBottom)
                                                    clipToPadding = false
                                                    
                                                    layoutManager = LinearLayoutManager(ctx)
                                                    adapter = chapterAdapter
                                                    setHasFixedSize(true)
                                                    onChapterRecyclerReady(this)
                                                }
                                            },
                                            update = { rv ->
                                                val list = chapters
                                                // Reference selection states to force recomposing update block on selection change
                                                val selMode = isSelectionMode
                                                val selChapters = selectedChapters
                                                if (list != null && list.isNotEmpty()) {
                                                    if (chapterAdapter.immutableCurrentList != list) {
                                                        if (chapterAdapter.immutableCurrentList.isEmpty()) {
                                                            chapterAdapter.submitIncomparableList(list)
                                                        } else {
                                                            chapterAdapter.submitList(list)
                                                        }
                                                    } else {
                                                        chapterAdapter.notifyDataSetChanged()
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    } // end content card Column
                } // end root Column

                // ── Floating bottom action bar ────────────────────────────────
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                ) {
                    when {
                        isSelectionMode == true -> {
                            ModernSelectionBar(
                                selectedCount = selectedChapters.size,
                                onClose      = { viewModel.setSelectionMode(false) },
                                onSelectAll  = { viewModel.selectAll() },
                                onBookmark   = { viewModel.executeBatchBookmark(true) },
                                onUnbookmark = { viewModel.executeBatchBookmark(false) },
                                onMarkRead   = { viewModel.executeBatchMarkRead(true) },
                                onMarkUnread = { viewModel.executeBatchMarkRead(false) },
                            )
                        }
                        apiName != "OceanOfPDF" -> {
                            PremiumActionBar(
                                continueLabel        = continueReadingLabel(res, chapters.orEmpty(), viewModel),
                                bookmarkLabel        = bookmarkLabel,
                                hasBookmark          = hasBookmark,
                                bookmarkMenuExpanded = bookmarkMenuExpanded,
                                onBookmarkMenuChange = { bookmarkMenuExpanded = it },
                                onContinue           = onContinueReading,
                                onBookmarkSelect     = { id ->
                                    viewModel.bookmark(id)
                                    bookmarkMenuExpanded = false
                                },
                                viewModel = viewModel,
                            )
                        }
                    }
                }
            } // end Box
        } // end Resource.Success
    } // end when state
} // end root Box
} // end fun ResultDetailModernScreen

