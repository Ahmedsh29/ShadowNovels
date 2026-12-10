package com.lagradost.quicknovel.ui.result
import com.lagradost.quicknovel.generateId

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


internal fun ResultFragment.setupGridView() {
    // Only for recommendations which are removed now, keeping it empty for potential future use or removing if fully unused
}


internal fun ResultFragment.updateScrollHeight() {
    val displayMetrics = resources.displayMetrics
    val parameter = binding.resultViewpager.layoutParams
    val bookmarkHeight = if (binding.resultBookmark.height > 0) binding.resultBookmark.height + 24.toPx else 80.toPx
    parameter.height = displayMetrics.heightPixels - bookmarkHeight - binding.resultTabs.height

    binding.resultViewpager.layoutParams = parameter
}


internal fun ResultFragment.updateTabData() {
    // Compose automatically reacts to LiveData changes inside the ComposeView.
}


internal fun ResultFragment.setupModernResultScreen(composeView: ComposeView, savedInstanceState: Bundle?) {
    val url = savedInstanceState?.getString("url") ?: arguments?.getString("url") ?: throw NotImplementedError()
    val apiName = savedInstanceState?.getString("apiName") ?: arguments?.getString("apiName") ?: throw NotImplementedError()
    val startAction = savedInstanceState?.getInt("startAction") ?: arguments?.getInt("startAction") ?: 0
    val startChapterUrl = savedInstanceState?.getString("startChapterUrl") ?: arguments?.getString("startChapterUrl")

    if (viewModel.loadResponse.value == null) {
        viewModel.initState(apiName, url)
    }

    if (chapterAdapter == null) {
        chapterAdapter = ChapterAdapter(viewModel)
    }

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

    observeNullable(viewModel.chapters) { chaptersList ->
        val chapters = chaptersList ?: emptyList()
        chapterAdapter?.let { adapter ->
            if (chapters.isNotEmpty()) {
                if (adapter.immutableCurrentList != chapters) {
                    if (adapter.immutableCurrentList.isEmpty()) {
                        adapter.submitIncomparableList(chapters)
                    } else {
                        adapter.submitList(chapters)
                    }
                } else {
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    observeNullable(viewModel.duplicateBookmarkState) {
        viewModel.readState.postValue(viewModel.readState.value)
    }

    val backCallback = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            viewModel.setSelectionMode(false)
        }
    }
    requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)
    observe(viewModel.isInSelectionMode) { enabled ->
        backCallback.isEnabled = enabled
    }

    val act = requireActivity()
    composeView.setContent {
        QuickNovelTheme {
            ResultDetailModernScreen(
                viewModel = viewModel,
                apiName = apiName,
                url = url,
                activity = act,
                chapterAdapter = chapterAdapter!!,
                onBack = { act.onBackPressedDispatcher.onBackPressed() },
                onReload = { viewModel.initState(apiName, url) },
                onOpenInBrowser = { viewModel.openInBrowser() },
                onShare = { viewModel.share() },
                onToggleSync = { viewModel.toggleSyncEnabled() },
                onContinueReading = { handleContinueReading() },
                onShowFilterSort = { showFilterBottomSheet(act, null) },
                onScrollToLatestChapter = { scrollModernChaptersToLatest() },
                onScrollToLastRead = { scrollModernChaptersToLastRead() },
                onChapterRecyclerReady = { modernChapterList = it },
            )
        }
    }
}


internal fun ResultFragment.setupDefaultResultScreen(composeView: ComposeView, savedInstanceState: Bundle?) {
    val url = savedInstanceState?.getString("url") ?: arguments?.getString("url") ?: throw NotImplementedError()
    val apiName = savedInstanceState?.getString("apiName") ?: arguments?.getString("apiName") ?: throw NotImplementedError()
    val startAction = savedInstanceState?.getInt("startAction") ?: arguments?.getInt("startAction") ?: 0
    val startChapterUrl = savedInstanceState?.getString("startChapterUrl") ?: arguments?.getString("startChapterUrl")

    if (viewModel.loadResponse.value == null) {
        viewModel.initState(apiName, url)
    }

    if (chapterAdapter == null) {
        chapterAdapter = ChapterAdapter(viewModel)
    }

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

    observeNullable(viewModel.chapters) { chaptersList ->
        val chapters = chaptersList ?: emptyList()
        chapterAdapter?.let { adapter ->
            if (chapters.isNotEmpty()) {
                if (adapter.immutableCurrentList != chapters) {
                    if (adapter.immutableCurrentList.isEmpty()) {
                        adapter.submitIncomparableList(chapters)
                    } else {
                        adapter.submitList(chapters)
                    }
                } else {
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    observeNullable(viewModel.duplicateBookmarkState) {
        viewModel.readState.postValue(viewModel.readState.value)
    }

    val backCallback = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            viewModel.setSelectionMode(false)
        }
    }
    requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)
    observe(viewModel.isInSelectionMode) { enabled ->
        backCallback.isEnabled = enabled
    }

    val act = requireActivity()
    composeView.setContent {
        QuickNovelTheme {
            ResultDetailDefaultScreen(
                viewModel    = viewModel,
                apiName      = apiName,
                url          = url,
                activity     = act,
                chapterAdapter = chapterAdapter!!,
                onBack               = { act.onBackPressedDispatcher.onBackPressed() },
                onReload             = { viewModel.initState(apiName, url) },
                onOpenInBrowser      = { viewModel.openInBrowser() },
                onShare              = { viewModel.share() },
                onToggleSync         = { viewModel.toggleSyncEnabled() },
                onContinueReading    = { handleContinueReading() },
                onShowFilterSort     = { showFilterBottomSheet(act, null) },
                onScrollToLatestChapter = { scrollDefaultChaptersToLatest() },
                onScrollToLastRead      = { scrollDefaultChaptersToLastRead() },
                onChapterRecyclerReady  = { defaultChapterList = it },
            )
        }
    }
}


internal fun ResultFragment.scrollDefaultChaptersToLatest() {
    val list     = defaultChapterList ?: return
    val chapters = viewModel.chapters.value ?: return
    if (chapters.isEmpty()) return
    val sortType = ResultViewModel.sortChapterBy
    val index = if (sortType == com.lagradost.quicknovel.ui.download.REVERSE_CHAPTER_SORT ||
                    sortType == REVERSE_LAST_ACCES_SORT) 0 else chapters.lastIndex
    list.scrollToPosition(index)
}


internal fun ResultFragment.scrollDefaultChaptersToLastRead() {
    val list     = defaultChapterList ?: return
    val chapters = viewModel.chapters.value ?: return
    val name     = (viewModel.loadResponse.value as? Resource.Success)?.value?.name ?: return
    val index    = chapters.indexOfLast { ch ->
        val key = "$name/${chapters.indexOf(ch)}"
        BaseApplication.getKey<Long>(EPUB_CURRENT_POSITION_READ_AT, key) != null
    }
    if (index != -1) {
        list.scrollToPosition(index)
    } else {
        CommonActivity.showToast(activity, "No last read position found")
    }
}


internal fun ResultFragment.handleContinueReading() {
    val streamResponse = (viewModel.loadResponse.value as? Resource.Success)?.value as? StreamResponse ?: return
    val name = streamResponse.name
    val index = streamResponse.data.indexOfLast { ch ->
        val idx = streamResponse.data.indexOf(ch)
        val key = "$name/$idx"
        BaseApplication.getKey<Long>(EPUB_CURRENT_POSITION_READ_AT, key) != null
    }
    if (index != -1 && index < streamResponse.data.size) {
        viewModel.streamRead(streamResponse.data[index])
    } else {
        viewModel.streamRead()
    }
}


internal fun ResultFragment.scrollModernChaptersToLatest() {
    val list = modernChapterList ?: return
    val chapters = viewModel.chapters.value ?: return
    if (chapters.isEmpty()) return
    val sortType = ResultViewModel.sortChapterBy
    val target = if (sortType == REVERSE_CHAPTER_SORT || sortType == REVERSE_LAST_ACCES_SORT) 0 else chapters.size - 1
    list.scrollToPosition(target)
}


internal fun ResultFragment.scrollModernChaptersToLastRead() {
    val list = modernChapterList ?: return
    val chapters = viewModel.chapters.value ?: return
    val name = (viewModel.loadResponse.value as? Resource.Success)?.value.let { it as? StreamResponse }?.name ?: ""
    val index = chapters.indexOfLast { ch ->
        val key = "$name/${chapters.indexOf(ch)}"
        BaseApplication.getKey<Long>(EPUB_CURRENT_POSITION_READ_AT, key) != null
    }
    if (index != -1) {
        list.scrollToPosition(index)
    } else {
        CommonActivity.showToast(activity, "No last read position found")
    }
}


internal fun ResultFragment.onBindingCreated(tabView: View) {
    val binding = ResultNovelTabBinding.bind(tabView)
    novelTabBinding = binding
    
    binding.novelTabComposeView.apply {
        setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            val loadResponse by viewModel.loadResponse.observeAsState()
            val res = (loadResponse as? Resource.Success<LoadResponse>)?.value ?: return@setContent
            
            QuickNovelTheme {
                NovelTabScreen(viewModel, res, requireActivity())
            }
        }
    }
}

internal fun ResultFragment.showFilterBottomSheet(act: android.app.Activity, backgroundView: View?) {
     val bottomSheetDialog = BottomSheetDialog(act, R.style.BottomSheetDrawerTheme)
     val filterBinding = com.lagradost.quicknovel.databinding.ChapterFilterPopupBinding.inflate(act.layoutInflater, null, false)
     bottomSheetDialog.setContentView(filterBinding.root)
     
     val filterTab = filterBinding.filterTabs.newTab().setText(getString(R.string.mainpage_filter))
     val sortTab = filterBinding.filterTabs.newTab().setText(getString(R.string.mainpage_sort_by_button_text))
     filterBinding.filterTabs.addTab(filterTab)
     filterBinding.filterTabs.addTab(sortTab)
     
     filterBinding.filterTabs.addOnTabSelectedListener(object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
         override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab?) {
             filterBinding.filterContent.isVisible = tab?.position == 0
             filterBinding.sortContent.isVisible = tab?.position == 1
         }
         override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab?) = Unit
         override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab?) = Unit
     })
     
     filterBinding.filterBookmarked.isChecked = ResultViewModel.filterChapterByBookmarked
     filterBinding.filterRead.isChecked = ResultViewModel.filterChapterByRead
     filterBinding.filterUnread.isChecked = ResultViewModel.filterChapterByUnread
     filterBinding.filterDownloaded.isChecked = ResultViewModel.filterChapterByDownloads
     
     filterBinding.filterBookmarked.setOnCheckedChangeListener { _, isChecked ->
         ResultViewModel.filterChapterByBookmarked = isChecked
         viewModel.reorderChapters()
     }
     filterBinding.filterRead.setOnCheckedChangeListener { _, isChecked ->
         ResultViewModel.filterChapterByRead = isChecked
         viewModel.reorderChapters()
     }
     filterBinding.filterUnread.setOnCheckedChangeListener { _, isChecked ->
         ResultViewModel.filterChapterByUnread = isChecked
         viewModel.reorderChapters()
     }
     filterBinding.filterDownloaded.setOnCheckedChangeListener { _, isChecked ->
                ResultViewModel.filterChapterByDownloads = isChecked
         viewModel.reorderChapters()
     }
     
     filterBinding.sortContent.adapter = SortAdapter(ResultViewModel.chapterSortingMethods) { methodId ->
         ResultViewModel.sortChapterBy = methodId
         viewModel.reorderChapters()
         // bottomSheetDialog.dismiss()
     }
     filterBinding.sortContent.layoutManager = LinearLayoutManager(act)

     if (backgroundView != null) {
         val behavior = bottomSheetDialog.behavior
         behavior.addBottomSheetCallback(object : com.google.android.material.bottomsheet.BottomSheetBehavior.BottomSheetCallback() {
             override fun onStateChanged(bottomSheet: View, newState: Int) {
                 if (newState == com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_HIDDEN) {
                     DrawerHelper.resetScaling(backgroundView)
                 }
             }
             override fun onSlide(bottomSheet: View, slideOffset: Float) {
                 DrawerHelper.applyScalingAnimation(backgroundView, slideOffset)
             }
         })
     }

     bottomSheetDialog.show()
}



internal fun ResultFragment.showOceanOfPDFDownloadDialog(link: com.lagradost.quicknovel.DownloadLink) {
    val context = context ?: return
    val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(context)
    val frame = android.widget.FrameLayout(context)
    val webView = android.webkit.WebView(context)
    val progressBar = android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal)
    
    webView.settings.apply {
         javaScriptEnabled = true
         domStorageEnabled = true
         databaseEnabled = true
         @Suppress("DEPRECATION")
         mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
    }
    
    progressBar.isIndeterminate = true
    val params = android.widget.FrameLayout.LayoutParams(
        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
    )
    frame.addView(webView)
    frame.addView(progressBar, params)

    webView.webViewClient = object : android.webkit.WebViewClient() {
         override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
              super.onPageFinished(view, url)
              progressBar.visibility = android.view.View.GONE
         }
    }
    
    webView.setDownloadListener { url, _, _, _, _ ->
         activity?.runOnUiThread {
              com.lagradost.quicknovel.CommonActivity.showToast("Download started: $url")
              try {
                   val request = android.app.DownloadManager.Request(android.net.Uri.parse(url))
                   request.setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                   
                   val title = binding.resultTitle.text.toString().replace("[^a-zA-Z0-9]".toRegex(), "_")
                   val ext = if (url.contains(".pdf", ignoreCase = true) || url.contains("type=pdf", ignoreCase = true)) ".pdf" else ".epub"
                   request.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "Epub/${title}${ext}")

                   val downloadManager = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
                   val downloadId = downloadManager.enqueue(request)

                   val res = (viewModel.loadResponse.value as? com.lagradost.quicknovel.mvvm.Resource.Success)?.value as? com.lagradost.quicknovel.EpubResponse
                   if (res != null) {
                        val id = com.lagradost.quicknovel.BookDownloader2Helper.generateId(res.apiName, res.author, res.name)
                        val downloadData = com.lagradost.quicknovel.ui.download.DownloadFragment.DownloadData(
                            source = res.url,
                            name = res.name,
                            author = res.author ?: "",
                            posterUrl = res.posterUrl,
                            rating = res.rating,
                            peopleVoted = res.peopleVoted,
                            views = res.views,
                            synopsis = res.synopsis,
                            tags = res.tags,
                            apiName = res.apiName,
                            lastUpdated = System.currentTimeMillis(),
                            lastDownloaded = System.currentTimeMillis()
                        )
                        com.lagradost.quicknovel.BaseApplication.setKey(com.lagradost.quicknovel.DOWNLOAD_FOLDER, id.toString(), downloadData)
                        com.lagradost.quicknovel.BaseApplication.setKey(com.lagradost.quicknovel.DOWNLOAD_TOTAL, id.toString(), 1)
                        
                        // 1. Force state updates for 1/1 Completed in DownloadManager
                        com.lagradost.quicknovel.BookDownloader2.downloadProgress[id] = com.lagradost.quicknovel.DownloadProgressState(
                             state = com.lagradost.quicknovel.DownloadState.IsDone,
                             progress = 1,
                             downloaded = 1,
                             total = 1,
                             lastUpdatedMs = System.currentTimeMillis(),
                             etaMs = null
                        )
                        com.lagradost.quicknovel.BookDownloader2.downloadProgressChanged.invoke(id to com.lagradost.quicknovel.BookDownloader2.downloadProgress[id]!!)

                        // 2. Trigger memory list sync to DownloadViewModel
                        com.lagradost.quicknovel.BookDownloader2.downloadDataChanged.invoke(id to downloadData)
                   }
              } catch (e: Exception) {
                  com.lagradost.quicknovel.CommonActivity.showToast("Download error")
              }
              dialog.dismiss()
         }
    }

    val postData = link.params.map { "${it.key}=${java.net.URLEncoder.encode(it.value, "UTF-8")}" }.joinToString("&")
    webView.postUrl(link.url, postData.toByteArray())

    dialog.setContentView(frame)
    dialog.show()
}


