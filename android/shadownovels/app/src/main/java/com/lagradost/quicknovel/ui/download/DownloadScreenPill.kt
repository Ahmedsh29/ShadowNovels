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
internal fun BoxScope.DownloadPillSlider(
    allTabs: List<String>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    isSwipeMode: Boolean,
    activeTargetPage: Int,
    onActiveTargetChange: (Int) -> Unit,
    view: android.view.View,
    pagerScrollJob: Array<kotlinx.coroutines.Job?>,
    scope: kotlinx.coroutines.CoroutineScope
) {
        // Clean, non-glitchy Pill Slider — only shown in Pill Drawer mode
        if (!isSwipeMode) {
            val numTabs = allTabs.size
            if (numTabs > 0) {
                val sliderWidth = 240.dp
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 84.dp) // Perfect safe height clearance
                        .width(sliderWidth)
                        .height(72.dp) // Generous, comfortable touch targets
                        .pointerInput(numTabs) {
                            awaitPointerEventScope {
                                while (true) {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val initialFraction = (down.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    val initialTarget = (initialFraction * numTabs).toInt().coerceIn(0, numTabs - 1)
                                        
                                    // Immediately trigger page switch on touch down! Tapping becomes 100% responsive
                                    if (activeTargetPage != initialTarget) {
                                        onActiveTargetChange(initialTarget)
                                        view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                        pagerScrollJob[0]?.cancel()
                                        pagerScrollJob[0] = scope.launch {
                                            pagerState.animateScrollToPage(
                                                page = initialTarget,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioLowBouncy,
                                                    stiffness = 1200f
                                                )
                                            )
                                        }
                                    }

                                    // Track any subsequent drag movements
                                    var dragChange: PointerInputChange?
                                    do {
                                        val event = awaitPointerEvent()
                                        dragChange = event.changes.firstOrNull { it.pressed }
                                        if (dragChange != null) {
                                            val fraction = (dragChange.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                            val dragTarget = (fraction * numTabs).toInt().coerceIn(0, numTabs - 1)
                                            if (activeTargetPage != dragTarget) {
                                                onActiveTargetChange(dragTarget)
                                                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                                    
                                                // While actively dragging, animate smoothly to target page
                                                pagerScrollJob[0]?.cancel()
                                                pagerScrollJob[0] = scope.launch {
                                                    pagerState.animateScrollToPage(
                                                        page = dragTarget,
                                                        animationSpec = spring(
                                                            dampingRatio = Spring.DampingRatioLowBouncy,
                                                            stiffness = 1200f
                                                        )
                                                    )
                                                }
                                            }
                                            dragChange.consume()
                                        }
                                    } while (dragChange != null)
                                }
                            }
                        },
                    // Crucial: CenterStart alignment so X offset starts from the left edge instead of the middle
                    contentAlignment = Alignment.CenterStart
                ) {
                    // Track line
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .align(Alignment.Center) // Keep the track line centered
                            .background(
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(1.dp)
                            )
                    )

                    // Dots row
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        allTabs.forEachIndexed { _, _ ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .background(
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                            shape = CircleShape
                                        )
                                )
                            }
                        }
                    }

                    // Traveling capsule — driven purely by real-time pagerState with GPU-accelerated graphicsLayer
                    val segmentWidth = sliderWidth / numTabs
                    val capsuleWidth = 24.dp

                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(capsuleWidth)
                            .graphicsLayer {
                                val segmentWidthPx = segmentWidth.toPx()
                                val capsuleWidthPx = capsuleWidth.toPx()
                                val pos = pagerState.currentPage + pagerState.currentPageOffsetFraction
                                translationX = (segmentWidthPx * (pos + 0.5f)) - (capsuleWidthPx / 2)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = capsuleWidth, height = 8.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.onBackground,
                                    shape = RoundedCornerShape(4.dp)
                                )
                        )
                    }
                }
            }
        }
}
