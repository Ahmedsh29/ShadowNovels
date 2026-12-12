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
fun rememberPreferenceBoolean(key: String, defaultValue: Boolean): State<Boolean> {
    val context = LocalContext.current
    val prefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val state = remember(key) { mutableStateOf(prefs.getBoolean(key, defaultValue)) }
    val listener = remember(key, prefs) {
        SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
            if (k == key) {
                state.value = prefs.getBoolean(key, defaultValue)
            }
        }
    }
    DisposableEffect(prefs, key, listener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
    return state
}


@Composable
fun rememberPreferenceString(key: String, defaultValue: String): State<String> {
    val context = LocalContext.current
    val prefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val state = remember(key) { mutableStateOf(prefs.getString(key, defaultValue) ?: defaultValue) }
    val listener = remember(key, prefs) {
        SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
            if (k == key) {
                state.value = prefs.getString(key, defaultValue) ?: defaultValue
            }
        }
    }
    DisposableEffect(prefs, key, listener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
    return state
}


@Composable
fun Modifier.tactileResponse(
    enabled: Boolean,
    interactionSource: MutableInteractionSource
): Modifier {
    if (!enabled) return this

    val isPressed by interactionSource.collectIsPressedAsState()

    val scaleState = animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "tactileScale"
    )

    val rotateXState = animateFloatAsState(
        targetValue = if (isPressed) -3f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "tactileRotateX"
    )

    val rotateYState = animateFloatAsState(
        targetValue = if (isPressed) 3f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "tactileRotateY"
    )

    return this.graphicsLayer {
        this.scaleX = scaleState.value
        this.scaleY = scaleState.value
        this.rotationX = rotateXState.value
        this.rotationY = rotateYState.value
        this.cameraDistance = 12f * density
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GridCardItem(
    card: Any,
    isBento: Boolean,
    span: Int = 1,
    isTactileEnabled: Boolean,
    noiseBitmap: ImageBitmap?,
    isNoiseEnabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    
    val posterUrl = remember(card) {
        when (card) {
            is ResultCached -> card.poster
            is DownloadFragment.DownloadDataLoaded -> card.posterUrl
            else -> ""
        }
    }

    val title = remember(card) {
        when (card) {
            is ResultCached -> card.name
            is DownloadFragment.DownloadDataLoaded -> card.name
            else -> ""
        }
    }

    // No mutationCounter key: subscribing every card to the global pref-write
    // counter recomposes the whole shelf whenever anything is saved (e.g. the
    // reader's pause-save on return). Values refresh on list reload anyway.
    val diffCount = remember(card) {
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

    val progressValue = remember(card) {
        when (card) {
            is ResultCached -> {
                0.0f
            }
            is DownloadFragment.DownloadDataLoaded -> {
                if (card.downloadedTotal > 0) card.downloadedCount.toFloat() / card.downloadedTotal.toFloat() else 0.0f
            }
            else -> 0.0f
        }
    }

    // PRESS: covers are printed plates. No colour bleed, no glow, no shadow —
    // the frame and the title below carry the object.


    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        val cardAspectRatio = if (isBento) {
            if (span == 2) 1.34f else 0.72f
        } else {
            0.72f
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(cardAspectRatio)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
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
        ) {
            // Printed stand-in for a missing or loading cover: a rule and the title.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    // No cover: the plate carries the book's initial, set large,
                    // so the shelf is still scannable without artwork.
                    Text(
                        text = title.trim().take(1).uppercase(),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .width(22.dp)
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outline)
                    )
                }
            }

            AsyncImage(
                model = rememberImageRequest(data = card),
                contentDescription = title,
                imageLoader = SingletonImageLoader.get(LocalContext.current),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Unread chapters: a neutral stamp in the corner.
            if (diffCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(percent = 50))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "+$diffCount",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                            letterSpacing = 0.5.sp
                        ),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }

            if (card is DownloadFragment.DownloadDataLoaded) {
                if (progressValue < 1f || card.generating) {
                    LinearProgressIndicator(
                        progress = { progressValue },
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .height(3.dp),
                        color = MaterialTheme.colorScheme.onBackground,
                        trackColor = Color.Transparent
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(9.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )

        Spacer(modifier = Modifier.height(7.dp))

        // Progress rule: a hairline track with the oxide fill, set like a
        // typesetter's measure beneath the plate.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp)
                .height(2.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline)
            )
            if (progressValue > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressValue.coerceIn(0f, 1f))
                        .height(2.dp)
                        .background(MaterialTheme.colorScheme.onBackground)
                )
            }
        }
    }
}


