package com.lagradost.quicknovel

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.media.MediaPlayer
import android.net.Uri
import android.speech.tts.Voice
import android.text.Spanned
import android.util.Log
import android.widget.Toast
import androidx.activity.result.launch
import androidx.annotation.WorkerThread
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.toColorInt
import androidx.core.text.getSpans
import androidx.core.text.toSpanned
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.Disposable
import coil3.request.ImageRequest
import com.fasterxml.jackson.annotation.JsonFormat
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.module.kotlin.readValue
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.lagradost.nicehttp.NiceResponse
import com.lagradost.quicknovel.BaseApplication.Companion.context
import com.lagradost.quicknovel.BaseApplication.Companion.getKey
import com.lagradost.quicknovel.BaseApplication.Companion.getKeyClass
import com.lagradost.quicknovel.BaseApplication.Companion.removeKey
import com.lagradost.quicknovel.BaseApplication.Companion.setKey
import com.lagradost.quicknovel.BaseApplication.Companion.setKeyClass
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import com.lagradost.quicknovel.util.*
import com.lagradost.quicknovel.getQuickChapter
import com.lagradost.quicknovel.CommonActivity.TAG
import com.lagradost.quicknovel.CommonActivity.activity
import com.lagradost.quicknovel.CommonActivity.showToast
import com.lagradost.quicknovel.TTSHelper.parseTextToSpans
import com.lagradost.quicknovel.TTSHelper.preParseHtml
import com.lagradost.quicknovel.TTSHelper.ttsParseText
import com.lagradost.quicknovel.mvvm.Resource
import com.lagradost.quicknovel.mvvm.letInner
import com.lagradost.quicknovel.mvvm.logError
import com.lagradost.quicknovel.mvvm.map
import com.lagradost.quicknovel.mvvm.safe
import com.lagradost.quicknovel.mvvm.safeApiCall
import com.lagradost.quicknovel.mvvm.safeAsync
import com.lagradost.quicknovel.mvvm.throwableToResource
import com.lagradost.quicknovel.ui.OrientationType
import com.lagradost.quicknovel.ui.ReadingType
import com.lagradost.quicknovel.ui.ScrollIndex
import com.lagradost.quicknovel.ui.ScrollVisibilityIndex
import com.lagradost.quicknovel.ui.UiText
import com.lagradost.quicknovel.ui.toScroll
import com.lagradost.quicknovel.ui.toUiText
import com.lagradost.quicknovel.ui.txt
import com.lagradost.quicknovel.util.Apis
import com.lagradost.quicknovel.util.CoilImagesPlugin
import com.lagradost.quicknovel.util.CoilImagesPlugin.CoilStore
import com.lagradost.quicknovel.util.Coroutines.ioSafe
import com.lagradost.quicknovel.util.Coroutines.runOnMainThread
import com.lagradost.safefile.closeQuietly
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.SoftBreakAddsNewLinePlugin
import io.noties.markwon.html.HtmlPlugin
import io.noties.markwon.image.AsyncDrawable
import io.noties.markwon.image.AsyncDrawableSpan
import io.noties.markwon.image.ImageSizeResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.ag2s.epublib.domain.EpubBook
import com.lagradost.quicknovel.util.TranslationEngineType
import com.lagradost.quicknovel.util.TranslationRequest
import com.lagradost.quicknovel.util.TranslationEnginesManager
import me.ag2s.epublib.domain.TOCReference
import me.ag2s.epublib.epub.EpubReader
import me.ag2s.epublib.util.zip.AndroidZipFile
import org.commonmark.node.Node
import org.jsoup.Jsoup
import java.io.File
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ExecutionException
import kotlin.math.pow
import kotlin.reflect.KClass
import kotlin.reflect.KProperty
import com.lagradost.quicknovel.ui.reader.ReaderState
import com.lagradost.quicknovel.ui.reader.ReaderAction
import com.lagradost.quicknovel.ui.reader.reduce


internal fun ReadActivityViewModel.initTTSSession(context: Context) {
    runOnMainThread {
        ttsSession = TTSSession(context, ::parseAction)
    }
}


internal fun ReadActivityViewModel.stopTTS() {
    currentTTSStatus = TTSHelper.TTSStatus.IsStopped
}


internal fun ReadActivityViewModel.setTTSLanguage(locale: Locale?) {
    ttsSession.setLanguage(locale)
}



internal fun ReadActivityViewModel.pauseTTS() {
    if (!ttsSession.ttsInitialized()) return
    if (currentTTSStatus == TTSHelper.TTSStatus.IsRunning) {
        currentTTSStatus = TTSHelper.TTSStatus.IsPaused
    }
}


internal fun ReadActivityViewModel.startTTS() {
    currentTTSStatus = TTSHelper.TTSStatus.IsRunning
}


internal fun ReadActivityViewModel.forwardsTTS() {
    if (!ttsSession.ttsInitialized()) return
    pendingTTSSkip += 1
}


internal fun ReadActivityViewModel.backwardsTTS() {
    if (!ttsSession.ttsInitialized()) return
    pendingTTSSkip -= 1
}


internal fun ReadActivityViewModel.playTTS() {
    currentTTSStatus = TTSHelper.TTSStatus.IsRunning
}


internal fun ReadActivityViewModel.pausePlayTTS() {
    if (currentTTSStatus == TTSHelper.TTSStatus.IsRunning) {
        currentTTSStatus = TTSHelper.TTSStatus.IsPaused
    } else if (currentTTSStatus == TTSHelper.TTSStatus.IsPaused) {
        currentTTSStatus = TTSHelper.TTSStatus.IsRunning
    }
}


internal fun ReadActivityViewModel.isTTSRunning(): Boolean {
    return currentTTSStatus == TTSHelper.TTSStatus.IsRunning
}



internal fun ReadActivityViewModel.startTTSWorker() = ioSafe {
    TTSNotificationService.start(this@startTTSWorker, context ?: return@ioSafe)
}


internal suspend fun ReadActivityViewModel.startTTSThread() = coroutineScope {
    try {
        val ttsStartTime = System.currentTimeMillis()
        var ttsEndTime = ttsStartTime + ttsTimer
        val ttsHasTimer = ttsEndTime > ttsStartTime

        val dIndex = desiredTTSIndex ?: desiredIndex ?: return@coroutineScope

        if (ttsThreadMutex.isLocked) return@coroutineScope
        ttsThreadMutex.withLock {
            ttsSession.register()
            ttsSession.setSpeed(ttsSpeed)
            ttsSession.setPitch(ttsPitch)

            var ttsInnerIndex = 0
            var index = dIndex.index

            val startLines = chapterMutex.withLock {
                chapterData[index].letInner { it.ttsLines }
            } ?: run {
                index++
                return@coroutineScope
            }

            val idx = startLines.indexOfFirst { it.startChar >= dIndex.char }
            if (idx != -1) {
                ttsInnerIndex = idx
            } else {
                index++
            }

            loadIndividualChapter(index)
            while (isActive && currentTTSStatus != TTSHelper.TTSStatus.IsStopped) {
                var lines = when (val currentData = chapterMutex.withLock { chapterData[index] }) {
                    null -> {
                        showToast(R.string.got_null_data)
                        break
                    }

                    is Resource.Failure -> {
                        showToast(currentData.errorString)
                        break
                    }

                    is Resource.Loading -> {
                        if (currentTTSStatus == TTSHelper.TTSStatus.IsStopped) break
                        delay(100)
                        continue
                    }

                    is Resource.Success -> {
                        currentData.value.ttsLines
                    }
                }

                fun notify() {
                    TTSNotifications.notify(
                        book.title(),
                        chaptersTitlesInternal[index],
                        book.poster(),
                        currentTTSStatus,
                        context
                    )
                }
                notify()

                if (ttsInnerIndex < 0) {
                    ttsInnerIndex += lines.size
                }

                updateIndex(index)

                //preload next chapter
                viewModelScope.launch(Dispatchers.IO) {
                    val exists = chapterMutex.withLock { chapterData[index + 1] is Resource.Success }
                    if (!exists)
                        loadIndividualChapter(index + 1)
                }

                // speak all lines
                while (ttsInnerIndex < lines.size && ttsInnerIndex >= 0) {
                    ensureActive()

                    // --- SYNC FIX: Re-validate chapter data for translation updates ---
                    val currentChapterData = chapterMutex.withLock { chapterData[index] }
                    if (currentChapterData is Resource.Success && currentChapterData.value.ttsLines !== lines) {
                        val oldLine = lines.getOrNull(ttsInnerIndex)
                        lines = currentChapterData.value.ttsLines
                        if (oldLine != null) {
                            val newIdx = lines.indexOfFirst { it.startChar >= oldLine.startChar }
                            ttsInnerIndex = if (newIdx != -1) newIdx else ttsInnerIndex
                        }
                    }

                    val currentTimeRemaining = ttsEndTime - System.currentTimeMillis()
                    if (ttsHasTimer) {
                        if (currentTimeRemaining < 0) {
                            currentTTSStatus = TTSHelper.TTSStatus.IsStopped
                        } else {
                            ttsTimeRemaining.postValue(currentTimeRemaining)
                        }
                    }

                    if (currentTTSStatus == TTSHelper.TTSStatus.IsStopped) break

                    val line = lines[ttsInnerIndex]
                    val nextLine = lines.getOrNull(ttsInnerIndex + 1)

                    if (!isInApp) {
                        innerCharToIndex(index, line.startChar)?.let {
                            changeIndex(
                                ScrollIndex(
                                    index,
                                    it,
                                    line.startChar
                                ), alsoTitle = false
                            )
                        }
                    }

                    // post visual
                    _ttsLine.postValue(line)

                    // wait for next line
                    val waitFor = ttsSession.speak(
                        line,
                        nextLine
                    ) {
                        currentTTSStatus != TTSHelper.TTSStatus.IsRunning || pendingTTSSkip != 0
                    }

                    if (!ttsSession.isValidTTS()) {
                        currentTTSStatus = TTSHelper.TTSStatus.IsStopped
                    }

                    ttsSession.waitForOr(waitFor, {
                        currentTTSStatus != TTSHelper.TTSStatus.IsRunning || pendingTTSSkip != 0
                    }) {
                        notify()
                    }

                    // wait for pause
                    var isPauseDuration = 0L
                    while (currentTTSStatus == TTSHelper.TTSStatus.IsPaused) {
                        isPauseDuration++
                        delay(100)
                    }

                    ttsEndTime += 100L * isPauseDuration

                    if (isPauseDuration > 0) {
                        notify()
                        pendingTTSSkip = 0
                        continue
                    }

                    if (pendingTTSSkip != 0) {
                        ttsInnerIndex += pendingTTSSkip
                        pendingTTSSkip = 0
                    } else {
                        ttsInnerIndex += 1
                    }
                }

                if (currentTTSStatus == TTSHelper.TTSStatus.IsStopped) break

                if (ttsInnerIndex > 0 || lines.isEmpty()) {
                    index++
                    ttsInnerIndex = 0
                } else if (index > 0) {
                    index--
                } else {
                    ttsInnerIndex = 0
                }
            }
        }
    } catch (_: TimeoutCancellationException) {
    } catch (t: Throwable) {
        logError(t)
    } finally {
        currentTTSStatus = TTSHelper.TTSStatus.IsStopped
        TTSNotifications.notify(
            book.title(),
            "".toUiText(),
            book.poster(),
            TTSHelper.TTSStatus.IsStopped,
            context
        )
        ttsSession.interruptTTS()
        ttsSession.unregister()
        _ttsLine.postValue(null)
        ttsTimeRemaining.postValue(null)
    }
}


internal fun ReadActivityViewModel.parseAction(input: TTSHelper.TTSActionType): Boolean {

    // validate that the action makes sense
    if (
        (currentTTSStatus == TTSHelper.TTSStatus.IsPaused && input == TTSHelper.TTSActionType.Pause) ||
        (currentTTSStatus != TTSHelper.TTSStatus.IsPaused && input == TTSHelper.TTSActionType.Resume) ||
        (currentTTSStatus == TTSHelper.TTSStatus.IsStopped && input == TTSHelper.TTSActionType.Stop) ||
        (currentTTSStatus != TTSHelper.TTSStatus.IsRunning && input == TTSHelper.TTSActionType.Next)
    ) {
        return false
    }

    if (!ttsSession.ttsInitialized()) return false

    when (input) {
        TTSHelper.TTSActionType.Pause -> pauseTTS()
        TTSHelper.TTSActionType.Resume -> startTTS()
        TTSHelper.TTSActionType.Stop -> stopTTS()
        TTSHelper.TTSActionType.Next -> forwardsTTS()
    }

    return true
}

internal fun ReadActivityViewModel.setTTSVoice(name: String?) {
    setKey(EPUB_VOICE, name)
    ttsSession.setVoice(name)
    ttsSession.interruptTTS()
}


