package com.lagradost.quicknovel.ui.settings

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.*
import androidx.activity.compose.BackHandler
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.ui.theme.PressEyebrow

/**
 * Custom spring press interaction effect for modern premium micro-interactions.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNavigateToSubSettings: (xmlRes: Int, iconRes: Int, titleRes: Int) -> Unit,
    onNavigateToReadingStats: () -> Unit,
    onNavigateToHistory: () -> Unit,
    showAboutDialog: () -> Unit,
    onOpenSocialUrl: (url: String) -> Unit
) {
    val scrollState = rememberScrollState()
    var isAboutVisible by remember { mutableStateOf(false) }

    if (isAboutVisible) {
        BackHandler {
            isAboutVisible = false
        }
    }
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            
            // ─── Top Toolbar ──────────────────────────────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_baseline_arrow_back_24),
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Text(
                    text = "SHADOWNOVELS",
                    style = PressEyebrow,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            // ─── Header Title ─────────────────────────────────────────────────────────
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline)
            )
            
            // ─── Hero About Card ──────────────────────────────────────────────────────
            Spacer(modifier = Modifier.height(24.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .springPressEffect()
                    .glassCard(shape = RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { isAboutVisible = true }
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Logo Box
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .glassCard(
                                shape = RoundedCornerShape(12.dp),
                                backgroundColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_app_logo),
                            contentDescription = "Logo",
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp)
                        )
                    }
                    
                    Spacer(modifier = Modifier.width(16.dp))
                    
                    Column {
                        Text(
                            text = "ShadowNovels",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 22.sp
                            )
                        )
                        Text(
                            text = "EPUBs on phone, in sync with PC",
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 14.sp
                            )
                        )
                    }
                }
            }
            
            // ─── Reading Stats Card ───────────────────────────────────────────────────
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .springPressEffect()
                    .glassCard(shape = RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onNavigateToReadingStats
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .glassCard(
                                shape = RoundedCornerShape(12.dp),
                                backgroundColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BarChart,
                            contentDescription = "Stats",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp)
                        )
                    }
                    
                    Spacer(modifier = Modifier.width(12.dp))
                    
                    Text(
                        text = "READING STATUS",
                        color = MaterialTheme.colorScheme.onBackground,
                        style = PressEyebrow.copy(fontSize = 11.sp, letterSpacing = 1.4.sp)
                    )
                }
            }

            // ─── History ──────────────────────────────────────────────────────────────
            // The bottom bar is gone, so history lives here.
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .springPressEffect()
                    .glassCard(shape = RoundedCornerShape(16.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onNavigateToHistory
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .glassCard(
                                shape = RoundedCornerShape(12.dp),
                                backgroundColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_baseline_history_24),
                            contentDescription = "History",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Text(
                        text = "READING HISTORY",
                        color = MaterialTheme.colorScheme.onBackground,
                        style = PressEyebrow.copy(fontSize = 11.sp, letterSpacing = 1.4.sp)
                    )
                }
            }
            
            // ─── Bento Grid ───────────────────────────────────────────────────────────
            Spacer(modifier = Modifier.height(16.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedGrid(12.dp)
            ) {
                // Row 1: Appearance & Reader
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoItem(
                        modifier = Modifier.weight(1f),
                        title = "Appearance",
                        iconRes = R.drawable.ic_baseline_color_lens_24,
                        onClick = {
                            onNavigateToSubSettings(
                                R.xml.settings_appearance,
                                R.drawable.ic_baseline_color_lens_24,
                                R.string.appearance
                            )
                        }
                    )
                    
                    BentoItem(
                        modifier = Modifier.weight(1f),
                        title = "Reader",
                        iconRes = R.drawable.ic_baseline_menu_book_24,
                        onClick = {
                            onNavigateToSubSettings(
                                R.xml.settings_general,
                                R.drawable.ic_baseline_menu_book_24,
                                R.string.reader
                            )
                        }
                    )
                }
                
                // Row 2: Storage & Advanced
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoItem(
                        modifier = Modifier.weight(1f),
                        title = "Storage",
                        iconRes = R.drawable.ic_baseline_cloud_24,
                        onClick = {
                            onNavigateToSubSettings(
                                R.xml.settings_storage,
                                R.drawable.ic_baseline_cloud_24,
                                R.string.storage
                            )
                        }
                    )
                    
                    BentoItem(
                        modifier = Modifier.weight(1f),
                        title = "Advanced",
                        iconRes = R.drawable.ic_baseline_tune_24,
                        onClick = {
                            onNavigateToSubSettings(
                                R.xml.settings_dev,
                                R.drawable.ic_baseline_tune_24,
                                R.string.advanced
                            )
                        }
                    )
                }
                
                // Row 3: PC Sync (Full width)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                ) {
                    BentoItem(
                        modifier = Modifier.fillMaxWidth(),
                        title = "PC Sync",
                        iconRes = R.drawable.ic_shadow_mark_24,
                        onClick = {
                            onNavigateToSubSettings(
                                R.xml.settings_sync,
                                R.drawable.ic_shadow_mark_24,
                                R.string.sync_settings_title
                            )
                        },
                        isFullWidth = true
                    )
                }

                // Row 4: Vibe & Aura (Full width)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                ) {
                    BentoItem(
                        modifier = Modifier.fillMaxWidth(),
                        title = "Vibe & Aura",
                        iconRes = R.drawable.ic_baseline_star_24,
                        onClick = {
                            onNavigateToSubSettings(
                                R.xml.settings_vibe,
                                R.drawable.ic_baseline_star_24,
                                R.string.vibe_aura
                            )
                        },
                        isFullWidth = true
                    )
                }
            }
            
            Spacer(modifier = Modifier.height(130.dp))
        }

        // ─── Premium About Overlay ────────────────────────────────────────────
        AnimatedVisibility(
            visible = isAboutVisible,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            AboutSheet(
                onDismiss = { isAboutVisible = false }
            )
        }
    }
}

