package com.lagradost.quicknovel.ui.download
import com.lagradost.quicknovel.preloadPartialImportedPdf
import com.lagradost.quicknovel.BookDownloader2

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


internal fun AnyAdapter.bindPayloads(holder: ViewHolderState<Any>, position: Int, payloads: MutableList<Any>) {
        val item = getItem(position)
        for (rawPayload in payloads) {
            val payload = rawPayload as? Set<String> ?: continue
            val view = holder.view
            
            if (payload.contains("PAYLOAD_PROGRESS")) {
                when (view) {
                    is DownloadResultCompactBinding -> {
                        val card = item as DownloadFragment.DownloadDataLoaded
                        val progressLabel = "${card.downloadedCount}/${card.downloadedTotal}${if (card.ETA == "") "" else " - ${card.ETA}"}"
                        if (view.downloadProgressText.text != progressLabel) view.downloadProgressText.text = progressLabel
                        
                        view.downloadProgressbar.apply {
                            max = card.downloadedTotal.toInt() * 100
                            val targetProgress = card.downloadedCount.toInt() * 100
                            if (targetProgress != progress) {
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) setProgress(targetProgress, true)
                                else progress = targetProgress
                            }
                        }
                    }
                    is HistoryResultCompactBinding -> {
                        val card = item as ResultCached
                        val progressText = "${card.lastChapterRead}/${card.currentTotalChapters} ${view.root.context.getString(R.string.read_action_chapters)}"
                        if (view.historyExtraText.text != progressText) view.historyExtraText.text = progressText
                    }
                    is DownloadResultGridBinding -> {
                        if (item is ResultCached) {
                            val progressText = "${item.lastChapterRead}/${item.currentTotalChapters}"
                            if (view.progressReading.text != progressText) view.progressReading.text = progressText
                        }
                    }
                }
            }
            
            if (payload.contains("PAYLOAD_STATE")) {
                if (view is DownloadResultCompactBinding && item is DownloadFragment.DownloadDataLoaded) {
                    val realState = item.state
                    val iconRes = when (realState) {
                        DownloadState.IsDownloading -> R.drawable.ic_baseline_pause_24
                        DownloadState.IsPaused -> R.drawable.netflix_play
                        DownloadState.IsStopped -> R.drawable.ic_baseline_autorenew_24
                        DownloadState.IsFailed -> R.drawable.ic_baseline_autorenew_24
                        DownloadState.IsDone -> R.drawable.ic_baseline_check_24
                        DownloadState.IsPending -> R.drawable.nothing
                        DownloadState.Nothing -> R.drawable.ic_baseline_autorenew_24
                    }
                    view.downloadUpdate.setImageResource(iconRes)
                    view.downloadUpdateLoading.isVisible = realState == DownloadState.IsPending
                    view.downloadProgressbar.isIndeterminate = item.generating
                }
            }
        }
}

    internal fun AnyAdapter.getCorrectHeight(position: Int): Int {
        val manager = resView.layoutManager
        val baseWidth = resView.itemWidth
        val context = resView.context
        
        return when (manager) {
            is StaggeredGridLayoutManager -> {
                val prefs = PreferenceManager.getDefaultSharedPreferences(context)
                val usePinterest = prefs.getBoolean("library_pinterest_bento", false)
                
                // Pinterest True Masonry Style: 
                // Deterministic variance based on position to create the "Staggered" look without gaps.
                // We oscillate the aspect ratio slightly around the 2:3 (0.68) standard.
                val variance = if (usePinterest) {
                    when (position % 8) {
                        0 -> 0.60f // XL-Tall
                        1 -> 0.75f // XX-Short
                        2 -> 0.68f // Standard
                        3 -> 0.63f // Tall
                        4 -> 0.85f // Tiny
                        5 -> 0.66f // Medium-Tall
                        6 -> 0.72f // Short
                        else -> 0.68f // Standard
                    }
                } else {
                    when (position % 5) {
                        0 -> 0.64f // standard-tall
                        1 -> 0.72f // standard-short
                        2 -> 0.68f // standard
                        3 -> 0.61f // tall
                        else -> 0.75f // short
                    }
                }
                (baseWidth / variance).roundToInt()
            }
            is GridLayoutManager -> {
                val spanSize = manager.spanSizeLookup.getSpanSize(position)
                val actualWidth = baseWidth * spanSize
                
                if (isBento3x3) {
                    // Bento 3x3 Logic: Big items (2 spans) are 16:9 for premium look, Square items are adjusted to match height
                    // Heights must match to avoid gaps in standard GridLayoutManager rows.
                    // Height(Big) = actualWidth(Big) / ratio(Big) = (2 * baseWidth) / ratio(Big)
                    // Height(Small) = actualWidth(Small) / ratio(Small) = (1 * baseWidth) / ratio(Small)
                    // To align: (2 / ratioBig) == (1 / ratioSmall)
                    // If ratioBig = 2.0 (standard 2:1), ratioSmall = 1.0 (Square). 
                    // Let's use 2.0 and 1.0 for perfect row alignment.
                    val ratio = if (spanSize > 1) 2.0f else 1.0f
                    (actualWidth / ratio).roundToInt()
                } else {
                    (actualWidth / 0.68).roundToInt()
                }
            }
            else -> (baseWidth / 0.68).roundToInt()
        }
    }

internal fun AnyAdapter.bindHistoryCard(view: HistoryResultCompactBinding, item: Any, position: Int) {
            val card = item as ResultCached
            view.apply {
                if (imageText.text != card.name) imageText.text = card.name
                    
                val progressText = "${card.lastChapterRead}/${card.currentTotalChapters} ${
                    root.context.getString(R.string.read_action_chapters)
                }"
                if (historyExtraText.text != progressText) historyExtraText.text = progressText

                imageView.setImage(card.poster)

                historyPlay.setOnClickListener {
                    downloadViewModel.stream(card)
                }
                backgroundCard.setOnClickListener { v ->
                    v.postDelayed({
                        downloadViewModel.load(card)
                    }, 50)
                }
                historyDelete.setOnClickListener {
                    downloadViewModel.deleteAlert(card)
                }
                backgroundCard.setOnLongClickListener { v ->
                    hideKeyboard(v)
                    downloadViewModel.showMetadata(card)
                    return@setOnLongClickListener true
                }
            }
}

internal fun AnyAdapter.bindGridCard(view: DownloadResultGridBinding, item: Any, position: Int) {
            when (item) {
                is DownloadFragment.DownloadDataLoaded -> {
                    view.apply {
                        backgroundCard.apply {
                            setOnClickListener {
                                if (item.apiName == IMPORT_SOURCE_PDF && item.downloadedCount < item.downloadedTotal) {
                                    with(BookDownloader2) { preloadPartialImportedPdf(item, context) }
                                    if (item.state != DownloadState.IsDownloading && item.state != DownloadState.IsPaused) {
                                        downloadViewModel.refreshCard(item)
                                    }
                                }
                                downloadViewModel.readEpub(item)
                            }
                            setOnLongClickListener { v ->
                                hideKeyboard(v)
                                downloadViewModel.showMetadata(item)
                                return@setOnLongClickListener true
                            }
                        }
                            
                        val isGenerating = item.generating
                        if (downloadProgressbarIndeterment.isVisible != isGenerating) downloadProgressbarIndeterment.isVisible = isGenerating
                            
                        val showDownloadLoading = item.state == DownloadState.IsPending
                        val isAPdfDownloading = item.apiName == IMPORT_SOURCE_PDF && (item.downloadedTotal != item.downloadedCount)
                        val showUpdateLoading = showDownloadLoading || isAPdfDownloading
                        if (downloadUpdateLoading.isVisible != showUpdateLoading) downloadUpdateLoading.isVisible = showUpdateLoading

                        // DISK I/O REMOVED: Using card.readCount instead of getKey()
                        val diff = item.downloadedCount - item.readCount
                        val diffText = "+$diff "
                        val showDiff = diff > 0 && !showDownloadLoading && !item.isImported
                            
                        if (imageTextMore.text != diffText) imageTextMore.text = diffText
                        if (imageTextMore.isVisible != showDiff) imageTextMore.isVisible = showDiff
                            
                        if (imageText.text != item.name) imageText.text = item.name

                        val targetAlpha = if (isAPdfDownloading) 0.6f else 1.0f
                        if (imageView.alpha != targetAlpha) imageView.alpha = targetAlpha
                        imageView.setImage(item.image)

                        if (progressReading.isVisible) progressReading.isVisible = false
                    }
                }

                is ResultCached -> {
                    view.apply {
                        backgroundCard.apply {
                            setOnClickListener { v ->
                                v.postDelayed({
                                    val transitionUrl = item.source
                                    imageView.transitionName = transitionUrl
                                    val extras = androidx.navigation.fragment.FragmentNavigatorExtras(imageView to transitionUrl)
                                    val act = com.lagradost.quicknovel.CommonActivity.activity
                                    if (act is androidx.fragment.app.FragmentActivity) {
                                        act.loadResult(transitionUrl, item.apiName, 0, null, extras)
                                    } else {
                                        downloadViewModel.load(item)
                                    }
                                }, 50)
                            }
                            setOnLongClickListener { v ->
                                hideKeyboard(v)
                                downloadViewModel.showMetadata(item)
                                return@setOnLongClickListener true
                            }
                        }
                            
                        imageView.setImage(item.image)

                        if (imageText.text != item.name) imageText.text = item.name
                        if (imageTextMore.isVisible) imageTextMore.isVisible = false

                        val progressText = "${item.lastChapterRead}/${item.currentTotalChapters}"
                        if (progressReading.text != progressText) progressReading.text = progressText
                        if (!progressReading.isVisible) progressReading.isVisible = true
                    }
                }

                else -> throw NotImplementedError()
            }
}

internal fun AnyAdapter.bindCompactCard(view: DownloadResultCompactBinding, item: Any, position: Int) {
            val card = item as DownloadFragment.DownloadDataLoaded
            view.apply {
                val isImportedPdf = card.isImported && card.apiName == IMPORT_SOURCE_PDF
                val isDone = card.downloadedTotal == card.downloadedCount
                    
                // 1. LAZY UPDATES & POLLUTION PREVENTION
                val updateHidden = card.isImported && (!isImportedPdf || isDone)
                if (downloadUpdateHolder.isGone != updateHidden) downloadUpdateHolder.isGone = updateHidden
                if (!downloadDeleteTrash.isVisible) downloadDeleteTrash.isVisible = true
                if (downloadHolder.isGone) downloadHolder.isGone = false
                    
                val currentName = card.name
                val sameName = imageText.text == currentName
                    
                backgroundCard.apply {
                    setOnClickListener {
                        if (isImportedPdf && card.downloadedCount < card.downloadedTotal)
                            with(BookDownloader2) { preloadPartialImportedPdf(card, context) }
                        downloadViewModel.readEpub(card)
                    }
                    setOnLongClickListener { v ->
                        hideKeyboard(v)
                        downloadViewModel.showMetadata(card)
                        return@setOnLongClickListener true
                    }
                }
                    
                imageView.apply {
                    setOnClickListener {
                        if (!card.isImported) downloadViewModel.load(card)
                    }
                    setOnLongClickListener { v ->
                        hideKeyboard(v)
                        downloadViewModel.showMetadata(card)
                        return@setOnLongClickListener true
                    }
                }

                downloadDeleteTrash.setOnClickListener {
                    downloadViewModel.deleteAlert(card)
                }

                // 2. DISK I/O REMOVED: Using card.readCount instead of getKey()
                val diff = card.downloadedCount - card.readCount
                val diffText = if (diff > 0) "+$diff " else ""
                if (imageTextMore.text != diffText) imageTextMore.text = diffText

                imageView.setImage(card.image)

                val progressLabel = "${card.downloadedCount}/${card.downloadedTotal}${if (card.ETA == "") "" else " - ${card.ETA}"}"
                if (downloadProgressText.text != progressLabel) downloadProgressText.text = progressLabel

                // 3. CPU SPIKE REMOVAL: Smooth setProgress vs ObjectAnimator
                downloadProgressbar.apply {
                    max = card.downloadedTotal.toInt() * 100
                    val targetProgress = card.downloadedCount.toInt() * 100
                        
                    if (targetProgress != progress) {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                            setProgress(targetProgress, true)
                        } else {
                            progress = targetProgress
                        }
                    }
                        
                    if (isIndeterminate != card.generating) isIndeterminate = card.generating
                    val shouldShowBar = card.generating || (card.downloadedCount < card.downloadedTotal)
                    if (isVisible != shouldShowBar) isVisible = shouldShowBar
                }

                if (!sameName) imageText.text = currentName
                    
                val isDoneByCount = card.downloadedCount >= card.downloadedTotal && card.downloadedTotal > 0
                val realState = if (isDoneByCount && card.state != DownloadState.IsDownloading) DownloadState.IsDone else card.state
                    
                downloadUpdate.alpha = 1f
                downloadUpdate.isEnabled = true
                    
                val contentDesc = when (realState) {
                    DownloadState.IsDone -> "Done"
                    DownloadState.IsDownloading -> "Pause"
                    DownloadState.IsPaused -> "Resume"
                    DownloadState.IsFailed -> "Re-Download"
                    DownloadState.IsStopped -> "Update"
                    DownloadState.IsPending -> "Pending"
                    DownloadState.Nothing -> "Update"
                }
                if (downloadUpdate.contentDescription != contentDesc) downloadUpdate.contentDescription = contentDesc

                val iconRes = when (realState) {
                    DownloadState.IsDownloading -> R.drawable.ic_baseline_pause_24
                    DownloadState.IsPaused -> R.drawable.netflix_play
                    DownloadState.IsStopped -> R.drawable.ic_baseline_autorenew_24
                    DownloadState.IsFailed -> R.drawable.ic_baseline_autorenew_24
                    DownloadState.IsDone -> R.drawable.ic_baseline_check_24
                    DownloadState.IsPending -> R.drawable.nothing
                    DownloadState.Nothing -> R.drawable.ic_baseline_autorenew_24
                }
                // Avoid redundant image resource setting
                downloadUpdate.setImageResource(iconRes)
                    
                downloadUpdate.setOnClickListener {
                    when (realState) {
                        DownloadState.IsDownloading -> downloadViewModel.pause(card)
                        DownloadState.IsPaused -> downloadViewModel.resume(card)
                        DownloadState.IsPending -> {}
                        DownloadState.IsDone -> {
                            // For completed downloads, we can either re-check for chapters or eventually open the reader.
                            // Currently, refreshCard handles the standard "check for updates" flow.
                            downloadViewModel.refreshCard(card)
                        }
                        else -> downloadViewModel.refreshCard(card)
                    }
                }

                val pendingVisibility = realState == DownloadState.IsPending
                if (downloadUpdateLoading.isVisible != pendingVisibility) downloadUpdateLoading.isVisible = pendingVisibility
            }

}
