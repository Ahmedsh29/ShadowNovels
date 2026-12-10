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

object BookDownloader2Helper {
    const val IMPORT_SOURCE = "Download"
    const val IMPORT_SOURCE_PDF = "importsourcepdf"
    internal val fs = File.separatorChar
    internal const val reservedChars = "|\\?*<\":>+[]/'"

    internal val cachedBitmaps = hashMapOf<String, Bitmap>()
}

object ImageDownloader {
    internal val cachedBitmapMutex = Mutex()
    internal val cachedBitmaps = hashMapOf<String, Bitmap>()

    suspend fun Context.getImageBitmapFromUrl(
        url: String,
        headers: Map<String, String>? = null
    ): Bitmap? {
        try {
            with(cachedBitmapMutex) {
                if (cachedBitmaps.containsKey(url)) {
                    return cachedBitmaps[url]
                }
            }

            val imageLoader = SingletonImageLoader.get(this)

            val request = ImageRequest.Builder(this)
                .data(url)
                .apply {
                    headers?.forEach { (key, value) ->
                        extras[Extras.Key<String>(key)] = value
                    }
                }
                .build()

            val bitmap = runBlocking {
                val result = imageLoader.execute(request)
                (result as? SuccessResult)?.image?.asDrawable(applicationContext.resources)
                    ?.toBitmap()
            }

            bitmap?.let {
                with(cachedBitmapMutex) {
                    cachedBitmaps[url] = it
                }
            }

            return bitmap
        } catch (e: Exception) {
            logError(e)
            return null
        }
    }
}

object BookDownloader2 {
    internal val streamMutex = Mutex()

    internal val streamResultMutex = Mutex()
    internal val readEpubMutex = Mutex()

    internal val deleteNovelMutex = Mutex()
    internal val getNewTotalChaptersSemaphore = Semaphore(5)
    val downloadInfoMutex = Mutex()
    val downloadProgress: HashMap<Int, DownloadProgressState> =
        hashMapOf()
    val downloadData: HashMap<Int, DownloadFragment.DownloadData> = hashMapOf()

    val downloadProgressChanged = Event<Pair<Int, DownloadProgressState>>()
    val downloadDataChanged = Event<Pair<Int, DownloadFragment.DownloadData>>()
    val downloadRemoved = Event<Int>()
    val downloadDataRefreshed = Event<Int>()

    val currentDownloadsMutex = Mutex()
    val currentDownloads: HashSet<Int> = hashSetOf()

    internal val pendingActionMutex = Mutex()
    internal val pendingAction: HashMap<Int, DownloadActionType> = hashMapOf()

    internal val migrationNovelMutex = Mutex()

    const val LOCAL_EPUB: String = "local_epub.epub"
    const val LOCAL_EPUB_MIN_SIZE: Long = 1000

    //to avoid img headers or icons
    val MIN_IMAGE_SIZE = 30 * 1024


    @WorkerThread
    suspend fun downloadWorkThread(
        load: StreamResponse,
        api: APIRepository,
        range: ClosedRange<Int>
    ) {
        val filesDir = activity?.filesDir ?: return
        val sApiName = BookDownloader2Helper.sanitizeFilename(api.name)
        val sAuthor =
            BookDownloader2Helper.sanitizeFilename(load.author ?: "")
        val sName = BookDownloader2Helper.sanitizeFilename(load.name)
        val id = BookDownloader2Helper.generateId(load, api.name)

        val totalItems = range.endInclusive + 1
        val alreadyDownloaded =
            (filesDir.listFiles()?.mapNotNull { it.nameWithoutExtension.toIntOrNull() }
                ?.count { it < range.start } ?: 0).toLong()
        //println("alreadyDownloaded:$alreadyDownloaded")
        //println("totalItems:$totalItems")
        setPrefixData(load, api.name, totalItems.toLong(), alreadyDownloaded)

        val downloadedTotal = java.util.concurrent.atomic.AtomicLong(0L) // how many successful get requests
        val failedChapters = java.util.concurrent.atomic.AtomicLong(0L)  // chapters that failed all retries — tracked but do NOT abort the loop
        val consecutiveFailures = java.util.concurrent.atomic.AtomicInteger(0)

        try {
            // 1. download the image
            downloadImage(load, sApiName, sAuthor, sName, filesDir)

            // 2. download the text files
            var currentState = DownloadState.IsDownloading
            val timePerLoadMs = java.util.concurrent.atomic.AtomicReference(1000.0)
            val semaphore = Semaphore(5)

            coroutineScope {
                val jobs = mutableListOf<kotlinx.coroutines.Job>()

                for (index in range.start..range.endInclusive) {
                    val data = load.data.getOrNull(index) ?: continue

                    // consume any action and wait until not paused
                    while (true) {
                        when (consumeAction(id)) {
                            DownloadActionType.Pause -> {
                                DownloadState.IsPaused
                            }

                            DownloadActionType.Resume -> DownloadState.IsDownloading
                            DownloadActionType.Stop -> DownloadState.IsStopped
                            else -> null
                        }?.let { newState ->
                            // if a new state is consumed then push that data instantly
                            changeDownload(id) {
                                state = newState
                            }?.let { progressState ->
                                createNotification(id, load, progressState)
                            }
                            currentState = newState
                        }
                        if (currentState != DownloadState.IsPaused) {
                            break
                        }
                        delay(200)
                    }

                    if (currentState == DownloadState.IsStopped) {
                        break
                    }

                    val filepath =
                        filesDir.toString() + BookDownloader2Helper.getFilename(
                            sApiName,
                            sAuthor,
                            sName,
                            index
                        )
                    val rFile = File(filepath)
                    if (rFile.exists()) {
                        if (rFile.length() > 10) { // TO PREVENT INVALID FILE FROM HAVING TO REMOVE EVERYTHING
                            continue
                        }
                    }

                    semaphore.acquire()

                    jobs.add(launch(Dispatchers.IO) {
                        try {
                            val beforeDownloadTime = System.currentTimeMillis()
                            val hasDownloadedChapter =
                                BookDownloader2Helper.downloadIndividualChapter(filepath, api, data)

                            if (hasDownloadedChapter) {
                                downloadedTotal.incrementAndGet()
                                consecutiveFailures.set(0) // Reset on success!
                                // Fix: Polite inter-chapter delay when the provider has no rate limit configured.
                                // Avoids hammering the server and triggering anti-bot protection.
                                if (api.rateLimitTime <= 0) {
                                    delay(300L)
                                }
                            } else {
                                // Fix: Skip the failed chapter and continue — one bad chapter should
                                // not abort the entire download of a 2000-chapter novel.
                                failedChapters.incrementAndGet()
                                val currentFails = consecutiveFailures.incrementAndGet()
                                if (currentFails >= 10) {
                                    // Persistent failures: auto-pause to prevent heavy loops and notify the user
                                    addPendingActionAsync(id, DownloadActionType.Pause)
                                    main {
                                        showToast("Download paused: Server is rate-limiting or blocking requests. Please try again later.", Toast.LENGTH_LONG)
                                    }
                                }
                            }

                            val processedItems = index - range.start +
                                    if (hasDownloadedChapter) {
                                        1
                                    } else {
                                        0
                                    }

                            val afterDownloadTime = System.currentTimeMillis()
                            val curTime = timePerLoadMs.get()
                            timePerLoadMs.set((afterDownloadTime - beforeDownloadTime) * 0.2 + curTime * 0.8)

                            changeDownload(id) {
                                if (index.toLong() + 1L > this.progress) {
                                    this.progress = index.toLong() + 1L
                                }
                                this.downloaded = downloadedTotal.get() + alreadyDownloaded
                                state = currentState
                                etaMs = (timePerLoadMs.get() * (range.endInclusive - index)).toLong()
                            }?.let { progressState ->
                                createNotification(id, load, progressState)
                            }
                        } finally {
                            semaphore.release()
                        }
                    })
                }
                jobs.forEach { it.join() }
            }

            // finally call it before changeDownload
            if (downloadedTotal.get() > 0) {
                setSuffixData(load, api.name)
            }

            // Fix: Determine final state from actual outcome.
            // Failed only if nothing was downloaded at all; otherwise Done (even if some chapters failed).
            val finalState = if (downloadedTotal.get() == 0L && failedChapters.get() > 0L)
                DownloadState.IsFailed else DownloadState.IsDone
            changeDownload(id) {
                this.progress = totalItems.toLong()
                this.downloaded = range.endInclusive + 1 - range.start + alreadyDownloaded
                state = finalState
            }?.let { progressState ->
                if (downloadedTotal.get() > 0 || failedChapters.get() > 0)
                    createNotification(
                        id,
                        load,
                        progressState
                    )
            }
        } catch (t: Throwable) {
            // also set it here in case of exception
            if (downloadedTotal.get() > 0) {
                setSuffixData(load, api.name)
            }
            changeDownload(id) {
                state = DownloadState.IsFailed
            }
            logError(t)
        } finally {
            currentDownloadsMutex.withLock {
                currentDownloads -= id
            }
        }
    }

    @WorkerThread
    suspend fun downloadWorkThread(
        load: StreamResponse,
        api: APIRepository,
        indices: List<Int>
    ) {
        val filesDir = context?.filesDir ?: return
        val sApiName = BookDownloader2Helper.sanitizeFilename(api.name)
        val sAuthor = BookDownloader2Helper.sanitizeFilename(load.author ?: "")
        val sName = BookDownloader2Helper.sanitizeFilename(load.name)
        val id = BookDownloader2Helper.generateId(load, api.name)
        val totalItems = indices.size.toLong()
        setPrefixData(load, api.name, totalItems, 0L)

        val downloadedTotal = java.util.concurrent.atomic.AtomicLong(0L)
        val failedChapters = java.util.concurrent.atomic.AtomicLong(0L)  // chapters that failed all retries — tracked but do NOT break the loop
        val consecutiveFailures = java.util.concurrent.atomic.AtomicInteger(0)

        try {
            downloadImage(load, sApiName, sAuthor, sName, filesDir)
            var currentState = DownloadState.IsDownloading
            val semaphore = Semaphore(5)

            coroutineScope {
                val jobs = mutableListOf<kotlinx.coroutines.Job>()

                for ((indexInBatch, index) in indices.withIndex()) {
                    val data = load.data.getOrNull(index) ?: continue

                    while (true) {
                        when (consumeAction(id)) {
                            DownloadActionType.Pause -> DownloadState.IsPaused
                            DownloadActionType.Resume -> DownloadState.IsDownloading
                            DownloadActionType.Stop -> DownloadState.IsStopped
                            else -> null
                        }?.let { newState ->
                            changeDownload(id) { state = newState }?.let { progressState ->
                                createNotification(id, load, progressState)
                            }
                            currentState = newState
                        }
                        if (currentState != DownloadState.IsPaused) break
                        delay(200)
                    }

                    if (currentState == DownloadState.IsStopped) break

                    val filepath = filesDir.toString() + BookDownloader2Helper.getFilename(sApiName, sAuthor, sName, index)
                    val rFile = File(filepath)
                    if (rFile.exists() && rFile.length() > 10) {
                        downloadedTotal.incrementAndGet()
                        continue
                    }

                    semaphore.acquire()

                    jobs.add(launch(Dispatchers.IO) {
                        try {
                            val hasDownloadedChapter = BookDownloader2Helper.downloadIndividualChapter(filepath, api, data)
                            if (hasDownloadedChapter) {
                                downloadedTotal.incrementAndGet()
                                consecutiveFailures.set(0) // Reset on success!
                                // Polite inter-chapter delay when no provider rate limit is configured.
                                if (api.rateLimitTime <= 0) delay(300L)
                            } else {
                                // Skip the failed chapter; do not abort the batch download.
                                failedChapters.incrementAndGet()
                                val currentFails = consecutiveFailures.incrementAndGet()
                                if (currentFails >= 10) {
                                    addPendingActionAsync(id, DownloadActionType.Pause)
                                    main {
                                        showToast("Download paused: Server is rate-limiting or blocking requests. Please try again later.", Toast.LENGTH_LONG)
                                    }
                                }
                            }

                            changeDownload(id) {
                                if (indexInBatch.toLong() + 1L > this.progress) {
                                    this.progress = indexInBatch.toLong() + 1L
                                }
                                this.downloaded = downloadedTotal.get()
                                this.state = currentState
                            }?.let { progressState ->
                                createNotification(id, load, progressState)
                            }
                        } finally {
                            semaphore.release()
                        }
                    })
                }
                jobs.forEach { it.join() }
            }

            if (downloadedTotal.get() > 0) setSuffixData(load, api.name)

            val finalState = if (downloadedTotal.get() == 0L && failedChapters.get() > 0L)
                DownloadState.IsFailed else DownloadState.IsDone
            changeDownload(id) {
                this.progress = totalItems
                this.downloaded = downloadedTotal.get()
                this.state = finalState
            }?.let { progressState ->
                if (downloadedTotal.get() > 0 || failedChapters.get() > 0) createNotification(id, load, progressState)
            }
        } catch (t: Throwable) {
            if (downloadedTotal.get() > 0) setSuffixData(load, api.name)
            changeDownload(id) {
                state = DownloadState.IsFailed
            }
            logError(t)
        } finally {
            currentDownloadsMutex.withLock { currentDownloads -= id }
        }
    }

    init {
        initDownloadProgress()
    }
}
