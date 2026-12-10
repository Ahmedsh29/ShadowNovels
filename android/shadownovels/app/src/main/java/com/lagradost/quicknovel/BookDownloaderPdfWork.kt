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
internal suspend fun BookDownloader2.downloadPDFWorkThread(data: Uri, context: Context?) {
    if (context == null)
        return

    //init pdf reader
    if (!PDFBoxResourceLoader.isReady())
        PDFBoxResourceLoader.init(context)

    // open file
    val document: PDDocument =
        context.contentResolver.openInputStream(data).use { inputStream ->
            PDDocument.load(inputStream)
        } ?: run {
            showToast(R.string.failed, Toast.LENGTH_LONG)
            return
        }

    //get info
    val info = document.documentInformation
    val author =
        if (info.author.isNullOrBlank()) context.getString(R.string.unknown) else info.author
    val fileName =
        SafeFile.fromUri(context, data)?.name() ?: context.getString(R.string.unknown)
    val name = fileName.removeSuffix(".pdf").removeSuffix(".PDF")
    val apiName = IMPORT_SOURCE_PDF

    //sanitize info
    val sAuthor = BookDownloader2Helper.sanitizeFilename(author)
    val sName = BookDownloader2Helper.sanitizeFilename(name)
    val id = BookDownloader2Helper.generateId(apiName, sAuthor, sName)


    //where to save the file
    val fileDir = context.filesDir
    val finalEpubFile = File(File(fileDir, BookDownloader2Helper.getDirectory(apiName, sAuthor, sName)), LOCAL_EPUB)
    val tempFolder = File(context.cacheDir, "temp_$id")
    val load = EpubResponse(
        url = data.toString(),
        name = sName,
        apiName = apiName,
        author = sAuthor,
        downloadLinks = emptyList(),
        downloadExtractLinks = emptyList(),
    )

    try {

        var chapterCount = 1
        var imageCount = 1
        var pageIdx = 1
        //create sections of N pages
        val pagesPerChapter = 10
        val totalPages = document.numberOfPages
        var currentState = DownloadState.IsDownloading
        //to get text from pdf pages
        val stripper = PDFTextStripperByArea()
        //to create content of the chapter
        val currentChapterText = StringBuilder()


        //if already in progress, get info
        if (tempFolder.exists()) {
            val xhtmlFiles = tempFolder.listFiles { _, name -> name.endsWith(".xhtml") }
            val imageFiles = tempFolder.listFiles { _, name -> name.endsWith(".jpeg") }
            chapterCount = (xhtmlFiles?.size ?: 0) + 1
            imageCount = (imageFiles?.size ?: 0) + 1
            pageIdx = ((chapterCount - 1) * pagesPerChapter) + 1
        } else//create files
            tempFolder.mkdirs()


        setPrefixData(
            load,
            apiName,
            ((totalPages + pagesPerChapter - 1) / pagesPerChapter).toLong().coerceAtLeast(1L),
            0L
        )
        changeDownload(id) {
            state = currentState
            this.progress = chapterCount.toLong() - 1
            this.downloaded = chapterCount.toLong() - 1
        }?.let { createNotification(id, load, it) }


        //prototype of book
        val book = EpubBook().apply {
            metadata.addTitle(sName)
            metadata.addAuthor(Author(sAuthor))
        }

        //Necessary so the system recognizes the existing book
        finalEpubFile.parentFile?.mkdirs()
        if (!finalEpubFile.exists()) {
            FileOutputStream(finalEpubFile).use { fos ->
                EpubWriter().write(book, fos)
            }
        }

        //init progress
        while (true) {
            //check notification options
            currentState = handleDownloadActions(id, load, currentState)
            if (currentState == DownloadState.IsPaused) {
                delay(200)
                continue
            } else if (currentState == DownloadState.IsStopped)
                break

            val page = document.getPage(pageIdx - 1)
            val bodyText = pdfPageWithoutHAndF(page, stripper)

            //if there's text, include
            if (bodyText.isNotBlank())
                currentChapterText.append(bodyText.textToHtmlChapter())

            //get and save images from page
            val resources = page.resources
            for (objName in resources.xObjectNames)
                if (resources.isImageXObject(objName))//is necessary for correct imageCount
                    processImageObject(
                        resources.getXObject(objName) as PDImageXObject,
                        tempFolder,
                        currentChapterText,
                        apiName, sAuthor, sName,
                        fileDir,
                        imageCount
                    )?.let { imageCount++ }

            // collect N pages as sections to chapters
            if (pageIdx % pagesPerChapter == 0 || pageIdx == totalPages) {
                val sectionTitle = "${context.getString(R.string.chapter)} $chapterCount"
                val htmlContent = createHtmlWrapper(sectionTitle, currentChapterText.toString())

                //add chapter to the book
                File(tempFolder, "chapter$chapterCount.xhtml").writeText(htmlContent)

                //change notifications
                //import still in progress
                if (pageIdx < totalPages) {
                    changeDownload(id) {
                        this.progress = chapterCount.toLong()
                        this.downloaded = chapterCount.toLong()
                    }?.let {
                        createNotification(id, load, it)
                    }
                } else //finally
                {
                    currentState = DownloadState.IsDone
                    break
                }

                //next chapter
                currentChapterText.clear()
                chapterCount++
            }
            pageIdx++

        }

        if (currentState == DownloadState.IsDone) {
            //add imgs to book
            tempFolder.listFiles()?.let {
                for ((i, file) in it.withIndex())
                    if (file.name.contains("img_")) {
                        val res = Resource(file.readBytes(), file.name)
                        book.addResource(res)
                        if (i == 0) book.coverImage = res
                    }
            }

            //use twice, to sort chapters
            tempFolder.listFiles { _, name -> name.startsWith("chapter") }?.sortedBy {
                it.name.filter { char -> char.isDigit() }.toInt()
            }?.forEach { file ->
                val res = Resource(file.readBytes(), file.name)
                book.addSection(
                    "Chapter ${
                        file.name.replace("chapter", "").replace(".xhtml", "")
                    }", res
                )
            }

            //save all the book
            FileOutputStream(finalEpubFile).use { fos ->
                EpubWriter().write(book, fos)
            }
            setSuffixData(load, apiName)


            changeDownload(id) {
                state = DownloadState.IsDone
                this.progress = this.total
                this.downloaded = this.total
            }?.let { createNotification(id, load, it) }
        } else {
            changeDownload(id) {
                state = DownloadState.IsStopped
            }?.let { createNotification(id, load, it) }
        }
    } catch (t: Throwable) {
        logError(t)
        changeDownload(id) {
            state = DownloadState.IsFailed
        }?.let { createNotification(id, load, it) }
    } finally {
        document.close()
        currentDownloadsMutex.withLock { currentDownloads -= id }
        //delete temp
        tempFolder.deleteRecursively()
    }
}


internal fun BookDownloader2.preloadPartialImportedPdf(bk: DownloadFragment.DownloadDataLoaded, context: Context) {
    try {
        val finalBook = File(
            File(context.filesDir, BookDownloader2Helper.getDirectory(bk.apiName, bk.author ?: "", bk.name)),
            LOCAL_EPUB
        )
        if (finalBook.exists()) finalBook.delete()
        val tempFolder = File(context.cacheDir, "temp_${bk.id}")
        val book = EpubBook().apply {
            metadata.addTitle(bk.name)
            metadata.addAuthor(Author(bk.author))
        }
        tempFolder.listFiles()?.let {
            for ((i, file) in it.withIndex())
                if (file.name.contains("img_")) {
                    val res = Resource(file.readBytes(), file.name)
                    book.addResource(res)
                    if (i == 0) book.coverImage = res
                }
        }

        //use twice, to sort chapters
        tempFolder.listFiles { _, name -> name.startsWith("chapter") }?.sortedBy {
            it.name.filter { char -> char.isDigit() }.toInt()
        }?.forEach { file ->
            val res = Resource(file.readBytes(), file.name)
            book.addSection(
                "Chapter ${file.name.replace("chapter", "").replace(".xhtml", "")}",
                res
            )
        }

        finalBook.parentFile?.mkdirs()
        //save all the book
        FileOutputStream(finalBook).use { fos ->
            EpubWriter().write(book, fos)
        }
    } catch (t: Throwable) {
        logError(t)
    }
}


//Import epubs area -----------------------------------------------

