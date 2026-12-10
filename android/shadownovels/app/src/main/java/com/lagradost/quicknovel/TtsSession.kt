package com.lagradost.quicknovel

import android.content.Context
import android.content.IntentFilter
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import com.lagradost.quicknovel.BaseApplication.Companion.removeKey
import com.lagradost.quicknovel.BaseApplication.Companion.setKey
import com.lagradost.quicknovel.mvvm.debugAssert
import com.lagradost.quicknovel.receivers.BecomingNoisyReceiver
import com.lagradost.quicknovel.ui.UiText
import com.lagradost.quicknovel.ui.txt
import com.lagradost.quicknovel.util.UIHelper.requestAudioFocus
import io.noties.markwon.Markwon
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.Jsoup
import java.util.Locale
import java.util.Stack
import kotlin.math.roundToInt



class TTSSession(val context: Context, event: (TTSHelper.TTSActionType) -> Boolean) {
    private val intentFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
    private val myNoisyAudioStreamReceiver = BecomingNoisyReceiver()

    //private var mediaSession: MediaSessionCompat
    private var focusRequest: AudioFocusRequest? = null
    private val myAudioFocusListener =
        AudioManager.OnAudioFocusChangeListener {
            val pause =
                when (it) {
                    AudioManager.AUDIOFOCUS_GAIN -> false
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE -> false
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT -> false
                    else -> true
                }
            if (pause) {
                event(TTSHelper.TTSActionType.Pause)
            }
        }
    private var isRegistered = false
    private var engine: TTSEngine? = null
    private var TTSQueue: Pair<TTSHelper.TTSLine, Int>? = null

    private var TTSQueueId = 0
    private var TTSStartSpeakId = 0
    private var TTSEndSpeakId = 0

    private var speed: Float = 1.0f
    private var pitch: Float = 1.0f

    fun isValidTTS(): Boolean {
        return engine?.isInitialized() == true
    }

    private fun clearTTS(engine: TTSEngine) {
        engine.stop()
        TTSQueue = null
    }

    fun setSpeed(speed: Float) {
        this.speed = speed
        engine?.setSpeed(speed)
    }

    fun setPitch(pitch: Float) {
        this.pitch = pitch
        engine?.setPitch(pitch)
    }

    fun setLanguage(locale: Locale?) {
        val realLocale = locale ?: Locale.US
        setKey(EPUB_LANG, realLocale.displayName)
        val engine = engine ?: return
        clearTTS(engine)
        engine.setLanguage(realLocale.toLanguageTag())
    }

    fun setVoice(voiceName: String?) {
        if (voiceName == null) {
            removeKey(EPUB_VOICE)
        } else {
            setKey(EPUB_VOICE, voiceName)
        }
        val engine = engine ?: return
        clearTTS(engine)
        engine.setVoice(voiceName)
    }

    fun interruptTTS() {
        // we don't actually want to initialize tts here
        engine?.let { engine ->
            clearTTS(engine)
        }
    }

    fun releaseEngine() {
        engine?.release()
        engine = null
    }

    fun ttsInitialized(): Boolean {
        return engine != null
    }

    suspend fun speak(line: TTSHelper.TTSLine, next: TTSHelper.TTSLine?, action: () -> Boolean): Int? {
        return requireEngine({ engine ->
            val ret: Int
            val queue = TTSQueue
            ret = if (queue?.first == line) {
                queue.second
            } else {
                TTSQueueId++
                engine.speak(line.speakOutMsg, TTSQueueId, false)
                TTSQueue = line to TTSQueueId
                TTSQueueId
            }
            ret
        }, action)
    }

    /** waits for sentence to be finished or action to be true, if action is true then
     * break early and interrupt TTS */
    suspend fun waitForOr(id: Int?, action: () -> Boolean, then: () -> Unit) {
        if (id == null) return
        while (id > TTSEndSpeakId) {
            delay(50)
            if (action()) {
                interruptTTS()
                then()
                break
            }
        }
    }

    private val mutex: Mutex = Mutex() // no duplicate tts
    suspend fun <T> requireEngine(callback: suspend (TTSEngine) -> T, action: () -> Boolean): T? =
        mutex.withLock {
            coroutineScope {
                return@coroutineScope engine?.let { callback(it) } ?: run {
                    val useGoogle = BaseApplication.getKey<Boolean>("TTS_USE_GOOGLE") ?: false
                    
                    val onStatusUpdate = { id: Int, isStarted: Boolean ->
                        if (isStarted) {
                            TTSStartSpeakId = maxOf(TTSStartSpeakId, id)
                        } else {
                            TTSEndSpeakId = maxOf(TTSEndSpeakId, id)
                        }
                    }

                    val newEngine: TTSEngine = when {
                        useGoogle -> GoogleTTSEngine(context).apply { setStatusUpdateCallback(onStatusUpdate) }
                        else -> NativeTTSEngine(context, onStatusUpdate)
                    }
                    
                    newEngine.setSpeed(speed)
                    newEngine.setPitch(pitch)

                    var waiting = true
                    val waitStart = System.currentTimeMillis()
                    while (!newEngine.isInitialized() && isActive && System.currentTimeMillis() - waitStart < 5000) {
                        if (action()) return@coroutineScope null
                        delay(100)
                    }

                    if (!newEngine.isInitialized()) return@coroutineScope null

                    newEngine.setPitch(pitch)
                    newEngine.setSpeed(speed)
                    
                    val voiceName = BaseApplication.getKey<String>(EPUB_VOICE)
                    newEngine.setVoice(voiceName)

                    engine = newEngine
                    engine?.let { callback(it) }
                }
            }
        }

    fun register() {
        if (isRegistered) return
        isRegistered = true
        context.registerReceiver(myNoisyAudioStreamReceiver, intentFilter)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.requestAudioFocus(focusRequest)
        }
    }

    fun release() {
        engine?.stop()
        engine?.release()
        engine = null

        unregister()
    }

    fun unregister() {
        if (!isRegistered) return
        isRegistered = false
        context.unregisterReceiver(myNoisyAudioStreamReceiver)
    }


    init {
        // mediaSession = TTSHelper.initMediaSession(context, event)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).run {
                setAudioAttributes(AudioAttributes.Builder().run {
                    setUsage(AudioAttributes.USAGE_MEDIA)
                    setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    build()
                })
                setAcceptsDelayedFocusGain(true)
                setOnAudioFocusChangeListener(myAudioFocusListener)
                build()
            }
        }
    }
}


fun generateId(type: Long, index: Int, start: Int, end: Int): Long {
    // 4b bits for type, max 16
    // 16b for chapter, max 65536
    // 22b for start, max 4 194 304
    // 22b for end, max 4 194 304

    val typeBits = type and ((1 shl 5) - 1)
    val indexBits = index.toLong() and ((1 shl 17) - 1)
    val startBits = start.toLong() and ((1 shl 23) - 1)
    val endBits = end.toLong() and ((1 shl 23) - 1)

    return typeBits or (indexBits shl 4) or (startBits shl 20) or (endBits shl 42)
}


data class TextSpan(
    val text: Spanned,
    val start: Int,
    val end: Int,
    override val index: Int,
    override var innerIndex: Int,
) : SpanDisplay() {
    val bionicText: Spanned by lazy {
        val wordToSpan: Spannable = SpannableString(text)
        val length = wordToSpan.length
        Regex("([a-zà-ýA-ZÀ-ÝåäöÅÄÖ].*?)[^a-zà-ýA-ZÀ-ÝåäöÅÄÖ'’]").findAll(text).forEach { match ->
            val range = match.groups[1]!!.range
            // https://github.com/gBloxy/Bionic-Reader/blob/main/bionic-reader.py#L167
            val correctLength = when (val rangeLength = range.last + 1 - range.first) {
                0 -> return@forEach // this should never happened
                1, 2, 3 -> 1
                4 -> 2
                else -> {
                    (rangeLength.toFloat() * 0.4).roundToInt()
                }
            }
            wordToSpan.setSpan(
                StyleSpan(Typeface.BOLD),
                minOf(maxOf(match.range.first, 0), length),
                minOf(maxOf(match.range.first + correctLength, 0), length),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }

        wordToSpan
    }

    override fun id(): Long {
        return generateId(0, index, innerIndex, 0)
    }

}


abstract class SpanDisplay {
    val id by lazy { id() }

    abstract val index: Int
    abstract val innerIndex: Int

    protected abstract fun id(): Long
}


// uses the last text inner index
data class ChapterStartSpanned(
    override val index: Int,
    override val innerIndex: Int,
    val name: UiText,
    val canReload: Boolean,
) : SpanDisplay() {
    override fun id(): Long {
        return generateId(1, index, 0, 0)
    }
}


data class LoadingSpanned(val url: String?, override val index: Int) : SpanDisplay() {
    override val innerIndex: Int = 0
    override fun id(): Long {
        return generateId(2, index, 0, 0)
    }

    val text get() = url?.let { txt(R.string.loading_format, it) } ?: txt(R.string.loading)
}


data class FailedSpanned(
    val reason: UiText,
    override val index: Int,
    val cause: Throwable?
) :
    SpanDisplay() {
    override val innerIndex: Int = 0
    override fun id(): Long {
        return generateId(3, index, 0, 0)
    }
}


data class ChapterLoadSpanned(
    override val index: Int,
    override val innerIndex: Int,
    val loadIndex: Int,
    val name: UiText
) : SpanDisplay() {
    override fun id(): Long {
        return generateId(4, loadIndex, 0, 0)
    }
}


data class ChapterOverscrollSpanned(
    override val index: Int,
    override val innerIndex: Int,
    val loadIndex: Int,
    val name: UiText
) : SpanDisplay() {
    override fun id(): Long {
        return generateId(5, loadIndex, 0, 0)
    }
}


