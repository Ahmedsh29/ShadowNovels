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


internal fun ReadActivityViewModel.innerCharToIndex(index: Int, char: Int): Int? {
    // the lock is so short it does not matter I *hope*
    return runBlocking {
        chapterMutex.withLock { chapterData[index] }?.letInner { live ->
            // todo binary search, but strip all but TextSpan first
            live.spans.firstOrNull { it.start >= char }?.innerIndex
        }
    }
}

internal fun ReadActivityViewModel.chapterCharLength(index: Int): Int? {
    return runBlocking {
        chapterMutex.withLock { chapterData[index] }?.letInner { live ->
            live.spans.maxOfOrNull { it.end } ?: live.rawText.length
        }
    }
}

/** sets the metadata and global vars used as well as keys */

internal fun ReadActivityViewModel.changeIndex(
    scrollIndex: ScrollIndex,
    alsoTitle: Boolean = true,
    stampReadAt: Boolean = true,
) {
    if (alsoTitle) {
        // Titles load async; on re-entry the scroll listener can fire during the
        // first layout (restored position) before they arrive.
        chaptersTitlesInternal.getOrNull(scrollIndex.index)?.let { _chapterTile.postValue(it) }
    }

    desiredIndex = scrollIndex
    currentIndex = scrollIndex.index

    // the majority of the time is spent on setKey, and because this is called from onscroll
    // this fixes lag
    lastChangeIndex = scrollIndex
    if (System.currentTimeMillis() > lastScrollMs + 200L) {
        lastScrollMs = System.currentTimeMillis()
        val stampsSuppressed = System.currentTimeMillis() < suppressScrollStampsUntilMs
        setScrollKeys(scrollIndex, stampReadAt = stampReadAt && !stampsSuppressed)
    }
}


internal fun ReadActivityViewModel.setScrollKeys(scrollIndex: ScrollIndex, stampReadAt: Boolean = true) {
    if (stampReadAt) {
        setKey(
            EPUB_CURRENT_POSITION_READ_AT,
            "${book.title()}/${scrollIndex.index}",
            System.currentTimeMillis()
        )
    }

    setKey(
        EPUB_CURRENT_POSITION_SCROLL_CHAR,
        book.title(),
        scrollIndex.char
    )
    setKey(EPUB_CURRENT_POSITION, book.title(), scrollIndex.index)
    context?.let {
        setKey(
            EPUB_CURRENT_POSITION_CHAPTER,
            book.title(),
            book.getChapterTitle(scrollIndex.index).asString(it)
        )
    }
}


internal fun ReadActivityViewModel.scrollToDesired(scrollIndex: ScrollIndex, stampReadAt: Boolean = true) {
    if (!stampReadAt) {
        suppressScrollStampsUntilMs = System.currentTimeMillis() + 2500L
    }
    changeIndex(scrollIndex, stampReadAt = stampReadAt)
    updateReadArea(seekToDesired = true)
}


internal fun ReadActivityViewModel.seekToChapter(index: Int) = ioSafe {
    // sanity check
    if (index < 0 || index >= book.size()) return@ioSafe

    // we wont allow chapter switching and tts at the same time, stop it
    if (currentTTSStatus != TTSHelper.TTSStatus.IsStopped) {
        currentTTSStatus = TTSHelper.TTSStatus.IsStopped
    }

    // set loading
    _loadingStatus.postValue(Resource.Loading())

    // load the chapters
    updateIndexAsync(index, notify = false, postLoading = true)
    // set the keys
    setKey(EPUB_CURRENT_POSITION, book.title(), index)
    setKey(EPUB_CURRENT_POSITION_SCROLL_CHAR, book.title(), 0)

    // set the state
    desiredIndex = ScrollIndex(index, 0, 0)
    currentIndex = index
    desiredTTSIndex = ScrollIndex(index, 0, 0)

    // push the update
    updateReadArea(seekToDesired = true)
    // update the view
    chaptersTitlesInternal.getOrNull(index)?.let { _chapterTile.postValue(it) }
    //_loadingStatus.postValue(Resource.Success(true))
}

/*private fun changeIndex(index: Int, updateArea: Boolean = true) {
    val realNewIndex = minOf(index, book.size() - 1)
    if (currentIndex == realNewIndex) return
    setKey(EPUB_CURRENT_POSITION, book.title(), realNewIndex)
    currentIndex = realNewIndex
    if (updateArea) updateReadArea()
    _chapterTile.postValue(chaptersTitlesInternal[realNewIndex])
}*/


internal fun ReadActivityViewModel.onScroll(visibility: ScrollVisibilityIndex?) {
    if (visibility == null) return
    // On re-entry the RecyclerView can dispatch scroll during the first layout,
    // before the async book load has assigned `book`.
    if (!isBookInitialized) return

    // dynamically increase padding in case of very small chapters with a maximum of 10 chapters
    val first = visibility.firstInMemory.index
    val last = visibility.lastInMemory.index
    chapterPaddingTop = minOf(10, maxOf(chapterPaddingTop, (last - first) + 1))

    val current = currentIndex

    val save = visibility.firstFullyVisible ?: visibility.firstInMemory
    desiredTTSIndex = visibility.firstFullyVisibleUnderLine?.toScroll()
    changeIndex(save.toScroll())

    // update the read area if changed index
    if (current != save.index)
        updateReadArea()

    // load forwards and backwards
    updateIndex(visibility.firstInMemory.index)
    updateIndex(visibility.lastInMemory.index)
}

// FUCK ANDROID WITH ALL MY HEART
// SEE https://stackoverflow.com/questions/45960265/android-o-oreo-8-and-higher-media-buttons-issue WHY

internal fun ReadActivityViewModel.playDummySound() {
    val act = activity ?: return
    val mMediaPlayer: MediaPlayer = MediaPlayer.create(act, R.raw.dummy_sound_500ms)
    mMediaPlayer.setOnCompletionListener { mMediaPlayer.release() }
    mMediaPlayer.start()
}


