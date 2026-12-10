package com.lagradost.quicknovel.ui.result

import android.animation.ObjectAnimator
import android.content.DialogInterface
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.LinearLayoutManager
import com.lagradost.quicknovel.ui.download.SortingMethod
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipDrawable
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import com.lagradost.quicknovel.CommonActivity
import com.lagradost.quicknovel.DownloadProgressState
import com.lagradost.quicknovel.DownloadState
import com.lagradost.quicknovel.LoadResponse
import com.lagradost.quicknovel.MainActivity.Companion.navigate
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.StreamResponse
import com.lagradost.quicknovel.databinding.*
import com.lagradost.quicknovel.mvvm.Resource
import com.lagradost.quicknovel.mvvm.observe
import com.lagradost.quicknovel.mvvm.observeNullable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.lagradost.quicknovel.ui.theme.QuickNovelTheme
import com.lagradost.quicknovel.util.SettingsHelper.isModernDetailScreen
import com.lagradost.quicknovel.util.SettingsHelper.isDefaultDetailScreen
import com.lagradost.quicknovel.ui.ReadType
import com.lagradost.quicknovel.ui.mainpage.MainAdapter
import com.lagradost.quicknovel.ui.mainpage.MainPageFragment
import com.lagradost.quicknovel.util.SettingsHelper.getRating
import com.lagradost.quicknovel.util.SingleSelectionHelper.showBottomDialog
import com.lagradost.quicknovel.util.UIHelper
import com.lagradost.quicknovel.util.UIHelper.colorFromAttribute
import com.lagradost.quicknovel.util.UIHelper.fixPaddingStatusbar
import com.lagradost.quicknovel.util.UIHelper.getStatusBarHeight
import com.lagradost.quicknovel.util.UIHelper.hideKeyboard
import com.lagradost.quicknovel.BaseApplication
import com.lagradost.quicknovel.EPUB_CURRENT_POSITION_READ_AT
import com.lagradost.quicknovel.ui.download.REVERSE_CHAPTER_SORT
import com.lagradost.quicknovel.ui.download.REVERSE_LAST_ACCES_SORT
import com.lagradost.quicknovel.util.UIHelper.html
import com.lagradost.quicknovel.util.UIHelper.humanReadableByteCountSI
import com.lagradost.quicknovel.util.UIHelper.popupMenu
import com.lagradost.quicknovel.util.UIHelper.popupMenuCustom
import com.lagradost.quicknovel.util.setImage
import com.lagradost.quicknovel.util.toPx
import com.lagradost.quicknovel.util.DrawerHelper
import com.lagradost.quicknovel.util.MagicAnimator


internal fun ResultFragment.newState(loadResponse: Resource<LoadResponse>?) {
    if (loadResponse == null) return

    when (loadResponse) {
        is Resource.Failure -> {
            binding.apply {
                resultLoading.isVisible = false
                resultLoading.stopShimmer()
                resultLoadingError.isVisible = true
                resultHolder.isVisible = false
                resultErrorText.text = loadResponse.errorString
                resultPosterBlur.isVisible = false
            }
        }

        is Resource.Loading -> {
            binding.apply {
                resultLoading.isVisible = true
                resultLoading.startShimmer()
                resultLoadingError.isVisible = false
                resultHolder.isVisible = false
                resultPosterBlur.isVisible = false
            }
        }

        is Resource.Success -> {
            val res = loadResponse.value

            binding.apply {
                resultPoster.setOnClickListener { view ->
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                    
                    val scaleXDown = android.animation.ObjectAnimator.ofFloat(view, "scaleX", 1.0f, 0.95f)
                    val scaleYDown = android.animation.ObjectAnimator.ofFloat(view, "scaleY", 1.0f, 0.95f)
                    scaleXDown.duration = 100
                    scaleYDown.duration = 100

                    val scaleXUp = android.animation.ObjectAnimator.ofFloat(view, "scaleX", 0.95f, 1.0f)
                    val scaleYUp = android.animation.ObjectAnimator.ofFloat(view, "scaleY", 0.95f, 1.0f)
                    scaleXUp.duration = 100
                    scaleYUp.duration = 100

                    val animatorSet = android.animation.AnimatorSet()
                    animatorSet.play(scaleXDown).with(scaleYDown)
                    animatorSet.play(scaleXUp).with(scaleYUp).after(scaleXDown)
                    animatorSet.start()
                    
                    // Animation Delay to show bounce
                    view.postDelayed({
                        res.image?.let { img ->
                            UIHelper.showImage(view.context, img)
                        }
                    }, 200)
                }

                resultPoster.setImage(res.image)
                resultPosterBlur.setImage(res.image, radius = 50, sample = 2)

                resultTitle.text = res.name
                resultAuthor.text = res.author ?: getString(R.string.no_author)
                
                resultStickyTitle.text = res.name
                resultStickyAuthor.text = res.author ?: getString(R.string.no_author)
                
                val readStatusText = res.status?.resource?.let { getString(it) } ?: ""
                resultStatus.text = readStatusText
                resultStatus.isVisible = readStatusText.isNotBlank()

                resultProviderChip.text = arguments?.getString("apiName") ?: ""
                resultProviderChip.isVisible = true
                
                if (res is StreamResponse) {
                    val prefix = "Latest Chapter: "
                    val text = "$prefix${res.data.size}"
                    val spannable = android.text.SpannableString(text)
                    spannable.setSpan(
                        android.text.style.ForegroundColorSpan(requireContext().colorFromAttribute(R.attr.colorPrimary)),
                        0, prefix.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    resultTotalChapters.text = spannable
                    resultTotalChapters.isVisible = true

                    // Instant Continue text from local keys
                    val savedIndex = com.lagradost.quicknovel.BaseApplication.getKey<Int>(
                        com.lagradost.quicknovel.EPUB_CURRENT_POSITION, res.name
                    )
                    binding.resultContinueText.text = if (savedIndex != null) "Continue Chapter ${savedIndex + 1}" else "Start Reading"
                } else {
                    resultTotalChapters.isVisible = false
                }

                resultBack.setColorFilter(Color.WHITE)
                
                updateTabData()

                val target = viewModel.currentTabIndex.value
                if (target != null) {
                    resultTabs.getTabAt(target)?.select()
                    resultViewpager.setCurrentItem(target, false)
                }

                resultLoadingError.isVisible = false
                resultHolder.isVisible = true
                resultPosterBlur.isVisible = true
                
                if (resultLoading.isVisible) {
                    resultLoading.animate()
                        .alpha(0f)
                        .setDuration(200)
                        .withEndAction {
                            resultLoading.isVisible = false
                            resultLoading.stopShimmer()
                            resultLoading.alpha = 1f
                        }.start()
                }
                
                if (!resultHolder.isVisible || resultHolder.alpha < 1f) {
                    resultHolder.alpha = 0f
                    resultHolder.isVisible = true
                    resultHolder.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(300)
                        .setInterpolator(android.view.animation.DecelerateInterpolator())
                        .start()
                        
                    resultPosterBlur.alpha = 0f
                    resultPosterBlur.scaleX = 1.05f
                    resultPosterBlur.scaleY = 1.05f
                    resultPosterBlur.animate()
                        .alpha(0.5f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(600)
                        .setInterpolator(android.view.animation.DecelerateInterpolator())
                        .start()
                }
                resultPosterBlur.isVisible = true
                resultHolder.post { updateScrollHeight() }
            }
        }
    }
}


internal fun ResultFragment.doAction(action: Int) {
    when (action) {
        R.string.resume -> viewModel.download()
        R.string.download -> viewModel.downloadFrom(null)
        R.string.re_downloaded -> viewModel.download()
        R.string.download_from_chapter -> {
            val chapters = ((viewModel.loadResponse.value as? Resource.Success)?.value as? StreamResponse)?.data ?: return
            val act = CommonActivity.activity ?: return
            val bottomSheetDialog = BottomSheetDialog(act, R.style.BottomSheetDrawerTheme)
            val diagBinding = ChapterDialogBinding.inflate(layoutInflater, null, false)
            bottomSheetDialog.setContentView(diagBinding.root)
            
            diagBinding.chapterEdit.hint = getString(R.string.download_from_chapter)
            
            diagBinding.chapterEdit.setOnEditorActionListener { _, _, _ ->
                val parsedInt = diagBinding.chapterEdit.text?.toString()?.toIntOrNull()
                if (parsedInt != null && parsedInt >= 0 && parsedInt < chapters.size) {
                    viewModel.downloadFrom(parsedInt)
                    bottomSheetDialog.dismiss()
                }
                true
            }
            diagBinding.chapterEdit.doOnTextChanged { text, _, _, _ ->
                val parsedInt = text?.toString()?.toIntOrNull()
                if (parsedInt == null || parsedInt < 0 || parsedInt >= chapters.size) {
                    diagBinding.chapterEdit.error = act.getString(R.string.error_outside_chapter)
                } else {
                    diagBinding.chapterEdit.error = null
                }
            }

            // Background scaling animation
            val backgroundView = binding.resultMainscroll
            val behavior = bottomSheetDialog.behavior
            behavior.addBottomSheetCallback(object : com.google.android.material.bottomsheet.BottomSheetBehavior.BottomSheetCallback() {
                override fun onStateChanged(bottomSheet: View, newState: Int) {
                    if (newState == com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_HIDDEN ||
                        newState == com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED) {
                        DrawerHelper.resetScaling(backgroundView)
                    }
                }
                override fun onSlide(bottomSheet: View, slideOffset: Float) {
                    DrawerHelper.applyScalingAnimation(backgroundView, slideOffset)
                }
            })

            bottomSheetDialog.show()
        }

        R.string.delete -> viewModel.deleteAlert()
        R.string.pause -> viewModel.pause()
        R.string.stop -> viewModel.stop()
    }
}


internal fun ResultFragment.getActions(): List<Int>? {
    val items = mutableListOf<Int>()
    val progressState = viewModel.downloadState.value ?: return null
    val canDownload = progressState.progress < progressState.total
    val canPartialDownload = progressState.downloaded < progressState.total && progressState.total > 1

    when (progressState.state) {
        DownloadState.IsPaused -> {
            items.add(R.string.resume)
            items.add(R.string.stop)
        }
        DownloadState.IsDownloading -> {
            items.add(R.string.pause)
            items.add(R.string.stop)
        }
        DownloadState.IsDone -> {
            if (canPartialDownload) {
                items.add(R.string.download_from_chapter)
            }
        }
        DownloadState.IsPending -> {}
        DownloadState.IsFailed, DownloadState.IsStopped -> {
            if (canDownload) items.add(R.string.re_downloaded)
            if (canPartialDownload) items.add(R.string.download_from_chapter)
        }
        DownloadState.Nothing -> {
            if (canDownload) items.add(R.string.download)
            if (canPartialDownload) items.add(R.string.download_from_chapter)
        }
    }
    if (progressState.progress > 0) items.add(R.string.delete)
    return items
}


internal fun ResultFragment.updateDownloadInfo(progressState: DownloadProgressState?) {
    // Obsolete function, download info is observed directly in Compose
}


