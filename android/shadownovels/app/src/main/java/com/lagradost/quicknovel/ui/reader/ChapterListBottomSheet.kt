package com.lagradost.quicknovel.ui.reader

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import android.view.Gravity
import android.widget.FrameLayout
import com.google.android.material.color.MaterialColors
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ReadActivity2
import com.lagradost.quicknovel.seekToChapter
import com.lagradost.quicknovel.showLibraryChapterSearch
import com.lagradost.quicknovel.ui.theme.QuickNovelTheme
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.util.DrawerHelper
import kotlinx.coroutines.launch

class ChapterListBottomSheet : BottomSheetDialogFragment() {
    companion object {
        private const val ARG_TITLES = "arg_titles"
        private const val ARG_CURRENT = "arg_current"
        private const val ARG_BG_ID = "arg_bg_id"

        fun newInstance(
            titles: ArrayList<String>,
            currentIndex: Int,
            backgroundViewId: Int
        ): ChapterListBottomSheet {
            return ChapterListBottomSheet().apply {
                arguments = Bundle().apply {
                    putStringArrayList(ARG_TITLES, titles)
                    putInt(ARG_CURRENT, currentIndex)
                    putInt(ARG_BG_ID, backgroundViewId)
                }
            }
        }
    }

    private var onChapterSelectedListener: ((Int) -> Unit)? = null
    private var onSearchAllBooksListener: (() -> Unit)? = null

    fun setOnChapterSelectedListener(listener: (Int) -> Unit) {
        onChapterSelectedListener = listener
    }

    fun setOnSearchAllBooksListener(listener: () -> Unit) {
        onSearchAllBooksListener = listener
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val titles = arguments?.getStringArrayList(ARG_TITLES) ?: arrayListOf()
        val currentIndex = arguments?.getInt(ARG_CURRENT) ?: -1

        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                QuickNovelTheme {
                    ChapterSelectionCompose(
                        titles = titles,
                        currentIndex = currentIndex,
                        onChapterSelected = { index ->
                            onChapterSelectedListener?.invoke(index)
                            dismiss()
                        },
                        onSearchAllBooks = {
                            onSearchAllBooksListener?.invoke()
                            dismiss()
                        }
                    )
                }
            }
        }.also { view ->
            view.setViewTreeLifecycleOwner(viewLifecycleOwner)
            view.setViewTreeViewModelStoreOwner(this)
            view.setViewTreeSavedStateRegistryOwner(this)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupScaling()
    }

    private fun setupScaling() {
        val bgId = arguments?.getInt(ARG_BG_ID) ?: return
        if (bgId == 0) return
        val backgroundView = activity?.findViewById<View>(bgId) ?: return

        val dialog = dialog as? BottomSheetDialog ?: return
        val behavior = dialog.behavior

        behavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                if (newState == BottomSheetBehavior.STATE_HIDDEN || newState == BottomSheetBehavior.STATE_COLLAPSED) {
                    DrawerHelper.resetScaling(backgroundView)
                }
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                DrawerHelper.applyScalingAnimation(backgroundView, slideOffset)
            }
        })
    }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        super.onDismiss(dialog)
        val bgId = arguments?.getInt(ARG_BG_ID) ?: return
        if (bgId == 0) return
        val backgroundView = activity?.findViewById<View>(bgId) ?: return
        DrawerHelper.resetScaling(backgroundView)
    }

    override fun getTheme(): Int {
        return R.style.BottomSheetDrawerTheme
    }
}

const val CHAPTER_PANE_WIDTH_DP = 340

/** Wide-window threshold for the adaptive chapter pane (spec #52). */
fun ReadActivity2.isWideReader(): Boolean =
    resources.configuration.screenWidthDp >= 600

/**
 * Persistent left chapter pane for wide windows (spec #52): hosts the same
 * ChapterSelectionCompose as the bottom sheet, shifting the reader layout
 * right by the pane width. Narrow windows keep the bottom sheet.
 */
fun ReadActivity2.showChapterPane(titles: ArrayList<String>, currentIndex: Int) {
    val paneWidthPx = (CHAPTER_PANE_WIDTH_DP * resources.displayMetrics.density).toInt()
    var pane = chapterPaneView
    if (pane == null) {
        pane = FrameLayout(this).apply {
            id = View.generateViewId()
            layoutParams = FrameLayout.LayoutParams(
                paneWidthPx,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.START
            )
            setBackgroundColor(
                MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface)
            )
            elevation = 12f
        }
        chapterPaneView = pane
        binding.readerContainer.addView(pane)
    }
    pane.removeAllViews()
    val compose = ComposeView(this).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            QuickNovelTheme {
                ChapterSelectionCompose(
                    titles = titles,
                    currentIndex = currentIndex,
                    onChapterSelected = { index ->
                        viewModel.seekToChapter(index)
                        // Wide: stay open and refresh the highlighted row.
                        if (isWideReader()) showChapterPane(titles, index) else hideChapterPane()
                    },
                    onSearchAllBooks = {
                        showLibraryChapterSearch()
                        if (!isWideReader()) hideChapterPane()
                    }
                )
            }
        }
    }
    compose.setViewTreeLifecycleOwner(this)
    compose.setViewTreeViewModelStoreOwner(this)
    compose.setViewTreeSavedStateRegistryOwner(this)
    pane.addView(compose)
    pane.visibility = View.VISIBLE
    applyChapterPaneMargin()
}

fun ReadActivity2.hideChapterPane() {
    chapterPaneView?.visibility = View.GONE
    applyChapterPaneMargin()
}

fun ReadActivity2.applyChapterPaneMargin() {
    val layout = binding.readNormalLayout
    val lp = layout.layoutParams as? ViewGroup.MarginLayoutParams ?: return
    val paneVisible = chapterPaneView?.visibility == View.VISIBLE
    val target = if (paneVisible) {
        (CHAPTER_PANE_WIDTH_DP * resources.displayMetrics.density).toInt()
    } else {
        0
    }
    if (lp.leftMargin != target) {
        lp.leftMargin = target
        layout.layoutParams = lp
    }
}

@Composable
fun ChapterSelectionCompose(
    titles: List<String>,
    currentIndex: Int,
    onChapterSelected: (Int) -> Unit,
    onSearchAllBooks: () -> Unit = {}
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredChapters = remember(searchQuery, titles) {
        titles.mapIndexed { index, title -> index to title }
            .filter { (_, title) -> title.contains(searchQuery, ignoreCase = true) }
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val currentFilteredIndex = remember(filteredChapters, currentIndex) {
        filteredChapters.indexOfFirst { it.first == currentIndex }
    }
    val currentVisible = currentFilteredIndex >= 0 &&
        listState.layoutInfo.visibleItemsInfo.any { it.index == currentFilteredIndex }

    // Auto-scroll to current chapter on load
    LaunchedEffect(currentIndex) {
        if (currentIndex >= 0 && currentIndex < titles.size) {
            val matchingFilteredIndex = filteredChapters.indexOfFirst { it.first == currentIndex }
            if (matchingFilteredIndex >= 0) {
                coroutineScope.launch {
                    listState.scrollToItem(matchingFilteredIndex)
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.75f) // Limit sheet height beautifully to 75%
            .padding(16.dp)
    ) {
        // Drag handle indicator
        Box(
            modifier = Modifier
                .width(40.dp)
                .height(4.dp)
                .align(Alignment.CenterHorizontally)
                .glassCard(shape = RoundedCornerShape(12.dp))
        )
        Spacer(modifier = Modifier.height(16.dp))

        // Header & Search
        Text(
            text = stringResource(R.string.select_chapter),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        // Custom Glassmorphism Search Bar
        TextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search chapters...", color = MaterialTheme.colorScheme.onSurfaceVariant) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_baseline_search_24),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_sharp_clear_24),
                            contentDescription = "Clear",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            modifier = Modifier
                .fillMaxWidth()
                .glassCard(shape = RoundedCornerShape(12.dp))
                .padding(horizontal = 4.dp)
        )

        if (currentFilteredIndex >= 0 && !currentVisible) {
            TextButton(
                onClick = { coroutineScope.launch { listState.animateScrollToItem(currentFilteredIndex) } },
                modifier = Modifier.align(Alignment.End)
            ) {
                Text("Jump to current chapter")
            }
        }

        TextButton(onClick = onSearchAllBooks) {
            Text("Search across all books…")
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Chapters List
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(filteredChapters) { _, (origIndex, title) ->
                val isSelected = origIndex == currentIndex
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassCard(
                            shape = RoundedCornerShape(12.dp),
                            backgroundColor = if (isSelected) MaterialTheme.colorScheme.surfaceVariant else null,
                            strokeColor = if (isSelected) MaterialTheme.colorScheme.onSurfaceVariant else null,
                            strokeWidth = if (isSelected) 1.5.dp else 1.dp
                        )
                        .clickable { onChapterSelected(origIndex) }
                        .padding(16.dp)
                ) {
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
