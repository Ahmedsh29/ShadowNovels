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



fun Activity.checkWrite(): Boolean {
    // Since Android 13 (API 33), WRITE_EXTERNAL_STORAGE is deprecated and not requestable.
    // On modern Android, we rely on Scoped Storage or SAF.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return true

    return (ContextCompat.checkSelfPermission(
        this,
        WRITE_EXTERNAL_STORAGE
    ) == PackageManager.PERMISSION_GRANTED)
}



fun Activity.requestRW() {
    ActivityCompat.requestPermissions(
        this,
        arrayOf(
            WRITE_EXTERNAL_STORAGE,
            READ_EXTERNAL_STORAGE
        ),
        1337
    )
}



@RequiresApi(Build.VERSION_CODES.Q)
fun ContentResolver.getFileLength(fileUri: Uri): Long? {
    return try {
        this.openFileDescriptor(fileUri, "r")
            .use { it?.statSize ?: 0 }
    } catch (e: Exception) {
        null
    }
}



@RequiresApi(Build.VERSION_CODES.Q)
internal fun ContentResolver.getExistingDownloadUriOrNullQ(
    relativePath: String,
    displayName: String
): Uri? {
    try {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            //MediaStore.MediaColumns.DISPLAY_NAME,   // unused (for verification use only)
            //MediaStore.MediaColumns.RELATIVE_PATH,  // unused (for verification use only)
        )

        val selection =
            "${MediaStore.MediaColumns.RELATIVE_PATH}='$relativePath' AND " + "${MediaStore.MediaColumns.DISPLAY_NAME}='$displayName'"

        val result = this.query(
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            projection, selection, null, null
        )

        result.use { c ->
            if (c != null && c.count >= 1) {
                c.moveToFirst().let {
                    val id = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                    /*
                    val cDisplayName = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME))
                    val cRelativePath = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH))*/

                    return ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, id
                    )
                }
            }
        }
        return null
    } catch (e: Exception) {
        return null
    }
}



internal fun Context.getFilePath(meta: QuickStreamMetaData, index: Int): String {
    return filesDir.toString() + BookDownloader2Helper.getFilename(
        BookDownloader2Helper.sanitizeFilename(meta.apiName),
        if (meta.author == null) "" else BookDownloader2Helper.sanitizeFilename(meta.author),
        BookDownloader2Helper.sanitizeFilename(meta.name),
        index
    )
}



suspend fun Context.getQuickChapter(
    meta: QuickStreamMetaData,
    chapter: ChapterData,
    index: Int,
    forceReload: Boolean
): LoadedChapter? {
    val path = getFilePath(meta, index)
    BookDownloader2Helper.downloadIndividualChapter(path, getApiFromName(meta.apiName), chapter, forceReload)
    return BookDownloader2Helper.getChapter(path, index, getStripHtml(), false)
}



@WorkerThread
fun Activity.createQuickStream(data: QuickStreamData): Uri? {
    try {
        if (data.data.isEmpty()) {
            return null
        }

        if (!checkWrite()) {
            requestRW()
            if (!checkWrite()) return null
        }
        val outputDir: File = this.cacheDir
        val fileName = getFilePath(data.meta, -1)

        val outputFile = File(outputDir, fileName)
        outputFile.parentFile?.mkdirs()
        outputFile.createNewFile()
        outputFile.writeText(mapper.writeValueAsString(data))
        return outputFile.toUri()
    } catch (e: Exception) {
        return null
    }
}



internal fun Context.getStripHtml(): Boolean {
    val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
    return (settingsManager.getBoolean(this.getString(R.string.remove_external_key), true))
}

// External readers cant remove the authors notes easily


internal fun Context.getStripAuthorNodes(): Boolean {
    return false // External reader feature removed
}



