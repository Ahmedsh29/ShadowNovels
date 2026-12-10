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


internal suspend fun BookDownloader2.setSuffixData(load: LoadResponse, apiName: String) {
    val id = BookDownloader2Helper.generateId(load, apiName)

    val newData = DownloadFragment.DownloadData(
        load.url,
        load.name,
        load.author,
        load.posterUrl,
        load.rating,
        load.peopleVoted,
        load.views,
        load.synopsis,
        load.tags,
        apiName,
        System.currentTimeMillis(),
        System.currentTimeMillis()
    )

    ioSafe {
        val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context ?: return@ioSafe).novelDao()
        val existing = dao.getById(id)
        dao.insert(com.lagradost.quicknovel.db.NovelEntity(
            id = id,
            source = newData.source,
            name = newData.name,
            author = newData.author,
            posterUrl = newData.posterUrl,
            rating = newData.rating,
            peopleVoted = newData.peopleVoted,
            views = newData.views,
            synopsis = newData.synopsis,
            tags = newData.tags,
            apiName = newData.apiName,
            lastUpdated = newData.lastUpdated,
            lastDownloaded = newData.lastDownloaded,
            filePath = newData.filePath,
            formatType = newData.formatType,
            hash = existing?.hash,
            bookmarkType = existing?.bookmarkType,
            downloadStatus = existing?.downloadStatus,
            downloadProgress = existing?.downloadProgress,
            downloadTotal = existing?.downloadTotal
        ))
    }

    downloadInfoMutex.withLock {
        downloadData[id] = newData
        downloadDataChanged.invoke(id to newData)
    }
}


internal suspend fun BookDownloader2.setPrefixData(
    load: LoadResponse,
    apiName: String,
    total: Long,
    downloaded: Long
) {
    val id = BookDownloader2Helper.generateId(load, apiName)

    // cant download the same thing twice at the same time
    currentDownloadsMutex.withLock {
        if (currentDownloads.contains(id)) {
            return
        }
        currentDownloads += id
    }
    val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context ?: return).novelDao()
    val oldNovel = dao.getById(id)

    val oldData = if (oldNovel != null) {
        com.lagradost.quicknovel.ui.download.DownloadFragment.DownloadData(
            source = oldNovel.source,
            name = oldNovel.name,
            author = oldNovel.author,
            posterUrl = oldNovel.posterUrl,
            rating = oldNovel.rating,
            peopleVoted = oldNovel.peopleVoted,
            views = oldNovel.views,
            synopsis = oldNovel.synopsis,
            tags = oldNovel.tags,
            apiName = oldNovel.apiName,
            lastUpdated = oldNovel.lastUpdated,
            lastDownloaded = oldNovel.lastDownloaded,
            filePath = oldNovel.filePath,
            formatType = oldNovel.formatType
        )
    } else null

    val currentDownloadData = DownloadFragment.DownloadData(
        load.url,
        load.name,
        load.author,
        load.posterUrl,
        load.rating,
        load.peopleVoted,
        load.views,
        load.synopsis,
        load.tags,
        apiName,
        System.currentTimeMillis(),
        oldData?.lastDownloaded
    )
    ioSafe {
        val updateDao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context ?: return@ioSafe).novelDao()
        updateDao.insert(com.lagradost.quicknovel.db.NovelEntity(
            id = id,
            source = currentDownloadData.source,
            name = currentDownloadData.name,
            author = currentDownloadData.author,
            posterUrl = currentDownloadData.posterUrl,
            rating = currentDownloadData.rating,
            peopleVoted = currentDownloadData.peopleVoted,
            views = currentDownloadData.views,
            synopsis = currentDownloadData.synopsis,
            tags = currentDownloadData.tags,
            apiName = currentDownloadData.apiName,
            lastUpdated = currentDownloadData.lastUpdated,
            lastDownloaded = currentDownloadData.lastDownloaded,
            filePath = currentDownloadData.filePath,
            formatType = currentDownloadData.formatType,
            hash = oldNovel?.hash,
            bookmarkType = oldNovel?.bookmarkType,
            downloadStatus = oldNovel?.downloadStatus,
            downloadProgress = oldNovel?.downloadProgress,
            downloadTotal = oldNovel?.downloadTotal
        ))
    }
    setKey(DOWNLOAD_TOTAL, id.toString(), total)

    downloadInfoMutex.withLock {
        downloadData[id] = currentDownloadData
        downloadDataChanged.invoke(id to currentDownloadData)

        downloadProgress[id]?.apply {
            state = DownloadState.IsPending
            lastUpdatedMs = System.currentTimeMillis()
            this.total = total
            downloadProgressChanged.invoke(id to this)
        } ?: run {

            /*state = DownloadState.Nothing,
            progress = info.progress,
            total = info.total,
            downloaded = info.downloaded,
            lastUpdatedMs = System.currentTimeMillis(),
            etaMs = null*/


            downloadProgress[id] = DownloadProgressState(
                state = DownloadState.IsPending,
                progress = 0,
                total = total,
                lastUpdatedMs = System.currentTimeMillis(),
                etaMs = null,
                downloaded = downloaded,
            ).also {
                downloadProgressChanged.invoke(id to it)
            }
        }
    }
}


internal fun BookDownloader2.createHtmlWrapper(title: String, content: String): String {
    return """
    <html xmlns="http://www.w3.org/1999/xhtml">
        <head><meta charset="utf-8"/><title>$title</title></head>
        <body>
            $content
        </body>
    </html>
""".trimIndent()
}


//Import pdf area -----------------------------------------------

internal suspend fun BookDownloader2.handleDownloadActions(
    id: Int,
    load: EpubResponse,
    current: DownloadState
): DownloadState {
    val action = consumeAction(id)
    val newState = when (action) {
        DownloadActionType.Pause -> DownloadState.IsPaused
        DownloadActionType.Resume -> DownloadState.IsDownloading
        DownloadActionType.Stop -> DownloadState.IsStopped
        else -> current
    }
    if (newState != current || newState == DownloadState.IsPaused) updateDownloadNotificationState(
        id,
        load,
        newState
    )
    return newState
}


internal suspend fun BookDownloader2.updateDownloadNotificationState(
    id: Int,
    load: EpubResponse,
    state: DownloadState,
    progress: Int? = null
) {
    changeDownload(id) {
        this.state = state
        progress?.let {
            this.progress = it.toLong()
            this.downloaded = it.toLong()
        }
    }?.let { createNotification(id, load, it) }
}


internal fun BookDownloader2.pdfPageWithoutHAndF(page: PDPage, stripper: PDFTextStripperByArea): String {
    //try to delete footer and header
    val percentajeToDelete = 0.03f//3%
    val mediaBox = page.mediaBox
    val fullHeight = mediaBox.height
    val marginHeight = fullHeight * percentajeToDelete
    val bodyArea = RectF(
        mediaBox.lowerLeftX,
        marginHeight,
        mediaBox.upperRightX,
        fullHeight - (marginHeight * 2)
    )
    stripper.addRegion("body", bodyArea)
    stripper.extractRegions(page)
    return stripper.getTextForRegion("body")
}


internal fun BookDownloader2.processImageObject(
    imageXObject: PDImageXObject,
    tempFolder: File,
    chapterBuilder: StringBuilder,
    api: String, author: String, name: String,
    filesDir: File,
    count: Int
): Boolean? {
    val bitmap = imageXObject.image
    if (!bitmap.isRecycled) {
        try {
            val outStream = ByteArrayOutputStream()

            //get image compressed as byteArray
            bitmap.compress(Bitmap.CompressFormat.JPEG, 80, outStream)
            val imgBytes = outStream.toByteArray()

            // only over NKB images
            if (imgBytes.size >= MIN_IMAGE_SIZE) {

                val imgHref = "img_$count.jpeg"
                File(tempFolder, imgHref).writeBytes(imgBytes).also {
                    chapterBuilder.append("<div style='text-align:center;'><img src=\"$imgHref\" style='max-width:100%;'/></div>")

                    //if it’s the first image, save it as the cover
                    if (count == 1) {
                        val filepath = BookDownloader2Helper.getFilenameIMG(api, author, name)
                        File(filesDir, filepath).apply {
                            parentFile?.mkdirs()
                            writeBytes(imgBytes)
                        }
                    }
                }

                return true
            }
        } catch (e: Exception) {
            logError(e)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle() //delete from ram
        }
    }
    return null
}

//init imports

