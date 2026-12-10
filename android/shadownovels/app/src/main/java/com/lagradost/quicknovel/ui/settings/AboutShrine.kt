package com.lagradost.quicknovel.ui.settings

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.quicknovel.BuildConfig
import com.lagradost.quicknovel.DataStore.getKey
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.util.UsageStatsManager
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/**
 * Highly optimized, lightweight particle for the Canvas particle system.
 * Keeps fields mutable to avoid memory allocations in the hot path.
 */

internal class Particle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var radius: Float,
    var alpha: Float,
    val color: Color,
    var isExplosive: Boolean = false,
    var decay: Float = 1.0f
)


@Composable
internal fun StaggeredItem(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "stagger_alpha"
    )
    val offsetY by animateFloatAsState(
        targetValue = if (visible) 0f else 40f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "stagger_offset"
    )

    Box(
        modifier = Modifier
            .alpha(alpha)
            .graphicsLayer {
                translationY = offsetY
            }
    ) {
        content()
    }
}


@Composable
internal fun ShrineStatCard(
    value: String,
    label: String,
    icon: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .glassCard(
                shape = RoundedCornerShape(20.dp),
                backgroundColor = Color(0x0CFFFFFF),
                strokeColor = Color(0x16FFFFFF)
            )
            .padding(16.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.Start
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(text = icon, fontSize = 20.sp)
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = Color.White.copy(alpha = 0.5f)
                )
            }
            
            Spacer(modifier = Modifier.height(10.dp))
            
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    letterSpacing = 0.5.sp
                ),
                color = Color.White
            )
        }
    }
}

// ─── Helper Functions ────────────────────────────────────────────────


internal fun getRankTitle(chapters: Int): String {
    return when {
        chapters < 10 -> "Novice of the Scroll 📜"
        chapters < 50 -> "Adept Scholar of Texts 📚"
        chapters < 200 -> "Grand Bookworm Sage 🧠"
        chapters < 500 -> "Venerable Sage of Novels 🔮"
        else -> "Realm Emperor of Scrolls 👑"
    }
}


internal fun formatReadingTime(ms: Long): String {
    if (ms <= 0) return "0m"
    val totalSecs = ms / 1000
    val totalMins = totalSecs / 60
    val totalHours = totalMins / 60
    val remainingMins = totalMins % 60
    return if (totalHours > 0) {
        "${totalHours}h ${remainingMins}m"
    } else {
        "${totalMins}m"
    }
}

@Composable
internal fun AboutShrineContent(
    logoGlowScale: Float,
    logoGlowAlpha: Float,
    staggerLevel: Int,
    chaptersRead: Int,
    totalReadingTime: Long,
    activeStreak: Int,
    bestStreak: Int,
    midnightOilCount: Int,
    customizationCount: Int,
    onReturn: () -> Unit
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        // Glowing Sage Trophy
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(140.dp)
                .graphicsLayer {
                    scaleX = logoGlowScale
                    scaleY = logoGlowScale
                }
        ) {
            Box(
                modifier = Modifier
                    .size(110.dp)
                    .alpha(logoGlowAlpha)
                    .glassCard(
                        shape = RoundedCornerShape(32.dp),
                        backgroundColor = Color(0xFFFFD700).copy(alpha = 0.35f),
                        strokeColor = Color(0xFFFFD700).copy(alpha = 0.7f),
                        strokeWidth = 3.dp
                    )
            )
                            
            Text(
                text = "🏆",
                fontSize = 64.sp
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Sage Rank Title
        StaggeredItem(visible = staggerLevel >= 1) {
            Text(
                text = getRankTitle(chaptersRead),
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 24.sp,
                    letterSpacing = 0.5.sp
                ),
                color = Color(0xFFFFD700), // Gold
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        StaggeredItem(visible = staggerLevel >= 2) {
            Text(
                text = "Scroll of Reader Telemetry",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White.copy(alpha = 0.5f),
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        // Telemetry Grid
        StaggeredItem(visible = staggerLevel >= 3) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ShrineStatCard(
                        modifier = Modifier.weight(1f),
                        value = formatReadingTime(totalReadingTime),
                        label = "Time Read",
                        icon = "⏱️"
                    )
                    ShrineStatCard(
                        modifier = Modifier.weight(1f),
                        value = chaptersRead.toString(),
                        label = "Chapters Read",
                        icon = "📖"
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ShrineStatCard(
                        modifier = Modifier.weight(1f),
                        value = "${activeStreak}d",
                        label = "Current Streak",
                        icon = "🔥"
                    )
                    ShrineStatCard(
                        modifier = Modifier.weight(1f),
                        value = "${bestStreak}d",
                        label = "Best Streak",
                        icon = "👑"
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ShrineStatCard(
                        modifier = Modifier.weight(1f),
                        value = midnightOilCount.toString(),
                        label = "Midnight Oil",
                        icon = "🌌"
                    )
                    ShrineStatCard(
                        modifier = Modifier.weight(1f),
                        value = customizationCount.toString(),
                        label = "Layout Customizes",
                        icon = "🎨"
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        // Reset button to normal About
        StaggeredItem(visible = staggerLevel >= 4) {
            Button(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onReturn()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0x22FFFFFF),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .padding(bottom = 32.dp)
                    .glassCard(shape = RoundedCornerShape(20.dp), backgroundColor = Color.Transparent)
            ) {
                Text(
                    text = "Return to Reality",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
                    }
