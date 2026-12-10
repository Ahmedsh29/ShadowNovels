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



internal fun ResultFragment.setupResultChromeA(apiName: String, url: String) {
    binding.apply {
    activity?.fixPaddingStatusbar(resultInfoHeader)

    if (apiName == "OceanOfPDF") {
        resultContinueReading.visibility = android.view.View.GONE
    }

    // Theme Adaptability adjustments
    val textColor = requireContext().colorFromAttribute(R.attr.textColor)
    // If text is dark (R+G+B < 400), it's Light Theme
    val isLightTheme = (android.graphics.Color.red(textColor) + android.graphics.Color.green(textColor) + android.graphics.Color.blue(textColor)) < 400
            
    val iconTint = if (isLightTheme) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            
    val tintList = android.content.res.ColorStateList.valueOf(iconTint)
    resultBack.imageTintList = tintList
    resultBell.imageTintList = tintList
    resultOpeninbrower.imageTintList = tintList
    resultShare.imageTintList = tintList

    // #F2F2F2 for Light theme fallback absolute backdrops setups
    resultContinueReading.setCardBackgroundColor(android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor(if (isLightTheme) "#F2F2F2" else "#22FFFFFF")))
    resultContinueReading.strokeColor = android.graphics.Color.parseColor(if (isLightTheme) "#E0E0E0" else "#11FFFFFF")
            
    resultBookmark.backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor(if (isLightTheme) "#F2F2F2" else "#22FFFFFF"))
    resultBookmark.strokeColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor(if (isLightTheme) "#E0E0E0" else "#11FFFFFF"))
    resultBookmark.strokeWidth = (1 * (context?.resources?.displayMetrics?.density ?: 1f)).toInt()
            
    resultProviderChip.chipBackgroundColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor(if (isLightTheme) "#F2F2F2" else "#22FFFFFF"))
    resultProviderChip.setTextColor(if (isLightTheme) android.graphics.Color.BLACK else android.graphics.Color.WHITE)

    // ─── MagicAnimator: Premium icon spring presses ──────────────────
    MagicAnimator.applyIconPress(resultBack)
    MagicAnimator.applyIconPress(resultShare)
    MagicAnimator.applyIconPress(resultOpeninbrower)
    MagicAnimator.applyIconPress(resultBell)
    MagicAnimator.applyCardPress(resultContinueReading)
    // ────────────────────────────────────────────────────────────────

    resultReloadConnectionerror.setOnClickListener { viewModel.initState(apiName, url) }
    resultOpeninbrower.setOnClickListener { viewModel.openInBrowser() }
    resultBell.setOnClickListener { viewModel.toggleSyncEnabled() }
    resultReloadConnectionOpenInBrowser.setOnClickListener { viewModel.openInBrowser() }


    resultBack.setOnClickListener { activity?.onBackPressedDispatcher?.onBackPressed() }

    activity?.fixPaddingStatusbar(resultStickyHeader)

    resultContinueReading.setOnClickListener {
        val responseValue = (viewModel.loadResponse.value as? Resource.Success)?.value
        val streamResponse = responseValue as? StreamResponse
        val name = streamResponse?.name ?: ""
                
        val index = streamResponse?.data?.indexOfLast { ch ->
            val idx = streamResponse.data.indexOf(ch)
            val key = "$name/$idx"
            com.lagradost.quicknovel.BaseApplication.getKey<Long>(com.lagradost.quicknovel.EPUB_CURRENT_POSITION_READ_AT, key) != null
        }
                
        if (index != null && index != -1 && index < streamResponse.data.size) {
            viewModel.streamRead(streamResponse.data[index])
        } else {
            viewModel.streamRead()
        }
    }

    resultShare.setOnClickListener { viewModel.share() }

    // MagicAnimator: spring press on chapters FAB
    MagicAnimator.applyIconPress(resultChaptersFab)
    resultChaptersFab.setOnClickListener { view ->
        val act = activity ?: return@setOnClickListener
        val popup = android.widget.ListPopupWindow(act)
        popup.anchorView = view
        popup.isModal = true
                
        val items = listOf("Filter & Sort", "Go to Latest Chapter", "Go to Last Read")
        val adapter = android.widget.ArrayAdapter(
            act,
            android.R.layout.simple_list_item_1,
            items
        )
        popup.setAdapter(adapter)
                
        popup.setBackgroundDrawable(androidx.core.content.ContextCompat.getDrawable(act, R.drawable.spatial_glass_card))
        popup.width = 220.toPx // set appropriate width (e.g., 220dp)
                
        popup.setOnItemClickListener { _, _, position, _ ->
            when (items[position]) {
                "Filter & Sort" -> showFilterBottomSheet(act, binding.resultMainscroll)
                "Go to Latest Chapter" -> chaptersTabBinding?.chapterList?.let { list ->
                     val chapters = viewModel.chapters.value ?: return@setOnItemClickListener
                     if (chapters.isNotEmpty()) {
                          val sortType = ResultViewModel.sortChapterBy
                          val target = if (sortType == REVERSE_CHAPTER_SORT || sortType == REVERSE_LAST_ACCES_SORT) 0 else chapters.size - 1
                          list.scrollToPosition(target)
                     }
                }
                "Go to Last Read" -> chaptersTabBinding?.chapterList?.let { list ->
                     val chapters = viewModel.chapters.value ?: return@setOnItemClickListener
                     val responseValue = (viewModel.loadResponse.value as? Resource.Success)?.value
                     val name = (responseValue as? StreamResponse)?.name ?: ""
                     val index = chapters.indexOfLast { ch ->
                          val key = "$name/${chapters.indexOf(ch)}"
                          BaseApplication.getKey<Long>(EPUB_CURRENT_POSITION_READ_AT, key) != null
                     }
                     if (index != -1) {
                          list.scrollToPosition(index)
                     } else {
                          com.lagradost.quicknovel.CommonActivity.showToast(act, "No last read position found")
                     }
                }
            }
            popup.dismiss()
        }
        popup.show()
    }


    androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(resultChaptersFab) { view, insets ->
        val systemBars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val params = view.layoutParams as androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams
        val baseMargin = (16 * (context?.resources?.displayMetrics?.density ?: 1f)).toInt()
        params.bottomMargin = systemBars.bottom + baseMargin
        params.rightMargin = systemBars.right + baseMargin
        view.layoutParams = params
        insets
    }

    // Using indices 0 (Novel) and 3 (Chapters) for tabIds to maintain existing mapping but filter to only two tabs
    resultViewpager.offscreenPageLimit = 2
    resultViewpager.adapter = ResultFragmentAdapter(
        tabIds = listOf(0, 3),
        bindingGetter = { tabView, tabId ->
            when (tabId) {
                0 -> {
                    onBindingCreated(tabView)
                    updateTabData()
                }
                3 -> {
                    chaptersTabBinding = ResultChaptersTabBinding.bind(tabView)
                    chaptersTabBinding?.apply {
                        if (chapterAdapter == null) {
                            chapterAdapter = ChapterAdapter(viewModel)
                        }
                        if (chapterList.adapter != chapterAdapter) {
                            chapterList.adapter = chapterAdapter
                        }
                        chapterList.setHasFixedSize(true) // Optimize fastscroll lag
                                
                        viewModel.chapters.value?.let { chapters ->
                            if (chapters.size > 300) {
                                chapterAdapter?.submitIncomparableList(chapters)
                            } else {
                                chapterAdapter?.submitList(chapters)
                            }
                        }
                    }
                    updateTabData()
                }
            }
        }
    )

    TabLayoutMediator(resultTabs, resultViewpager) { tab, position ->
        tab.text = when (position) {
            0 -> getString(R.string.novel)
            1 -> getString(R.string.read_action_chapters)
            else -> ""
        }
    }.attach()

    resultViewpager.registerOnPageChangeCallback(object : androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback() {
        override fun onPageSelected(position: Int) {
            // Map positions: 0 -> 0 (Novel), 1 -> 3 (Chapters)
            val tabId = if (position == 0) 0 else 3
            viewModel.switchTab(position, tabId)
                    
            // Toggle parent Chapters FAB visibility
            binding.resultChaptersFab.isVisible = position == 1
        }
    })
    }
}

internal fun ResultFragment.setupResultChromeB() {
    binding.apply {
    // MagicAnimator: spring press on bookmark button
    MagicAnimator.applyCardPress(resultBookmark)
    resultBookmark.setOnClickListener { view ->
        view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        val context = view.context ?: return@setOnClickListener
        val json = com.lagradost.quicknovel.BaseApplication.getKey<String>(com.lagradost.quicknovel.DOWNLOAD_SETTINGS, "CUSTOM_CATEGORIES", "[]") ?: "[]"
        val mapper = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper()
            .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        val customCats = try { mapper.readValue(json, object : com.fasterxml.jackson.core.type.TypeReference<List<com.lagradost.quicknovel.ui.download.CategoryItem>>() {}) } catch(t: Throwable) { emptyList<com.lagradost.quicknovel.ui.download.CategoryItem>() }
                
        val orderJson = com.lagradost.quicknovel.BaseApplication.getKey<String>(com.lagradost.quicknovel.DOWNLOAD_SETTINGS, "CATEGORIES_ORDER", "[]") ?: "[]"
        val order = try { mapper.readValue(orderJson, object : com.fasterxml.jackson.core.type.TypeReference<List<Int>>() {}) } catch(t: Throwable) { emptyList<Int>() }

        val allCats = com.lagradost.quicknovel.ui.download.DownloadViewModel.systemCategories + customCats
        val sortedCats = if (order.isNotEmpty()) {
            allCats.sortedBy { order.indexOf(it.id).takeIf { idx -> idx >= 0 } ?: Int.MAX_VALUE }
        } else {
            allCats
        }

        val menuItems = mutableListOf<Pair<Int, Any>>()
        sortedCats.forEach { cat ->
             menuItems.add(cat.id to (cat.stringRes ?: cat.name))
        }

        // Add Unbookmark option if already bookmarked
        val currentState = com.lagradost.quicknovel.BaseApplication.getKey<Int>(com.lagradost.quicknovel.RESULT_BOOKMARK_STATE, viewModel.id.value.toString()) ?: -1
        if (currentState != -1) {
             menuItems.add(-1 to "Unbookmark")
        }

        val popup = android.widget.ListPopupWindow(context)
        popup.anchorView = view
        popup.isModal = true
                
        val adapter = object : android.widget.ArrayAdapter<Pair<Int, Any>>(
            context, 
            android.R.layout.simple_list_item_1, 
            menuItems
        ) {
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                val v = super.getView(position, convertView, parent) as android.widget.TextView
                val pair = menuItems[position]
                val title = pair.second
                if (title is Int) {
                    v.setText(title)
                } else {
                    v.setText(title as CharSequence)
                }
                        
                if (pair.first == currentState) {
                     val checkIcon = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_check_24)?.mutate()?.apply {
                         val typedValue = android.util.TypedValue()
                         context.theme.resolveAttribute(android.R.attr.textColorPrimary, typedValue, true)
                         setTint(typedValue.data)
                     }
                    v.setCompoundDrawablesWithIntrinsicBounds(checkIcon, null, null, null)
                } else {
                    v.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null)
                }
                return v
            }
        }
        popup.setAdapter(adapter)
        popup.setBackgroundDrawable(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.spatial_glass_card))
        popup.width = 200.toPx
                
        popup.setOnItemClickListener { _, _, position, _ ->
            viewModel.bookmark(menuItems[position].first)
            // MagicAnimator: pop pulse feedback when bookmarked
            MagicAnimator.popPulse(resultBookmark)
            popup.dismiss()
        }
        popup.show()
    }
            }

            observe(viewModel.loadResponse) { newState(it) }

            observe(viewModel.currentTabIndex) { pos ->
    binding.resultViewpager.setCurrentItem(pos, true)
            }

            observe(viewModel.currentTabPosition) { pos ->
    if (binding.resultTabs.selectedTabPosition != pos) {
        binding.resultTabs.selectTab(binding.resultTabs.getTabAt(pos))
    }
            }

            observe(viewModel.readState) { state ->
    val context = context ?: return@observe
    val currentStateId = com.lagradost.quicknovel.BaseApplication.getKey<Int>(com.lagradost.quicknovel.RESULT_BOOKMARK_STATE, viewModel.loadId.toString()) ?: -1
    val duplicateState = viewModel.duplicateBookmarkState.value
            
    var title = getString(R.string.bookmark)
    var hasBookmark = false

    if (currentStateId != -1) {
        // Bookmarked in THIS provider
        val systemCat = com.lagradost.quicknovel.ui.download.DownloadViewModel.systemCategories.find { it.id == currentStateId }
        if (systemCat != null) {
            title = getString(systemCat.stringRes ?: R.string.bookmark)
            hasBookmark = true
        } else {
            val json = com.lagradost.quicknovel.BaseApplication.getKey<String>(com.lagradost.quicknovel.DOWNLOAD_SETTINGS, "CUSTOM_CATEGORIES", "[]") ?: "[]"
            val mapper = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper()
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            val customCats = try { mapper.readValue(json, object : com.fasterxml.jackson.core.type.TypeReference<List<com.lagradost.quicknovel.ui.download.CategoryItem>>() {}) } catch(t: Throwable) { emptyList() }
            val customCat = customCats.find { it.id == currentStateId }
            if (customCat != null) {
                title = customCat.name
                hasBookmark = true
            }
        }
    } else if (duplicateState != null) {
        // Bookmarked in ANOTHER provider
        val systemCat = com.lagradost.quicknovel.ui.download.DownloadViewModel.systemCategories.find { it.id == duplicateState }
        title = if (systemCat != null) {
            "In Library (${getString(systemCat.stringRes ?: R.string.bookmark)})"
        } else {
            val json = com.lagradost.quicknovel.BaseApplication.getKey<String>(com.lagradost.quicknovel.DOWNLOAD_SETTINGS, "CUSTOM_CATEGORIES", "[]") ?: "[]"
            val mapper = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper()
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            val customCats = try { mapper.readValue(json, object : com.fasterxml.jackson.core.type.TypeReference<List<com.lagradost.quicknovel.ui.download.CategoryItem>>() {}) } catch(t: Throwable) { emptyList() }
            val customCat = customCats.find { it.id == duplicateState }
            if (customCat != null) {
                "In Library (${customCat.name})"
            } else {
                "In Library"
            }
        }
        hasBookmark = true // Fill icon
    }

    binding.resultBookmark.text = title
    binding.resultBookmark.setIconResource(
        if (!hasBookmark) R.drawable.ic_baseline_bookmark_border_24 else R.drawable.ic_baseline_bookmark_24
    )
    binding.resultBookmark.iconGravity = com.google.android.material.button.MaterialButton.ICON_GRAVITY_TEXT_START
            }

            observe(viewModel.isSyncEnabledDisplay) { isEnabled ->
    binding.resultBell.setImageResource(
        if (isEnabled) R.drawable.ic_baseline_notifications_active_24 else R.drawable.ic_baseline_notifications_none_24
    )
            }

            observeNullable(viewModel.userNote) { note ->
            }

            observeNullable(viewModel.duplicateBookmarkState) {
    // Force a refresh of the bookmark UI logic
    viewModel.readState.postValue(viewModel.readState.value)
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

    val streamResponse = (viewModel.loadResponse.value as? Resource.Success)?.value as? StreamResponse
    if (streamResponse != null && chapters.isNotEmpty()) {
        val total = chapters.size
        val readCount = chapters.count { viewModel.hasReadChapter(it) }
        val name = streamResponse.name
        val lastReadIndex = chapters.indexOfLast { ch ->
            val idx = viewModel.chapterIndex(ch) ?: -1
            if (idx == -1) return@indexOfLast false
            val key = "$name/$idx"
            com.lagradost.quicknovel.BaseApplication.getKey<Long>(com.lagradost.quicknovel.EPUB_CURRENT_POSITION_READ_AT, key) != null
        }
        binding.resultContinueText.text = if (lastReadIndex != -1) "Continue Chapter ${lastReadIndex + 1}" else "Start Reading"
    }
            }

            observe(viewModel.downloadState) { progressState ->
            }

            binding.resultMainscroll.setOnScrollChangeListener { v: NestedScrollView, _, scrollY, _, oldScrollY ->
    // Gentle parallax: backdrop moves at 0.25x speed so it always fills the screen
    binding.resultBackdropHolder.translationY = -scrollY * 0.25f
            
    // Removed reviewsFab alpha logic since it's gone
            
    val scrollFade = maxOf(0f, 1 - scrollY / 170.toPx.toFloat())
    binding.resultInfoHeader.apply {
        alpha = scrollFade
        scaleX = 0.95f + scrollFade * 0.05f
        scaleY = 0.95f + scrollFade * 0.05f
    }

    // resultBack is disabled from fading out to stay in the TopAppBar
    binding.resultBack.apply {
        alpha = 1f
        isEnabled = true
    }

    val stickyFade = minOf(1f, scrollY / 170.toPx.toFloat())
    binding.resultStickyTitle.alpha = stickyFade

    /*val dy = scrollY - oldScrollY
    if (dy > 0) {
        val max = (v.getChildAt(0).measuredHeight - v.measuredHeight)
        if (scrollY >= max) {
            viewModel.loadMoreReviews()
        }
    }*/
            }
    }
