package com.lagradost.quicknovel.ui
import com.lagradost.quicknovel.showTranslation
import com.lagradost.quicknovel.showDictionary
import com.lagradost.quicknovel.reTranslateChapter
import com.lagradost.quicknovel.reloadChapter
import com.lagradost.quicknovel.seekToChapter
import com.lagradost.quicknovel.switchVisibility
import com.lagradost.quicknovel.createShadowHighlight
import com.lagradost.quicknovel.shadowsync.HighlightSync
import com.lagradost.quicknovel.shadowsync.ShadowSync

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



internal fun TextAdapter.bindFailed(binding: ViewBinding, obj: FailedSpanned) {
    if (binding !is SingleFailedBinding) return

    binding.root.setText(obj.reason)

    binding.root.setOnClickListener {
        if (obj.cause == null) {
            viewModel.switchVisibility()
            return@setOnClickListener
        }

        showToast(txt(R.string.reload_chapter_format, (obj.index + 1).toString()))
        if (obj.cause is MLException) {
            viewModel.reTranslateChapter(obj.index)
        } else {
            viewModel.reloadChapter(obj.index)
        }
    }
}


internal fun TextAdapter.bindText(binding: ViewBinding, obj: TextSpan, config: TextConfig) {
    when (binding) {
        is SingleSeparatorBinding -> {

        }

        is SingleImageBinding -> {
            val img = obj.text.getSpans<AsyncDrawableSpan>(0, obj.text.length)[0]
            bindImage(binding, img.drawable)

            binding.root.setOnClickListener { root ->
                if (root !is TextImageView) {
                    return@setOnClickListener
                }
                showImage(root.context, img.drawable)
            }

            /*val size = 300.toPx

            binding.root.layoutParams = binding.root.layoutParams.apply {
                height = size
            }

            binding.root.setOnClickListener { root ->
                if (root !is TextImageView) {
                    return@setOnClickListener
                }
                root.layoutParams = root.layoutParams.apply {
                    height = if (height == ViewGroup.LayoutParams.WRAP_CONTENT) {
                        size
                    } else {
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    }
                }
                root.requestLayout()
            }
            bindImage(binding,img)*/
        }

        is SingleTextBinding -> {
            binding.root.apply {
                // this is set to fix the nonclick https://stackoverflow.com/questions/8641343/android-clickablespan-not-calling-onclick
                val baseText = if (config.bionicReading) {
                    obj.bionicText
                } else {
                    obj.text
                }
                val bookTitle = runCatching { viewModel.book.title() }.getOrNull()
                text = if (bookTitle != null) {
                    HighlightSync.styledText(
                        context,
                        ShadowSync.cachedSyncIdForTitle(bookTitle) ?: bookTitle,
                        obj.index,
                        runCatching { viewModel.book.getChapterHref(obj.index) }.getOrNull(),
                        baseText,
                        bookName = bookTitle
                    )
                } else {
                    baseText
                }

                setTextIsSelectable(false) // this is so retarded

                // https://stackoverflow.com/questions/36801486/androidtextisselectable-true-not-working-for-textview-in-recyclerview
                if (config.isTextSelectable) {
                    post {
                        setTextIsSelectable(true)
                        customSelectionActionModeCallback = object : ActionMode.Callback {
                            override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
                                if (ReadActivity2.readActivity?.viewModel?.isDictionaryEnabled != false) {
                                    menu?.add(0, 101, 0, "Dictionary")?.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                                }
                                // Add Translate option
                                menu?.add(0, 102, 0, "Translate")?.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                                menu?.add(0, 103, 0, "Highlight")?.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                                return true
                            }

                            override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean = false

                            override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean {
                                val start = selectionStart
                                val end = selectionEnd
                                val selectedText = text.substring(start, end).trim()
                                if (selectedText.isBlank()) return false

                                when (item?.itemId) {
                                    101 -> {
                                        ReadActivity2.readActivity?.showDictionary(selectedText)
                                        mode?.finish()
                                        return true
                                    }
                                    102 -> {
                                        ReadActivity2.readActivity?.showTranslation(selectedText)
                                        mode?.finish()
                                        return true
                                    }
                                    103 -> {
                                        ReadActivity2.readActivity?.createShadowHighlight(selectedText, obj.index)
                                        mode?.finish()
                                        return true
                                    }
                                }
                                return false
                            }

                            override fun onDestroyActionMode(mode: ActionMode?) {}
                        }
                        movementMethod = LinkMovementMethod.getInstance()
                        setOnClickListener {
                            viewModel.switchVisibility()
                        }
                    }
                } else {
                    movementMethod = LinkMovementMethod.getInstance()
                    setOnClickListener {
                        viewModel.switchVisibility()
                    }
                }
                //val links = obj.text.getSpans<io.noties.markwon.core.spans.LinkSpan>()
                //if (links.isNotEmpty()) {
                //   println("URLS: ${links.size} : ${links.map { it.url }}")
                //}
            }
        }

        else -> {}
    }
}


internal fun TextAdapter.setConfig(binding: ViewBinding, config: TextConfig) {
    when (binding) {
        is SingleTextBinding -> {
            config.setArgs(
                binding.root,
                CONFIG_SIZE or CONFIG_COLOR or CONFIG_FONT or CONFIG_PADDING
            )
        }

        is SingleSeparatorBinding -> {
            binding.root.setBackgroundColor(config.textColor)
        }

        is SingleLoadingBinding -> {
            config.setArgs(binding.text, CONFIG_COLOR or CONFIG_FONT or CONFIG_FONT_BOLD)
            config.setArgs(binding.loadingBar)
            // binding.root.minimumHeight = config.toolbarHeight
        }

        is SingleFailedBinding -> {
            config.setArgs(binding.root, CONFIG_COLOR or CONFIG_FONT or CONFIG_FONT_BOLD)
            // binding.root.minHeight = config.toolbarHeight
        }

        is SingleFinishedChapterBinding -> {
            config.setArgs(binding.root, CONFIG_COLOR or CONFIG_FONT or CONFIG_FONT_BOLD)
            // binding.root.minHeight = config.toolbarHeight
        }

        is SingleLoadBinding -> {
            config.setArgs(binding.root, CONFIG_BG_COLOR or CONFIG_FONT or CONFIG_FONT_BOLD)
            binding.root.backgroundTintList = ColorStateList.valueOf(config.textColor)
        }

        is SingleOverscrollChapterBinding -> {
            config.setArgs(binding.text, CONFIG_COLOR or CONFIG_FONT or CONFIG_FONT_BOLD)
            binding.progress.progressTintList = ColorStateList.valueOf(config.textColor)
        }

        else -> {}
    }
}


internal fun TextAdapter.bindChapter(binding: ViewBinding, obj: ChapterStartSpanned) {
    if (binding !is SingleFinishedChapterBinding) return

    binding.root.setText(obj.name)
    binding.root.setOnClickListener {
        viewModel.switchVisibility()
    }
    binding.root.setOnLongClickListener {
        if (!obj.canReload) {
            return@setOnLongClickListener true
        }
        it?.popupMenu(
            items = listOf(1 to R.string.reload_chapter),
            selectedItemId = -1
        ) {
            if (itemId == 1) {
                showToast(
                    txt(R.string.reload_chapter_format, (obj.index + 1).toString())
                )
                viewModel.reloadChapter(obj.index)
            }
        }
        return@setOnLongClickListener true
    }
}

class DiffCallback : DiffUtil.ItemCallback<SpanDisplay>() {
    override fun areItemsTheSame(oldItem: SpanDisplay, newItem: SpanDisplay): Boolean =
        oldItem.id == newItem.id

    override fun areContentsTheSame(oldItem: SpanDisplay, newItem: SpanDisplay): Boolean {
        return when (oldItem) {
            is TextSpan -> {
                if (newItem !is TextSpan) return false
                // Check text content to ensure UI updates during live translation
                return oldItem.index == newItem.index && 
                       oldItem.innerIndex == newItem.innerIndex &&
                       oldItem.text.toString() == newItem.text.toString()
            }


            is LoadingSpanned -> {
                if (newItem !is LoadingSpanned) return false

                newItem.id == oldItem.id && newItem.url == oldItem.url
            }

            is FailedSpanned -> {
                if (newItem !is FailedSpanned) return false

                newItem.id == oldItem.id && newItem.reason == oldItem.reason
            }

            is ChapterStartSpanned -> {
                if (newItem !is ChapterStartSpanned) return false

                newItem.id == oldItem.id && oldItem.name == newItem.name
            }

            is ChapterLoadSpanned -> {
                if (newItem !is ChapterLoadSpanned) return false
                newItem.id == oldItem.id && oldItem.name == newItem.name
            }

            is ChapterOverscrollSpanned -> {
                if (newItem !is ChapterOverscrollSpanned) return false
                newItem.id == oldItem.id && oldItem.name == newItem.name
            }

            else -> throw NotImplementedError()
        }
    }
}
