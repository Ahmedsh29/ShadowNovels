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


internal fun ReadActivityViewModel.chapterIdxToSpanDisplay(index: Int): List<SpanDisplay> {
    return when (val data = chapterData[index]) {
        null -> emptyList()
        is Resource.Loading -> {
            listOf<SpanDisplay>(LoadingSpanned(data.url, index))
        }

        is Resource.Success -> {
            data.value.spans
        }

        is Resource.Failure -> listOf<SpanDisplay>(
            FailedSpanned(
                reason = data.errorString.toUiText(),
                index = index,
                cause = data.cause
            )
        )
    }
}

// ChapterLoadSpanned(fromIndex, 0, index, text)

internal fun ReadActivityViewModel.chapterIdxToSpanDisplayNextButton(index: Int, fromIndex: Int): SpanDisplay? {
    return chapterIdxToSpanDisplayNext(
        index,
        fromIndex
    ) { cIndex, innerIndex, loadIndex, name ->
        ChapterLoadSpanned(cIndex, innerIndex, loadIndex, name)
    }
}


internal fun ReadActivityViewModel.chapterIdxToSpanDisplayOverscrollButton(index: Int, fromIndex: Int): SpanDisplay? {
    return chapterIdxToSpanDisplayNext(
        index,
        fromIndex
    ) { cIndex, innerIndex, loadIndex, name ->
        ChapterOverscrollSpanned(cIndex, innerIndex, loadIndex, name)
    }
}


internal fun ReadActivityViewModel.chapterIdxToSpanDisplayNext(
    index: Int,
    fromIndex: Int,
    constructor: (Int, Int, Int, UiText) -> SpanDisplay
): SpanDisplay? {
    return when (val data = chapterData[index]) {
        is Resource.Loading -> LoadingSpanned(data.url, index)
        is Resource.Failure ->
            FailedSpanned(
                reason = data.errorString.toUiText(),
                index = index,
                cause = data.cause
            )

        else -> chaptersTitlesInternal.getOrNull(index)
            ?.let { text -> constructor(fromIndex, 0, index, text) }
    }
}


internal fun ReadActivityViewModel.updateReadArea(seekToDesired: Boolean = false) {
    // Display chapters need a loaded book; observers can fire during onCreate
    // before the async init assigns `book` (re-entry race).
    if (!isBookInitialized) return
    val showOriginal = isShowingOriginalLive.value ?: false
    val cIndex = currentIndex
    val chapters = ArrayList<SpanDisplay>()
    val canReload = this.book.canReload
    
    fun chapterIdxToSpanDisplayToggle(idx: Int): List<SpanDisplay> {
        synchronized(chapterData) {
            return (chapterData[idx]?.letInner { data ->
                if (showOriginal) {
                    data.originalSpans
                } else {
                    data.spans
                }
            } ?: emptyList())
        }
    }

    when (readerType) {
        ReadingType.DEFAULT, ReadingType.INF_SCROLL -> {
            for (idx in cIndex - chapterPaddingBottom..cIndex + chapterPaddingTop) {
                if (idx < chaptersTitlesInternal.size && idx >= 0)
                    chapters.add(
                        ChapterStartSpanned(
                            idx,
                            0,
                            chaptersTitlesInternal[idx],
                            canReload
                        )
                    )
                chapters.addAll(chapterIdxToSpanDisplayToggle(idx))
            }
        }

        ReadingType.BTT_SCROLL -> {
            chapterIdxToSpanDisplayNextButton(cIndex - 1, cIndex)?.let {
                chapters.add(it)
            }

            chaptersTitlesInternal.getOrNull(cIndex)?.let { text ->
                chapters.add(ChapterStartSpanned(cIndex, 0, text, canReload))
            }

            chapters.addAll(chapterIdxToSpanDisplayToggle(cIndex))

            chapterIdxToSpanDisplayNextButton(cIndex + 1, cIndex)?.let {
                chapters.add(it)
            }
        }

        ReadingType.OVERSCROLL_SCROLL -> {
            chapterIdxToSpanDisplayOverscrollButton(cIndex - 1, cIndex)?.let {
                chapters.add(it)
            }

            chaptersTitlesInternal.getOrNull(cIndex)?.let { text ->
                chapters.add(ChapterStartSpanned(cIndex, 0, text, canReload))
            }

            chapters.addAll(chapterIdxToSpanDisplayToggle(cIndex))

            chapterIdxToSpanDisplayOverscrollButton(cIndex + 1, cIndex)?.let {
                chapters.add(it)
            }
        }
    }

    _chapterData.postValue(ChapterUpdate(data = chapters, seekToDesired = seekToDesired))
}


internal fun ReadActivityViewModel.notifyChapterUpdate(index: Int, seekToDesired: Boolean = false) {
    val cIndex = currentIndex
    if (cIndex - chapterPaddingBottom <= index && index <= cIndex + chapterPaddingTop) {
        updateReadArea(seekToDesired)
    }
}


@WorkerThread
internal suspend fun ReadActivityViewModel.loadIndividualChapter(
    index: Int,
    reload: Boolean = false,
    notify: Boolean = true,
    reTranslate: Boolean = false,
    postLoading: Boolean = false,
) {
    if (index < 0) return

    // set loading and return early if already loading or return cache
    chapterMutex.withLock {
        if (loading.contains(index)) return
        if (!reload && !reTranslate && chapterData.contains(index)) {
            return
        }

        loading += index
        chapterData[index] = Resource.Loading(null)
        if (notify) notifyChapterUpdate(index)
    }

    // we check for out of bounds and if it is out of bounds then try to expand it (Reddit next)
    // we lock it here to prevent duplicate loading when init
    chapterExpandMutex.withLock {
        val preSize = book.size()
        while (index >= book.size()) {
            // will only expand once per session per chapter
            if (hasExpanded.contains(book.size())) break
            hasExpanded += book.size()

            try {
                // we assume that the text is cached
                book.expand(book.getChapterData(book.size() - 1, reload = false))
            } catch (t: Throwable) {
                logError(t)
            }
        }
        if (preSize != book.size()) updateChapters()
    }

    // if we are still out of bounds then return no more chapters
    if (index >= book.size()) {
        chapterMutex.withLock {
            // only push one no more chapters
            if (index == book.size()) {
                chapterData[index] =
                    Resource.Failure(
                        null,
                        context?.getString(R.string.no_more_chapters) ?: "ERROR"
                    )
            } else {
                chapterData[index] = null
            }
            loading -= index
            if (notify) notifyChapterUpdate(index)
        }
        return
    }

    // we have verified we are within bounds, then set the loading to the index url
    chapterMutex.withLock {
        chapterData[index] = Resource.Loading(book.getLoadingStatus(index))
        if (notify) notifyChapterUpdate(index)
    }

    // load the data and precalculate everything needed
    try {
        val data = safeApiCall {
            book.getChapterData(index, reload)
        }.map { text ->
            val rawText = applyAliases(preParseHtml(text, authorNotes))
            // val renderedBuilder = SpannableStringBuilder()
            // val lengths : IntArray
            // val nodes : Array<Node>
            val parsed: Node
            var rendered: Spanned
            val originalRendered: Spanned
            val originalSpans: ArrayList<TextSpan>
            var spans: ArrayList<TextSpan>

            markwonMutex.withLock {
                parsed = markwon.parse(rawText)
                rendered = markwon.render(parsed)

                spans = parseTextToSpans(rendered, index)
                originalSpans = spans
                originalRendered = rendered

                val asyncDrawables = rendered.getSpans<AsyncDrawableSpan>()
                for (async in asyncDrawables) {
                    async.drawable.result =
                        book.loadImageBitmap(async.drawable.destination)?.toDrawable(
                            Resources.getSystem()
                        )
                }

                // translation may strip stuff, idk how to solve that in a clean way atm
                if (isTranslationActive) {
                    translate(
                        rendered,
                        spans
                    ) { (progressChapter, progressInnerIndex, progressInnerTotal) ->
                        val progressText =
                            "${context?.getString(R.string.translating)} ${
                                book.getChapterTitle(
                                    progressChapter
                                )
                            } ($progressInnerIndex/$progressInnerTotal)"
                        if (postLoading) {
                            _loadingStatus.postValue(Resource.Loading(progressText))
                        } else {
                            chapterMutex.withLock {
                                chapterData[index] =
                                    Resource.Loading(progressText)
                                if (notify) notifyChapterUpdate(index)
                            }
                        }
                    }.let { (mlRender, mlSpans) ->
                        rendered = mlRender
                        spans = mlSpans
                    }
                }
            }

            LiveChapterData(
                index = index,
                rendered = rendered,
                spans = spans,
                originalRendered = originalRendered,
                originalSpans = originalSpans,
                rawText = rawText,
                title = book.getChapterTitle(index),
            )
        }

        // set the data and return
        chapterMutex.withLock {
            chapterData[index] = data
        }
    } catch (t: Throwable) {
        // Tasks.await may throw
        chapterMutex.withLock {
            chapterData[index] = throwableToResource(t)
        }
    } finally {
        chapterMutex.withLock {
            loading -= index
            if (notify) notifyChapterUpdate(index)
        }
    }
}


internal fun ReadActivityViewModel.hashString(text: ByteArray): String {
    val digest = MessageDigest.getInstance("MD5").digest(text)
    val sb = StringBuilder()
    for (b in digest) {
        sb.append(String.format("%02x", b))
    }
    return sb.toString()
}


