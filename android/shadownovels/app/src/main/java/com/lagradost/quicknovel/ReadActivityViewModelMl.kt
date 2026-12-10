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


@Throws(MLException::class)
internal suspend fun ReadActivityViewModel.translate(
    text: Spanned,
    spans: ArrayList<TextSpan>,
    loading: suspend (Triple<Int, Int, Int>) -> Unit
): Pair<Spanned, ArrayList<TextSpan>> {
    try {
        val currentSettings = mlSettings
        val appContext = com.lagradost.quicknovel.BaseApplication.context?.applicationContext
        val manager = TranslationEnginesManager
        val engine = appContext?.let { TranslationEnginesManager.getActiveEngine(it) }
        val engineName = engine?.name ?: "offline"
        val modelName = engine?.let { eng -> TranslationEnginesManager.getEngineModel(appContext!!, eng.type) } ?: ""
        val engineId = engine?.type?.value ?: 0
        
        // Clean hash for cache key
        val textToHash = text.toString().trim()
        if (textToHash.isEmpty()) return text to spans
        
        val hash = hashString(textToHash.toByteArray())
        val filePrefix = "ml_${hash}.${currentSettings.from}_to_${currentSettings.to}.${engineId}_${modelName.take(15)}"

        // Read from cache
        appContext?.let { ctx ->
            val dir = File(ctx.filesDir, "translation_cache")
            val cache = File(dir, "$filePrefix.txt")
            if (cache.exists()) {
                val mlText = cache.readText().toSpanned()
                return mlText to parseTextToSpans(mlText, spans[0].index)
            }
        }
        
        val builder = StringBuilder()
        val out = ArrayList<TextSpan>()
        
        if (engine != null) {
            val batchSize = engine.recommendedBatchSize
            val maxParallel = engine.maxParallelRequests
            
            val chunks = spans.chunked(batchSize)
            val totalChunks = chunks.size
            var completedChunks = 0
            
            sessionTranslationCancelled = false
            
            coroutineScope {
                for (parallelGroup in chunks.chunked(maxParallel)) {
                    yield()
                    ensureActive()
                    
                    val deferredResults = parallelGroup.map { batchSpans ->
                        async(Dispatchers.IO) {
                            if (sessionTranslationCancelled) return@async batchSpans to Resource.Failure(null, "Cancelled")
                            
                            val prefersBatching = engine.prefersBatching
                            val isBatch = batchSpans.size > 1 && prefersBatching
                            val sep = if (isBatch) "\n###BATCH_SEP###\n" else ""
                            val batchText = if (isBatch) {
                                batchSpans.joinToString(sep) { it.text.toString() }
                            } else {
                                batchSpans.first().text.toString()
                            }
                            
                            val request = TranslationRequest(
                                text = batchText,
                                from = currentSettings.from,
                                to = currentSettings.to,
                                bridgeText = sep,
                                systemInstruction = if (engine.supportsSystemInstructions) {
                                    "Translate novel text from ${currentSettings.from} to ${currentSettings.to}. tone: Professional. Preserve exact paragraph count using separators."
                                } else null
                            )
                            
                            var result: Resource<String>? = null
                            try {
                                result = withTimeoutOrNull(180_000) {
                                    var retryCount = 0
                                    val maxRetries = 2
                                    var lastCall: Resource<String>? = null
                                    while (retryCount <= maxRetries && isActive) {
                                        lastCall = engine.translate(appContext!!, request)
                                        if (lastCall is Resource.Success) break
                                        if (lastCall is Resource.Failure && lastCall.errorString?.contains("429") == true) {
                                            runOnMainThread { stopTranslation() }
                                            break
                                        }
                                        if (lastCall is Resource.Failure && lastCall.errorString?.contains("503") == true) {
                                            retryCount++
                                            delay(retryCount * 2000L)
                                            continue
                                        }
                                        break
                                    }
                                    lastCall
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "Batch failed", e)
                            }
                            batchSpans to (result ?: Resource.Failure(null, "Timeout"))
                        }
                    }
                    
                    val groupResults = deferredResults.awaitAll()
                    for ((batchSpans, result) in groupResults) {
                        if (sessionTranslationCancelled) break
                        
                        if (result is Resource.Success) {
                            val translatedValue = result.value
                            val prefersBatching = engine.prefersBatching
                            val separatorRegex = Regex("""(?i)\s*###\s*BATCH_SEP\s*###\s*""")
                            val wasBatched = translatedValue != null && prefersBatching && separatorRegex.containsMatchIn(translatedValue)
                            
                            if (wasBatched && batchSpans.size > 1) {
                                val translatedTexts = translatedValue?.split(separatorRegex) ?: emptyList()
                                for (j in batchSpans.indices) {
                                    val translatedParagraph = translatedTexts.getOrNull(j)?.trim() ?: batchSpans[j].text.toString()
                                    val start = builder.length
                                    builder.append(translatedParagraph).append("\n\n")
                                    out.add(TextSpan(translatedParagraph.toSpanned(), start, builder.length - 2, batchSpans[j].index, batchSpans[j].innerIndex))
                                }
                            } else {
                                val translatedParagraph = translatedValue?.trim() ?: batchSpans[0].text.toString()
                                val cleanedText = translatedParagraph.replace(separatorRegex, "\n\n")
                                val start = builder.length
                                builder.append(cleanedText).append("\n\n")
                                out.add(TextSpan(cleanedText.toSpanned(), start, builder.length - 2, batchSpans[0].index, batchSpans[0].innerIndex))
                                
                                if (batchSpans.size > 1 && !wasBatched) {
                                    for (j in 1 until batchSpans.size) {
                                        val original = batchSpans[j].text.toString()
                                        val s = builder.length
                                        builder.append(original).append("\n\n")
                                        out.add(TextSpan(original.toSpanned(), s, builder.length - 2, batchSpans[j].index, batchSpans[j].innerIndex))
                                    }
                                }
                            }
                        } else {
                            for (span in batchSpans) {
                                val original = span.text.toString()
                                val s = builder.length
                                builder.append(original).append("\n\n")
                                out.add(span.copy(text = original.toSpanned()))
                            }
                        }
                    }
                    
                    completedChunks++
                    loading.invoke(Triple(parallelGroup.first().first().index, completedChunks, totalChunks))
                }
            }
        } else {
            // Offline mode (fallback)
            val translator = mlTranslator
            if (translator != null) {
                for (i in 0 until spans.size) {
                    currentCoroutineContext().ensureActive()
                    loading.invoke(Triple(spans[i].index, i + 1, spans.size))
                    val translated = try {
                        Tasks.await(translator.translate(spans[i].text.toString()))
                    } catch (t: Throwable) {
                        spans[i].text.toString()
                    }
                    val start = builder.length
                    builder.append(translated).append("\n\n")
                    out.add(TextSpan(translated.toSpanned(), start, builder.length - 2, spans[i].index, spans[i].innerIndex))
                }
            } else {
                return text to spans
            }
        }
        
        val resultRawText = builder.toString()
        appContext?.let { ctx ->
            val dir = File(ctx.filesDir, "translation_cache")
            dir.mkdirs()
            File(dir, "$filePrefix.txt").writeText(resultRawText)
        }
        return resultRawText.toSpanned() to out
    } catch (t: Throwable) {
        Log.e(TAG, "Translation error", t)
        return text to spans
    }
}


@Throws
internal suspend fun ReadActivityViewModel.requireMLDownload(): Boolean {
    val settings = MLSettings(from = mlFromLanguage, to = mlToLanguage)
    if (settings.isInvalid()) {
        return false
    }
    val modelManager = RemoteModelManager.getInstance()

    for (model in arrayOf(settings.from, settings.to)) {
        if (model == "en") continue

        if (!Tasks.await(
                modelManager.isModelDownloaded(
                    TranslateRemoteModel.Builder(model).build()
                )
            )
        ) {
            return true
        }
    }

    return false
}


internal fun ReadActivityViewModel.applyMLSettings(allowDownload: Boolean) = ioSafe {
    _translationLoadingStatus.postValue(Resource.Loading("")) // Start feedback immediately
    currentCoroutineContext().ensureActive()
    val settings = MLSettings(from = mlFromLanguage, to = mlToLanguage)
    val isDownloadNeeded = if (settings.isValid() && allowDownload) {
        safeAsync { requireMLDownload() } == true
    } else false
    
    if (isDownloadNeeded) {
        _translationLoadingStatus.postValue(Resource.Loading(context?.getString(R.string.download_ml)))
    }
    isTranslationActive = settings.isValid()
    if (isTranslationActive) {
        isShowingOriginalLive.postValue(false)
    }
    initMLFromSettings(settings, allowDownload, isDownloadNeeded)
    reloadMLForAllChapters(true)
    updateReadArea(seekToDesired = false)
    _translationLoadingStatus.postValue(Resource.Success(if (isDownloadNeeded) "Model applied" else ""))
}


internal suspend fun ReadActivityViewModel.reloadMLForAllChapters(toTranslationStatus: Boolean = false) {
    val status = if (toTranslationStatus) _translationLoadingStatus else _loadingStatus
    status.postValue(Resource.Loading(context?.getString(R.string.translating)))
    chapterMutex.withLock {
        val cIndex = currentIndex
        val lower = cIndex - chapterPaddingBottom
        val upper = cIndex + chapterPaddingTop

        val keys = chapterData.keys.toTypedArray() // deep copy it to avoid ConcurrentModificationException

        // remove all irrelevant cache so we do not translate outdated shit
        for (key in keys) {
            if (key < lower || key > upper) {
                chapterData.remove(key)
            }
        }

        // update the rem cache
        for (entry in chapterData.entries) {
            currentCoroutineContext().ensureActive()
            val value = entry.value
            if (value !is Resource.Success) continue
            val success = value.value

            try {
                translate(
                    success.originalRendered,
                    success.originalSpans
                ) { (progressChapter, progressInnerIndex, progressInnerTotal) ->
                    // we cannot easily ensureActive here as it is a lambda
                    status.postValue(
                        Resource.Loading(
                            "${context?.getString(R.string.translating)} ${
                                book.getChapterTitle(
                                    progressChapter
                                )
                            } ($progressInnerIndex/$progressInnerTotal)"
                        )
                    )
                }.let { (mlRender, mlSpans) ->
                    entry.setValue(
                        Resource.Success(
                            success.copy(
                                rendered = mlRender,
                                spans = mlSpans,
                            )
                        )
                    )
                }
            } catch (t: Throwable) {
                entry.setValue(
                    throwableToResource(t)
                )
            }
        }
    }

    // update what we have read
    updateReadArea()
    //refreshChapters()
}


internal suspend fun ReadActivityViewModel.initMLFromSettings(settings: MLSettings, allowDownload: Boolean, isDownloadNeeded: Boolean = false) {
    try {
        mlTranslator?.closeQuietly()
        mlTranslator = null

        if (settings.isInvalid()) {
            mlTranslator?.closeQuietly()
            mlTranslator = null
            mlSettings = settings
            return
        }

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(settings.from)
            .setTargetLanguage(settings.to)
            .build()

        val translator = Translation.getClient(options)
        mlTranslator = translator

        if (allowDownload && isDownloadNeeded) {
            _translationLoadingStatus.postValue(Resource.Loading("Downloading local model..."))
            try {
                Tasks.await(
                    translator.downloadModelIfNeeded(), 300L, TimeUnit.SECONDS
                )
                // Success will be posted by the caller after translation is done
            } catch (e: Exception) {
                _translationLoadingStatus.postValue(Resource.Failure(null, e.message ?: "Download failed"))
                throw e
            }
        }

        mlSettings = settings
    } catch (e: TimeoutException) {
        _translationLoadingStatus.postValue(Resource.Failure(e, "Timeout"))
        mlTranslator?.closeQuietly()
        mlTranslator = null
    } catch (t: Throwable) {
        _translationLoadingStatus.postValue(Resource.Failure(t, t.message ?: "Error"))
        logError(t)
    }
}



