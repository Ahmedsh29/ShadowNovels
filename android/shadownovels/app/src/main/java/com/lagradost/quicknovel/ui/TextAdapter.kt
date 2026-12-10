package com.lagradost.quicknovel.ui
import com.lagradost.quicknovel.reTranslateChapter
import com.lagradost.quicknovel.reloadChapter
import com.lagradost.quicknovel.seekToChapter
import com.lagradost.quicknovel.switchVisibility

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


class TextAdapter(
    internal val viewModel: ReadActivityViewModel,
    var config: TextConfig
) :
    NoStateAdapter<SpanDisplay>(DiffCallback()) {
    private var currentTTSLine: TTSHelper.TTSLine? = null

    fun changeHeight(height: Int): Boolean {
        if (config.toolbarHeight == height) return false
        config = config.copy(toolbarHeight = height)
        return true
    }

    fun changeBionicReading(to: Boolean): Boolean {
        if (config.bionicReading == to) return false
        config = config.copy(bionicReading = to)
        return true
    }

    fun changeColor(color: Int): Boolean {
        if (config.textColor == color) return false
        config = config.copy(textColor = color)
        return true
    }

    fun changeSize(size: Int): Boolean {
        if (config.textSize == size) return false
        config = config.copy(textSize = size)
        return true
    }

    fun changeTextVerticalPadding(padding: Float): Boolean {
        if (config.verticalPadding == padding) return false
        config = config.copy(verticalPadding = padding)
        return true
    }

    fun changeFont(font: String): Boolean {
        if (config.textFont == font) return false
        config = config.copy(textFont = font)
        return true
    }

    fun changeBackgroundColor(color: Int): Boolean {
        if (config.backgroundColor == color) return false
        config = config.copy(backgroundColor = color)
        return true
    }

    fun changeTextSelectable(isTextSelectable: Boolean): Boolean {
        if (config.isTextSelectable == isTextSelectable) return false
        config = config.copy(isTextSelectable = isTextSelectable)
        return true
    }

    override fun onCreateCustomContent(
        parent: ViewGroup,
        viewType: Int
    ): ViewHolderState<Any> {
        val inflater = LayoutInflater.from(parent.context)
        val binding: ViewBinding = when (viewType) {
            DRAW_TEXT -> SingleTextBinding.inflate(inflater, parent, false)
            DRAW_DRAWABLE -> SingleImageBinding.inflate(inflater, parent, false)
            DRAW_LOADING -> SingleLoadingBinding.inflate(inflater, parent, false)
            DRAW_FAILED -> SingleFailedBinding.inflate(inflater, parent, false)
            DRAW_CHAPTER -> SingleFinishedChapterBinding.inflate(inflater, parent, false)
            DRAW_LOAD -> SingleLoadBinding.inflate(inflater, parent, false)
            DRAW_OVERSCROLL -> SingleOverscrollChapterBinding.inflate(inflater, parent, false)
            DRAW_SEPARATOR -> SingleSeparatorBinding.inflate(inflater, parent, false)
            else -> throw NotImplementedError()
        }

        return ViewHolderState(binding)
    }

    /** updates new onbind calls, but not current */
    fun updateTTSLine(line: TTSHelper.TTSLine?) {
        currentTTSLine = line
    }

    /*fun getViewOffset(scrollVisibility: ScrollVisibilityItem, char: Int): Int? {
        try {
            if (scrollVisibility.adapterPosition < 0 || scrollVisibility.adapterPosition >= itemCount) return null
            //val item = getItem(scrollVisibility.index)
            val viewHolder = scrollVisibility.viewHolder
            if (viewHolder !is TextAdapterHolder) return null
            val binding = viewHolder.binding
            if (binding !is SingleTextBinding) return null
            val outLocation = IntArray(2)
            binding.root.getLocationInWindow(outLocation)
            binding.root.layout.apply {
                for (i in 0 until lineCount) {
                    if (getLineEnd(i) >= char) {
                        //binding.root.getLocationInWindow(outLocation)
                        //val (_, y) = outLocation

                        return getLineTop(i)
                    }
                }
            }
        } catch (_ : Throwable) { }
        return null
    }*/

    /* private fun transformIndexToScrollIndex(
         scrollVisibility: ScrollVisibilityItem,
         screenTop: Int,
         screenBottom: Int
     ): ScrollIndex? {
         try {
             if (scrollVisibility.adapterPosition < 0 || scrollVisibility.adapterPosition >= itemCount) return null
             val item = getItem(scrollVisibility.adapterPosition)
             val viewHolder = scrollVisibility.viewHolder

             var firstVisibleChar: Int? = null
             var firstInvisibleChar: Int? = null
             if (viewHolder is TextAdapterHolder) {
                 val binding = viewHolder.binding
                 if (binding is SingleTextBinding) {
                     val outLocation = IntArray(2)
                     binding.root.getLocationInWindow(outLocation)
                     val (_, y) = outLocation
                     binding.root.layout.apply {
                         for (i in 0 until lineCount) {
                             val top = y + getLineTop(i)
                             val bottom = y + getLineBottom(i)
                             if (top < screenBottom && top > screenTop && bottom < screenBottom && bottom > screenTop) {
                                 if (firstVisibleChar == null) firstVisibleChar = getLineStart(i)
                                 if (firstInvisibleChar != null) break
                             } else {
                                 if (firstInvisibleChar == null) firstInvisibleChar = getLineStart(i)
                                 if (firstVisibleChar != null) break
                             }
                         }
                     }
                 }
             }

             return ScrollIndex(
                 index = item.index,
                 innerIndex = item.innerIndex,
                 firstVisibleChar = firstVisibleChar,
                 firstInvisibleChar = firstInvisibleChar
             )
         } catch (_ : Throwable) {
             return null
         }
     }*/


    fun getLines(scrollVisibility: ScrollVisibilityItem): List<TextVisualLine> {
        try {
            if (scrollVisibility.adapterPosition < 0 || scrollVisibility.adapterPosition >= itemCount) return emptyList()
            val viewHolder = scrollVisibility.viewHolder
            if (viewHolder !is ViewHolderState<*>) return emptyList()
            val binding = viewHolder.view
            if (binding !is SingleTextBinding) return emptyList()
            val span = getItem(scrollVisibility.adapterPosition)
            if (span !is TextSpan) return emptyList()

            val outLocation = IntArray(2)
            binding.root.getLocationInWindow(outLocation)
            val y = outLocation[1] + binding.root.paddingTop

            //val paddingTop =
            //val paddingBottom = binding.root.paddingBottom


            val list = arrayListOf<TextVisualLine>()
            binding.root.layout.apply {
                for (i in 0 until lineCount) {
                    list.add(
                        TextVisualLine(
                            startChar = span.start + getLineStart(i),
                            endChar = span.start + getLineEnd(i),
                            innerIndex = span.innerIndex,
                            index = span.index,
                            top = getLineTop(i) + y,//+paddingTop,
                            bottom = getLineBottom(i) + y//+paddingBottom
                        )
                    )
                }
            }
            return list
        } catch (t: Throwable) {
            return emptyList()
        }
    }

    /*fun getIndex(data: ScrollVisibility): ScrollVisibilityIndex? {
        return ScrollVisibilityIndex(
            firstVisible = transformIndexToScrollIndex(
                data.firstVisible,
                data.screenTop,
                data.screenBottom
            ) ?: return null,
            firstFullyVisible = transformIndexToScrollIndex(
                data.firstFullyVisible,
                data.screenTop,
                data.screenBottom
            ) ?: return null,
            lastFullyVisible = transformIndexToScrollIndex(
                data.lastFullyVisible,
                data.screenTop,
                data.screenBottom
            ) ?: return null,
            lastVisible = transformIndexToScrollIndex(
                data.lastVisible,
                data.screenTop,
                data.screenBottom
            ) ?: return null,
        )
    }*/

    override fun onBindContent(holder: ViewHolderState<Any>, item: SpanDisplay, position: Int) {
        val binding = holder.view

        when (item) {
            is TextSpan -> {
                this.bindText(binding, item, config)
                // because we bind text here we know that it will be cleared and thus
                // we do not have to update it with null
                if (currentTTSLine != null)
                    this.updateTTSLine(binding, item, currentTTSLine)
            }

            is LoadingSpanned -> {
                this.bindLoading(binding, item)
            }

            is FailedSpanned -> {
                this.bindFailed(binding, item)
            }

            is ChapterStartSpanned -> {
                this.bindChapter(binding, item)
            }

            is ChapterLoadSpanned -> {
                this.bindLoadChapter(binding, item)
            }

            is ChapterOverscrollSpanned -> {
                this.bindOverscrollChapter(binding, item)
            }

            else -> throw NotImplementedError()
        }
        setConfig(binding, config)
    }

    // a full line of these characters is often used as a SEPARATOR
    val separatorRegex = Regex("[=\\-_\\s━*]*")

    override fun customContentViewType(item: SpanDisplay, position: Int): Int {
        return when (item) {
            is TextSpan -> {
                if (item.text.matches(separatorRegex)) {
                    DRAW_SEPARATOR
                } else if (item.text.getSpans<AsyncDrawableSpan>(0, item.text.length)
                        .isNotEmpty()
                ) {
                    DRAW_DRAWABLE
                } else {
                    DRAW_TEXT
                }
            }

            is LoadingSpanned -> {
                DRAW_LOADING
            }

            is FailedSpanned -> {
                DRAW_FAILED
            }

            is ChapterStartSpanned -> {
                DRAW_CHAPTER
            }

            is ChapterLoadSpanned -> {
                DRAW_LOAD
            }

            is ChapterOverscrollSpanned -> {
                DRAW_OVERSCROLL
            }

            else -> throw NotImplementedError()
        }
    }

    override fun getItemId(position: Int): Long {
        return getItem(position).id
    }





    private fun bindLoading(binding: ViewBinding, obj: LoadingSpanned) {
        if (binding !is SingleLoadingBinding) return
        binding.text.setText(obj.text)
        binding.root.setOnClickListener {
            viewModel.switchVisibility()
        }
    }

    internal fun bindImage(binding: ViewBinding, img: AsyncDrawable) {
        if (binding !is SingleImageBinding) return
        val url = img.destination
        if (binding.root.url == url) return
        binding.root.url = url // don't reload if already set
        UIHelper.bindImage(binding.root, img)
    }

    fun updateTTSLine(binding: ViewBinding, span: TextSpan, line: TTSHelper.TTSLine?) {
        if (binding !is SingleTextBinding) return
        // if the line does not apply
        if (line == null || line.index != span.index ||
            (line.startChar < span.start && line.endChar < span.start)
            || (line.startChar > span.end && line.endChar > span.end)
        ) {
            removeHighLightedText(binding.root)
            return
        }

        val length = binding.root.length()
        val start = minOf(maxOf(line.startChar - span.start, 0), length)
        val end = minOf(maxOf(line.endChar - span.start, 0), length)

        setHighLightedText(
            binding.root,
            start,
            end
        )
    }

    private fun bindLoadChapter(binding: ViewBinding, obj: ChapterLoadSpanned) {
        if (binding !is SingleLoadBinding) return
        binding.root.setText(obj.name)
        binding.root.setOnClickListener {
            viewModel.seekToChapter(obj.loadIndex)
        }
    }

    private fun bindOverscrollChapter(
        binding: ViewBinding,
        obj: ChapterOverscrollSpanned
    ) {
        if (binding !is SingleOverscrollChapterBinding) return

        //binding.text.setText(obj.name)
        binding.text.isVisible = false
        binding.progress.progress = 0
        //binding.root.setOnClickListener {
        //    viewModel.seekToChapter(obj.loadIndex)
        //}
    }

}
