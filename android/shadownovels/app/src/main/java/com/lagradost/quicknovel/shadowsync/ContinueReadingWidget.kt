/*
 * Copyright (C) 2026 Ahmedsh29
 *
 * This file is part of ShadowNovels.
 *
 * ShadowNovels is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the
 * Free Software Foundation, version 3 of the License.
 *
 * ShadowNovels is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with ShadowNovels. If not, see <https://www.gnu.org/licenses/>.
 */
package com.lagradost.quicknovel.shadowsync

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.FileProvider
import androidx.preference.PreferenceManager
import com.lagradost.quicknovel.MainActivity
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ReadActivity2
import java.io.File
import kotlin.math.roundToInt

class ContinueReadingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id -> appWidgetManager.updateAppWidget(id, buildViews(context)) }
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ContinueReadingWidget::class.java))
            ids.forEach { id -> manager.updateAppWidget(id, buildViews(context)) }
        }

        fun buildViews(context: Context): RemoteViews {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val name = prefs.getString(ShadowSync.PREF_CONTINUE_NAME, null)?.ifBlank { null }
            val pct = (prefs.getFloat(ShadowSync.PREF_CONTINUE_PCT, 0f) * 100).roundToInt()
            val chapter = prefs.getInt(ShadowSync.PREF_CONTINUE_CHAPTER, 0)
            val path = prefs.getString(ShadowSync.PREF_CONTINUE_PATH, null)

            val views = RemoteViews(context.packageName, R.layout.widget_continue_reading)
            views.setTextViewText(R.id.widget_title, name ?: "No book open yet")
            views.setTextViewText(
                R.id.widget_sub,
                when {
                    name == null -> "Open a book to pin it here"
                    chapter > 0 -> "$pct% · Chapter $chapter"
                    else -> "$pct% read"
                }
            )
            views.setProgressBar(R.id.widget_progress, 100, pct.coerceIn(0, 100), false)

            val file = path?.let { File(it) }
            val intent = if (file != null && file.isFile) {
                Intent(context, ReadActivity2::class.java).apply {
                    val uri = runCatching {
                        FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
                    }.getOrDefault(Uri.fromFile(file))
                    setDataAndType(uri, "quickstream")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            } else {
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            }
            val pending = PendingIntent.getActivity(
                context, 42, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pending)

            // Stored chapter is chapterIndex + 1 (ShadowSync.recordContinue), so it
            // is exactly the index of the next chapter. No stored chapter, no button.
            val hasNextChapter = file != null && file.isFile && chapter > 0
            views.setViewVisibility(
                R.id.widget_next_chapter,
                if (hasNextChapter) View.VISIBLE else View.GONE
            )
            if (hasNextChapter) {
                val nextIntent = Intent(intent).apply {
                    putExtra("shadow_target_index", chapter)
                }
                val nextPending = PendingIntent.getActivity(
                    context, 43, nextIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_next_chapter, nextPending)
            }
            return views
        }
    }
}
