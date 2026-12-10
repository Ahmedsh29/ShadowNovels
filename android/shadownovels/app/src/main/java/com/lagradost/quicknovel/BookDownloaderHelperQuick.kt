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


internal fun BookDownloader2Helper.downloadInfo(
    context: Context?,
    author: String?,
    name: String,
    apiName: String,
): DownloadProgress? {
    if (context == null) return null

    try {
        val sApiname = sanitizeFilename(apiName)
        val sAuthor = if (author == null) "" else sanitizeFilename(author)
        val sName = sanitizeFilename(name)
        val id = generateId(apiName, author, name)

        val epub = File(
            context.filesDir.toString() + getDirectory(
                sApiname,
                sAuthor,
                sName
            ), LOCAL_EPUB
        )

        val (count, downloaded) =
            if (epub.exists()) {
                var value: Pair<Int, Int> = 1 to 1
                //if is an epub, calculate progress
                if (sApiname == IMPORT_SOURCE_PDF) {
                    val tempFolder = File(context.cacheDir, "temp_$id")

                    if (tempFolder.exists()) {
                        val xhtmlCount = tempFolder.listFiles { _, name ->
                            name.endsWith(".xhtml", ignoreCase = true)
                        }?.size ?: 0
                        value = xhtmlCount to xhtmlCount
                    } else {
                        val total = getKey<Int>(DOWNLOAD_TOTAL, id.toString()) ?: return null
                        value = total to total
                    }
                } else
                    if (epub.length() > LOCAL_EPUB_MIN_SIZE)
                        value = 1 to 1
                    else
                        value = 0 to 0

                value
            } else {
                val existingFiles = File(
                    context.filesDir.toString() + getDirectory(
                        sApiname,
                        sAuthor,
                        sName
                    )
                ).listFiles()?.mapNotNull { it.nameWithoutExtension.toIntOrNull() }?.sorted()

                if (existingFiles.isNullOrEmpty()) {
                    0 to 0
                } else {
                    // find first continued subsequence after DOWNLOAD_OFFSET
                    // and mark downloaded as <= sequence end
                    val start = getKey<Int>(DOWNLOAD_OFFSET, id.toString()) ?: 0
                    val startIndex = maxOf(existingFiles.indexOfFirst { x -> x >= start }, 0)
                    var last = existingFiles[startIndex]
                    var downloads = startIndex + 1
                    for (i in startIndex + 1 until existingFiles.size) {
                        if (existingFiles[i] == last + 1) {
                            downloads += 1
                            last = existingFiles[i]
                        } else {
                            break
                        }
                    }

                    (last + 1) to downloads
                }
            }
        if (count <= 0) return null

        /*var sStart = start
        if (sStart == -1) { // CACHE DATA
            sStart = maxOf(getKey(DOWNLOAD_SIZE, id.toString(), 0)!! - 1, 0)
        }

        var count = sStart
        for (index in sStart..total) {
            val filepath =
                context.filesDir.toString() + getFilename(
                    sApiname,
                    sAuthor,
                    sName,
                    index
                )
            val rFile = File(filepath)
            if (rFile.exists() && rFile.length() > 10) {
                count++
            } else {
                break
            }
        }

        if (sStart == count && start > 0) {
            return downloadInfo(context, author, name, total, apiName, maxOf(sStart - 100, 0))
        }
        */

        setKey(DOWNLOAD_SIZE, id.toString(), count)
        val total = getKey<Int>(DOWNLOAD_TOTAL, id.toString()) ?: return null
        return DownloadProgress(count.toLong(), total.toLong(), downloaded.toLong())
    } catch (e: Exception) {
        return null
    }
}


internal fun BookDownloader2Helper.openQuickStream(activity: Activity?, uri: Uri?) {
    if (uri == null || activity == null) return
    val myIntent = Intent(activity, ReadActivity2::class.java)
    myIntent.setDataAndType(uri, "quickstream")
    activity.startActivity(myIntent)
}


internal fun BookDownloader2Helper.isScopedStorage(): Boolean {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
}


