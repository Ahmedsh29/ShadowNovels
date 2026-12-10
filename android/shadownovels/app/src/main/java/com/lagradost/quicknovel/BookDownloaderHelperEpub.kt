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


@Throws
internal fun BookDownloader2Helper.openEpub(activity: Activity?, name: String, openInApp: Boolean? = null) {
    if (activity == null) throw IOException("No activity")

    if (!activity.checkWrite()) {
        activity.requestRW()
        return
    }

    val settingsManager = PreferenceManager.getDefaultSharedPreferences(activity)
    val subDir =
        activity.getBasePath().first ?: getDefaultDir(activity) ?: throw IOException("No file")
    val displayName = "${sanitizeFilename(name)}.epub"
    val foundFile = subDir.findFileOrThrow(displayName)

    // Always open in internal reader view
    val myIntent = Intent(activity, ReadActivity2::class.java)
    myIntent.setDataAndType(foundFile.uriOrThrow(), "application/epub+zip")
    activity.startActivity(myIntent)
}


internal fun BookDownloader2Helper.getChapter(
    filepath: String,
    index: Int,
    stripHtml: Boolean,
    stripAuthorNotes: Boolean
): LoadedChapter? {
    val rFile = File(filepath)
    if (rFile.exists()) {
        val text = rFile.readText()
        val firstChar = text.indexOf('\n')
        if (firstChar == -1) {
            return null
        } // Invalid File
        val title = text.substring(0, firstChar)
        val data = text.substring(firstChar + 1)
        val html = if (!stripHtml) data else stripHtml(
            data,
            title,
            index,
            stripAuthorNotes
        )
        return LoadedChapter(title, html)
    }
    return null
}


internal suspend fun BookDownloader2Helper.downloadIndividualChapter(
    filepath: String,
    api: APIRepository,
    data: ChapterData,
    forceReload: Boolean = false,
    maxTries: Int = 5
): Boolean = withContext(Dispatchers.IO) {
    val rFile = File(filepath)
    if (rFile.exists() && rFile.length() > 0 && !forceReload) {
        return@withContext true
    }
    rFile.parentFile?.mkdirs()
    if (rFile.isDirectory) rFile.delete()
    val rateLimit = api.rateLimitTime > 0
    for (i in 0..maxTries) {
        // Lock the rate-limit mutex only for the HTTP request itself.
        // Releasing it before the backoff sleep lets other coroutines make progress.
        if (rateLimit) {
            api.api.rateLimitMutex.lock()
        }
        val page = try {
            api.loadHtml(data.url)
        } catch (e: Exception) {
            null
        } finally {
            if (rateLimit) {
                api.api.rateLimitMutex.unlock()
            }
        }

        if (!page.isNullOrBlank()) {
            // Fix: Atomic write — write to a .tmp file first, then rename atomically.
            // Prevents corrupt/partial chapter files if the app is killed mid-write.
            val tmpFile = File(rFile.parentFile, rFile.name + ".tmp")
            tmpFile.parentFile?.mkdirs()
            try {
                tmpFile.writeText("${data.name}\n${page}")
                if (!tmpFile.renameTo(rFile)) {
                    tmpFile.delete()
                    return@withContext false
                }
            } catch (e: Exception) {
                tmpFile.delete()
                throw e
            }
            if (api.rateLimitTime > 0) {
                delay(api.rateLimitTime)
            }
            return@withContext true
        } else {
            // Fix: Exponential backoff on failure — 2s, 4s, 8s, 16s, 32s (capped).
            // Mimics human behaviour and avoids triggering server-side rate limiting.
            val backoffMs = minOf(2000L * (1L shl i), 32000L)
            delay(backoffMs)
            if (api.rateLimitTime > 0) {
                delay(api.rateLimitTime)
            }
        }
    }
    return@withContext false
}


@WorkerThread
@Throws
internal fun BookDownloader2Helper.turnToEpub(
    activity: Activity?,
    author: String?,
    name: String,
    apiName: String,
    synopsis: String?
) {
    if (activity == null) throw ErrorLoadingException("No activity")
    if (!activity.checkWrite()) {
        activity.requestRW()
        return
    }

    try {
        val sApiName = sanitizeFilename(apiName)
        val sAuthor = if (author == null) "" else sanitizeFilename(author)
        val sName = sanitizeFilename(name)
        val id = "$sApiName$sAuthor$sName".hashCode()

        val subDir = activity.getBasePath().first ?: getDefaultDir(activity)
        ?: throw IOException("No file")

        val displayName = "${sanitizeFilename(name)}.epub"
        subDir.findFile(displayName)?.delete()
        
        val file = try {
            subDir.createFileOrThrow(displayName)
        } catch (e: SecurityException) {
            // FALLBACK: If we don't have SAF permission for the chosen directory, 
            // use the app's internal files directory so the user isn't blocked.
            logError(e)
            val fallbackRoot = SafeFile.fromUri(activity, File(activity.filesDir, "Fallback-Epub").apply { mkdirs() }.toUri())
            fallbackRoot?.findFile(displayName)?.delete()
            activity.runOnUiThread {
                Toast.makeText(activity, "Storage inaccessible, using internal fallback", Toast.LENGTH_LONG).show()
            }
            val result = fallbackRoot?.createFileOrThrow(displayName)
            if (result == null) throw IOException("Failed to create fallback file")
            result
        }

        val fileStream =
            file.openOutputStream(append = false) ?: throw IOException("No outputfile")

        val epubFile = File(
            activity.filesDir.toString() + getDirectory(sApiName, sAuthor, sName),
            LOCAL_EPUB
        )
        if (epubFile.exists() && epubFile.length() > LOCAL_EPUB_MIN_SIZE) {
            fileStream.write(epubFile.readBytes())

            setKey(DOWNLOAD_EPUB_SIZE, id.toString(), 1)
        } else {

            val book = EpubBook()
            val metadata = book.metadata
            if (author != null) {
                metadata.addAuthor(Author(author))
            }

            if (synopsis != null) {
                metadata.addDescription(synopsis)
            }

            metadata.addTitle(name)

            val posterFilepath =
                activity.filesDir.toString() + getFilenameIMG(sApiName, sAuthor, sName)
            val pFile = File(posterFilepath)
            if (pFile.exists()) {
                book.coverImage = Resource(pFile.readBytes(), MediaType("cover", ".jpg"))
            }

            val stripHtml = activity.getStripHtml()
            val stripAuthorNotes = activity.getStripAuthorNodes()
            val head = activity.filesDir.toString()
            val dir = File(head + getDirectory(sApiName, sAuthor, sName))
            // do not include chapters that are stream read downloaded in partial chapter generation
            val start = getKey<Int>(DOWNLOAD_OFFSET, id.toString()) ?: 0
            val chapters = dir.listFiles()?.toList()?.mapNotNull { fileName ->
                fileName.nameWithoutExtension.toIntOrNull() ?: return@mapNotNull null
            }?.filter { x -> x >= start }?.sorted()

            chapters?.pmap { threadIndex ->

                val filepath =
                    head + getFilename(
                        sApiName,
                        sAuthor,
                        sName,
                        threadIndex
                    )
                val chap = getChapter(filepath, threadIndex, stripHtml, stripAuthorNotes)
                    ?: return@pmap null
                Triple(
                    Resource(
                        "id$threadIndex",
                        chap.html.toByteArray(),
                        "chapter$threadIndex.html",
                        MediaTypes.XHTML
                    ),
                    threadIndex,
                    chap.title
                )
            }?.sortedBy {
                it?.second
            }?.also { list ->
                if (list.isEmpty()) {
                    throw ErrorLoadingException("Unable to create an empty book")
                }
            }?.forEach { chapter ->
                if (chapter == null) {
                    return@forEach
                }
                book.addSection(chapter.third, chapter.first)
            }

            val largestChapter = chapters?.maxOrNull()?.plus(1) ?: 0

            val epubWriter = EpubWriter()
            epubWriter.write(book, fileStream)
            setKey(DOWNLOAD_EPUB_SIZE, id.toString(), largestChapter)
        }
        fileStream.close()
    } catch (e: Exception) {
        logError(e)
        throw e
    }
}
