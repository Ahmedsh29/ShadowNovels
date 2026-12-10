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


internal fun BookDownloader2.openQuickStream(uri: Uri?) = main {
    BookDownloader2Helper.openQuickStream(activity, uri)
}


@WorkerThread
internal suspend fun BookDownloader2.stream(res: LoadResponse, apiName: String) {
    when (res) {
        is StreamResponse -> {
            stream(res, apiName)
        }

        is EpubResponse -> {
            stream(res, apiName)
        }
    }
}


@WorkerThread
internal suspend fun BookDownloader2.stream(res: EpubResponse, apiName: String) {
    downloadWorkThread(res, getApiFromName(apiName))
    readEpub(res.author, res.name, apiName, res.synopsis)
}


@WorkerThread
internal suspend fun BookDownloader2.stream(res: StreamResponse, apiName: String) {
    if (streamMutex.isLocked) return
    streamMutex.withLock {
        if (res.data.isEmpty()) {
            showToast(
                R.string.no_chapters_found,
                Toast.LENGTH_SHORT
            )
            return
        }

        val uri =
            activity?.createQuickStream(
                QuickStreamData(
                    QuickStreamMetaData(
                        res.author,
                        res.name,
                        apiName,
                    ),
                    res.posterUrl,
                    res.data.toMutableList()
                )
            )

        openQuickStream(uri)
    }
}


internal fun BookDownloader2.stream(card: ResultCached) = ioSafe {
    if (streamResultMutex.isLocked) return@ioSafe
    streamResultMutex.withLock {
        val api = getApiFromName(card.apiName)
        val data = api.load(card.source)

        if (data is com.lagradost.quicknovel.mvvm.Resource.Success) {
            stream(data.value, card.apiName)
        } else {
            showToast(R.string.error_loading_novel, Toast.LENGTH_SHORT)
        }
    }
}


internal fun BookDownloader2.generateAndReadEpub(
    author: String?,
    name: String,
    apiName: String,
    synopsis: String?,
    openInApp: Boolean? = null
) {
    showToast(R.string.generating_epub)
    try {
        turnToEpub(author, name, apiName, synopsis)
    } catch (e: ErrorLoadingException) {
        showToast("File not found or can't create file. Please setup a custom folder path in storage settings of our app.")
    } catch (e: IOException) {
        showToast("File not found or can't create file. Please setup a custom folder path in storage settings of our app.")
    } catch (t: Throwable) {
        showToast("File not found or can't create file. Please setup a custom folder path in storage settings of our app.")
    }
    openEpub(name, openInApp)
}


internal fun BookDownloader2.readEpub(author: String?, name: String, apiName: String, synopsis: String?, openInApp: Boolean? = null) {
    val cleanTitle = name.replace("[^a-zA-Z0-9]".toRegex(), "_")
    val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
    val epubFile = java.io.File(downloadsDir, "Epub/${cleanTitle}.epub")
    val pdfFile = java.io.File(downloadsDir, "Epub/${cleanTitle}.pdf")

    if (hasEpub(name) || epubFile.exists() || pdfFile.exists()) {
        openEpub(name, openInApp)
    } else {
        generateAndReadEpub(author, name, apiName, synopsis, openInApp)
    }
}


@WorkerThread
internal suspend fun BookDownloader2.readEpub(
    id: Int,
    downloadedCount: Int,
    author: String?,
    name: String,
    apiName: String,
    synopsis: String?,
    openInApp: Boolean? = null
) {
    if (readEpubMutex.isLocked) return
    readEpubMutex.withLock {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val ctx = com.lagradost.quicknovel.CommonActivity.activity ?: com.lagradost.quicknovel.BaseApplication.Companion.context ?: return@withContext
        val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(ctx).novelDao()
        val novel = dao.getById(id)
        var format = novel?.formatType?.lowercase()
        var path = novel?.filePath

        if (path.isNullOrEmpty()) {
            val cleanTitle = name.replace("[^a-zA-Z0-9]".toRegex(), "_")
            val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            val epubFile = java.io.File(downloadsDir, "Epub/${cleanTitle}.epub")
            val pdfFile = java.io.File(downloadsDir, "Epub/${cleanTitle}.pdf")
            
            if (epubFile.exists()) {
                path = epubFile.absolutePath
                format = "epub"
            } else if (pdfFile.exists()) {
                path = pdfFile.absolutePath
                format = "pdf"
            }
        }

        if (!path.isNullOrEmpty()) {
            val originalFile = java.io.File(path!!)
            if (originalFile.exists()) {
                val isExternal = !originalFile.absolutePath.startsWith(ctx.filesDir.absolutePath)
                val shadowedFile = if (isExternal) {
                    try {
                        val cacheFile = java.io.File(ctx.cacheDir, "temp_open_${originalFile.name}")
                        ctx.contentResolver.openInputStream(android.net.Uri.fromFile(originalFile))?.use { input ->
                            cacheFile.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        cacheFile
                    } catch (e: Exception) {
                        com.lagradost.quicknovel.mvvm.logError(e)
                        originalFile
                    }
                } else {
                    originalFile
                }
                val file = shadowedFile // Shadowing outer file for inner blocks

                if (format == "pdf") {
                    try {
                        val intent = android.content.Intent(ctx, com.lagradost.quicknovel.PdfActivity::class.java).apply {
                            putExtra("path", file.absolutePath)
                            putExtra("title", name)
                        }
                        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(intent)
                    } catch (e: Exception) {
                        com.lagradost.quicknovel.mvvm.logError(e)
                        com.lagradost.quicknovel.CommonActivity.showToast("Error opening PDF: ${e.message}")
                    }
                    return@withContext
                } else if (format == "mobi" || format == "prc") {
                    try {
                        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", file)
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/x-mobipocket-ebook")
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(intent)
                    } catch (e: Exception) {
                        com.lagradost.quicknovel.mvvm.logError(e)
                        com.lagradost.quicknovel.CommonActivity.showToast("No application found to open $format")
                    }
                    return@withContext
                } else if (format == "epub") {
                    try {
                        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", file)
                        val myIntent = android.content.Intent(ctx, com.lagradost.quicknovel.ReadActivity2::class.java).apply {
                            setDataAndType(uri, "application/epub+zip")
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        myIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(myIntent)
                    } catch (e: Exception) {
                        com.lagradost.quicknovel.mvvm.logError(e)
                        com.lagradost.quicknovel.CommonActivity.showToast("Error opening reader view: ${e.message}")
                    }
                    return@withContext
                }
            }
        }

        val downloaded = getKey(DOWNLOAD_EPUB_SIZE, id.toString(), 0)!!
        val shouldUpdate = downloadedCount - downloaded != 0
        if (shouldUpdate) {
            generateAndReadEpub(author, name, apiName, synopsis, openInApp)
        } else {
            readEpub(author, name, apiName, synopsis, openInApp)
        }
        }
    }
}


internal suspend fun BookDownloader2.deleteNovelAsync(author: String?, name: String, apiName: String, knownId: Int? = null) {
    if (deleteNovelMutex.isLocked) return
    deleteNovelMutex.withLock {
        val id = knownId ?: BookDownloader2Helper.generateId(apiName, author, name)

        // send stop action
        addPendingActionAsync(id, DownloadActionType.Stop)

        // wait until download is stopped
        while (true) {
            if (!currentDownloadsMutex.withLock { currentDownloads.contains(id) }) {
                break
            }
            delay(100)
        }

        // delete the novel
        BookDownloader2Helper.deleteNovel(context, author, name, apiName, id)

        // remove from info
        downloadInfoMutex.withLock {
            downloadData -= id
            downloadProgress -= id
        }

        // ping the viewmodels
        downloadRemoved.invoke(id)
    }
}


internal fun BookDownloader2.deleteNovel(author: String?, name: String, apiName: String, knownId: Int? = null) = ioSafe {
    deleteNovelAsync(author, name, apiName, knownId)
}



internal suspend fun BookDownloader2.getOldDataReadingProgress(currentTabIndex: Int){
    val keys = getKeys(RESULT_BOOKMARK_STATE) ?: return
    val readList = arrayListOf(
        ReadType.READING,
        ReadType.READING,
        ReadType.ON_HOLD,
        ReadType.PLAN_TO_READ,
        ReadType.COMPLETED,
        ReadType.DROPPED,
    )
    coroutineScope {
        for (key in keys) {
            val state = getKey<Int>(key)
            if (state == readList[currentTabIndex].prefValue) {
                val id = key.replaceFirst(RESULT_BOOKMARK_STATE, RESULT_BOOKMARK)
                val cached = getKey<ResultCached>(id) ?: continue
                launch {
                    getNewTotalChapters(cached)
                }
            }
        }
    }
}



internal suspend fun BookDownloader2.getNewTotalChapters(cached: ResultCached)
{
    getNewTotalChaptersSemaphore.withPermit {
        try
        {
            val api = getApiFromNameOrNull(cached.apiName) ?: return@withPermit
            val response = api.load(cached.source, true)

            if (response !is com.lagradost.quicknovel.mvvm.Resource.Success) return@withPermit
            val loaded = response.value as? StreamResponse ?: return@withPermit

            val totalChapters = loaded.data.size
            if(totalChapters == cached.totalChapters) return@withPermit

            setKey(
                RESULT_BOOKMARK,
                cached.id.toString(),
                cached.copy(
                    totalChapters = totalChapters,
                )
            )

            val newId = BookDownloader2Helper.generateId(loaded, cached.apiName)
            if(cached.id != newId){
                migrationNovelMutex.withLock {
                    migrateKeys(cached.id,
                        newId,
                        cached.name,
                        loaded.name)
                }
            }
        } catch (e: Throwable) {
            if (e !is CancellationException) logError(e)
        }
    }
}



internal fun BookDownloader2.readEpubForCard(card: DownloadFragment.DownloadDataLoaded) {
    ioSafe {
        readEpub(
            card.id,
            card.downloadedCount.toInt(),
            card.author,
            card.name,
            card.apiName,
            card.synopsis,
            openInApp = true
        )
    }
}

internal fun BookDownloader2.readEpubLoaded(
    id: Int,
    downloadedCount: Int,
    author: String?,
    name: String,
    apiName: String,
    synopsis: String?
) {
    ioSafe {
        readEpub(id, downloadedCount, author, name, apiName, synopsis)
    }
}
