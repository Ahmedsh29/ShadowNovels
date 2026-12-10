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
internal suspend fun BookDownloader2.downloadWorkThread(load: EpubResponse, api: APIRepository) {
    val filesDir = activity?.filesDir ?: return
    val sApiName = BookDownloader2Helper.sanitizeFilename(api.name)
    val sAuthor = BookDownloader2Helper.sanitizeFilename(load.author ?: "")
    val sName = BookDownloader2Helper.sanitizeFilename(load.name)
    val id = BookDownloader2Helper.generateId(load, api.name)

    setPrefixData(load, api.name, 1L, 0L)

    try {
        // 1. download the image
        downloadImage(load, sApiName, sAuthor, sName, filesDir)

        val file =
            File(filesDir.toString() + BookDownloader2Helper.getDirectory(sApiName, sAuthor, sName), LOCAL_EPUB)

        if (file.exists() && file.length() > LOCAL_EPUB_MIN_SIZE) {
            changeDownload(id) {
                state = DownloadState.IsDone
            }
            return
        }

        if (file.exists()) file.delete()

        changeDownload(id) {
            state = DownloadState.IsDownloading
        }?.let { newProgressState ->
            createNotification(
                id,
                load,
                newProgressState
            )
        }

        var links = ExtractorApi.extract(load.downloadExtractLinks + load.downloadLinks)
        links = links.sortedByDescending { it.kbPerSec }
        //println("links $links")
        for (link in links) {
            // consume any action and wait until not paused
            run {
                var currentState = DownloadState.IsDownloading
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
                    return
                }
            }

            // download into a file
            val response = try {
                link.get()
            } catch (e: Exception) {
                delay(api.rateLimitTime + 1000)
                continue
            }

            val okResponse = response.okhttpResponse
            if (!okResponse.isSuccessful) {
                delay(api.rateLimitTime + 1000)
                continue
            }

            val contentType = okResponse.header("Content-Type", "")
            if (contentType?.contains("text/html") == true || contentType?.contains("text/xml") == true) {
                com.lagradost.quicknovel.CommonActivity.showToast("Download failed: Received HTML error page")
                continue
            }

            val stream = response.body
            val length = stream.contentLength()

            if (length <= LOCAL_EPUB_MIN_SIZE) {
                delay(api.rateLimitTime + 1000)
                continue
            }

            var progress = 0L
            val startedTime = System.currentTimeMillis()
            val tempFile = java.io.File(file.parentFile, file.name + ".part")
            tempFile.parentFile?.mkdirs()
            if (tempFile.exists()) tempFile.delete()
            tempFile.createNewFile()
            val size = DEFAULT_BUFFER_SIZE
            var lastUpdatedMs = 0L

            val outputStream = tempFile.outputStream()
            try {
            stream.byteStream().buffered(size).iterator().asSequence().chunked(size)
                .forEach { bytes ->
                    progress += bytes.size
                    outputStream.write(bytes.toByteArray())
                    val total = maxOf(length, progress)
                    val currentTime = System.currentTimeMillis()
                    val totalTimeSoFar = currentTime - startedTime
                    val state = DownloadProgressState(
                        state = DownloadState.IsDownloading,
                        progress = progress,
                        total = total,
                        downloaded = progress,
                        lastUpdatedMs = currentTime,
                        etaMs = maxOf(((totalTimeSoFar * total) / progress) - totalTimeSoFar, 0)
                    )

                    run {
                        var currentState = DownloadState.IsDownloading
                        while (true) {
                            when (consumeAction(id)) {
                                DownloadActionType.Pause -> DownloadState.IsPaused
                                DownloadActionType.Resume -> DownloadState.IsDownloading
                                DownloadActionType.Stop -> DownloadState.IsStopped
                                else -> null
                            }?.let { newState ->
                                // if a new state is consumed then push that data instantly
                                changeDownload(id) {
                                    this.state = newState
                                }
                                createNotification(
                                    id,
                                    load,
                                    state.copy(state = newState),
                                    progressInBytes = true
                                )
                                currentState = newState
                            }
                            if (currentState != DownloadState.IsPaused) {
                                break
                            }
                            delay(200)
                        }

                        if (currentState == DownloadState.IsStopped) {
                            return
                        }
                    }

                    // don't spam notifications so only update once per sec
                    if (lastUpdatedMs + 1000 < System.currentTimeMillis()) {
                        lastUpdatedMs = System.currentTimeMillis()
                        createNotification(
                            id,
                            load,
                            state,
                            progressInBytes = true
                        )
                    }
                }
            } finally {
                outputStream.close()
            }

            // Written directly via outputStream
            if (!tempFile.renameTo(file)) {
                com.lagradost.quicknovel.mvvm.logError(java.io.IOException("Failed to rename ${tempFile.name} to ${file.name}"))
                continue
            }

            setSuffixData(load, api.name)

            changeDownload(id) {
                state = DownloadState.IsDone
                this.progress = this.total
                this.downloaded = this.total
            }?.let { newProgressState ->
                createNotification(
                    id,
                    load,
                    newProgressState
                )
            }

            return
        }

        changeDownload(id) {
            state = DownloadState.IsFailed
        }?.let { newProgressState ->
            createNotification(
                id,
                load,
                newProgressState,
            )
        }
    } finally {
        currentDownloadsMutex.withLock {
            currentDownloads -= id
        }
    }
}


@WorkerThread
internal suspend fun BookDownloader2.downloadWorkThread(load: StreamResponse, api: APIRepository) {
    val id = BookDownloader2Helper.generateId(load, api.name)
    val desiredStart = (
            getKey<Int>(
                DOWNLOAD_OFFSET, id.toString(),
            ) ?: 0
            ).coerceIn(0, load.data.size)
    downloadWorkThread(load, api, desiredStart until load.data.size)
}


