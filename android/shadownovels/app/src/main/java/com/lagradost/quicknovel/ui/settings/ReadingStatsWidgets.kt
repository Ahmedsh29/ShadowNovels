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


@Composable
fun PillMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    Box(
        modifier = modifier
            .height(96.dp)
            .glassCard(RoundedCornerShape(16.dp))
            .padding(vertical = 12.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
        }
    }
}


@Composable
fun GoalCard(
    type: String,
    current: Long,
    target: Int,
    progress: Float,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glassCard(RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .padding(16.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$type Reading Goal",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "Edit Goal",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.onBackground,
                trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.12f)
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "$current / $target min",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                fontWeight = FontWeight.Medium
            )
        }
    }
}


@Composable
fun TimeGridCell(
    label: String,
    minutes: Long
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 8.dp)
    ) {
        Text(
            text = "${minutes}m",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
        )
    }
}


@Composable
fun AchievementCard(ach: Achievement) {
    val isCompleted = ach.currentProgress >= ach.maxProgress
    val progressPercent = (ach.currentProgress.toFloat() / ach.maxProgress.toFloat()).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glassCard(RoundedCornerShape(20.dp))
            .padding(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(
                        if (isCompleted) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when (ach.icon) {
                        R.drawable.ic_baseline_autorenew_24 -> Icons.Default.Loop
                        R.drawable.ic_baseline_color_lens_24 -> Icons.Default.Palette
                        1 -> Icons.Default.NightsStay
                        2 -> Icons.Default.EmojiEvents
                        else -> Icons.Default.MenuBook
                    },
                    contentDescription = null,
                    tint = if (isCompleted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = ach.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Completed",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Text(
                    text = ach.desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )

                Spacer(modifier = Modifier.height(6.dp))

                LinearProgressIndicator(
                    progress = { if (isCompleted) 1f else progressPercent },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.onBackground,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.1f)
                )
            }
        }
    }
}


// Stats Holder Data Class
data class StatsData(
    val totalHours: Long,
    val currentStreak: Int,
    val bestStreak: Int,
    val totalChapters: Int,
    val customizations: Int,
    val todayMinutes: Long,
    val weekMinutes: Long,
    val monthMinutes: Long,
    val currentLevel: Long,
    val progressHours: Long,
    val progressPercentage: Float,
    val currentRank: String,
    val dailyGoal: Int,
    val weeklyGoal: Int,
    val dailyProgress: Float,
    val weeklyProgress: Float,
    val weekHeights: List<Long>,
    val weekLabels: List<String>,
    val avgPaceMinutes: Long,
    val midnightOilCount: Int
)


// Helper to construct Roman Numerals
internal fun toRoman(number: Int): String {
    if (number <= 0) return ""
    val romanValues = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
    val romanSymbols = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
    
    var n = number
    val res = StringBuilder()
    for (i in romanValues.indices) {
        while (n >= romanValues[i]) {
            res.append(romanSymbols[i])
            n -= romanValues[i]
        }
    }
    return res.toString()
}


// Achievements list factory
data class Achievement(
    val title: String,
    val desc: String,
    val icon: Int,
    val currentProgress: Int,
    val maxProgress: Int
)


internal fun getAchievementsList(stats: StatsData): List<Achievement> {
    val streakTiers = listOf(3, 7, 30, 100, 365)
    val chapterTiers = listOf(10, 50, 100, 500, 1000, 5000)
    val customTiers = listOf(5, 15, 50, 100)
    val midnightTiers = listOf(5, 15, 30, 50)
    val bookwormTiers = listOf(1, 5, 10, 25, 50, 100)

    fun getTier(valIn: Int, tiers: List<Int>): Pair<Int, Int> {
        val tierIndex = tiers.indexOfFirst { valIn < it }
        return if (tierIndex == -1) {
            tiers.last() to tiers.size
        } else {
            tiers[tierIndex] to tierIndex
        }
    }

    val (nextStreak, streakLvl) = getTier(stats.currentStreak, streakTiers)
    val (nextChapter, chapterLvl) = getTier(stats.totalChapters, chapterTiers)
    val (nextCustom, customLvl) = getTier(stats.customizations, customTiers)
    val (nextMidnight, midnightLvl) = getTier(stats.midnightOilCount, midnightTiers)
    val (nextBookworm, bookwormLvl) = getTier(stats.totalHours.toInt(), bookwormTiers)

    return listOf(
        Achievement(
            title = if (streakLvl > 0) "Habit Former ${toRoman(streakLvl + 1)}" else "Early Bird",
            desc = "Maintain a $nextStreak-day streak",
            icon = R.drawable.ic_baseline_autorenew_24,
            currentProgress = stats.currentStreak,
            maxProgress = nextStreak
        ),
        Achievement(
            title = "Page Turner ${toRoman(chapterLvl + 1)}",
            desc = "Read $nextChapter chapters",
            icon = R.drawable.ic_baseline_menu_book_24,
            currentProgress = stats.totalChapters,
            maxProgress = nextChapter
        ),
        Achievement(
            title = "Customizer ${toRoman(customLvl + 1)}",
            desc = "Personalize fonts/themes $nextCustom times",
            icon = R.drawable.ic_baseline_color_lens_24,
            currentProgress = stats.customizations,
            maxProgress = nextCustom
        ),
        Achievement(
            title = "Midnight Oil ${toRoman(midnightLvl + 1)}",
            desc = "Read $nextMidnight times after midnight (12 AM - 4 AM)",
            icon = 1,
            currentProgress = stats.midnightOilCount,
            maxProgress = nextMidnight
        ),
        Achievement(
            title = "Bookworm ${toRoman(bookwormLvl + 1)}",
            desc = "Spend $nextBookworm hours reading",
            icon = 2,
            currentProgress = stats.totalHours.toInt(),
            maxProgress = nextBookworm
        )
    )
}


// Statistics Sharing Intent
internal fun shareStatistics(context: Context, stats: StatsData) {
    val date = SimpleDateFormat("dd MMMM yyyy", Locale.getDefault()).format(Date())
    val text = """
        📖 *My Reading Stats - $date* 📖

        🏆 Reader Level: ${stats.currentRank} (Level ${stats.currentLevel})
        🔥 Streak: ${stats.currentStreak} days
        📖 Chapters Read: ${stats.totalChapters}
        🕒 Time Spent: ${stats.todayMinutes / 60}h ${stats.todayMinutes % 60}m
        
        🎯 Goals:
        Daily: ${stats.todayMinutes}/${stats.dailyGoal} min
        Weekly: ${stats.weekMinutes}/${stats.weeklyGoal} min

        ✨ Reading with *ShadowNovels*
    """.trimIndent()

    val sendIntent = Intent().apply {
        action = Intent.ACTION_SEND
        putExtra(Intent.EXTRA_TEXT, text)
        type = "text/plain"
    }
    val shareIntent = Intent.createChooser(sendIntent, null).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(shareIntent)
}

