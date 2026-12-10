package com.lagradost.quicknovel.ui

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.method.LinkMovementMethod
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.text.getSpans
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import com.lagradost.quicknovel.ChapterLoadSpanned
import com.lagradost.quicknovel.ChapterOverscrollSpanned
import com.lagradost.quicknovel.ChapterStartSpanned
import com.lagradost.quicknovel.CommonActivity.showToast
import com.lagradost.quicknovel.FailedSpanned
import com.lagradost.quicknovel.LoadingSpanned
import com.lagradost.quicknovel.MLException
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ReadActivityViewModel
import com.lagradost.quicknovel.SpanDisplay
import com.lagradost.quicknovel.TTSHelper
import com.lagradost.quicknovel.TextSpan
import com.lagradost.quicknovel.databinding.SingleFailedBinding
import com.lagradost.quicknovel.databinding.SingleFinishedChapterBinding
import com.lagradost.quicknovel.databinding.SingleImageBinding
import com.lagradost.quicknovel.databinding.SingleLoadBinding
import com.lagradost.quicknovel.databinding.SingleLoadingBinding
import com.lagradost.quicknovel.databinding.SingleOverscrollChapterBinding
import com.lagradost.quicknovel.databinding.SingleSeparatorBinding
import com.lagradost.quicknovel.databinding.SingleTextBinding
import com.lagradost.quicknovel.mvvm.logError
import com.lagradost.quicknovel.util.UIHelper
import com.lagradost.quicknovel.util.UIHelper.popupMenu
import com.lagradost.quicknovel.util.UIHelper.showImage
import com.lagradost.quicknovel.util.UIHelper.systemFonts
import com.lagradost.quicknovel.util.toPx
import io.noties.markwon.image.AsyncDrawable
import io.noties.markwon.image.AsyncDrawableSpan
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import com.lagradost.quicknovel.ReadActivity2
import com.lagradost.quicknovel.ui.TranslationBottomSheet
import java.io.File


const val DRAW_DRAWABLE = 1
const val DRAW_TEXT = 0
const val DRAW_LOADING = 2
const val DRAW_FAILED = 3
const val DRAW_CHAPTER = 4
const val DRAW_LOAD = 5
const val DRAW_OVERSCROLL = 6
const val DRAW_SEPARATOR = 7



data class ScrollVisibilityItem(
    val adapterPosition: Int,
    val viewHolder: RecyclerView.ViewHolder?,
)


/*
data class ScrollVisibility(
    val firstVisible: ScrollVisibilityItem,
    val firstFullyVisible: ScrollVisibilityItem,
    val lastVisible: ScrollVisibilityItem,
    val lastFullyVisible: ScrollVisibilityItem,

    val screenTop: Int,
    val screenBottom: Int,
    val screenTopBar: Int,
)*/

/** a scroll index specifies exactly where you are inside a book SHOULD NOT BE SAVED
 * as ScrollIndex innerIndex should be derived from char
 *
 * index = chapter index
 * innerIndex = what text block, innerIndex *can* be derived from char
 * char = what character in index, not local
 */

data class ScrollIndex(
    val index: Int,
    val innerIndex: Int,
    val char: Int,
)


data class ScrollVisibilityIndex(
    // first in the recyclerview
    val firstInMemory: TextVisualLine,
    // last in the recyclerview
    val lastInMemory: TextVisualLine,

    // first line you can clearly see
    val firstFullyVisible: TextVisualLine?,
    // first line you can't clearly see
    val lastHalfVisible: TextVisualLine?,

    // first line after the bottom bar you can see clearly
    val firstFullyVisibleUnderLine: TextVisualLine?
)

/** this represents a single text line split by the layout, NOT newlines,
 * SHOULD not be stored in any way as layout change or scroll with invalidate the values */

data class TextVisualLine(
    // chars are in relation to index, not span
    val startChar: Int,
    val endChar: Int,

    val index: Int,
    val innerIndex: Int,

    val top: Int,
    val bottom: Int,
)


fun TextVisualLine.toScroll(): ScrollIndex {
    return ScrollIndex(index = this.index, innerIndex = this.innerIndex, char = this.startChar)
}


fun removeHighLightedText(tv: TextView) {
    val wordToSpan: Spannable = SpannableString(tv.text)

    val spans = wordToSpan.getSpans<android.text.Annotation>(0, tv.text.length)
    var shouldUpdate = false
    for (s in spans) {
        if (s.value == "rounded") {
            wordToSpan.removeSpan(s)
            shouldUpdate = true
        }
    }

    // no need to re render an untouched textview
    if (shouldUpdate) {
        tv.setText(wordToSpan, TextView.BufferType.SPANNABLE)
    }
}


fun setHighLightedText(tv: TextView, start: Int, end: Int) {
    try {
        val wordToSpan: Spannable = SpannableString(tv.text)
        val length = tv.text.length
        val spans = wordToSpan.getSpans<android.text.Annotation>(0, length)

        // remove previous HighLighted text
        for (s in spans) {
            if (s.value == "rounded")
                wordToSpan.removeSpan(s)
        }

        wordToSpan.setSpan(
            android.text.Annotation("", "rounded"),
            minOf(maxOf(start, 0), length),
            minOf(maxOf(end, 0), length),
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )

        tv.setText(wordToSpan, TextView.BufferType.SPANNABLE)
    } catch (t: Throwable) {
        logError(t)
    }
}

const val CONFIG_COLOR = 1 shl 0
const val CONFIG_FONT = 1 shl 1
const val CONFIG_SIZE = 1 shl 2
const val CONFIG_FONT_BOLD = 1 shl 3
const val CONFIG_FONT_ITALIC = 1 shl 4
const val CONFIG_BG_COLOR = 1 shl 5
const val CONFIG_PADDING = 1 shl 6


// this uses val to make it explicit copy because of lazy properties
data class TextConfig(
    val toolbarHeight: Int,
    val textColor: Int,
    val textSize: Int,
    val textFont: String,
    val defaultFont: Typeface,
    val backgroundColor: Int,
    val bionicReading: Boolean,
    val isTextSelectable: Boolean,
    /** Vertical text padding in dp */
    val verticalPadding: Float,
) {
    private val fontFile: File? by lazy {
        if (textFont == "") null else {
            val found = systemFonts.firstOrNull { it.name == textFont }
            if (found != null) found else {
                val ctx = com.lagradost.quicknovel.BaseApplication.context
                if (ctx != null) {
                    val file = File(File(ctx.filesDir, "fonts"), textFont)
                    if (file.exists()) file else null
                } else null
            }
        }
    }

    private val cachedFont: Typeface by lazy {
        fontFile?.let { file -> Typeface.createFromFile(file) } ?: defaultFont
    }

    private fun setTextFont(textView: TextView, flags: Int) {
        textView.setTypeface(cachedFont, flags)
    }
    /*private fun setTextFont(textView: TextView) {
        if (cachedFont != null) textView.typeface = cachedFont

        val file = fontFile
        cachedFont = if (file == null) {
            defaultFont
            // ResourcesCompat.getFont(textView.context, R.font.google_sans)
        } else {
            Typeface.createFromFile(file)
        }
        textView.typeface = cachedFont
    }*/

    private fun setTextSize(textView: TextView) {
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSize.toFloat())
    }

    private fun setTextPadding(textView: TextView) {
        val padding = this.verticalPadding.toPx.toInt()
        textView.setPadding(0, padding, 0, padding)
    }

    private fun setTextColor(textView: TextView) {
        textView.setTextColor(textColor)
    }

    private fun setBgTextColor(textView: TextView) {
        textView.setTextColor(backgroundColor)
    }

    fun setArgs(progressBar: ProgressBar) {
        progressBar.progressTintList = ColorStateList.valueOf(textColor)
        progressBar.indeterminateTintList = ColorStateList.valueOf(textColor)
    }

    fun setArgs(textView: TextView, args: Int) {
        if ((args and CONFIG_COLOR) != 0) {
            setTextColor(textView)
        }
        if ((args and CONFIG_BG_COLOR) != 0) {
            setBgTextColor(textView)
        }
        if ((args and CONFIG_FONT) != 0) {
            val bold = (args and CONFIG_FONT_BOLD) != 0
            val italic = (args and CONFIG_FONT_ITALIC) != 0
            val textType = when (bold to italic) {
                false to false -> Typeface.NORMAL
                true to false -> Typeface.BOLD
                false to true -> Typeface.ITALIC
                true to true -> Typeface.BOLD_ITALIC
                else -> throw NotImplementedError()
            }
            setTextFont(
                textView, textType
            )
        }
        if ((args and CONFIG_SIZE) != 0) {
            setTextSize(textView)
        }
        if ((args and CONFIG_PADDING) != 0) {
            setTextPadding(textView)
        }
    }
}


