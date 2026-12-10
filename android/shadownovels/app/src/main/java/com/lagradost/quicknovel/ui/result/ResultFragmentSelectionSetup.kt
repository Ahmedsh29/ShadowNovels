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



internal fun ResultFragment.setupResultChromeC() {
    binding.apply {
            // --- Selection Management Wiring (End of onViewCreated) ---
        
            val backCallback = object : androidx.activity.OnBackPressedCallback(false) {
    override fun handleOnBackPressed() {
        viewModel.setSelectionMode(false)
    }
            }
            requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)

            observe(viewModel.isInSelectionMode) { enabled ->
    backCallback.isEnabled = enabled
    val visibility = if (enabled) View.VISIBLE else View.GONE
    val selToolbar = binding.resultSelectionToolbar
            
    // Add insets handling to ensure selection toolbar isn't hidden by system nav
    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(selToolbar) { view, insets ->
        val systemBars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val params = view.layoutParams as androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams
        params.bottomMargin = systemBars.bottom
        view.layoutParams = params
        insets
    }

    if (selToolbar.visibility != visibility) {
        selToolbar.clearAnimation()
        if (enabled) {
            selToolbar.visibility = View.VISIBLE
            selToolbar.translationY = 100f.toPx.toFloat()
            selToolbar.animate().translationY(0f).setDuration(300).start()
        } else {
            selToolbar.animate().translationY(100f.toPx.toFloat())
                .setDuration(300).withEndAction {
                    selToolbar.visibility = View.GONE
                }.start()
        }
    }
    // Refresh adapter to show/hide checkboxes
    chaptersTabBinding?.chapterList?.adapter?.notifyDataSetChanged()
            }

            observe(viewModel.selectedChapters) { selected ->
    val count = selected.size
    binding.resultSelectionCount.text = if (count == 0) getString(R.string.no_data) else "$count Selected"
    chapterAdapter?.notifyDataSetChanged()
            }



            binding.resultSelectionClose.apply {
    setOnClickListener { 
        it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        viewModel.setSelectionMode(false) 
    }
    setOnLongClickListener {
        com.lagradost.quicknovel.CommonActivity.showToast(getString(R.string.close))
        true
    }
            }

            binding.resultSelectionSelectAll.apply {
    setOnClickListener { 
        it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        viewModel.selectAll() 
    }
    setOnLongClickListener {
        com.lagradost.quicknovel.CommonActivity.showToast("Select All / Range")
        true
    }
            }



            binding.resultSelectionBookmark.apply {
    setOnClickListener { 
        it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        viewModel.executeBatchBookmark(true) 
    }
    setOnLongClickListener {
        com.lagradost.quicknovel.CommonActivity.showToast("Bookmark Selected")
        true
    }
            }

            binding.resultSelectionUnbookmark.apply {
    setOnClickListener {
        it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        viewModel.executeBatchBookmark(false)
    }
    setOnLongClickListener {
        com.lagradost.quicknovel.CommonActivity.showToast("Unbookmark Selected")
        true
    }
            }

    

            binding.resultSelectionMarkRead.apply {
    setOnClickListener {
        it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        viewModel.executeBatchMarkRead(true)
    }
    setOnLongClickListener {
        com.lagradost.quicknovel.CommonActivity.showToast("Mark as Read")
        true
    }
            }

            binding.resultSelectionMarkUnread.apply {
    setOnClickListener {
        it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        viewModel.executeBatchMarkRead(false)
    }
    setOnLongClickListener {
        com.lagradost.quicknovel.CommonActivity.showToast("Mark as Unread")
        true
    }
    }
}
}
