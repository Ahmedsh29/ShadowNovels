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


// ─── Chapter selection mode bottom bar ───────────────────────────────────────
@Composable
internal fun ModernSelectionBar(
    selectedCount: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onBookmark: () -> Unit,
    onUnbookmark: () -> Unit,
    onMarkRead: () -> Unit,
    onMarkUnread: () -> Unit,
) {
    Surface(
        tonalElevation  = 8.dp,
        shadowElevation = 12.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
                Text(
                    if (selectedCount == 0) stringResource(R.string.no_data)
                    else "$selectedCount Selected",
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = onSelectAll) { Text("All") }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                TextButton(onClick = onBookmark)   { Text("Bookmark") }
                TextButton(onClick = onUnbookmark) { Text("Unbookmark") }
                TextButton(onClick = onMarkRead)   { Text("Read") }
                TextButton(onClick = onMarkUnread) { Text("Unread") }
            }
        }
    }
}

// ─── Pure helper functions (no UI, backend unchanged) ─────────────────────────


internal fun continueReadingLabel(
    res: LoadResponse,
    chapters: List<ChapterData>,
    viewModel: ResultViewModel,
): String {
    val stream = res as? StreamResponse ?: return "Start Reading"
    if (chapters.isEmpty()) return "Start Reading"
    val name = stream.name
    val lastReadIndex = chapters.indexOfLast { ch ->
        val idx = viewModel.chapterIndex(ch) ?: -1
        if (idx == -1) return@indexOfLast false
        BaseApplication.getKey<Long>(EPUB_CURRENT_POSITION_READ_AT, "$name/$idx") != null
    }
    return if (lastReadIndex != -1) "Continue Ch. ${lastReadIndex + 1}" else "Start Reading"
}


internal fun resolveBookmarkTitle(
    context: Context,
    viewModel: ResultViewModel,
    currentId: Int,
    readState: ReadType?,
): String {
    val currentStateId = BaseApplication.getKey<Int>(RESULT_BOOKMARK_STATE, currentId.toString()) ?: -1
    if (currentStateId != -1) {
        DownloadViewModel.systemCategories
            .find { it.id == currentStateId }?.stringRes
            ?.let { return context.getString(it) }
        val json = BaseApplication.getKey<String>(DOWNLOAD_SETTINGS, "CUSTOM_CATEGORIES", "[]") ?: "[]"
        val mapper = com.lagradost.quicknovel.DataStore.mapper
        val customCats = try {
            mapper.readValue(
                json,
                object : com.fasterxml.jackson.core.type.TypeReference<List<CategoryItem>>() {}
            )
        } catch (_: Throwable) { emptyList() }
        customCats.find { it.id == currentStateId }?.name?.let { return it }
    }
    viewModel.duplicateBookmarkState.value?.let { duplicateState ->
        val systemCat = DownloadViewModel.systemCategories.find { it.id == duplicateState }
        if (systemCat != null) {
            return "In Library (${context.getString(systemCat.stringRes ?: R.string.bookmark)})"
        } else {
            val json = BaseApplication.getKey<String>(DOWNLOAD_SETTINGS, "CUSTOM_CATEGORIES", "[]") ?: "[]"
            val mapper = com.lagradost.quicknovel.DataStore.mapper
            val customCats = try {
                mapper.readValue(
                    json,
                    object : com.fasterxml.jackson.core.type.TypeReference<List<CategoryItem>>() {}
                )
            } catch (_: Throwable) { emptyList() }
            val customCat = customCats.find { it.id == duplicateState }
            if (customCat != null) {
                return "In Library (${customCat.name})"
            }
        }
    }
    return context.getString(R.string.bookmark)
}


internal fun loadBookmarkCategories(context: Context): List<Pair<Int, String>> {
    val json   = BaseApplication.getKey<String>(DOWNLOAD_SETTINGS, "CUSTOM_CATEGORIES", "[]") ?: "[]"
    val mapper = com.lagradost.quicknovel.DataStore.mapper
    val customCats = try {
        mapper.readValue(
            json,
            object : com.fasterxml.jackson.core.type.TypeReference<List<CategoryItem>>() {}
        )
    } catch (_: Throwable) { emptyList() }
    val orderJson = BaseApplication.getKey<String>(DOWNLOAD_SETTINGS, "CATEGORIES_ORDER", "[]") ?: "[]"
    val order = try {
        mapper.readValue(
            orderJson,
            object : com.fasterxml.jackson.core.type.TypeReference<List<Int>>() {}
        )
    } catch (_: Throwable) { emptyList() }
    val allCats = DownloadViewModel.systemCategories + customCats
    val sorted  = if (order.isNotEmpty()) {
        allCats.sortedBy { order.indexOf(it.id).takeIf { idx -> idx >= 0 } ?: Int.MAX_VALUE }
    } else allCats
    return sorted.map { cat ->
        cat.id to (cat.stringRes?.let { context.getString(it) } ?: cat.name)
    }
}


// ─── Shimmer / Skeleton Loading Component ─────────────────────────────────────
@Composable
internal fun shimmerBrush(
    showShimmer: Boolean = true,
    targetValue: Float = 1000f
): Brush {
    return if (showShimmer) {
        val shimmerColors = listOf(
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        )

        val transition = rememberInfiniteTransition(label = "shimmer")
        val translateAnimation = transition.animateFloat(
            initialValue = 0f,
            targetValue = targetValue,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "shimmerTranslate"
        )

        Brush.linearGradient(
            colors = shimmerColors,
            start = Offset.Zero,
            end = Offset(x = translateAnimation.value, y = translateAnimation.value)
        )
    } else {
        Brush.linearGradient(
            colors = listOf(Color.Transparent, Color.Transparent),
            start = Offset.Zero,
            end = Offset.Zero
        )
    }
}


@Composable
internal fun ShimmerSkeletonScreen() {
    val brush = shimmerBrush()
    Column(modifier = Modifier.fillMaxSize()) {
        // Hero skeleton matching exactly the novel cover rounded corners
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(HERO_HEIGHT)
                .clip(
                    RoundedCornerShape(
                        bottomStart = HERO_CORNER,
                        bottomEnd = HERO_CORNER
                    )
                )
                .background(brush)
        )
        Spacer(modifier = Modifier.height(24.dp))
        
        // Content skeleton details card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 24.dp)
        ) {
            // Stat chips placeholders matching PillChip layouts
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 90.dp, height = 28.dp)
                        .clip(RoundedCornerShape(50))
                        .background(brush)
                )
                Box(
                    modifier = Modifier
                        .size(width = 65.dp, height = 28.dp)
                        .clip(RoundedCornerShape(50))
                        .background(brush)
                )
                Box(
                    modifier = Modifier
                        .size(width = 80.dp, height = 28.dp)
                        .clip(RoundedCornerShape(50))
                        .background(brush)
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
            
            // Premium Tab Row placeholder
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(50))
                    .background(brush)
            )
            Spacer(modifier = Modifier.height(28.dp))
            
            // Description paragraph lines matching typography layout
            repeat(4) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (it == 3) 0.65f else 1f)
                        .height(18.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(brush)
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
