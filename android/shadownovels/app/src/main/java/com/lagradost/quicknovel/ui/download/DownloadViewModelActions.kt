package com.lagradost.quicknovel.ui.download
import com.lagradost.quicknovel.deleteNovel

import android.content.DialogInterface
import androidx.annotation.StringRes
import androidx.annotation.WorkerThread
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asLiveData
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.lagradost.quicknovel.APIRepository
import com.lagradost.quicknovel.BaseApplication.Companion.context
import com.lagradost.quicknovel.BaseApplication.Companion.getKey
import com.lagradost.quicknovel.BaseApplication.Companion.getKeys
import com.lagradost.quicknovel.BaseApplication.Companion.removeKey
import com.lagradost.quicknovel.BaseApplication.Companion.setKey
import com.lagradost.quicknovel.BookDownloader2
import com.lagradost.quicknovel.BookDownloader2.currentDownloads
import com.lagradost.quicknovel.BookDownloader2.currentDownloadsMutex
import com.lagradost.quicknovel.BookDownloader2.downloadDataRefreshed
import com.lagradost.quicknovel.BookDownloader2.downloadInfoMutex
import com.lagradost.quicknovel.BookDownloader2.downloadProgress
import com.lagradost.quicknovel.BookDownloader2.downloadProgressChanged
import com.lagradost.quicknovel.BookDownloader2.downloadRemoved
import com.lagradost.quicknovel.BookDownloader2Helper
import com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE_PDF
import com.lagradost.quicknovel.CURRENT_TAB
import com.lagradost.quicknovel.CommonActivity.activity
import com.lagradost.quicknovel.DOWNLOAD_EPUB_LAST_ACCESS
import com.lagradost.quicknovel.DOWNLOAD_EPUB_SIZE
import com.lagradost.quicknovel.DOWNLOAD_NORMAL_SORTING_METHOD
import com.lagradost.quicknovel.DOWNLOAD_SETTINGS
import com.lagradost.quicknovel.DOWNLOAD_SORTING_METHOD
import com.lagradost.quicknovel.DownloadActionType
import com.lagradost.quicknovel.DownloadFileWorkManager
import com.lagradost.quicknovel.DownloadFileWorkManager.Companion.viewModel
import com.lagradost.quicknovel.DownloadProgressState
import com.lagradost.quicknovel.DownloadState
import com.lagradost.quicknovel.MainActivity
import com.lagradost.quicknovel.MainActivity.Companion.loadResult
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.RESULT_BOOKMARK
import com.lagradost.quicknovel.RESULT_BOOKMARK_STATE
import com.lagradost.quicknovel.StreamResponse
import com.lagradost.quicknovel.mvvm.Resource
import com.lagradost.quicknovel.mvvm.launchSafe
import com.lagradost.quicknovel.mvvm.logError
import com.lagradost.quicknovel.ui.ReadType
import com.lagradost.quicknovel.util.Apis.Companion.getApiFromNameOrNull
import com.lagradost.quicknovel.util.Coroutines.ioSafe
import com.lagradost.quicknovel.util.ResultCached
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import me.xdrop.fuzzywuzzy.FuzzySearch
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.collections.set
import kotlin.coroutines.cancellation.CancellationException


internal fun DownloadViewModel.showMetadata(card: DownloadFragment.DownloadDataLoaded) {
    MainActivity.loadPreviewPage(card)
}


internal fun DownloadViewModel.showBookOptions(card: DownloadFragment.DownloadDataLoaded) {
    val act = activity ?: return
    val options = arrayOf("Edit name", "Change cover", "Move to category", "Details", "Delete")
    com.google.android.material.dialog.MaterialAlertDialogBuilder(act)
        .setTitle(card.name)
        .setItems(options) { _, which ->
            when (which) {
                0 -> renameBookAlert(card)
                1 -> MainActivity.pickCoverFor(card)
                2 -> showCategoryPicker(card.id)
                3 -> showMetadata(card)
                4 -> deleteAlert(card)
            }
        }
        .show()
}

internal fun DownloadViewModel.showBookOptions(card: ResultCached) {
    val act = activity ?: return
    val options = arrayOf("Move to category", "Details", "Remove from category")
    com.google.android.material.dialog.MaterialAlertDialogBuilder(act)
        .setTitle(card.name)
        .setItems(options) { _, which ->
            when (which) {
                0 -> showCategoryPicker(card.id)
                1 -> showMetadata(card)
                2 -> delete(card)
            }
        }
        .show()
}

/**
 * Category picker for shelf labels (Reading / On-Hold / …): assigns the
 * book's bookmarkType directly from the shelf, mirroring the detail-page
 * dropdown prefs writes. "None" clears the category.
 */
internal fun DownloadViewModel.showCategoryPicker(cardId: Int) {
    val act = activity ?: return
    ioSafe {
        val currentType = dao.getById(cardId)?.bookmarkType
        withContext(kotlinx.coroutines.Dispatchers.Main) {
            val cats = readList
            val labels = cats.map { it.name } + "None"
            val checkedIdx = cats.indexOfFirst { it.id == currentType }
            val checked = if (checkedIdx >= 0) checkedIdx else labels.lastIndex
            com.google.android.material.dialog.MaterialAlertDialogBuilder(act)
                .setTitle("Move to category")
                .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                    val newType = if (which == labels.lastIndex) null else cats[which].id
                    val newLabel = labels[which]
                    ioSafe {
                        dao.updateBookmarkType(cardId, newType)
                        if (newType == null) {
                            removeKey(RESULT_BOOKMARK_STATE, cardId.toString())
                            removeKey(RESULT_BOOKMARK, cardId.toString())
                        } else {
                            setKey(RESULT_BOOKMARK_STATE, cardId.toString(), newType)
                        }
                        loadAllData(false)
                    }
                    android.widget.Toast.makeText(
                        act,
                        if (newType == null) "Removed from category" else "Moved to $newLabel",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }
}


internal fun DownloadViewModel.importEpub() {
    MainActivity.importEpub()
}


internal fun DownloadViewModel.showMetadata(card: ResultCached) {
    MainActivity.loadPreviewPage(card)
}


internal fun DownloadViewModel.load(card: DownloadFragment.DownloadDataLoaded) {
    loadResult(card.source, card.apiName)
}


internal fun DownloadViewModel.deleteAlert(card: ResultCached) {
    val dialogClickListener =
        DialogInterface.OnClickListener { _, which ->
            when (which) {
                DialogInterface.BUTTON_POSITIVE -> {
                    delete(card)
                }

                DialogInterface.BUTTON_NEGATIVE -> {
                }
            }
        }
    val act = activity ?: return
    val builder: AlertDialog.Builder = AlertDialog.Builder(act)
    builder.setMessage(act.getString(R.string.permanently_delete_format).format(card.name))
        .setTitle(R.string.delete)
        .setPositiveButton(R.string.delete, dialogClickListener)
        .setNegativeButton(R.string.cancel, dialogClickListener)
        .show()
}


internal fun DownloadViewModel.delete(card: ResultCached) {
    ioSafe {
        dao.updateBookmarkType(card.id, null)
        removeKey(RESULT_BOOKMARK_STATE, card.id.toString())
        removeKey(RESULT_BOOKMARK, card.id.toString())
        loadAllData(false)
    }
}


internal fun DownloadViewModel.deleteAlert(card: DownloadFragment.DownloadDataLoaded) {
    val dialogClickListener =
        DialogInterface.OnClickListener { _, which ->
            when (which) {
                DialogInterface.BUTTON_POSITIVE -> {
                    delete(card)
                }

                DialogInterface.BUTTON_NEGATIVE -> {
                }
            }
        }
    val act = activity ?: return
    val builder: AlertDialog.Builder = AlertDialog.Builder(act)
    builder.setMessage(act.getString(R.string.permanently_delete_format).format(card.name))
        .setTitle(R.string.delete)
        .setPositiveButton(R.string.delete, dialogClickListener)
        .setNegativeButton(R.string.cancel, dialogClickListener)
        .show()
}


internal fun DownloadViewModel.delete(card: DownloadFragment.DownloadDataLoaded) {
    ioSafe {
        BookDownloader2.deleteNovel(card.author, card.name, card.apiName, card.id)
        loadAllData(false)
    }
}


internal fun DownloadViewModel.resortAllData(): Job = viewModelScope.launch(Dispatchers.Default) {
    val data = _pages.value ?: return@launch
    if (data.isEmpty()) return@launch

    val list = data.mapIndexed { index, page ->
        if (index == 0) {
            val sorted = sortArray(ArrayList(page.unsortedItems.map { (it as DownloadFragment.DownloadDataLoaded).copy() }))
            page.copy(items = sorted, hash = page.title.hashCode() * 31 + sorted.hashCode())
        } else {
            val sorted = sortNormalArray(ArrayList(page.unsortedItems.map { (it as ResultCached).copy() }))
            page.copy(items = sorted, hash = page.title.hashCode() * 31 + sorted.hashCode())
        }
    }
    _pages.postValue(list)
}

/**
 * Smart shelves (spec #56 / backlog #22): extra pages after the category
 * pages — Longest, Most highlighted, Recently finished — built from the
 * downloaded-cards facts. Pages appear only when non-empty. Finished =
 * download progress complete or marked Completed; highlight counts match
 * records by canonical hash id or book name.
 */
internal suspend fun DownloadViewModel.buildSmartPages(
    cards: List<DownloadFragment.DownloadDataLoaded>,
): List<Page> = withContext(Dispatchers.IO) {
    val ctx = context ?: return@withContext emptyList()
    val hlRecs = com.lagradost.quicknovel.shadowsync.HighlightSync
        .loadLocal(ctx).values.filter { !it.deleted }
    val facts = cards.map { card ->
        val novel = dao.getById(card.id)
        val hashId = novel?.let { com.lagradost.quicknovel.shadowsync.ShadowSync.localHashId(ctx, it) }
        val highlights = hlRecs.count { it.bookId == hashId || it.name == card.name }
        val chapters = maxOf(card.downloadedTotal.toInt(), card.readCount)
        val finished = (card.downloadedTotal > 0 && card.downloadedCount >= card.downloadedTotal) ||
            novel?.bookmarkType == ReadType.COMPLETED.prefValue
        SmartBookFacts(
            id = card.id,
            name = card.name,
            chapters = chapters,
            highlights = highlights,
            finished = finished,
            lastAccess = getKey<Long>(DOWNLOAD_EPUB_LAST_ACCESS, card.id.toString(), 0) ?: 0L,
        )
    }
    val byId = cards.associateBy { it.id }
    val factsById = facts.associateBy { it.id }
    fun page(title: String, ids: List<Int>): Page? {
        if (ids.isEmpty()) return null
        val items = ids.mapNotNull { id ->
            val c = byId[id] ?: return@mapNotNull null
            ResultCached(
                source = c.source,
                name = c.name,
                apiName = c.apiName,
                id = c.id,
                author = c.author,
                poster = c.posterUrl,
                tags = c.tags,
                rating = c.rating,
                totalChapters = factsById[id]?.chapters ?: 0,
                cachedTime = c.lastDownloaded ?: 0,
                synopsis = c.synopsis,
            )
        }
        if (items.isEmpty()) return null
        return Page(
            title = title,
            unsortedItems = ArrayList(items),
            items = items,
            hash = title.hashCode() * 31 + items.hashCode(),
        )
    }
    listOfNotNull(
        page("Longest", longestBooks(facts)),
        page("Most highlighted", mostHighlighted(facts)),
        page("Recently finished", recentlyFinished(facts)),
    )
}

// QN-Enhanced: Background data loading from Room SSOT with native SQLite sorting/filtering

internal fun DownloadViewModel.loadAllData(refreshAll: Boolean) = viewModelScope.launch(Dispatchers.Default) {
    if (refreshAll) fetchAllData(false)
    val mapping: HashMap<Int, ArrayList<ResultCached>> = hashMapOf()
    val currentCategories = readList
    for (cat in currentCategories) {
        mapping[cat.id] = arrayListOf()
    }

    val newSortingMethod = getKey(DOWNLOAD_SETTINGS, DOWNLOAD_NORMAL_SORTING_METHOD) ?: DEFAULT_SORT

    // Fetch sorted/filtered subset natively from Room to support 10k+ books efficiently
    val bookmarks = withContext(Dispatchers.IO) {
        if (activeQuery.isNotBlank()) {
            val queryPattern = "%${activeQuery}%"
            dao.getBookmarksFiltered(queryPattern)
        } else {
            when (newSortingMethod) {
                ALPHA_SORT -> dao.getBookmarksSortedAlphabetical()
                REVERSE_ALPHA_SORT -> dao.getBookmarksSortedAlphabeticalDesc()
                LAST_UPDATED_SORT -> dao.getBookmarksSortedLastDownloaded()
                REVERSE_LAST_UPDATED_SORT -> dao.getBookmarksSortedLastDownloadedAsc()
                else -> dao.getAllBookmarksAsFlow().first()
            }
        }
    }

    for (novel in bookmarks) {
        val type = novel.bookmarkType ?: continue
        val cached = ResultCached(
            source = novel.source,
            name = novel.name,
            apiName = novel.apiName,
            id = novel.id,
            author = novel.author,
            poster = novel.posterUrl,
            tags = novel.tags,
            rating = novel.rating,
            totalChapters = novel.downloadTotal?.toInt() ?: 0,
            cachedTime = novel.lastDownloaded ?: 0,
            synopsis = novel.synopsis,
        )
        if (mapping.containsKey(type)) {
            mapping[type]?.add(cached)
        }
    }

    val pages = mutableListOf<Page>()
    
    // Load Downloaded Cards (Index 0)
    val downloadedCards = getDownloadedCards()
    pages.add(downloadedCards)

    for (read in currentCategories) {
        val unsorted = mapping[read.id] ?: arrayListOf()
        // If activeQuery is not blank, we rank by relevance score in memory since the filtered list is small!
        // If activeQuery is blank, the list is already sorted natively by Room, so we skip sortNormalArray!
        val sorted = if (activeQuery.isNotBlank()) {
            sortNormalArray(ArrayList(unsorted))
        } else {
            unsorted
        }
        
        pages.add(
            Page(
                title = if (read.isSystem && read.stringRes != null) context?.getString(read.stringRes) ?: read.name else read.name,
                unsortedItems = unsorted,
                items = sorted,
                hash = read.id.hashCode() * 31 + sorted.hashCode()
            )
        )
    }

    // Smart shelves appended after categories (indices of existing tabs stable).
    val downloaded = pages.firstOrNull()?.unsortedItems?.filterIsInstance<DownloadFragment.DownloadDataLoaded>()
        ?: emptyList()
    pages.addAll(buildSmartPages(downloaded))
    _pages.postValue(pages)
}


internal fun DownloadViewModel.setIsLoading(isActive: Boolean, currentTab: Int){
    isRefreshing.postValue(isActive)
    synchronized(activeRefreshTabs){
        if(isActive && !activeRefreshTabs.contains(currentTab))
            activeRefreshTabs.add(currentTab)
        else{
            _refresh.tryEmit(currentTab)
            activeRefreshTabs.remove(currentTab)
        }
    }
}




internal suspend fun DownloadViewModel.fetchAllData(postCard: Boolean) {
    downloadInfoMutex.withLock {
        cardsDataMutex.withLock {
            BookDownloader2.downloadData.map { (key, value) ->
                val info = downloadProgress[key] ?: return@map
                cardsData[key] = DownloadFragment.DownloadDataLoaded(
                    source = value.source,
                    name = com.lagradost.quicknovel.ui.download.BookMetaEdits.getName(key) ?: value.name,
                    author = value.author,
                    posterUrl = value.posterUrl,
                    rating = value.rating,
                    peopleVoted = value.peopleVoted,
                    views = value.views,
                    synopsis = value.synopsis,
                    tags = value.tags,
                    apiName = value.apiName,
                    downloadedCount = info.progress,
                    downloadedTotal = info.total,
                    ETA = context?.let { ctx -> info.eta(ctx) } ?: "",
                    state = info.state,
                    id = key,
                    generating = false,
                    lastUpdated = value.lastUpdated,
                    lastDownloaded = value.lastDownloaded,
                    readCount = getKey(DOWNLOAD_EPUB_SIZE, key.toString()) ?: 0,
                )
            }
        }
        if (postCard) postCards()
    }
}


