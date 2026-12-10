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


enum class DownloadActionType {
    Pause,
    Resume,
    Stop,
}


data class DownloadProgress(
    val progress: Long,
    val total: Long,
    val downloaded: Long,
)


data class DownloadProgressState(
    var state: DownloadState,
    // How many chapters/bytes much have we downloaded, not including skipped chapters
    var progress: Long,
    // How many have we actually downloaded
    var downloaded: Long,
    // How many is there in total
    var total: Long,
    var lastUpdatedMs: Long,
    var etaMs: Long?,
    // Internal fields for DB throttling
    var lastDbUpdateMs: Long = 0,
    var lastDbProgress: Long = -1
) {
    fun eta(context: Context): String {
        return when (state) {
            DownloadState.IsDownloading -> etaToString(etaMs)
            DownloadState.IsDone -> ""
            DownloadState.IsFailed -> context.getString(R.string.failed)
            DownloadState.IsStopped -> context.getString(R.string.stopped)
            DownloadState.Nothing -> ""
            DownloadState.IsPending -> ""
            DownloadState.IsPaused -> context.getString(R.string.paused)
        }
    }
}


data class LoadedChapter(val title: String, val html: String)

enum class DownloadState {
    IsPaused,
    IsDownloading,
    IsDone,
    IsFailed,
    IsStopped,
    IsPending,
    Nothing,
}


data class QuickStreamMetaData(
    val author: String?,
    val name: String,
    val apiName: String,
)


data class QuickStreamData(
    val meta: QuickStreamMetaData,
    val poster: String?,
    val data: MutableList<ChapterData>,
)


object NotificationHelper {
    const val CHANNEL_ID = "epubdownloader.general"
    const val CHANNEL_NAME = "Downloads"
    const val CHANNEL_DESCRIPT = "The download notification channel"
    private var hasCreatedNotChanel = false

    fun ComponentActivity.requestNotifications() {
        // Ask for notification permissions on Android 13
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            val requestPermissionLauncher = this.registerForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { isGranted: Boolean ->
                println("Notification permission: $isGranted")
            }
            requestPermissionLauncher.launch(
                POST_NOTIFICATIONS
            )
        }
    }

    private fun Context.createNotificationChannel() {
        hasCreatedNotChanel = true
        // Create the NotificationChannel, but only on API 26+ because
        // the NotificationChannel class is new and not in the support library
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = CHANNEL_NAME //getString(R.string.channel_name)
            val descriptionText = CHANNEL_DESCRIPT//getString(R.string.channel_description)
            val importance = NotificationManager.IMPORTANCE_DEFAULT
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
            }
            // Register the channel with the system
            val notificationManager: NotificationManager =
                this.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    fun etaToString(etaMs: Long?): String {
        if (etaMs == null) return ""
        val eta = (etaMs / 1000.0).toInt()
        val hours: Int = eta / 3600
        val minutes: Int = (eta % 3600) / 60
        val seconds: Int = eta % 60
        var timeformat = String.format("%02d h %02d min %02d s", hours, minutes, seconds)
        if (minutes <= 0 && hours <= 0) {
            timeformat = String.format("%02d s", seconds)
        } else if (hours <= 0) {
            timeformat = String.format("%02d min %02d s", minutes, seconds)
        }
        return timeformat
    }

    suspend fun createNotification(
        context: Context?,
        source: String,
        id: Int,
        load: LoadResponse,
        stateProgressState: DownloadProgressState,
        showNotification: Boolean,
        progressInBytes: Boolean,
    ) {
        if (context == null) return
        val state = stateProgressState.state
        var timeFormat = ""
        if (state == DownloadState.IsDownloading) { // ETA
            timeFormat = etaToString(stateProgressState.etaMs)
        }

        if (showNotification) {
            val intent = Intent(context, MainActivity::class.java).apply {
                data = source.toUri()
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }

            val pendingIntent: PendingIntent = PendingIntent.getActivity(
                context, 0, intent,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    PendingIntent.FLAG_MUTABLE else 0
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setAutoCancel(true)
                .setColorized(true)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setColor(context.colorFromAttribute(R.attr.colorPrimary))
                .setContentText(
                    if (stateProgressState.total > 1) {
                        val extra = if (progressInBytes) {
                            val bytesToKiloBytes = 1024
                            "${stateProgressState.progress / bytesToKiloBytes} Kb/${stateProgressState.total / bytesToKiloBytes} Kb"
                        } else {
                            "${stateProgressState.progress}/${stateProgressState.total}"
                        }

                        when (state) {
                            DownloadState.IsDone -> "Download Done - ${load.name}"
                            DownloadState.IsDownloading -> "Downloading ${load.name} - $extra"
                            DownloadState.IsPaused -> "Paused ${load.name} - $extra"
                            DownloadState.IsFailed -> "Error ${load.name} - $extra"
                            DownloadState.IsStopped -> "Stopped ${load.name} - $extra"
                            else -> throw NotImplementedError()
                        }
                    } else {
                        when (state) {
                            DownloadState.IsDone -> "Download Done - ${load.name}"
                            DownloadState.IsDownloading -> "Downloading ${load.name}"
                            DownloadState.IsPaused -> "Paused ${load.name}"
                            DownloadState.IsFailed -> "Error ${load.name}"
                            DownloadState.IsStopped -> "Stopped ${load.name}"
                            else -> throw NotImplementedError()
                        }
                    }
                )
                .setSmallIcon(
                    when (state) {
                        DownloadState.IsDone -> R.drawable.rddone
                        DownloadState.IsDownloading -> R.drawable.rdload
                        DownloadState.IsPaused -> R.drawable.rdpause
                        DownloadState.IsFailed -> R.drawable.rderror
                        DownloadState.IsStopped -> R.drawable.rderror
                        else -> throw NotImplementedError()
                    }
                )
                .setContentIntent(pendingIntent)

            if (state == DownloadState.IsDownloading && stateProgressState.total > 2) {
                builder.setSubText("$timeFormat remaining")
            }

            if (state == DownloadState.IsDownloading || state == DownloadState.IsPaused) {
                builder.setProgress(
                    stateProgressState.total.toInt(),
                    stateProgressState.progress.toInt(),
                    stateProgressState.total <= 1
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                load.posterUrl?.let { url ->
                    val poster = context.getImageBitmapFromUrl(url)
                    if (poster != null)
                        builder.setLargeIcon(poster)
                }
            }

            if ((state == DownloadState.IsDownloading || state == DownloadState.IsPaused) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val actionTypes: MutableList<DownloadActionType> = ArrayList()
                // INIT
                if (state == DownloadState.IsDownloading) {
                    actionTypes.add(DownloadActionType.Pause)
                    actionTypes.add(DownloadActionType.Stop)
                }

                if (state == DownloadState.IsPaused) {
                    actionTypes.add(DownloadActionType.Resume)
                    actionTypes.add(DownloadActionType.Stop)
                }

                // ADD ACTIONS
                for ((index, i) in actionTypes.withIndex()) {
                    val resultIntent = Intent(context, DownloadNotificationService::class.java)

                    resultIntent.putExtra(
                        "type", when (i) {
                            DownloadActionType.Resume -> "resume"
                            DownloadActionType.Pause -> "pause"
                            DownloadActionType.Stop -> "stop"
                        }
                    )

                    resultIntent.putExtra("id", id)

                    val pending: PendingIntent =
                        PendingIntent.getService(
                            context, 4337 + index + id,
                            resultIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                                        PendingIntent.FLAG_MUTABLE else 0
                        )


                    builder.addAction(
                        NotificationCompat.Action(
                            when (i) {
                                DownloadActionType.Resume -> R.drawable.rdload
                                DownloadActionType.Pause -> R.drawable.rdpause
                                DownloadActionType.Stop -> R.drawable.rderror
                            }, when (i) {
                                DownloadActionType.Resume -> "Resume"
                                DownloadActionType.Pause -> "Pause"
                                DownloadActionType.Stop -> "Stop"
                            }, pending
                        )
                    )
                }
            }

            if (!hasCreatedNotChanel) {
                context.createNotificationChannel()
            }

            with(NotificationManagerCompat.from(context)) {
                // notificationId is a unique int for each notification that you must define
                try {
                    notify(id, builder.build())
                } catch (t: Throwable) {
                    logError(t)
                }
            }
        }
    }
}


