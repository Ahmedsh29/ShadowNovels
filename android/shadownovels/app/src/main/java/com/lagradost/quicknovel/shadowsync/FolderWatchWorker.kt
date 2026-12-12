package com.lagradost.quicknovel.shadowsync

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.preference.PreferenceManager
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.lagradost.quicknovel.db.AppDatabase
import com.lagradost.quicknovel.sync.MetadataExtractionWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** One EPUB found in the watched tree, with its content hash resolved. */
data class WatchCandidate(
    val name: String,
    val size: Long,
    val mtime: Long,
    val docUri: String,
    val hashId: String,
) {
    val failedKey: String get() = "$name|$size|$mtime"
}

/** Outcome of a previously enqueued watch import, harvested from WorkManager. */
data class ImportHarvest(val failedKey: String, val hashId: String, val failed: Boolean)

/**
 * Pure scan decisions (spec #48): enqueue a candidate only when its content
 * hash is not already in the library, no identical import is in flight, and
 * this exact file (name+size+mtime) has not already failed to import.
 */
object FolderWatchLogic {
    fun decideImports(
        candidates: List<WatchCandidate>,
        libraryHashIds: Set<String>,
        inFlightHashIds: Set<String>,
        failedKeys: Set<String>,
    ): List<WatchCandidate> =
        candidates
            .filter { it.hashId !in libraryHashIds && it.hashId !in inFlightHashIds && it.failedKey !in failedKeys }
            .distinctBy { it.hashId }

    /** Failures worth remembering: real import failures, not hash duplicates
     *  (a duplicate's hash is in the library by harvest time; the hash rule
     *  alone keeps it out, and forgetting it lets a deleted book re-import). */
    fun harvestFailures(results: List<ImportHarvest>, libraryHashIds: Set<String>): Set<String> =
        results.filter { it.failed && it.hashId !in libraryHashIds }.map { it.failedKey }.toSet()
}

/**
 * Folder-watch auto-import (spec #48): periodically scans the user-picked
 * SAF tree (top level only) and enqueues MetadataExtractionWorker for new
 * EPUBs — those whose content hash is not already in the library. Candidate
 * hashes are cached by (size, mtime) so steady-state scans never re-read
 * files; only new/changed files are hashed. Inert when no folder is set.
 */
class FolderWatchWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        val treeUriStr = prefs.getString(PREF_URI, null)?.ifBlank { null }
            ?: return@withContext Result.success()

        val root = try {
            DocumentFile.fromTreeUri(ctx, Uri.parse(treeUriStr))
        } catch (e: SecurityException) {
            onPermissionLost(ctx)
            return@withContext Result.success()
        } catch (e: IllegalArgumentException) {
            onPermissionLost(ctx)
            return@withContext Result.success()
        }
        if (root == null) {
            onPermissionLost(ctx)
            return@withContext Result.success()
        }

        val files = try {
            root.listFiles().filter { it.isFile && it.name?.endsWith(".epub", ignoreCase = true) == true }
        } catch (e: SecurityException) {
            onPermissionLost(ctx)
            return@withContext Result.success()
        } catch (e: FileNotFoundException) {
            onPermissionLost(ctx)
            return@withContext Result.success()
        }

        val dao = AppDatabase.getDatabase(ctx).novelDao()
        val libraryHashIds = dao.getAll().mapNotNull { ShadowSync.hashIdFromFullHex(it.hash) }.toSet()

        val failedKeys = harvest(ctx, libraryHashIds)
        val inFlight = inFlightHashIds(ctx)

        val cache = JSONObject(prefs.getString(PREF_HASH_CACHE, "{}") ?: "{}")
        val candidates = mutableListOf<WatchCandidate>()
        var cacheDirty = false
        for (file in files) {
            val name = file.name ?: continue
            val size = file.length()
            val mtime = file.lastModified()
            val docUri = file.uri.toString()
            val hit = cache.optJSONObject(docUri)
            val hashId = if (hit != null && hit.optLong("s") == size && hit.optLong("m") == mtime) {
                hit.optString("h").takeIf { it.startsWith("b_") }
            } else {
                sha256HashId(ctx, file.uri)?.also {
                    cache.put(docUri, JSONObject().put("h", it).put("s", size).put("m", mtime))
                    cacheDirty = true
                }
            } ?: continue
            candidates += WatchCandidate(name, size, mtime, docUri, hashId)
        }
        if (cacheDirty) {
            prefs.edit().putString(PREF_HASH_CACHE, cache.toString()).apply()
        }

        val toImport = FolderWatchLogic.decideImports(candidates, libraryHashIds, inFlight, failedKeys)
        for (cand in toImport) {
            val request = OneTimeWorkRequestBuilder<MetadataExtractionWorker>()
                .setInputData(
                    workDataOf(
                        "uri" to cand.docUri,
                        "fileName" to cand.name,
                        "mimeType" to "application/epub+zip",
                        "watchName" to cand.name,
                        "watchSize" to cand.size,
                        "watchMtime" to cand.mtime,
                        "watchHash" to cand.hashId,
                    )
                )
                .addTag(TAG_IMPORT)
                .addTag("watchhash:${cand.hashId}")
                .addTag("watchkey:${Uri.encode(cand.failedKey)}")
                .build()
            WorkManager.getInstance(ctx).enqueue(request)
        }
        Log.i(TAG, "scan: ${files.size} epub(s), ${candidates.size} hashed, ${toImport.size} import(s) enqueued")
        Result.success()
    }

    private fun onPermissionLost(ctx: Context) {
        PreferenceManager.getDefaultSharedPreferences(ctx).edit()
            .remove(PREF_URI)
            .putBoolean(PREF_LOST, true)
            .apply()
        Log.w(TAG, "watch folder permission lost; cleared watched folder")
        cancel(ctx)
    }

    /** Fold finished import outcomes into the persisted failed set. */
    private fun harvest(ctx: Context, libraryHashIds: Set<String>): Set<String> {
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        val stored = mutableSetOf<String>()
        runCatching {
            val arr = JSONArray(prefs.getString(PREF_FAILED, "[]") ?: "[]")
            for (i in 0 until arr.length()) stored += arr.optString(i)
        }
        val wm = WorkManager.getInstance(ctx)
        val results = runCatching {
            wm.getWorkInfosByTag(TAG_IMPORT).get().mapNotNull { info ->
                // WorkInfo exposes no input data in WorkManager 2.9; the
                // enqueue tags carry the harvest metadata instead.
                val key = info.tags.firstOrNull { it.startsWith("watchkey:") }
                    ?.removePrefix("watchkey:")?.let { Uri.decode(it) }
                    ?: return@mapNotNull null
                val hash = info.tags.firstOrNull { it.startsWith("watchhash:") }
                    ?.removePrefix("watchhash:") ?: return@mapNotNull null
                ImportHarvest(
                    failedKey = key,
                    hashId = hash,
                    failed = info.state == WorkInfo.State.FAILED,
                )
            }
        }.getOrDefault(emptyList())
        // Only terminal states are harvestable; prune finished work so the
        // tag query stays small.
        if (results.isNotEmpty()) runCatching { wm.pruneWork() }
        val failures = FolderWatchLogic.harvestFailures(results, libraryHashIds)
        if (failures.isNotEmpty()) {
            stored += failures
            prefs.edit().putString(PREF_FAILED, JSONArray(stored.toList()).toString()).apply()
        }
        return stored
    }

    private fun inFlightHashIds(ctx: Context): Set<String> =
        runCatching {
            WorkManager.getInstance(ctx).getWorkInfosByTag(TAG_IMPORT).get()
                .filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
                .mapNotNull { info ->
                    info.tags.firstOrNull { it.startsWith("watchhash:") }?.removePrefix("watchhash:")
                }
                .toSet()
        }.getOrDefault(emptySet())

    private fun sha256HashId(ctx: Context, uri: Uri): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        } ?: return null
        "b_" + md.digest().joinToString("") { "%02x".format(it) }.take(16)
    }.getOrNull()

    companion object {
        private const val TAG = "FolderWatchWorker"
        const val TAG_IMPORT = "folder_watch_import"
        private const val UNIQUE_PERIODIC = "folder_watch_periodic"
        private const val UNIQUE_ONCE = "folder_watch_once"
        const val PREF_URI = "watch_folder_uri"
        const val PREF_LOST = "watch_folder_lost"
        private const val PREF_HASH_CACHE = "watch_hash_cache"
        private const val PREF_FAILED = "watch_failed_keys"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<FolderWatchWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun enqueueOnce(context: Context) {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            if (prefs.getString(PREF_URI, null).isNullOrBlank()) return
            val request = OneTimeWorkRequestBuilder<FolderWatchWorker>().build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_ONCE, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(UNIQUE_PERIODIC)
            wm.cancelUniqueWork(UNIQUE_ONCE)
        }

        /** Enqueued/running import count for the settings summary (IO only). */
        fun pendingImportCount(context: Context): Int = runCatching {
            WorkManager.getInstance(context).getWorkInfosByTag(TAG_IMPORT).get()
                .count { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
        }.getOrDefault(0)
    }
}
