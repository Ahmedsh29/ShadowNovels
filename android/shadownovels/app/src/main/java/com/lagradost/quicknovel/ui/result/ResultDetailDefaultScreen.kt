package com.lagradost.quicknovel.ui.result

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import com.lagradost.quicknovel.ui.ReadType
import com.lagradost.quicknovel.util.SettingsHelper.getRating
import com.lagradost.quicknovel.ui.theme.coverAuraGlow
import com.lagradost.quicknovel.ui.theme.extractAuraColor
import com.lagradost.quicknovel.ui.theme.rememberAuraEnabled
import com.lagradost.quicknovel.ui.theme.rememberAccentGradientBrush

// ─── Dimensions ───────────────────────────────────────────────────────────────
internal val POSTER_WIDTH  = 120.dp
internal val POSTER_HEIGHT = 180.dp
internal val POSTER_RADIUS = 12.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultDetailDefaultScreen(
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
    val chapters         by viewModel.chapters.observeAsState(emptyList())

    var selectedTab by remember { mutableIntStateOf(0) }

    LaunchedEffect(selectedTab) {
        viewModel.switchTab(selectedTab, if (selectedTab == 0) 0 else 3)
    }

    var bookmarkMenuExpanded   by remember { mutableStateOf(false) }
    var chaptersMenuExpanded   by remember { mutableStateOf(false) }
    val haptic  = LocalHapticFeedback.current
    val context = LocalContext.current

    val defaultBookmarkLabel = stringResource(R.string.bookmark)
    val duplicateBookmark    by viewModel.duplicateBookmarkState.observeAsState()
    val readState            by viewModel.readState.observeAsState()
    val currentId            by viewModel.id.observeAsState(-1)
    val bookmarkState        by viewModel.bookmarkState.observeAsState(-1)

    val bookmarkLabel = remember(readState, duplicateBookmark, currentId, bookmarkState) {
        resolveBookmarkTitleDefault(context, viewModel, currentId, readState)
    }
    val hasBookmark = bookmarkLabel != defaultBookmarkLabel

    // ── Root Box fills entire screen ──────────────────────────────────────────
    Box(modifier = Modifier.fillMaxSize()) {

        when (val state = loadResponse) {

            // ── Loading ───────────────────────────────────────────────────────
            null, is Resource.Loading -> {
                DefaultShimmerSkeletonScreen()
            }

            // ── Error ─────────────────────────────────────────────────────────
            is Resource.Failure -> {
                DefaultErrorState(state.errorString, onReload, onOpenInBrowser)
            }


            // ── Success ───────────────────────────────────────────────────────
            is Resource.Success -> {
                val res          = state.value
                val ratingText   = res.rating?.let { context.getRating(it) }
                val chapterCount = (res as? StreamResponse)?.data?.size

                var showPosterViewer by remember { mutableStateOf(false) }

                // Full-screen dialog viewer for the cover poster
                if (showPosterViewer) {
                    DefaultPosterViewer(res.image) { showPosterViewer = false }
                }

                // ── Blurred full-screen ambient backdrop ──────────────────────
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                ) {
                    AsyncImage(
                        model = rememberDefaultImageRequest(res.image, context),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(30.dp)
                            .graphicsLayer(alpha = 0.45f)
                    )
                    // Gradient scrim blending toward the theme background color
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.55f),
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.80f),
                                        MaterialTheme.colorScheme.background
                                    )
                                )
                            )
                    )
                }

                // ── Foreground scrollable content ─────────────────────────────
                Box(modifier = Modifier.fillMaxSize()) {

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .systemBarsPadding()
                    ) {
                        DefaultDetailToolbar(onBack = onBack, onOpenInBrowser = onOpenInBrowser, onShare = onShare)

                        // ── Scrollable body ───────────────────────────────────
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .imePadding()
                        ) {
                            // Scrollable novel tab content
                            when (selectedTab) {
                                0 -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 16.dp)
                                    ) {
                                        DefaultNovelHeader(res = res, apiName = apiName, chapterCount = chapterCount, onPosterClick = { showPosterViewer = true })

                                        // ── Stacked CTA buttons ───────────────
                                        // Continue reading pill
                                        val accentBrush = rememberAccentGradientBrush(accentColor = MaterialTheme.colorScheme.primary)
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(50.dp)
                                                .background(accentBrush, shape = RoundedCornerShape(14.dp))
                                                .clickable { onContinueReading() },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    Icons.Default.PlayArrow,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                    tint = MaterialTheme.colorScheme.onPrimary
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = defaultContinueReadingLabel(res, chapters.orEmpty(), viewModel),
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))

                                        // Bookmark pill (outlined)
                                        Box {
                                            OutlinedButton(
                                                onClick = { bookmarkMenuExpanded = true },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(50.dp),
                                                shape = RoundedCornerShape(14.dp),
                                                border = androidx.compose.foundation.BorderStroke(
                                                    1.5.dp,
                                                    MaterialTheme.colorScheme.onBackground.copy(alpha = 0.35f)
                                                ),
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    contentColor = if (hasBookmark)
                                                        MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurface
                                                )
                                            ) {
                                                Icon(
                                                    if (hasBookmark) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                                    null, modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = if (hasBookmark) bookmarkLabel else "Add to Library",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = bookmarkMenuExpanded,
                                                onDismissRequest = { bookmarkMenuExpanded = false }
                                            ) {
                                                val categories = remember { loadDefaultBookmarkCategories(context) }
                                                val currentStateId = remember(readState, currentId, bookmarkState) {
                                                    BaseApplication.getKey<Int>(RESULT_BOOKMARK_STATE, currentId.toString()) ?: -1
                                                }
                                                categories.forEach { (id, label) ->
                                                    DropdownMenuItem(
                                                        text = {
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                if (id == currentStateId) {
                                                                    Text("✓ ",
                                                                        color = MaterialTheme.colorScheme.primary,
                                                                        fontWeight = FontWeight.Bold)
                                                                }
                                                                Text(label)
                                                            }
                                                        },
                                                        onClick = {
                                                            viewModel.bookmark(id)
                                                            bookmarkMenuExpanded = false
                                                        }
                                                    )
                                                }
                                                if (currentStateId != -1) {
                                                    DropdownMenuItem(
                                                        text = { Text("Unbookmark") },
                                                        onClick = {
                                                            viewModel.bookmark(-1)
                                                            bookmarkMenuExpanded = false
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(12.dp))

                                        // ── Pill tab row ──────────────────────
                                        DefaultTabRow(
                                            selectedTab = selectedTab,
                                            tabs = listOf(
                                                stringResource(R.string.novel),
                                                stringResource(R.string.read_action_chapters)
                                            ),
                                            onSelect = { selectedTab = it },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(Modifier.height(12.dp))

                                        // ── Novel tab content (stats, synopsis, tags, notes) ──
                                        NovelTabScreen(viewModel, res, activity)

                                        Spacer(Modifier.height(32.dp))
                                    }
                                }

                                1 -> {
                                    // ── Chapters tab ──────────────────────────
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        // Tab row pinned at top
                                        DefaultTabRow(
                                            selectedTab = selectedTab,
                                            tabs = listOf(
                                                stringResource(R.string.novel),
                                                stringResource(R.string.read_action_chapters)
                                            ),
                                            onSelect = { selectedTab = it },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                        )
                                        // Chapter sort/filter toolbar
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 2.dp),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box {
                                                TextButton(onClick = { chaptersMenuExpanded = true }) {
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
                                        // RecyclerView — full height, no nested scroll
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
                    }

                    // ── Floating bottom selection bar ─────────────────────────
                    if (isSelectionMode == true) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                        ) {
                            DefaultSelectionBar(
                                selectedCount = selectedChapters.size,
                                onClose      = { viewModel.setSelectionMode(false) },
                                onSelectAll  = { viewModel.selectAll() },
                                onBookmark   = { viewModel.executeBatchBookmark(true) },
                                onUnbookmark = { viewModel.executeBatchBookmark(false) },
                                onMarkRead   = { viewModel.executeBatchMarkRead(true) },
                                onMarkUnread = { viewModel.executeBatchMarkRead(false) },
                            )
                        }
                    }
                }
            }
        }
    }
}

