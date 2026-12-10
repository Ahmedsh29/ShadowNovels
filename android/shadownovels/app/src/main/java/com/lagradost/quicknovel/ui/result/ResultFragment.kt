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

const val MAX_SYNO_LENGH = 300

class ResultFragment : Fragment() {
    internal lateinit var binding: FragmentResultBinding
    internal val viewModel: ResultViewModel by viewModels()

    internal var novelTabBinding: ResultNovelTabBinding? = null
    internal var chaptersTabBinding: ResultChaptersTabBinding? = null

    internal var chapterAdapter: ChapterAdapter? = null
    internal var modernChapterList: RecyclerView? = null
    internal var defaultChapterList: RecyclerView? = null
    internal var usesModernStyle  = false
    internal var usesDefaultStyle = false

    companion object {
        fun newInstance(url: String, apiName: String, startAction: Int = 0, startChapterUrl: String? = null): Bundle =
            Bundle().apply {
                putString("url", url)
                putString("apiName", apiName)
                putInt("startAction", startAction)
                putString("startChapterUrl", startChapterUrl)
            }
    }

    val repo get() = viewModel.repo

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        usesModernStyle  = requireContext().isModernDetailScreen()
        usesDefaultStyle = requireContext().isDefaultDetailScreen()
        if (!usesModernStyle && !usesDefaultStyle) {
            // Classic ("2") — XML layout
            sharedElementEnterTransition = android.transition.TransitionInflater.from(requireContext())
                .inflateTransition(android.R.transition.move)
            binding = FragmentResultBinding.inflate(inflater, container, false)
            return binding.root
        }
        // Modern ("1") or Default ("0") — Compose
        sharedElementEnterTransition = null
        sharedElementReturnTransition = null
        return ComposeView(requireContext()).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setBackgroundColor(Color.TRANSPARENT)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!usesModernStyle && !usesDefaultStyle) {
            binding.resultHolder.post {
                updateScrollHeight()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val nowModern  = requireContext().isModernDetailScreen()
        val nowDefault = requireContext().isDefaultDetailScreen()
        // Reload the fragment if the user changed the detail screen style in Settings
        if ((nowModern != usesModernStyle || nowDefault != usesDefaultStyle) && isAdded) {
            usesModernStyle  = nowModern
            usesDefaultStyle = nowDefault
            parentFragmentManager.beginTransaction()
                .detach(this)
                .attach(this)
                .commit()
            return
        }
        if (viewModel.isResume) {
            chapterAdapter?.notifyDataSetChanged()
            viewModel.isResume = false
        }
        viewModel.reorderChapters()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (usesModernStyle) {
            setupModernResultScreen(view as ComposeView, savedInstanceState)
            return
        }
        if (usesDefaultStyle) {
            setupDefaultResultScreen(view as ComposeView, savedInstanceState)
            return
        }

        // Expand backdrop to 1.5x screen height so parallax never exposes a gap at the bottom.
        // At 0.25x parallax factor, max upward shift ≈ (contentHeight - screenHeight) * 0.25.
        // Making the backdrop 50% taller than screen guarantees full coverage for typical page lengths.
        view.post {
            val screenHeight = resources.displayMetrics.heightPixels
            val backdropParams = binding.resultBackdropHolder.layoutParams
            backdropParams.height = (screenHeight * 1.5f).toInt()
            binding.resultBackdropHolder.layoutParams = backdropParams
        }

        


        val url = savedInstanceState?.getString("url") ?: arguments?.getString("url") ?: throw NotImplementedError()
        val apiName = savedInstanceState?.getString("apiName") ?: arguments?.getString("apiName") ?: throw NotImplementedError()
        val startAction = savedInstanceState?.getInt("startAction") ?: arguments?.getInt("startAction") ?: 0
        val startChapterUrl = savedInstanceState?.getString("startChapterUrl") ?: arguments?.getString("startChapterUrl")

        binding.resultPoster.transitionName = url

        activity?.window?.decorView?.clearFocus()
        binding.resultTitle.isSelected = true

        binding.resultTitle.setOnClickListener { view ->
            val clipboard = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val clip = android.content.ClipData.newPlainText("Novel Title", binding.resultTitle.text)
            clipboard.setPrimaryClip(clip)
            com.lagradost.quicknovel.CommonActivity.showToast("Title copied to clipboard")
        }
        binding.resultAuthor.setOnClickListener { view ->
            val clipboard = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val clip = android.content.ClipData.newPlainText("Author Name", binding.resultAuthor.text)
            clipboard.setPrimaryClip(clip)
            com.lagradost.quicknovel.CommonActivity.showToast("Author copied to clipboard")
        }

        binding.resultSourceNotice.isVisible = apiName.contains("NovelFull", ignoreCase = true)

        if (viewModel.loadResponse.value == null)
            viewModel.initState(apiName, url)

        var hasTriggeredStart = false
        observe(viewModel.loadResponse) { res ->
            if (res is Resource.Success && !hasTriggeredStart && startAction == 2 && startChapterUrl != null) {
                hasTriggeredStart = true
                val stream = res.value as? StreamResponse
                val chapter = stream?.data?.find { it.url == startChapterUrl }
                if (chapter != null) {
                    viewModel.streamRead(chapter)
                }
            }
        }

        setupResultChromeA(apiName, url)
        setupResultChromeB()
        setupResultChromeC()
    }

    inner class SortAdapter(val sortMethods: Array<SortingMethod>, val onClick: (Int) -> Unit) :
        RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return SortViewHolder(
                SortByItemBinding.inflate(
                    LayoutInflater.from(parent.context),
                    parent,
                    false
                )
            )
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (holder) {
                is SortViewHolder -> {
                    val method = sortMethods[position]
                    val isCurrent =
                        ResultViewModel.sortChapterBy == method.id || ResultViewModel.sortChapterBy == method.inverse
                    val isReverse = ResultViewModel.sortChapterBy == method.inverse

                    holder.binding.sortMethodTitle.setText(method.name)
                    holder.binding.sortMethodCheck.isChecked = isCurrent
                    holder.binding.sortMethodIcon.setImageResource(
                        if (isReverse) R.drawable.ic_baseline_arrow_upward_24 else R.drawable.ic_baseline_arrow_downward_24
                    )
                    holder.binding.sortMethodIcon.isVisible = isCurrent

                    holder.binding.root.setOnClickListener {
                        if (isCurrent) {
                            onClick(if (isReverse) method.id else method.inverse)
                        } else {
                            onClick(method.id)
                        }
                        notifyDataSetChanged()
                    }
                }
            }
        }

        override fun getItemCount(): Int {
            return sortMethods.size
        }

        inner class SortViewHolder(val binding: SortByItemBinding) :
            RecyclerView.ViewHolder(binding.root)
    }
}
