package com.lagradost.quicknovel.ui.settings

import android.content.Context
import android.content.Intent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.lagradost.quicknovel.DataStore.getKey
import com.lagradost.quicknovel.DataStore.setKey
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ui.theme.QuickNovelTheme
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.util.UsageStatsManager
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingStatsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val settings = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val imageUri = remember(settings) { settings.getString(context.getString(R.string.background_image_key), null) }
    val hasBackground = !imageUri.isNullOrBlank()

    // Database / DataStore reloading trigger
    var reloadTrigger by remember { mutableStateOf(0) }

    // Dialog state for setting goals
    var goalToChange by remember { mutableStateOf<String?>(null) } // "Daily" or "Weekly"
    var showGoalDialog by remember { mutableStateOf(false) }

    // Selected bar state for chart tooltips
    var selectedBarIndex by remember { mutableStateOf<Int?>(null) }

    // Stats calculations running in a safe remember block driven by reloadTrigger
    val stats = remember(reloadTrigger) {
        // 1. Get totals and streaks
        val totalMs = context.getKey<Long>("TOTAL_READING_TIME", 0L) ?: 0L
        val currentStreak = UsageStatsManager.getActiveStreak(context)
        val bestStreak = context.getKey<Int>("BEST_STREAK", 0) ?: 0
        val totalChapters = context.getKey<Int>("TOTAL_CHAPTERS_READ", 0) ?: 0
        val customizations = context.getKey<Int>("CUSTOMIZATION_COUNT", 0) ?: 0
        val midnightOilCount = context.getKey<Int>("MIDNIGHT_OIL_COUNT", 0) ?: 0

        // 2. Accurate Daily/Weekly/Monthly calculations (Separate Calendar instance to prevent shift bugs)
        val calendar = Calendar.getInstance()
        val originalTime = calendar.time
        
        val todayMs = UsageStatsManager.getDailyTimeMs(context, originalTime)
        
        var weekMs = 0L
        val weekHeights = mutableListOf<Long>()
        val weekLabels = mutableListOf<String>()
        val dayFormat = SimpleDateFormat("E", Locale.getDefault())

        for (i in 0 until 7) {
            val dayTime = UsageStatsManager.getDailyTimeMs(context, calendar.time)
            weekMs += dayTime
            weekHeights.add(0, dayTime)
            weekLabels.add(0, dayFormat.format(calendar.time).first().toString())
            calendar.add(Calendar.DAY_OF_YEAR, -1)
        }

        // Correct: Restore calendar time to today before running month loop
        calendar.time = originalTime
        var monthMs = 0L
        for (i in 0 until 30) {
            monthMs += UsageStatsManager.getDailyTimeMs(context, calendar.time)
            calendar.add(Calendar.DAY_OF_YEAR, -1)
        }

        val totalMinutes = todayMs / (1000 * 60)
        val weekMinutes = weekMs / (1000 * 60)
        val monthMinutes = monthMs / (1000 * 60)
        val totalHours = totalMs / (1000 * 60 * 60)

        // Time per chapter (minutes / chapters)
        val avgPaceMinutes = if (totalChapters > 0) {
            val totalMinutes = totalMs / (1000 * 60)
            totalMinutes / totalChapters
        } else {
            0L
        }

        // Level Profile Ratio
        val hoursPerLevel = 5
        val currentLevel = (totalHours / hoursPerLevel) + 1
        val progressHours = totalHours % hoursPerLevel
        val progressPercentage = (progressHours.toFloat() / hoursPerLevel).coerceIn(0f, 1f)

        // Reader levels lists
        val levelTitles = listOf("Novice", "Apprentice", "Scholar", "Sage", "Legend")
        val titleIdx = (currentLevel - 1).toInt().coerceIn(0, levelTitles.size - 1)
        val currentRank = levelTitles[titleIdx]

        // Goals
        val dailyGoal = context.getKey<Int>("DAILY_GOAL_MIN", 30) ?: 30
        val weeklyGoal = context.getKey<Int>("WEEKLY_GOAL_MIN", 180) ?: 180

        val dailyProgress = (totalMinutes.toFloat() / dailyGoal.toFloat()).coerceIn(0f, 1f)
        val weeklyProgress = (weekMinutes.toFloat() / weeklyGoal.toFloat()).coerceIn(0f, 1f)

        StatsData(
            totalHours = totalHours,
            currentStreak = currentStreak,
            bestStreak = bestStreak,
            totalChapters = totalChapters,
            customizations = customizations,
            todayMinutes = totalMinutes,
            weekMinutes = weekMinutes,
            monthMinutes = monthMinutes,
            currentLevel = currentLevel,
            progressHours = progressHours,
            progressPercentage = progressPercentage,
            currentRank = currentRank,
            dailyGoal = dailyGoal,
            weeklyGoal = weeklyGoal,
            dailyProgress = dailyProgress,
            weeklyProgress = weeklyProgress,
            weekHeights = weekHeights,
            weekLabels = weekLabels,
            avgPaceMinutes = avgPaceMinutes,
            midnightOilCount = midnightOilCount
        )
    }

    QuickNovelTheme {
        val containerColor = if (hasBackground) Color.Transparent else MaterialTheme.colorScheme.background
        
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.reading_status_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.Default.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                shareStatistics(context, stats)
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        actionIconContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                )
            },
            containerColor = containerColor,
            modifier = modifier.fillMaxSize()
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    // 1. Level Profile Card (Hero Display)
                    item {
                        ReadingStatsLevelCard(stats)
                    }

                    // 2. Metrics Pills Cards
                    item {
                        ReadingStatsMetricsRow(stats)
                    }

                    // 3. Streak Card
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .glassCard(RoundedCornerShape(20.dp))
                                .padding(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "${stats.currentStreak} Day Streak",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Best Streak: ${stats.bestStreak} days",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.LocalFireDepartment,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }
                    }

                    // 4. Goals Section
                    item {
                        Text(
                            text = "My Goals",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }

                    item {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            GoalCard(
                                type = "Daily",
                                current = stats.todayMinutes,
                                target = stats.dailyGoal,
                                progress = stats.dailyProgress,
                                onClick = {
                                    goalToChange = "Daily"
                                    showGoalDialog = true
                                }
                            )
                            GoalCard(
                                type = "Weekly",
                                current = stats.weekMinutes,
                                target = stats.weeklyGoal,
                                progress = stats.weeklyProgress,
                                onClick = {
                                    goalToChange = "Weekly"
                                    showGoalDialog = true
                                }
                            )
                        }
                    }

                    // 5. Weekly Stats (Bar Chart Card)
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .glassCard(RoundedCornerShape(24.dp))
                                .padding(20.dp)
                        ) {
                            Column {
                                Text(
                                    text = "Weekly Activity",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(bottom = 16.dp)
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(145.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    val maxTime = stats.weekHeights.maxOrNull()?.coerceAtLeast(1L) ?: 1L
                                    stats.weekHeights.zip(stats.weekLabels).forEachIndexed { idx, (heightVal, label) ->
                                        val barHeightPercent = (heightVal.toFloat() / maxTime.toFloat()).coerceAtLeast(0.05f)
                                        val isToday = idx == stats.weekHeights.size - 1
                                        val isSelected = selectedBarIndex == idx

                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null
                                                ) {
                                                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                                    selectedBarIndex = if (selectedBarIndex == idx) null else idx
                                                }
                                        ) {
                                            // Tooltip display
                                            Box(
                                                modifier = Modifier.height(30.dp),
                                                contentAlignment = Alignment.BottomCenter
                                            ) {
                                                androidx.compose.animation.AnimatedVisibility(
                                                    visible = isSelected,
                                                    enter = fadeIn() + scaleIn(initialScale = 0.8f),
                                                    exit = fadeOut() + scaleOut(targetScale = 0.8f)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .glassCard(RoundedCornerShape(8.dp), backgroundColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            text = "${heightVal / (1000 * 60)}m",
                                                            color = MaterialTheme.colorScheme.background,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(4.dp))

                                            Box(
                                                modifier = Modifier
                                                    .width(14.dp)
                                                    .fillMaxHeight(barHeightPercent * 0.7f)
                                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.onBackground
                                                        else if (isToday) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f).copy(alpha = 0.3f)
                                                    )
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isToday) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 6. Time Ranges Card
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .glassCard(RoundedCornerShape(20.dp))
                                .padding(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                TimeGridCell(label = "Today", minutes = stats.todayMinutes)
                                TimeGridCell(label = "This Week", minutes = stats.weekMinutes)
                                TimeGridCell(label = "This Month", minutes = stats.monthMinutes)
                            }
                        }
                    }

                    // 7. Achievements Section
                    item {
                        Text(
                            text = "Reader Achievements",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }

                    item {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val achievementTiers = remember(stats) {
                                getAchievementsList(stats)
                            }
                            achievementTiers.forEach { ach ->
                                AchievementCard(ach = ach)
                            }
                        }
                    }
                }
            }
        }
    }

    // Set Goal dialog overlay
    if (showGoalDialog && goalToChange != null) {
        val defaultVal = if (goalToChange == "Daily") 30 else 180
        val datastoreKey = if (goalToChange == "Daily") "DAILY_GOAL_MIN" else "WEEKLY_GOAL_MIN"
        var inputValue by remember { mutableStateOf(context.getKey<Int>(datastoreKey, defaultVal)?.toString() ?: "") }

        AlertDialog(
            onDismissRequest = { showGoalDialog = false },
            title = { Text(text = "Set $goalToChange Goal", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        text = "Enter your goal in minutes:",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                    OutlinedTextField(
                        value = inputValue,
                        onValueChange = { inputValue = it },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        placeholder = { Text("e.g., 30") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val value = inputValue.toIntOrNull() ?: defaultVal
                        context.setKey(datastoreKey, value)
                        showGoalDialog = false
                        reloadTrigger++
                    }
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showGoalDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

