package com.lagradost.quicknovel.shadowsync

import android.content.Context
import android.util.Log
import androidx.preference.PreferenceManager
import com.lagradost.quicknovel.DataStore.getKey
import com.lagradost.quicknovel.util.UsageStatsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Date

/**
 * Reading-stats snapshot sync (spec #110): uploads the phone's existing
 * UsageStats aggregates (the same numbers the Reading Status screen
 * computes) to the PC companion's /api/stats sidecar, only when changed.
 * The PC Stats drawer renders these verbatim, so phone and PC agree.
 */
object StatsSync {
    private const val TAG = "StatsSync"
    private const val PREF_SIG = "stats_snapshot_sig"

    fun buildSnapshot(context: Context): JSONObject {
        val totalMs = context.getKey<Long>("TOTAL_READING_TIME", 0L) ?: 0L
        val totalChapters = context.getKey<Int>("TOTAL_CHAPTERS_READ", 0) ?: 0
        val calendar = Calendar.getInstance()
        val todayMs = UsageStatsManager.getDailyTimeMs(context, calendar.time)
        val weekHeights = mutableListOf<Long>()
        var weekMs = 0L
        for (i in 0 until 7) {
            val dayMs = UsageStatsManager.getDailyTimeMs(context, calendar.time)
            weekMs += dayMs
            weekHeights.add(0, dayMs)
            calendar.add(Calendar.DAY_OF_YEAR, -1)
        }
        calendar.time = Date()
        var monthMs = 0L
        for (i in 0 until 30) {
            monthMs += UsageStatsManager.getDailyTimeMs(context, calendar.time)
            calendar.add(Calendar.DAY_OF_YEAR, -1)
        }
        return JSONObject()
            .put("totalMs", totalMs)
            .put("totalChapters", totalChapters)
            .put("currentStreak", UsageStatsManager.getActiveStreak(context))
            .put("bestStreak", context.getKey<Int>("BEST_STREAK", 0) ?: 0)
            .put("customizations", context.getKey<Int>("CUSTOMIZATION_COUNT", 0) ?: 0)
            .put("midnightOil", context.getKey<Int>("MIDNIGHT_OIL_COUNT", 0) ?: 0)
            .put("todayMinutes", todayMs / 60000)
            .put("weekMinutes", weekMs / 60000)
            .put("monthMinutes", monthMs / 60000)
            .put("weekHeightsMs", JSONArray(weekHeights))
            .put("dailyGoalMin", context.getKey<Int>("DAILY_GOAL_MIN", 30) ?: 30)
            .put("weeklyGoalMin", context.getKey<Int>("WEEKLY_GOAL_MIN", 180) ?: 180)
            .put("updatedAt", System.currentTimeMillis())
    }

    /** POST the snapshot when it changed since the last successful push. */
    suspend fun pushIfChanged(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!ShadowSync.isEnabled(context)) return@withContext false
        val base = ShadowSync.pcUrl(context)
        if (base.isBlank()) return@withContext false
        val snapshot = runCatching { buildSnapshot(context) }
            .onFailure { Log.w(TAG, "snapshot build failed", it) }
            .getOrNull() ?: return@withContext false
        val sig = snapshot.toString()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (prefs.getString(PREF_SIG, null) == sig) return@withContext false
        val ok = ShadowSync.httpPostJson("$base/api/stats", snapshot, context)
        if (ok) prefs.edit().putString(PREF_SIG, sig).apply()
        ok
    }
}
