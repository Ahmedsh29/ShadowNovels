package com.lagradost.quicknovel

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.READ_EXTERNAL_STORAGE
import android.Manifest.permission.WRITE_EXTERNAL_STORAGE
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import androidx.preference.PreferenceManager
import androidx.work.ListenableWorker
import coil3.Extras
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.lagradost.quicknovel.BaseApplication.Companion.context
import com.lagradost.quicknovel.BaseApplication.Companion.getKey
import com.lagradost.quicknovel.BaseApplication.Companion.getKeys
import com.lagradost.quicknovel.BaseApplication.Companion.removeKey
import com.lagradost.quicknovel.BaseApplication.Companion.setKey
import com.lagradost.quicknovel.BookDownloader2.LOCAL_EPUB
import com.lagradost.quicknovel.BookDownloader2.LOCAL_EPUB_MIN_SIZE
import com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE
import com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE_PDF
import com.lagradost.quicknovel.createQuickStream
import com.lagradost.quicknovel.getDirectory
import com.lagradost.quicknovel.CommonActivity.activity
import com.lagradost.quicknovel.CommonActivity.showToast
import com.lagradost.quicknovel.DataStore.mapper
import com.lagradost.quicknovel.DownloadFileWorkManager.Companion.viewModel
import com.lagradost.quicknovel.ImageDownloader.getImageBitmapFromUrl
import com.lagradost.quicknovel.NotificationHelper.etaToString
import com.lagradost.quicknovel.extractors.ExtractorApi
import com.lagradost.quicknovel.mvvm.logError
import com.lagradost.quicknovel.ui.ReadType
import com.lagradost.quicknovel.ui.download.DownloadFragment
import com.lagradost.quicknovel.ui.settings.getBasePath
import com.lagradost.quicknovel.ui.settings.getDefaultDir
import com.lagradost.quicknovel.ui.settings.findFileOrThrow
import com.lagradost.quicknovel.ui.settings.createFileOrThrow
import com.lagradost.quicknovel.util.Apis.Companion.getApiFromName
import com.lagradost.quicknovel.util.Apis.Companion.getApiFromNameOrNull
import com.lagradost.quicknovel.util.AppUtils.textToHtmlChapter
import com.lagradost.quicknovel.util.Coroutines.ioSafe
import com.lagradost.quicknovel.util.Coroutines.main
import com.lagradost.quicknovel.util.Event
import com.lagradost.quicknovel.util.ResultCached
import com.lagradost.quicknovel.util.UIHelper.colorFromAttribute
import com.lagradost.quicknovel.util.pmap
import com.lagradost.safefile.SafeFile
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripperByArea
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import me.ag2s.epublib.domain.Author
import me.ag2s.epublib.domain.EpubBook
import me.ag2s.epublib.domain.MediaType
import me.ag2s.epublib.domain.MediaTypes
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.epub.EpubReader
import me.ag2s.epublib.epub.EpubWriter
import me.ag2s.epublib.util.zip.AndroidZipFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException


@WorkerThread
@Throws
internal fun BookDownloader2.turnToEpub(
    author: String?,
    name: String,
    apiName: String,
    synopsis: String?
) {
    return BookDownloader2Helper.turnToEpub(activity, author, name, apiName, synopsis)
}


internal fun BookDownloader2.hasEpub(name: String): Boolean {
    return BookDownloader2Helper.hasEpub(activity, name)
}


internal fun BookDownloader2.openEpub(name: String, openInApp: Boolean? = null) {
    try {
        BookDownloader2Helper.openEpub(activity, name, openInApp)
    } catch (e: ErrorLoadingException) {
        showToast("File not found or can't create file. Please setup a custom folder path in storage settings of our app.")
    } catch (e: IOException) {
        showToast("File not found or can't create file. Please setup a custom folder path in storage settings of our app.")
    } catch (t: Throwable) {
        showToast("File not found or can't create file. Please setup a custom folder path in storage settings of our app.")
    }
}


internal fun BookDownloader2.initDownloadProgress() = ioSafe {
    downloadInfoMutex.withLock {
        val novels = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context ?: return@ioSafe).novelDao().getAll()
        for (novel in novels) {
            val res = com.lagradost.quicknovel.ui.download.DownloadFragment.DownloadData(
                source = novel.source,
                name = novel.name,
                author = novel.author,
                posterUrl = novel.posterUrl,
                rating = novel.rating,
                peopleVoted = novel.peopleVoted,
                views = novel.views,
                synopsis = novel.synopsis,
                tags = novel.tags,
                apiName = novel.apiName,
                lastUpdated = novel.lastUpdated,
                lastDownloaded = novel.lastDownloaded,
                filePath = novel.filePath,
                formatType = novel.formatType,
                hash = novel.hash,
                bookmarkType = novel.bookmarkType
            )

            val id = novel.id

            BookDownloader2Helper.downloadInfo(
                context,
                res.author,
                res.name,
                res.apiName
            )?.let { info ->
                downloadData[id] = res

                val state = novel.downloadStatus?.let { DownloadState.values().getOrNull(it) } ?: DownloadState.Nothing
                
                // Cleanup orphaned active states when the app starts up/reopens
                val cleanedState = if (state == DownloadState.IsDownloading || state == DownloadState.IsPending || state == DownloadState.IsPaused) {
                    DownloadState.IsStopped
                } else {
                    state
                }

                // Update the database to reflect the stopped state so both DB and memory are synchronized
                if (cleanedState != state) {
                    ioSafe {
                        val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context ?: return@ioSafe).novelDao()
                        dao.updateDownloadProgress(id, cleanedState.ordinal, novel.downloadProgress ?: info.progress, novel.downloadTotal ?: info.total)
                    }
                }

                downloadProgress[id] = DownloadProgressState(
                    state = cleanedState,
                    progress = novel.downloadProgress ?: info.progress,
                    total = novel.downloadTotal ?: info.total,
                    downloaded = novel.downloadProgress ?: info.downloaded,
                    lastUpdatedMs = System.currentTimeMillis(),
                    etaMs = null,
                    lastDbUpdateMs = System.currentTimeMillis(),
                    lastDbProgress = novel.downloadProgress ?: info.progress
                )
            }
        }
    }

    downloadDataRefreshed.invoke(0)
}


internal fun BookDownloader2.addPendingAction(id: Int, action: DownloadActionType) = ioSafe {
    addPendingActionAsync(id, action)
}


internal suspend fun BookDownloader2.addPendingActionAsync(id: Int, action: DownloadActionType) {
    // SSOT: Allow actions if the novel is in the download map and is in an active state.
    // We check state because currentDownloads might not be populated yet if the thread is just starting up.
    val (isActive, isOrphanedPause, hasLiveCoroutine) = downloadInfoMutex.withLock {
        val progress = downloadProgress[id]
        if (progress == null) {
            Triple(false, false, false)
        } else {
            val activeState = progress.state == DownloadState.IsDownloading ||
                    progress.state == DownloadState.IsPending ||
                    progress.state == DownloadState.IsPaused
            // An "orphaned pause" is a download showing IsPaused in-memory but with no
            // live coroutine. This happens when the app is killed mid-download.
            val hasLiveCoroutine = currentDownloadsMutex.withLock { currentDownloads.contains(id) }
            Triple(activeState, activeState && !hasLiveCoroutine, hasLiveCoroutine)
        }
    }

    // If we are NOT in an active state (Downloading/Pending/Paused), 
    // we only allow the Resume action (which will trigger a new download job).
    if (!isActive && action != DownloadActionType.Resume) {
        return
    }

    // If the coroutine is dead (crash/kill/stopped), a Resume action should restart the download
    // from where it left off, rather than writing to pendingAction that nobody is reading.
    if (action == DownloadActionType.Resume && !hasLiveCoroutine) {
        android.util.Log.d("DownloadRetry", "Resuming novel $id from force-close")
        val data = downloadInfoMutex.withLock { downloadData[id] } ?: return
        val progressState = downloadInfoMutex.withLock {
            downloadProgress[id]?.apply {
                state = DownloadState.IsDownloading
                downloadProgressChanged.invoke(Pair(id, this))
            }
        } ?: return

        // Update database state as well to maintain SSOT synchronization
        ioSafe {
            val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context ?: return@ioSafe).novelDao()
            dao.updateDownloadProgress(id, DownloadState.IsDownloading.ordinal, progressState.progress, progressState.total)
        }

        // Small delay to let the UI settle
        delay(300)

        val card = com.lagradost.quicknovel.ui.download.DownloadFragment.DownloadDataLoaded(
            source = data.source,
            name = com.lagradost.quicknovel.ui.download.BookMetaEdits.getName(id) ?: data.name,
            author = data.author,
            posterUrl = data.posterUrl,
            rating = data.rating,
            peopleVoted = data.peopleVoted,
            views = data.views,
            synopsis = data.synopsis,
            tags = data.tags,
            apiName = data.apiName,
            readCount = 0,
            downloadedCount = progressState.downloaded,
            downloadedTotal = progressState.total,
            ETA = "",
            state = DownloadState.IsDownloading,
            id = id,
            generating = false,
            lastUpdated = data.lastUpdated,
            lastDownloaded = data.lastDownloaded,
            filePath = data.filePath,
            formatType = data.formatType,
            hash = data.hash,
            bookmarkType = data.bookmarkType
        )
        DownloadFileWorkManager.download(card, context ?: return)
        return
    }

    // Normal path: if isActive and has a live coroutine, add to pendingAction
    if (isActive && hasLiveCoroutine) {
        pendingActionMutex.withLock {
            pendingAction[id] = action
        }
    }
}


internal suspend fun BookDownloader2.createNotification(
    id: Int,
    load: LoadResponse,
    stateProgressState: DownloadProgressState,
    show: Boolean = true,
    progressInBytes: Boolean = false
) {
    NotificationHelper.createNotification(
        activity,
        load.url, id, load, stateProgressState, show, progressInBytes
    )
}


internal suspend fun BookDownloader2.consumeAction(id: Int): DownloadActionType? {
    pendingActionMutex.withLock {
        pendingAction[id]?.let { action ->
            pendingAction -= id
            return action
        }
    }
    return null
}


internal suspend fun BookDownloader2.changeDownload(
    id: Int,
    action: DownloadProgressState.() -> Unit
): DownloadProgressState? {
    val (data, stateChanged, progressJumped, timePassed) = downloadInfoMutex.withLock {
        val progressState = downloadProgress[id] ?: return@withLock null
        val oldState = progressState.state
        val oldProgress = progressState.progress
        
        progressState.apply {
            action()
            lastUpdatedMs = System.currentTimeMillis()
        }
        
        val currentTime = System.currentTimeMillis()
        val stateChanged = progressState.state != oldState
        
        // Progress jump: 5% or more
        val progressJumped = if (progressState.total > 0 && progressState.lastDbProgress >= 0) {
            val currentPct = (progressState.progress * 100.0 / progressState.total)
            val lastPct = (progressState.lastDbProgress * 100.0 / progressState.total)
            Math.abs(currentPct - lastPct) >= 5.0
        } else true
        
        val timePassed = (currentTime - progressState.lastDbUpdateMs) >= 3000 // 3 seconds
        
        // Return whether we should update DB
        val shouldUpdateDb = stateChanged || progressJumped || timePassed
        
        if (shouldUpdateDb) {
            progressState.lastDbUpdateMs = currentTime
            progressState.lastDbProgress = progressState.progress
        }
        
        Quadruple(progressState.copy(), stateChanged, progressJumped, timePassed)
    } ?: return null

    // SSOT: Update DB on state change or throttled progress
    if (stateChanged || progressJumped || timePassed) {
        ioSafe {
            val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context ?: return@ioSafe).novelDao()
            dao.updateDownloadProgress(id, data.state.ordinal, data.progress, data.total)
        }
    }

    downloadProgressChanged.invoke(id to data)
    return data
}


internal fun BookDownloader2.migrateKeys(from: Int, to: Int, oldName: String, newName: String) {
    setKey(
        DOWNLOAD_TOTAL, to.toString(),
        getKey<Int>(DOWNLOAD_TOTAL, from.toString())
    )
    ioSafe {
        val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context ?: return@ioSafe).novelDao()
        val oldData = dao.getById(from)
        if (oldData != null) {
            dao.insert(oldData.copy(id = to))
            dao.deleteById(from)
        }
    }
    setKey(
        DOWNLOAD_EPUB_SIZE, to.toString(),
        getKey<Int>(DOWNLOAD_EPUB_SIZE, from.toString())
    )

    setKey(
        DOWNLOAD_OFFSET, to.toString(),
        getKey<Int>(DOWNLOAD_OFFSET, from.toString())
    )

    setKey(
        HISTORY_FOLDER, to.toString(),
        getKey<ResultCached>(HISTORY_FOLDER, from.toString())
    )
    removeKey(HISTORY_FOLDER, from.toString())

    setKey(
        RESULT_BOOKMARK, to.toString(),
        getKey<ResultCached>(RESULT_BOOKMARK, from.toString())
    )
    removeKey(RESULT_BOOKMARK, from.toString())

    setKey(
        RESULT_BOOKMARK_STATE, to.toString(),
        getKey<Int>(RESULT_BOOKMARK_STATE, from.toString())
    )
    removeKey(RESULT_BOOKMARK_STATE, from.toString())

    setKey(
        DOWNLOAD_EPUB_LAST_ACCESS, to.toString(),
        getKey<Long>(DOWNLOAD_EPUB_LAST_ACCESS, from.toString())
    )

    setKey(
        EPUB_CURRENT_POSITION, newName,
        getKey<Int>(EPUB_CURRENT_POSITION, oldName)
    )

    setKey(
        EPUB_CURRENT_POSITION_CHAPTER, newName,
        getKey<String>(EPUB_CURRENT_POSITION_CHAPTER, oldName)
    )

    setKey(
        EPUB_CURRENT_POSITION_SCROLL, newName,
        getKey<Int>(EPUB_CURRENT_POSITION_SCROLL, oldName)
    )
    setKey(
        EPUB_CURRENT_POSITION_SCROLL_CHAR, newName,
        getKey<Int>(EPUB_CURRENT_POSITION_SCROLL_CHAR, oldName)
    )
}


internal fun BookDownloader2.changeDownloadStart(load: LoadResponse, api: APIRepository, to: Int?) {
    val id = BookDownloader2Helper.generateId(load, api.name)
    if (to == null) {
        removeKey(DOWNLOAD_OFFSET, id.toString())
        return
    }

    setKey(
        DOWNLOAD_OFFSET, id.toString(), to,
    )
}


internal fun BookDownloader2.download(load: LoadResponse, context: Context, indices: List<Int>? = null) {
    val id = BookDownloader2Helper.generateId(load, load.apiName)
    DownloadFileWorkManager.download(load, context, id, indices)
}

internal data class Quadruple<out A, out B, out C, out D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
