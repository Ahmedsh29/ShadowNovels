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


internal fun ReadActivityViewModel.leftApp() {
    lastChangeIndex?.let { setScrollKeys(it, stampReadAt = false) }
    isInApp = false
    leftAppAt = desiredIndex
}


internal fun ReadActivityViewModel.resumedApp() {
    val leftAt = leftAppAt
    val resumeAt = desiredIndex

    leftAppAt = null
    isInApp = false

    // if we resume the app and the desired index is different from what we are at currently
    // then we scroll to it
    if (leftAt != null && resumeAt != null && leftAt != resumeAt) {
        scrollToDesired(resumeAt)
    }
}

//private lateinit var reducer: MarkwonReducer


internal fun ReadActivityViewModel.canReload(): Boolean {
    return book.canReload
}



internal fun ReadActivityViewModel.loadAliases() {
    val map = getKey<Map<String, String>>(folder = NOVEL_REPLACEMENTS, path = loadId.toString()) ?: emptyMap()
    _aliases.postValue(map)
}


internal fun ReadActivityViewModel.addAlias(original: String, replacement: String) {
    val current = (_aliases.value ?: emptyMap()).toMutableMap()
    current[original] = replacement
    _aliases.postValue(current)
    setKey(folder = NOVEL_REPLACEMENTS, path = loadId.toString(), value = current)
    // Reload current chapters to apply renames
    reloadChapter(currentIndex)
}


internal fun ReadActivityViewModel.removeAlias(original: String) {
    val current = (_aliases.value ?: emptyMap()).toMutableMap()
    current.remove(original)
    _aliases.postValue(current)
    setKey(folder = NOVEL_REPLACEMENTS, path = loadId.toString(), value = current)
    // Reload current chapters to apply renames
    reloadChapter(currentIndex)
}


internal fun ReadActivityViewModel.applyAliases(text: String): String {
    val map = _aliases.value ?: return text
    if (map.isEmpty()) return text
    
    var result = text
    for ((original, replacement) in map) {
        // Use word boundaries \b to avoid partial matches (e.g. Ash -> Satoshi, but Asher stays Asher)
        val regex = "\\b${Regex.escape(original)}\\b".toRegex(RegexOption.IGNORE_CASE)
        result = regex.replace(result, replacement)
    }
    return result
}


internal fun ReadActivityViewModel.postLoadingStatus(resource: Resource<String>) {
    _loadingStatus.postValue(resource)
}


internal fun ReadActivityViewModel.init(id: Int, isEpub: Boolean, context: Context) {
    this.context = context
    this.loadId = id
    this.isEpub = isEpub
    loadAliases()
    
    if (hasInit) return
    hasInit = true
}


internal fun ReadActivityViewModel.stopTranslation() {
    sessionTranslationCancelled = true
    _loadingStatus.postValue(Resource.Failure(null, "Stopped"))
}


internal fun ReadActivityViewModel.onAction(action: ReaderAction) {
    Log.d("ReaderMVI", "→ ${action.javaClass.simpleName}")
    _state.update { it.reduce(action) }
}
// ─────────────────────────────────────────────────────────────────────────

/*  private val _orientation: MutableLiveData<OrientationType> =
      MutableLiveData<OrientationType>(null)
  val orientation: LiveData<OrientationType> = _orientation

  private val _backgroundColor: MutableLiveData<Int> =
      MutableLiveData<Int>(null)
  val backgroundColor: LiveData<Int> = _backgroundColor

  private val _textColor: MutableLiveData<Int> =
      MutableLiveData<Int>(null)
  val textColor: LiveData<Int> = _textColor

  private val _textSize: MutableLiveData<Int> =
      MutableLiveData<Int>(null)
  val textSize: LiveData<Int> = _textSize*/

// private val _textFont: MutableLiveData<String> =
//     MutableLiveData<String>(null)
// val textFont: LiveData<String> = _textFont


internal fun ReadActivityViewModel.switchVisibility() {
    _bottomVisibility.postValue(!(_bottomVisibility.value ?: false))
}



internal fun ReadActivityViewModel.init(intent: Intent?, context: ReadActivity2) = ioSafe {
    _loadingStatus.postValue(Resource.Loading())
    initTTSSession(context)

    val loadedBook = safeApiCall {
        if (intent == null) throw ErrorLoadingException("No intent")

        val data = intent.data ?: throw ErrorLoadingException("Empty intent")
        val isFromEpub = intent.type != "quickstream"

        val epub = if (isFromEpub) {
            val fd = context.contentResolver.openFileDescriptor(data, "r")
                ?: throw ErrorLoadingException("Unable to open file descriptor")
            val zipFile = AndroidZipFile(fd, "")
            val book = EpubReader().readEpubLazy(zipFile, "utf-8")
            RegularBook(book)
        } else {
            val input = context.contentResolver.openInputStream(data)
                ?: throw ErrorLoadingException("Empty data")
            QuickBook(DataStore.mapper.readValue(input.reader().readText()))
        }

        if (epub.size() <= 0) {
            throw ErrorLoadingException("Empty book, failed to parse ${intent.type}")
        }
        epub
    }

    when (loadedBook) {
        is Resource.Success -> {
            init(loadedBook.value, context)

            // Restore translation active state based on whether mlSettings is valid
            isTranslationActive = mlSettings.isValid()
            if (isTranslationActive) {
                isShowingOriginalLive.postValue(false)
            }

            initMLFromSettings(mlSettings, false)

            // cant assume we know a chapter max as it can expand

            val desiredChapterName = getKey<String>(EPUB_CURRENT_POSITION_CHAPTER, book.title())
            val desiredChapterIndex =
                desiredChapterName?.takeIf { it.isNotBlank() }?.let { name ->
                    (0 until book.size()).firstOrNull {
                        loadedBook.value.getChapterTitle(it)
                            .asStringNull(context) == name
                    }
                } ?: getKey<Int>(EPUB_CURRENT_POSITION, book.title()) ?: 0
            val loadedChapterIndex =
                maxOf(desiredChapterIndex, 0)

            // we the current loaded thing here, but because loadedChapter can be >= book.size (expand) we have to check
            if (loadedChapterIndex < book.size()) {
                _loadingStatus.postValue(
                    Resource.Loading(
                        book.getLoadingStatus(
                            loadedChapterIndex
                        )
                    )
                )
            }

            currentIndex = loadedChapterIndex
            updateIndexAsync(loadedChapterIndex, notify = false, postLoading = true)

            if (book.size() <= 0) {
                _loadingStatus.postValue(
                    Resource.Failure(
                        null,
                        "Invalid chapter data when trying to load chapter $loadedChapterIndex when the book only has ${book.size()} chapters"
                    )
                )
                return@ioSafe
            }

            // if we are reading a book that sub/resize for some reason, this will clamp it into the correct range
            if (loadedChapterIndex >= book.size()) {
                currentIndex = book.size() - 1
                updateIndexAsync(currentIndex, notify = false)
                showToast("Resize $loadedChapterIndex -> $currentIndex", Toast.LENGTH_LONG)
            }

            val char = getKey(
                EPUB_CURRENT_POSITION_SCROLL_CHAR, book.title()
            ) ?: 0

            val innerIndex = innerCharToIndex(currentIndex, char) ?: 0

            // don't update as you want to seek on update
            changeIndex(ScrollIndex(currentIndex, innerIndex, char), stampReadAt = false)

            // notify once because initial load is 3 chapters I don't care about 10 notifications when the user cant see it
            updateReadArea(seekToDesired = true)

            /*_loadingStatus.postValue(
                Resource.Success(true)
            )*/
        }

        is Resource.Failure -> {
            _loadingStatus.postValue(
                Resource.Failure(
                    loadedBook.cause,
                    loadedBook.errorString
                )
            )
        }

        else -> throw NotImplementedError()
    }
}


internal fun ReadActivityViewModel.init(book: AbstractBook, context: Context) {
    this.book = book
    // A new book must not inherit the previous book's scroll position:
    // saves/pushes before restore settles would use the stale index.
    desiredIndex = null
    lastChangeIndex = null
    this.context = context
    _title.postValue(book.title())

    // Ensure loadId is initialized for persistence (Character Aliases, etc.)
    if (book is QuickBook) {
        this.loadId = BookDownloader2Helper.generateId(book.data.meta.apiName, book.data.meta.author, book.data.meta.name)
    } else {
        // For RegularBooks (EPUB), use the title hash as a unique enough identifier
        this.loadId = book.title().hashCode()
    }
    loadAliases()

    updateChapters()
    val imageLoader: ImageLoader = SingletonImageLoader.get(context)

    val coilStore = object : CoilStore {
        override fun load(drawable: AsyncDrawable): ImageRequest {
            val newUrl = drawable.destination.substringAfter("&url=")
            val url =
                book.resolveUrl(
                    if (newUrl.length > 8) { // we assume that it is not a stub url by length > 8
                        URLDecoder.decode(newUrl)
                    } else {
                        drawable.destination
                    }
                )

            return ImageRequest.Builder(context)
                .data(url)
                .build()
        }

        override fun cancel(disposable: Disposable) {
            disposable.dispose()
        }
    }

    markwon = Markwon.builder(context)
        .usePlugin(HtmlPlugin.create { plugin -> plugin.excludeDefaults(false) })
        .usePlugin(CoilImagesPlugin.create(context, coilStore, imageLoader))
        .usePlugin(object :
            AbstractMarkwonPlugin() {
            override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                builder.imageSizeResolver(object : ImageSizeResolver() {
                    override fun resolveImageSize(drawable: AsyncDrawable): Rect {
                        return drawable.result.bounds
                    }
                })
            }
        })
        .usePlugin(SoftBreakAddsNewLinePlugin.create())
        .build()
    //reducer = MarkwonReducer.directChildren()
}

// ========================================  TTS STUFF ========================================



