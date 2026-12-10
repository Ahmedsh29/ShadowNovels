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


    var ReadActivityViewModel.mlSettings: MLSettings
        get() {
            val settingsManager = PreferenceManager.getDefaultSharedPreferences(context ?: return MLSettings("en", "en"))
            val rememberTranslation = settingsManager.getBoolean("reader_remember_translation_state", true)
            if (!rememberTranslation) {
                return sessionMlSettings ?: MLSettings("en", "en")
            }
            return getKey<MLSettings>(EPUB_CURRENT_ML, book.title()) ?: MLSettings("en", "en")
        }
        set(value) {
            val settingsManager = PreferenceManager.getDefaultSharedPreferences(context ?: return)
            val rememberTranslation = settingsManager.getBoolean("reader_remember_translation_state", true)
            sessionMlSettings = value
            if (rememberTranslation) {
                setKey(EPUB_CURRENT_ML, book.title(), value)
            } else {
                setKey(EPUB_CURRENT_ML, book.title(), null)
            }
        }

    var ReadActivityViewModel.isTranslationActive
        get() = isTranslationActiveLive.value ?: false
        set(value) = isTranslationActiveLive.postValue(value)

    var ReadActivityViewModel.ttsPitch: Float
        get() = ttsPitchKey
        set(value) {
            ttsSession.setPitch(value)
            ttsPitchKey = value
        }

    var ReadActivityViewModel.ttsUseGoogle: Boolean
        get() = _ttsUseGoogleLive.value ?: false
        set(value) {
            _ttsUseGoogleLive.postValue(value)
            setKey("TTS_USE_GOOGLE", value)
            ttsSession.releaseEngine()
            ttsSession.interruptTTS()
        }

internal fun ReadActivityViewModel.cleanupOnCleared(superCall: () -> Unit) {
        lastChangeIndex?.let { setScrollKeys(it, stampReadAt = false) }
        ttsSession.release()
        stopTranslation()
        mlTranslator?.close()
        mlTranslator = null
        superCall()
}

abstract class ReadActivityViewModelPrefs : ViewModel() {
    internal var readerTypeInternal by PreferenceDelegate(
        EPUB_READER_TYPE,
        ReadingType.DEFAULT.prefValue,
        Int::class
    )



    var scrollWithVolume by PreferenceDelegate(EPUB_SCROLL_VOL, true, Boolean::class)
    var authorNotes by PreferenceDelegate(EPUB_AUTHOR_NOTES, true, Boolean::class)
    var ttsLock by PreferenceDelegate(EPUB_TTS_LOCK, true, Boolean::class)
    //var ttsOSSpeed by PreferenceDelegate(EPUB_TTS_OS_SPEED, true, Boolean::class)

    internal var ttsSpeedKey by PreferenceDelegate(EPUB_TTS_SET_SPEED, 1.0f, Float::class)
    val isDictionaryEnabled by PreferenceDelegate(EPUB_DICTIONARY_ENABLED, true, Boolean::class)
    internal var ttsPitchKey by PreferenceDelegate(EPUB_TTS_SET_PITCH, 1.0f, Float::class)

    // Per-session state. These previously sat at top level in this file
    // (process-static), which leaked the previous book's chapter list into
    // the next book's reader (blackscreen + IndexOutOfBounds on open).
    internal var sessionMlSettings: MLSettings? = null

    internal val _chapterData: MutableLiveData<ChapterUpdate> =
        MutableLiveData<ChapterUpdate>(null)

    internal val _ttsUseGoogleLive = MutableLiveData<Boolean>()
    val ttsUseGoogleLive: LiveData<Boolean> get() = _ttsUseGoogleLive
    val textFontLive: MutableLiveData<String> = MutableLiveData(null)
    var textFont by PreferenceDelegateLiveView(EPUB_FONT, "", String::class, textFontLive)
    val textSizeLive: MutableLiveData<Int> = MutableLiveData(null)
    var textSize by PreferenceDelegateLiveView(
        EPUB_TEXT_SIZE,
        DEF_FONT_SIZE,
        Int::class,
        textSizeLive
    )

    val bionicReadingLive: MutableLiveData<Boolean> = MutableLiveData(null)
    var bionicReading by PreferenceDelegateLiveView(
        EPUB_TEXT_BIONIC,
        false,
        Boolean::class,
        bionicReadingLive
    )

    val isTextSelectableLive: MutableLiveData<Boolean> = MutableLiveData(null)
    var isTextSelectable by PreferenceDelegateLiveView(
        EPUB_TEXT_SELECTABLE,
        false,
        Boolean::class,
        isTextSelectableLive
    )

    val orientationLive: MutableLiveData<Int> = MutableLiveData(null)
    var orientation by PreferenceDelegateLiveView(
        EPUB_LOCK_ROTATION,
        OrientationType.DEFAULT.prefValue,
        Int::class, orientationLive
    )

    val textColorLive: MutableLiveData<Int> = MutableLiveData(null)
    var textColor by PreferenceDelegateLiveView(
        EPUB_TEXT_COLOR, "#cccccc".toColorInt(), Int::class, textColorLive
    )

    val textVerticalPaddingLive: MutableLiveData<Float> = MutableLiveData(null)
    var textVerticalPadding by PreferenceDelegateLiveView(
        EPUB_TEXT_VERTICAL_PADDING, 7.5f, Float::class, textVerticalPaddingLive
    )

    val backgroundColorLive: MutableLiveData<Int> = MutableLiveData(null)
    var backgroundColor by PreferenceDelegateLiveView(
        EPUB_BG_COLOR, "#292832".toColorInt(), Int::class, backgroundColorLive
    )

    val showBatteryLive: MutableLiveData<Boolean> = MutableLiveData(null)
    var showBattery by PreferenceDelegateLiveView(
        EPUB_HAS_BATTERY, true, Boolean::class, showBatteryLive
    )

    val showTimeLive: MutableLiveData<Boolean> = MutableLiveData(null)
    var showTime by PreferenceDelegateLiveView(
        EPUB_HAS_TIME, true, Boolean::class, showTimeLive
    )

    val zenModeLive: MutableLiveData<Boolean> = MutableLiveData(null)
    var zenMode by PreferenceDelegateLiveView(
        EPUB_ZEN_READING, false, Boolean::class, zenModeLive
    )

    val luminescentLive: MutableLiveData<Boolean> = MutableLiveData(null)
    var luminescentReader by PreferenceDelegateLiveView(
        LUMINESCENT_READER, false, Boolean::class, luminescentLive
    )

    val luminescentIntensityLive: MutableLiveData<Float> = MutableLiveData(null)
    var luminescentIntensity by PreferenceDelegateLiveView(
        LUMINESCENT_INTENSITY, 0.5f, Float::class, luminescentIntensityLive
    )

    val auraIntensityLive: MutableLiveData<Float> = MutableLiveData(null)
    var auraIntensity by PreferenceDelegateLiveView(
        AURA_INTENSITY, 0.6f, Float::class, auraIntensityLive
    )

    val auraSpeedLive: MutableLiveData<Float> = MutableLiveData(null)
    var auraSpeed by PreferenceDelegateLiveView(
        AURA_SPEED, 1.0f, Float::class, auraSpeedLive
    )

    val premiumAnimationsLive: MutableLiveData<Boolean> = MutableLiveData(null)
    var premiumAnimations by PreferenceDelegateLiveView(
        "premium_animations_key", true, Boolean::class, premiumAnimationsLive
    )

    val paddingHorizontalLive: MutableLiveData<Int> = MutableLiveData(null)
    var paddingHorizontal by PreferenceDelegateLiveView(
        EPUB_TEXT_PADDING, DEF_HORIZONTAL_PAD, Int::class, paddingHorizontalLive
    )

    val paddingVerticalLive: MutableLiveData<Int> = MutableLiveData(null)
    var paddingVertical by PreferenceDelegateLiveView(
        EPUB_TEXT_PADDING_TOP, DEF_VERTICAL_PAD, Int::class, paddingVerticalLive
    )

    //var time12H by PreferenceDelegateLiveView(
    //    EPUB_TWELVE_HOUR_TIME, false, Boolean::class, time12HLive
    //)

    val showReaderProgressLive: MutableLiveData<Boolean> = MutableLiveData(null)
    var showReaderProgress by PreferenceDelegateLiveView(
        EPUB_SHOW_READER_PROGRESS, true, Boolean::class, showReaderProgressLive
    )

    val screenAwakeLive: MutableLiveData<Boolean> = MutableLiveData(null)
    var screenAwake by PreferenceDelegateLiveView(
        EPUB_KEEP_SCREEN_ACTIVE, true, Boolean::class, screenAwakeLive
    )

    // in milliseconds
    val ttsTimerLive: MutableLiveData<Long> = MutableLiveData(null)
    var ttsTimer by PreferenceDelegateLiveView(
        EPUB_SLEEP_TIMER, 0, Long::class, ttsTimerLive
    )

    val ttsTimeRemaining: MutableLiveData<Long?> = MutableLiveData(null)

    val mlFromLanguageLive: MutableLiveData<String> = MutableLiveData(null)
    var mlFromLanguage by PreferenceDelegateLiveView(
        EPUB_ML_FROM_LANGUAGE,
        TranslateLanguage.ENGLISH,
        String::class,
        mlFromLanguageLive
    )

    val mlToLanguageLive: MutableLiveData<String> = MutableLiveData(null)
    var mlToLanguage by PreferenceDelegateLiveView(
        EPUB_ML_TO_LANGUAGE,
        TranslateLanguage.ENGLISH,
        String::class,
        mlToLanguageLive
    )

    /* Removed Online Translation preferences */

    /*
   // Moved up to ensure correct initialization order. Having it lower caused a race condition  // where the default 'false' value was loaded before the actual saved preference.
    var mlSettings
        get() = getKey<MLSettings>(EPUB_CURRENT_ML, book.title()) ?: MLSettings("en", "en", false)
        set(value) = setKey(EPUB_CURRENT_ML, book.title(), value)

        */


}
    var ReadActivityViewModel.ttsSpeed: Float
        get() = ttsSpeedKey
        set(value) {
            ttsSession.setSpeed(value)
            ttsSpeedKey = value
        }

var ReadActivityViewModel.readerType
    get() = ReadingType.fromSpinner(readerTypeInternal)
    set(value) {
        readerTypeInternal = value.prefValue
        updateReadArea(seekToDesired = true)
    }

data class MLSettings(
    @JsonProperty("from")
    val from: String,
    @JsonProperty("to")
    val to: String,
    // @JsonProperty("useOnlineTranslation")
    // val useOnlineTranslation: Boolean = false
) {
    companion object {
        val map = mapOf(
            "af" to "Afrikaans",
            "ar" to "Arabic",
            "be" to "Belarusian",
            "bg" to "Bulgarian",
            "bn" to "Bengali",
            "ca" to "Catalan",
            "cs" to "Czech",
            "cy" to "Welsh",
            "da" to "Danish",
            "de" to "German",
            "el" to "Greek",
            "en" to "English",
            "eo" to "Esperanto",
            "es" to "Spanish",
            "et" to "Estonian",
            "fa" to "Persian",
            "fi" to "Finnish",
            "fr" to "French",
            "ga" to "Irish",
            "gl" to "Galician",
            "gu" to "Gujarati",
            "he" to "Hebrew",
            "hi" to "Hindi",
            "hr" to "Croatian",
            "ht" to "Haitian",
            "hu" to "Hungarian",
            "id" to "Indonesian",
            "is" to "Icelandic",
            "it" to "Italian",
            "ja" to "Japanese",
            "ka" to "Georgian",
            "kn" to "Kannada",
            "ko" to "Korean",
            "lt" to "Lithuanian",
            "lv" to "Latvian",
            "mk" to "Macedonian",
            "mr" to "Marathi",
            "ms" to "Malay",
            "mt" to "Maltese",
            "nl" to "Dutch",
            "no" to "Norwegian",
            "pl" to "Polish",
            "pt" to "Portuguese",
            "ro" to "Romanian",
            "ru" to "Russian",
            "sk" to "Slovak",
            "sl" to "Slovenian",
            "sq" to "Albanian",
            "sv" to "Swedish",
            "sw" to "Swahili",
            "ta" to "Tamil",
            "te" to "Telugu",
            "th" to "Thai",
            "tl" to "Tagalog",
            "tr" to "Turkish",
            "uk" to "Ukrainian",
            "ur" to "Urdu",
            "vi" to "Vietnamese",
            "zh" to "Chinese",
        )

        val list = map.toList()

        fun fromShortToDisplay(from: String): String {
            return map[from] ?: "Unknown"
        }
    }

    val fromDisplay get() = fromShortToDisplay(from)
    val toDisplay get() = fromShortToDisplay(to)

    fun isInvalid(): Boolean = !isValid()

    fun isValid(): Boolean {
        if (from.isBlank() || to.isBlank()) {
            // nonsense
            return false
        }

        val all = TranslateLanguage.getAllLanguages()

        if (!all.contains(to)) {
            // no translation
            return false
        }

        if (!all.contains(from)) {
            // no support for auto yet, see https://developers.google.com/ml-kit/language/identification/android
            return false
        }

        if (from == to) {
            // identity function
            return false
        }

        return true
    }
}


//“I don’t know where to put this…
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonFormat(shape = JsonFormat.Shape.ARRAY)
data class GoogleTranslationResponse(
    val sentences: List<GoogleSentence>,
    val extra: Any? = null,
    val language: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
@JsonFormat(shape = JsonFormat.Shape.ARRAY)
data class GoogleSentence(
    val trans: String,
    val orig: String?,
    val translit: String? = null,
    val srcTranslit: String? = null
)

/* Removed onlineTranslate function */
