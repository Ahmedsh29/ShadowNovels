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

@OptIn(ExperimentalMaterial3Api::class)

@Composable
internal fun DefaultDetailToolbar(onBack: () -> Unit, onOpenInBrowser: () -> Unit, onShare: () -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOpenInBrowser()
            }) {
                Icon(Icons.Default.Public, null,
                    tint = MaterialTheme.colorScheme.onBackground)
            }
            IconButton(onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onShare()
            }) {
                Icon(Icons.Default.Share, null,
                    tint = MaterialTheme.colorScheme.onBackground)
            }
        }
}

@Composable
internal fun DefaultNovelHeader(res: LoadResponse, apiName: String, chapterCount: Int?, onPosterClick: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ─── Cover Aura Glow ─────────────────────────────────────────────────────
            val isAuraEnabled = rememberAuraEnabled()
            var auraColor by remember(res.image) { mutableStateOf(Color.Unspecified) }

            if (isAuraEnabled) {
                LaunchedEffect(res.image) {
                    val cacheKey = res.image?.toString() ?: return@LaunchedEffect
                    if (cacheKey.isBlank()) return@LaunchedEffect
                    try {
                        val loader = coil3.SingletonImageLoader.get(context)
                        // Use buildImageRequest to inherit cache path resolution & custom header logic
                        val req = com.lagradost.quicknovel.ui.theme.buildImageRequest(context, res.image).newBuilder(context)
                            .allowHardware(false)
                            .size(128) // tiny decode — just need dominant color
                            .build()
                        val result = loader.execute(req)
                        val drawable = (result as? coil3.request.SuccessResult)?.image
                        val bmp = (drawable as? coil3.BitmapImage)?.bitmap
                        if (bmp != null) {
                            auraColor = extractAuraColor(
                                bitmap = bmp,
                                cacheKey = cacheKey
                            )
                        }
                    } catch (_: Throwable) { /* fail silently — aura is cosmetic */ }
                }
            }

            // Poster card wrapper Box (allows cover aura glow to bleed out unclipped)
            Box(
                modifier = Modifier
                    .width(POSTER_WIDTH + 16.dp)
                    .height(POSTER_HEIGHT + 16.dp)
                    .padding(8.dp)
                    .coverAuraGlow(auraColor = auraColor, enabled = isAuraEnabled)
            ) {
                Card(
                    shape = RoundedCornerShape(POSTER_RADIUS),
                    elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable {
                            onPosterClick()
                        }
                ) {
                    AsyncImage(
                        model = rememberDefaultImageRequest(res.image, context),
                        contentDescription = res.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Info column
            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(POSTER_HEIGHT),
                verticalArrangement = Arrangement.Top
            ) {
                // Provider chip badge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = apiName,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(6.dp))

                // Title (tap to copy)
                Text(
                    text = res.name,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 19.sp,
                    lineHeight = 25.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable {
                        copyToClipboardDefault(context, "Novel Title", res.name)
                    }
                )
                Spacer(Modifier.height(4.dp))

                // Author (tap to copy)
                val authorVal  = res.author
                val authorText = authorVal ?: stringResource(R.string.no_author)
                Text(
                    text = authorText,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable {
                        if (authorVal != null) {
                            copyToClipboardDefault(context, "Author", authorVal)
                        }
                    }
                )

                // Latest chapter count
                if (chapterCount != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Latest Chapter: $chapterCount",
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                        fontSize = 12.sp
                    )
                }
            }
        }
}
