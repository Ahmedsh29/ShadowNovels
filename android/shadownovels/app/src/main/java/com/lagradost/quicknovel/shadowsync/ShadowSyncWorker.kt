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

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import androidx.preference.PreferenceManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lagradost.quicknovel.DataStore.getKey
import com.lagradost.quicknovel.EPUB_CURRENT_POSITION_READ_AT
import com.lagradost.quicknovel.EPUB_CURRENT_POSITION_SCROLL_CHAR
import java.util.concurrent.TimeUnit

/**
 * Background autosync: every 15 minutes (Android's periodic floor) while
 * network is available, pushes the latest locally-read position to the PC
 * companion when that position changed since the last successful background
 * push, plus bookmark/highlight sync. This is what makes the PC catch up
 * after booting without the user opening the phone app — the reader's own
 * resume-time pull/push still runs on every open and remains authoritative.
 *
 * Safety: before pushing, the worker fetches the PC record; if it is from
 * another device and newer than the last local read, the push is skipped so
 * a stale phone position never overwrites newer PC reading with a fresh
 * timestamp. The reader adopts the remote position on next open.
 */
class ShadowSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!ShadowSync.isEnabled(ctx) || ShadowSync.pcUrl(ctx).isBlank()) return Result.success()
        return runCatching {
            pushLatestPosition(ctx)
            ShadowSync.syncBookmarks(ctx)
            HighlightSync.sync(ctx)
            ShadowSync.uploadMissingBooks(ctx)
            ShadowSync.downloadMissingBooks(ctx)
            Result.success()
        }.onFailure { Log.w(TAG, "periodic sync failed, will retry", it) }
            .getOrElse { Result.retry() }
    }

    private suspend fun pushLatestPosition(ctx: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        val name = prefs.getString(ShadowSync.PREF_CONTINUE_NAME, null)?.ifBlank { null } ?: return
        val percent = prefs.getFloat(ShadowSync.PREF_CONTINUE_PCT, 0f).toDouble()
        val chapterIndex = prefs.getInt(ShadowSync.PREF_CONTINUE_CHAPTER, 0) - 1
        val href = prefs.getString(ShadowSync.PREF_CONTINUE_HREF, null)
        val scrollChar = runCatching { ctx.getKey<Int>(EPUB_CURRENT_POSITION_SCROLL_CHAR, name) }
            .getOrNull() ?: 0
        val signature = "$percent:$chapterIndex:$href:$scrollChar"
        if (prefs.getString(ShadowSync.PREF_LAST_WORKER_SIG, null) == signature) return

        val localReadAt = runCatching {
            ctx.getKey<Long>(EPUB_CURRENT_POSITION_READ_AT, "$name/$chapterIndex")
        }.getOrNull() ?: 0L
        val syncId = ShadowSync.syncIdForTitle(ctx, name)
        val remote = ShadowSync.fetchProgress(ctx, syncId)
        if (remote != null && remoteIsNewer(remote.device, remote.updatedAt, localReadAt)) {
            Log.i(TAG, "remote position newer than local read for $name; skipping background push")
            return
        }
        val pushed = ShadowSync.push(
            ctx,
            ShadowSync.Progress(
                id = syncId,
                name = name,
                percent = percent,
                chapterHref = href,
                chapterIndex = chapterIndex.takeIf { it >= 0 },
                scrollOffset = scrollChar.takeIf { it > 0 },
            ),
        )
        if (pushed) {
            prefs.edit().putString(ShadowSync.PREF_LAST_WORKER_SIG, signature).apply()
        }
    }

    companion object {
        private const val TAG = "ShadowSyncWorker"
        private const val UNIQUE_NAME = "shadow_periodic_sync"
        private const val UNIQUE_RECONNECT_NAME = "shadow_reconnect_sync"
        private var reconnectCallbackRegistered = false

        /** One-off sync enqueued when connectivity is regained. */
        fun enqueueReconnectSync(context: Context) {
            val request = OneTimeWorkRequestBuilder<ShadowSyncWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_RECONNECT_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        /**
         * Register (once per process) for connectivity regain so a phone
         * that comes back online syncs even while the app sits unfocused;
         * the periodic work above remains the fallback when the process dies.
         */
        fun registerReconnectCallback(context: Context) {
            synchronized(this) {
                if (reconnectCallbackRegistered) return
                reconnectCallbackRegistered = true
            }
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            runCatching {
                cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        if (ShadowSync.isEnabled(context)) enqueueReconnectSync(context)
                    }
                })
            }
        }

        /** True when a remote record should block a background push of the local position. */
        fun remoteIsNewer(remoteDevice: String?, remoteUpdatedAt: Long, localReadAt: Long): Boolean =
            !remoteDevice.isNullOrBlank() && remoteDevice != "phone" &&
                localReadAt > 0L && remoteUpdatedAt > localReadAt

        fun schedule(context: Context) {
            if (!ShadowSync.isEnabled(context)) return
            registerReconnectCallback(context)
            val request = PeriodicWorkRequestBuilder<ShadowSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_RECONNECT_NAME)
        }
    }
}
