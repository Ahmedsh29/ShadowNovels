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


internal fun BookDownloader2Helper.sanitizeFilename(name: String): String {
    var tempName = name
    for (c in reservedChars) {
        tempName = tempName.replace(c, ' ')
    }
    return tempName.replace(Regex("\\s+"), " ").trim()
}


internal fun BookDownloader2Helper.getDirectory(apiName: String, author: String, name: String): String {
    return "$fs$apiName$fs$author$fs$name".replace("$fs$fs", "$fs")
}


internal fun BookDownloader2Helper.getFilename(apiName: String, author: String, name: String, index: Int): String {
    return "${getDirectory(apiName, author, name)}$fs$index.txt".replace("$fs$fs", "$fs")
}


internal fun BookDownloader2Helper.getFilenameIMG(apiName: String, author: String, name: String): String {
    return "${getDirectory(apiName, author, name)}${fs}poster.jpg".replace("$fs$fs", "$fs")
}


internal fun BookDownloader2Helper.clearCachedBitmap(apiName: String, author: String?, name: String) {
    val filePath = getFilenameIMG(
        sanitizeFilename(apiName),
        sanitizeFilename(author ?: ""),
        sanitizeFilename(name)
    )
    cachedBitmaps.remove(filePath)
}


internal fun BookDownloader2Helper.saveCoverBitmap(
    activity: Activity,
    apiName: String,
    author: String?,
    name: String,
    source: Bitmap
): Boolean {
    return try {
        val filePath = getFilenameIMG(
            sanitizeFilename(apiName),
            sanitizeFilename(author ?: ""),
            sanitizeFilename(name)
        )
        val file = File(activity.filesDir.toString() + filePath)
        file.parentFile?.mkdirs()
        java.io.FileOutputStream(file).use { out ->
            source.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        cachedBitmaps[filePath] = source
        true
    } catch (t: Throwable) {
        logError(t)
        false
    }
}


internal fun BookDownloader2Helper.getCachedBitmap(
    activity: Activity?,
    apiName: String,
    author: String?,
    name: String
): Bitmap? {
    try {
        val sApi = sanitizeFilename(apiName)
        val sAuthor = sanitizeFilename(author ?: "")
        val sName = sanitizeFilename(name)
        val filePath = getFilenameIMG(sApi, sAuthor, sName)

        val existing = cachedBitmaps.get(filePath)
        if (existing != null) return existing
        if (activity == null) return null

        val file = File(activity.filesDir.toString() + filePath)
        val data = try {
            file.readBytes()
        } catch (_: Throwable) {
            // Fallback: renamed book may have left poster in old-named dir.
            val parent = File(activity.filesDir.toString() + "$fs$sApi$fs$sAuthor".replace("$fs$fs", "$fs"))
            val candidate = parent.listFiles()?.firstOrNull { it.isDirectory && it.name != sName && File(it, "poster.jpg").exists() }
            candidate?.let { File(it, "poster.jpg").readBytes() }
        } ?: return null
        val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size) ?: return null
        cachedBitmaps[filePath] = bitmap

        return bitmap
    } catch (t: Throwable) {
        logError(t)
        return null
    }
}


internal fun BookDownloader2Helper.generateId(apiName: String, author: String?, name: String): Int {
    val sApiname = sanitizeFilename(apiName)
    val sAuthor = if (author == null) "" else sanitizeFilename(author)
    val sName = sanitizeFilename(name)
    return "$sApiname$sAuthor$sName".hashCode()
}


internal fun BookDownloader2Helper.generateId(load: LoadResponse, apiName: String): Int {
    return generateId(apiName, load.author, load.name)
}


internal fun BookDownloader2Helper.hasEpub(activity: Activity?, name: String): Boolean {
    if (activity == null) return false

    if (!activity.checkWrite()) {
        activity.requestRW()
        return false
    }

    val relativePath = (Environment.DIRECTORY_DOWNLOADS + "${fs}Epub${fs}")
    val displayName = "${sanitizeFilename(name)}.epub"

    if (isScopedStorage()) {
        val cr = activity.contentResolver ?: return false
        val fileUri =
            cr.getExistingDownloadUriOrNullQ(relativePath, displayName) ?: return false
        val fileLength = cr.getFileLength(fileUri) ?: return false
        return fileLength != 0L
    } else {
        val normalPath =
            "${Environment.getExternalStorageDirectory()}${fs}$relativePath$displayName"

        val bookFile = File(normalPath)
        return bookFile.exists()
    }
}


internal fun BookDownloader2Helper.copyAllData(
    activity: Activity?,
    fromAuthor: String?,
    fromName: String,
    fromApiName: String,
    toAuthor: String?,
    toName: String,
    toApiName: String
) {
    if (activity == null) return
    val sFromApiName = sanitizeFilename(fromApiName)
    val sFromAuthor = if (fromAuthor == null) "" else sanitizeFilename(fromAuthor)
    val sFromName = sanitizeFilename(fromName)

    val sToApiName = sanitizeFilename(toApiName)
    val sToAuthor = if (toAuthor == null) "" else sanitizeFilename(toAuthor)
    val sToName = sanitizeFilename(toName)

    //val fromId = "$sFromApiName$sFromAuthor$sFromName".hashCode()
    //val toId = "$sToApiName$sToAuthor$sToName".hashCode()

    val fromDir =
        File(
            activity.filesDir.toString() + getDirectory(sFromApiName, sFromAuthor, sFromName)
        )
    val toDir =
        File(
            activity.filesDir.toString() + getDirectory(sToApiName, sToAuthor, sToName)
        )
    toDir.mkdirs()
    fromDir.copyRecursively(toDir, overwrite = false)
}


internal fun BookDownloader2Helper.renameNovelOnDisk(
    context: Context,
    apiName: String,
    author: String?,
    oldName: String,
    newName: String
): String? {
    val sApi = sanitizeFilename(apiName)
    val sAuthor = sanitizeFilename(author ?: "")
    val sOld = sanitizeFilename(oldName)
    val sNew = sanitizeFilename(newName)
    if (sOld == sNew) return null
    val base = File(context.filesDir.toString() + "$fs$sApi$fs$sAuthor".replace("$fs$fs", "$fs"))
    val oldDir = File(context.filesDir.toString() + getDirectory(sApi, sAuthor, sOld))
    val newDir = File(context.filesDir.toString() + getDirectory(sApi, sAuthor, sNew))
    return try {
        // If the expected old dir doesn't exist (previous rename bug), pick the only other dir.
        val sourceDir = when {
            oldDir.exists() -> oldDir
            else -> base.listFiles()?.firstOrNull { it.isDirectory && it.name != sNew } ?: oldDir
        }
        if (sourceDir.exists()) {
            newDir.parentFile?.mkdirs()
            if (newDir.exists()) {
                sourceDir.copyRecursively(newDir, overwrite = true)
                if (sourceDir.absolutePath != newDir.absolutePath) sourceDir.deleteRecursively()
            } else {
                val renamed = sourceDir.renameTo(newDir)
                if (!renamed) {
                    sourceDir.copyRecursively(newDir, overwrite = true)
                    sourceDir.deleteRecursively()
                }
            }
        }
        // move cache keys (old name and any source dir name)
        val keysToMove = listOf(
            getFilenameIMG(sApi, sAuthor, sOld),
            getFilenameIMG(sApi, sAuthor, sourceDir.name)
        ).distinct()
        val newKey = getFilenameIMG(sApi, sAuthor, sNew)
        for (k in keysToMove) {
            val cached = cachedBitmaps.remove(k)
            if (cached != null) cachedBitmaps[newKey] = cached
        }
        newDir.absolutePath
    } catch (t: Throwable) {
        logError(t)
        null
    }
}


internal fun BookDownloader2Helper.deleteNovel(context: Context?, author: String?, name: String, apiName: String, knownId: Int? = null) {
    if (context == null) return
    try {
        val sApiName = sanitizeFilename(apiName)
        val sAuthor = if (author == null) "" else sanitizeFilename(author)
        val sName = sanitizeFilename(name)
        val id = knownId ?: generateId(apiName, author, name)

        val dir =
            File(
                context.filesDir.toString() + getDirectory(sApiName, sAuthor, sName)
            )

        removeKey(DOWNLOAD_SIZE, id.toString())
        removeKey(DOWNLOAD_TOTAL, id.toString())
        removeKey(DOWNLOAD_EPUB_SIZE, id.toString())
        removeKey(DOWNLOAD_OFFSET, id.toString())
        removeKey(com.lagradost.quicknovel.DOWNLOAD_FOLDER, id.toString())
        ioSafe {
            val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context).novelDao()
            val existing = dao.getById(id)
            if (existing != null && existing.bookmarkType != null && existing.bookmarkType != 0) {
                // Novel is still bookmarked — preserve the row but clear all download state
                // so it vanishes from the Downloads tab while staying in its bookmark section.
                dao.resetDownloadData(id)
            } else {
                // Not bookmarked: safe to delete the row entirely
                dao.deleteById(id)
                removeKey(RESULT_BOOKMARK, id.toString())
                removeKey(RESULT_BOOKMARK_STATE, id.toString())
            }
        }

        if (dir.isDirectory) {
            dir.deleteRecursively()
        }

        // Also delete fallback public files for full-file providers if they exist
        val cleanTitle = sName.replace("[^a-zA-Z0-9]".toRegex(), "_")
        val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        val epubFile = java.io.File(downloadsDir, "Epub/${cleanTitle}.epub")
        val pdfFile = java.io.File(downloadsDir, "Epub/${cleanTitle}.pdf")
        
        if (epubFile.exists()) epubFile.delete()
        if (pdfFile.exists()) pdfFile.delete()
    } catch (t: Throwable) {
        logError(t)
    }
}

//here you decide the progress and downloaded

