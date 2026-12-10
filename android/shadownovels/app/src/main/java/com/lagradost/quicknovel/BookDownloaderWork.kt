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
internal suspend fun BookDownloader2.downloadWorkThread(
    card: DownloadFragment.DownloadDataLoaded,
) {
    if (card.isImported) {
        return
    }

    currentDownloadsMutex.withLock {
        if (currentDownloads.contains(card.id)) {
            return
        }
    }

    // set pending before download
    downloadInfoMutex.withLock {
        downloadProgress[card.id]?.apply {
            state = DownloadState.IsPending
            lastUpdatedMs = System.currentTimeMillis()
            downloadProgressChanged.invoke(card.id to this)
        }
    }

    try {
        val api = getApiFromName(card.apiName)
        val data = api.load(card.source, allowCache = false)

        if (data is com.lagradost.quicknovel.mvvm.Resource.Success) {
            val res = data.value
            val newId = BookDownloader2Helper.generateId(res, card.apiName)
            val oldId = card.id
            // migrate all data here and delete the old
            if (oldId != newId) {
                // we cant have 2 migrations happening at the same time in case they overlap somehow, this is a *very* cold path anyways
                migrationNovelMutex.withLock {
                    //showToast("Id mismatch, migrating data from ${card.name} to ${res.name}")
                    migrateKeys(oldId, newId, card.name, res.name)
                    BookDownloader2Helper.copyAllData(
                        activity,
                        card.author,
                        card.name,
                        card.apiName,
                        res.author,
                        res.name,
                        api.name
                    )
                    deleteNovelAsync(card.author, card.name, card.apiName)
                }
            }

            when (res) {
                is EpubResponse -> {
                    downloadWorkThread(
                        res, api
                    )
                }

                is StreamResponse -> {
                    downloadWorkThread(
                        res, api
                    )
                }
            }
        } else {
            // failed to get, but not inside download function, so fail here
            downloadInfoMutex.withLock {
                downloadProgress[card.id]?.apply {
                    state = DownloadState.IsFailed
                    lastUpdatedMs = System.currentTimeMillis()
                    downloadProgressChanged.invoke(card.id to this)
                }
            }
        }
    } catch (t: Throwable) {
        logError(t)
    }
}


@WorkerThread
@Throws
internal suspend fun BookDownloader2.downloadWorkThread(data: Uri, context: Context) {
    val filesDir = activity?.filesDir ?: return
    val contentResolver = context.contentResolver
    val fd = contentResolver.openFileDescriptor(data, "r")
        ?: throw ErrorLoadingException("Unable to open file descriptor")
    val zipFile = AndroidZipFile(fd, "")
    val book = EpubReader().readEpubLazy(zipFile, "utf-8")
        ?: throw ErrorLoadingException("No epub found")

    val author = book.metadata.authors.firstOrNull()
        ?.let { "${it.firstname ?: ""} ${it.lastname}".trim() }
    val apiName = IMPORT_SOURCE

    //If it doesn’t have a cover, it’s most likely another file that was converted into EPUB, so all the metadata will be wrong. That’s why I use the file name instead of the metadata.
    val name = if (book.coverImage?.data != null) book.metadata.firstTitle
    else {
        contentResolver.query(data, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst())
                cursor.getString(nameIndex).substringBeforeLast(".")
            else null
        } ?: book.metadata.firstTitle
    }

    val sApiName = BookDownloader2Helper.sanitizeFilename(apiName)
    val sAuthor = BookDownloader2Helper.sanitizeFilename(author ?: "")
    val sName = BookDownloader2Helper.sanitizeFilename(name)

    val id = BookDownloader2Helper.generateId(apiName, author, name)

    val load = EpubResponse(
        url = "",
        name = name,
        apiName = apiName,
        downloadLinks = emptyList(),
        downloadExtractLinks = emptyList()
    ).apply {
        this.author = author
    }

    try {
        setPrefixData(load, apiName, 1L, 0L)

        try {
            var coverBytes = book.coverImage?.data

            //This is for epubs imported from PDFs that don’t have correct metadata.
            if (coverBytes == null) {
                zipFile.entries().asSequence()
                    .find { entry ->
                        entry.size >= MIN_IMAGE_SIZE &&
                                listOf(".jpg", ".jpeg", ".png").any {
                                    entry.name.endsWith(
                                        it,
                                        ignoreCase = true
                                    )
                                }
                    }?.let { entry ->
                        coverBytes = zipFile.getInputStream(entry).use { it.readBytes() }
                    }
            }



            val finalCoverBytes = coverBytes
            if (finalCoverBytes != null) {
                // Store the image and override it
                val filepath = BookDownloader2Helper.getFilenameIMG(sApiName, sAuthor, sName)
                val posterFilepath =
                    filesDir.toString() + filepath
                val pFile = File(posterFilepath)
                pFile.parentFile?.mkdirs()
                pFile.writeBytes(finalCoverBytes)
            }

        } catch (t: Throwable) {
            logError(t)
        }

        val file =
            File(filesDir.toString() + BookDownloader2Helper.getDirectory(sApiName, sAuthor, sName), LOCAL_EPUB)

        file.parentFile?.mkdirs()
        file.createNewFile()
        file.writeBytes(
            context.contentResolver.openInputStream(data)?.readBytes()
                ?: throw IOException("No file found")
        )

        setSuffixData(load, apiName)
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
    } finally {
        currentDownloadsMutex.withLock {
            currentDownloads -= id
        }
    }
}


@WorkerThread
internal suspend fun BookDownloader2.downloadImage(
    load: LoadResponse,
    sApiName: String,
    sAuthor: String,
    sName: String,
    filesDir: File
) {
    try {
        if (load.posterUrl != null) {
            val filepath = BookDownloader2Helper.getFilenameIMG(sApiName, sAuthor, sName)
            val posterFilepath =
                filesDir.toString() + filepath
            val pFile = File(posterFilepath)

            val posterUrl = load.posterUrl
            // don't need to redownload the image every time
            if ((!pFile.exists() || getKey<String>(
                    filepath,
                    posterUrl
                ) != posterUrl) && posterUrl != null
            ) {
                setKey(filepath, load.posterUrl)
                val get =
                    MainActivity.app.get(posterUrl, headers = load.posterHeaders ?: mapOf())
                val bytes = get.okhttpResponse.body.bytes()

                pFile.parentFile?.mkdirs()
                pFile.writeBytes(bytes)
            }
        }
    } catch (t: Throwable) {
        logError(t)
        //delay(1000)
    }
}


