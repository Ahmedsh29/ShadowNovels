package com.lagradost.quicknovel.ui.download

import android.content.Context
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import androidx.core.view.isGone
import androidx.core.view.isVisible
import com.lagradost.quicknovel.BaseApplication.Companion.getKey
import com.lagradost.quicknovel.MainActivity.Companion.loadResult
import com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE_PDF
import com.lagradost.quicknovel.DOWNLOAD_EPUB_SIZE
import com.lagradost.quicknovel.DownloadState
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.databinding.DownloadImportBinding
import com.lagradost.quicknovel.databinding.DownloadImportCardBinding
import com.lagradost.quicknovel.databinding.DownloadResultCompactBinding
import com.lagradost.quicknovel.databinding.DownloadResultGridBinding
import com.lagradost.quicknovel.databinding.HistoryResultCompactBinding
import com.lagradost.quicknovel.ui.BaseDiffCallback
import com.lagradost.quicknovel.ui.NoStateAdapter
import com.lagradost.quicknovel.ui.ViewHolderState
import com.lagradost.quicknovel.ui.newSharedPool
import com.lagradost.quicknovel.util.ResultCached
import com.lagradost.quicknovel.util.SettingsHelper.getDownloadIsCompact
import com.lagradost.quicknovel.util.UIHelper.hideKeyboard
import com.lagradost.quicknovel.util.setImage
import com.lagradost.quicknovel.widget.AutofitRecyclerView
import com.lagradost.quicknovel.util.KineticTiltHelper
import kotlin.math.roundToInt
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import androidx.recyclerview.widget.DiffUtil
import androidx.preference.PreferenceManager

class AnyAdapter(
    internal val resView: AutofitRecyclerView,
    internal val downloadViewModel: DownloadViewModel,
) : NoStateAdapter<Any>(
    object : DiffUtil.ItemCallback<Any>() {
        override fun areItemsTheSame(a: Any, b: Any): Boolean {
            return when {
                a is ResultCached && b is ResultCached -> a.id == b.id
                a is DownloadFragment.DownloadDataLoaded && b is DownloadFragment.DownloadDataLoaded -> a.id == b.id
                else -> false
            }
        }
        
        override fun areContentsTheSame(a: Any, b: Any): Boolean {
            return when {
                a is ResultCached && b is ResultCached -> a.id == b.id && a.lastChapterRead == b.lastChapterRead && a.currentTotalChapters == b.currentTotalChapters
                a is DownloadFragment.DownloadDataLoaded && b is DownloadFragment.DownloadDataLoaded -> 
                    a.id == b.id && 
                    a.state == b.state && 
                    a.downloadedCount == b.downloadedCount && 
                    a.downloadedTotal == b.downloadedTotal &&
                    a.generating == b.generating
                else -> a == b
            }
        }
        
        override fun getChangePayload(a: Any, b: Any): Any? {
            val payloads = mutableSetOf<String>()
            if (a is DownloadFragment.DownloadDataLoaded && b is DownloadFragment.DownloadDataLoaded) {
                if (a.downloadedCount != b.downloadedCount || a.downloadedTotal != b.downloadedTotal || a.ETA != b.ETA) payloads.add("PAYLOAD_PROGRESS")
                if (a.state != b.state || a.generating != b.generating) payloads.add("PAYLOAD_STATE")
            } else if (a is ResultCached && b is ResultCached) {
                if (a.lastChapterRead != b.lastChapterRead || a.currentTotalChapters != b.currentTotalChapters) payloads.add("PAYLOAD_PROGRESS")
            }
            return if (payloads.isEmpty()) null else payloads
        }
    }
) {
    internal var isBento3x3: Boolean = false
    internal var usePinterest: Boolean = false
    internal var isCompact: Boolean = false

    fun updatePrefs(context: Context): Boolean {
        val newCompact = context.getDownloadIsCompact()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val usePinterestNew = prefs.getBoolean("library_pinterest_bento", false)
        val newBento3x3 = usePinterestNew && prefs.getBoolean("library_bento_3x3", false)
        
        val changed = isCompact != newCompact || isBento3x3 != newBento3x3 || usePinterest != usePinterestNew
        isCompact = newCompact
        isBento3x3 = newBento3x3
        usePinterest = usePinterestNew
        return changed
    }

    override fun submitList(list: Collection<Any>?, commitCallback: Runnable?) {
        super.submitList(list, commitCallback)
        updatePrefs(resView.context)
    }

    init {
        setHasStableIds(true)
        updatePrefs(resView.context)
    }

    companion object {
        val sharedPool =
            newSharedPool {
                // Increased pool size for thousands of items to avoid inflation lag
                setMaxRecycledViews(RESULT_CACHED, 100)
                setMaxRecycledViews(DOWNLOAD_DATA_LOADED, 100)
            }

        const val RESULT_CACHED: Int = 1
        const val DOWNLOAD_DATA_LOADED: Int = 2
    }

    override fun getItemId(position: Int): Long {
        return when (val item = getItemOrNull(position)) {
            is ResultCached -> item.id.toLong()
            is DownloadFragment.DownloadDataLoaded -> item.id.toLong()
            else -> 0L
        }
    }


    override fun onCreateFooter(parent: ViewGroup): ViewHolderState<Any> {
        val compact = parent.context.getDownloadIsCompact()

        return ViewHolderState(
            if (compact) {
                DownloadImportBinding.inflate(
                    LayoutInflater.from(parent.context),
                    parent,
                    false
                )
            } else {
                DownloadImportCardBinding.inflate(
                    LayoutInflater.from(parent.context),
                    parent,
                    false
                )
            }
        )
    }

    override fun onClearView(holder: ViewHolderState<Any>) {
        when (val binding = holder.view) {
            is DownloadResultGridBinding -> {
                clearImage(binding.imageView)
            }

            is HistoryResultCompactBinding -> {
                clearImage(binding.imageView)
            }

            is DownloadResultCompactBinding -> {
                clearImage(binding.imageView)
            }
        }
    }

    override fun onBindFooter(holder: ViewHolderState<Any>) {
        when (val binding = holder.view) {
            is DownloadImportBinding -> {
                binding.backgroundCard.setOnClickListener {
                    binding.backgroundCard.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    downloadViewModel.importEpub()
                }
            }

            is DownloadImportCardBinding -> {
                binding.backgroundCard.apply {
                    setOnClickListener {
                        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                        downloadViewModel.importEpub()
                    }
                    // QN-Enhanced: REMOVED layoutParams modification here to avoid layout thrashing.
                    // The footer height is now handled by the layout XML.
                }
            }
        }
    }

    override fun onCreateCustomContent(parent: ViewGroup, viewType: Int): ViewHolderState<Any> {
        val inflater = LayoutInflater.from(parent.context)
        
        // BITMASK EXTRACTION:
        // Bits 0-3: Base Type (1=CACHED, 2=LOADED)
        // Bits 4-7: Layout Type (0=Masonry, 1=Bento-Sq, 2=Bento-Wide)
        // Bit 8: Compact Flag
        val baseType = viewType and 0x0F
        val layoutType = (viewType shr 4) and 0x0F
        val isViewCompact = (viewType and 0x100) != 0

        val binding = if (isViewCompact) {
            if (baseType == RESULT_CACHED) {
                HistoryResultCompactBinding.inflate(inflater, parent, false)
            } else {
                DownloadResultCompactBinding.inflate(inflater, parent, false)
            }
        } else {
            val gridBinding = DownloadResultGridBinding.inflate(inflater, parent, false)
            
            // PRE-LAYOUT SETUP: Set ratios once during creation!
            (gridBinding.backgroundCard.layoutParams as? androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)?.let { lp ->
                when (layoutType) {
                    1 -> lp.dimensionRatio = "1:1" // Bento Square
                    2 -> lp.dimensionRatio = "2:1" // Bento Wide
                    else -> lp.dimensionRatio = "9:14" // Default Novel Portrait
                }
                gridBinding.backgroundCard.layoutParams = lp
            }
            
            // Add premium hardware feedback
            KineticTiltHelper.applyKineticTilt(gridBinding.backgroundCard)
            
            gridBinding
        }

        return ViewHolderState(binding)
    }

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: ViewHolderState<Any>, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) {
            super.onBindViewHolder(holder, position, payloads)
            return
        }
        
        bindPayloads(holder, position, payloads)
    }
    @SuppressLint("SetTextI18n")
    override fun onBindContent(holder: ViewHolderState<Any>, item: Any, position: Int) {
        when (val view = holder.view) {
            is HistoryResultCompactBinding -> bindHistoryCard(view, item, position)
            is DownloadResultGridBinding -> bindGridCard(view, item, position)
            is DownloadResultCompactBinding -> bindCompactCard(view, item, position)
        }
    }

    override fun customContentViewType(item: Any, position: Int): Int {
        val baseType = if (item is ResultCached) {
            RESULT_CACHED
        } else if (item is DownloadFragment.DownloadDataLoaded) {
            DOWNLOAD_DATA_LOADED
        } else {
            throw NotImplementedError()
        }

        // Bit 8: Compact Flag
        var type = baseType
        if (isCompact) type = type or 0x100

        // Bits 4-7: Bento Layout Type
        if (!isCompact && isBento3x3) {
            val layoutType = when (position % 7) {
                0, 5 -> 2 // Wide (2:1)
                else -> 1 // Square (1:1)
            }
            type = type or (layoutType shl 4)
        }
        
        return type
    }
}