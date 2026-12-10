package com.lagradost.quicknovel.ui.download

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

const val DEFAULT_SORT = 0
const val ALPHA_SORT = 1
const val REVERSE_ALPHA_SORT = 2
const val DOWNLOADSIZE_SORT = 3
const val REVERSE_DOWNLOADSIZE_SORT = 4
const val DOWNLOADPRECENTAGE_SORT = 5
const val REVERSE_DOWNLOADPRECENTAGE_SORT = 6
const val LAST_ACCES_SORT = 7
const val REVERSE_LAST_ACCES_SORT = 8
const val LAST_UPDATED_SORT = 9
const val REVERSE_LAST_UPDATED_SORT = 10

const val CHAPTER_SORT = 11
const val REVERSE_CHAPTER_SORT = 12

data class SortingMethod(@StringRes val name: Int, val id: Int, val inverse: Int = id)

@androidx.compose.runtime.Immutable
data class CategoryItem(
    val id: Int,
    @StringRes val stringRes: Int? = null,
    val name: String,
    val isSystem: Boolean = false
)

class DownloadViewModel : ViewModel() {

    companion object {
        val sortingMethods = arrayOf(
            SortingMethod(R.string.default_sort, DEFAULT_SORT),
            SortingMethod(R.string.recently_sort, LAST_ACCES_SORT, REVERSE_LAST_ACCES_SORT),
            SortingMethod(
                R.string.recently_updated_sort,
                LAST_UPDATED_SORT,
                REVERSE_LAST_UPDATED_SORT
            ),
            SortingMethod(R.string.alpha_sort, ALPHA_SORT, REVERSE_ALPHA_SORT),
            SortingMethod(R.string.download_sort, DOWNLOADSIZE_SORT, REVERSE_DOWNLOADSIZE_SORT),
            SortingMethod(
                R.string.download_perc, DOWNLOADPRECENTAGE_SORT,
                REVERSE_DOWNLOADPRECENTAGE_SORT
            ),
        )

        val normalSortingMethods = arrayOf(
            SortingMethod(R.string.default_sort, DEFAULT_SORT),
            SortingMethod(R.string.recently_sort, LAST_ACCES_SORT, REVERSE_LAST_ACCES_SORT),
            SortingMethod(R.string.alpha_sort, ALPHA_SORT, REVERSE_ALPHA_SORT),
        )

        val systemCategories = listOf(
            CategoryItem(ReadType.READING.prefValue, R.string.type_reading, "Reading", true),
            CategoryItem(ReadType.ON_HOLD.prefValue, R.string.type_on_hold, "On-Hold", true),
            CategoryItem(ReadType.PLAN_TO_READ.prefValue, R.string.type_plan_to_read, "Plan to Read", true),
            CategoryItem(ReadType.COMPLETED.prefValue, R.string.type_completed, "Completed", true),
            CategoryItem(ReadType.DROPPED.prefValue, R.string.type_dropped, "Dropped", true),
        )
        val bookmarkChanged = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(replay = 0)
    }

    internal fun getSavedCategories(): List<CategoryItem> {
        val json = getKey<String>(DOWNLOAD_SETTINGS, "CUSTOM_CATEGORIES", "[]") ?: "[]"
        return try {
            val mapper = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper()
                .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            val customList = mapper.readValue(json, object : com.fasterxml.jackson.core.type.TypeReference<List<CategoryItem>>() {})
            
            val orderJson = getKey<String>(DOWNLOAD_SETTINGS, "CATEGORIES_ORDER", "[]") ?: "[]"
            val orderList = mapper.readValue(orderJson, object : com.fasterxml.jackson.core.type.TypeReference<List<Int>>() {})

            val allItems = systemCategories + customList
            if (orderList.isNotEmpty()) {
                allItems.sortedBy { orderList.indexOf(it.id).takeIf { idx -> idx >= 0 } ?: Int.MAX_VALUE }
            } else {
                allItems
            }
        } catch (t: Throwable) {
            systemCategories
        }
    }

    internal val _readList = MutableStateFlow<List<CategoryItem>>(getSavedCategories())
    val readList: List<CategoryItem> get() = _readList.value

    var activeQuery: String = ""
    internal var resortJob: Job? = null
    internal val cardsUpdateFlow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(
        extraBufferCapacity = 64
    )
    val _pages: androidx.lifecycle.MutableLiveData<List<Page>?> = androidx.lifecycle.MutableLiveData(null)
    val pages: androidx.lifecycle.LiveData<List<Page>?> = _pages
    val categories: LiveData<List<CategoryItem>> = _readList.asLiveData()
    val searchQuery: MutableLiveData<String> = MutableLiveData("")
    val cards: LiveData<List<Any>> = pages.map { pageList ->
        pageList?.flatMap { it.items }?.distinctBy { card ->
            when (card) {
                is ResultCached -> card.id
                is DownloadFragment.DownloadDataLoaded -> card.id
                else -> card.hashCode()
            }
        } ?: emptyList()
    }
    internal val cardsDataMutex = kotlinx.coroutines.sync.Mutex()
    internal val cardsData: java.util.HashMap<Int, com.lagradost.quicknovel.ui.download.DownloadFragment.DownloadDataLoaded> = hashMapOf()
    internal val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context ?: com.lagradost.quicknovel.BaseApplication.context!!).novelDao()

    init {
        viewModelScope.launch {
            bookmarkChanged.collect {
                loadAllData(false)
            }
        }
        viewModelScope.launch(Dispatchers.Default) {
            cardsUpdateFlow
                .sample(500L)
                .collect {
                    postCards()
                }
        }
        viewModelScope.launch(Dispatchers.IO) {
            dao.getAllAsFlow().collect { novels ->
                cardsDataMutex.withLock {
                    for (novel in novels) {
                        val info = BookDownloader2.downloadProgress[novel.id]
                        val progress = novel.downloadProgress ?: info?.progress ?: 0L
                        val total = novel.downloadTotal ?: info?.total ?: 0L
                        val state = novel.downloadStatus?.let { DownloadState.values().getOrNull(it) } ?: info?.state ?: DownloadState.Nothing
                        
                        cardsData[novel.id] = com.lagradost.quicknovel.ui.download.DownloadFragment.DownloadDataLoaded(
                            source = novel.source,
                            name = com.lagradost.quicknovel.ui.download.BookMetaEdits.getName(novel.id) ?: novel.name,
                            author = novel.author,
                            posterUrl = novel.posterUrl,
                            rating = novel.rating,
                            peopleVoted = novel.peopleVoted,
                            views = novel.views,
                            synopsis = novel.synopsis,
                            tags = novel.tags,
                            apiName = novel.apiName,
                            readCount = getKey<Int>(DOWNLOAD_EPUB_SIZE, novel.id.toString()) ?: 0,
                            downloadedCount = progress,
                            downloadedTotal = total,
                            ETA = context?.let { ctx -> info?.eta(ctx) } ?: "",
                            state = state,
                            id = novel.id,
                            generating = false,
                            lastUpdated = novel.lastUpdated,
                            lastDownloaded = novel.lastDownloaded,
                            filePath = novel.filePath,
                            formatType = novel.formatType,
                            hash = novel.hash,
                            bookmarkType = novel.bookmarkType
                        )
                    }
                }
                postCards()
            }
        }
    }

    var currentTab: MutableLiveData<Int> =
        MutableLiveData<Int>(getKey(DOWNLOAD_SETTINGS, CURRENT_TAB, 0))

    internal suspend fun getDownloadedCards(): Page = cardsDataMutex.withLock {
        // Filter: Only include in "Downloads" tab (index 0) if it has a download status, is imported, or is active
        val unsorted = ArrayList(cardsData.values.filter { card ->
            card.state != DownloadState.Nothing || 
            card.apiName == com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE || 
            card.apiName == com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE_PDF
        })
        val sorted = sortArray(ArrayList(unsorted))
        Page(
            title = com.lagradost.quicknovel.ui.ReadType.NONE.name,
            unsortedItems = unsorted,
            items = sorted,
            hash = com.lagradost.quicknovel.ui.ReadType.NONE.prefValue.hashCode() * 31 + sorted.hashCode()
        )
    }


    internal suspend fun postCards() = withContext(Dispatchers.Default) {
        val currentPages = _pages.value
        if (currentPages == null) {
            // If they haven't been loaded yet, trigger a full load
            // This prevents the "silent fail" when postCards() is called before loadAllData()
            loadAllData(false)
            return@withContext
        }
        val list = CopyOnWriteArrayList(currentPages)
        if (list.isEmpty()) {
            list.add(getDownloadedCards())
        } else {
            list[0] = getDownloadedCards()
        }
        _pages.postValue(list)
    }

    init {
        BookDownloader2.downloadDataChanged += ::progressDataChanged
        BookDownloader2.downloadProgressChanged += ::progressChanged
        BookDownloader2.downloadDataRefreshed += ::downloadDataRefreshed
        BookDownloader2.downloadRemoved += ::downloadRemoved
        //BookDownloader2.readingProgressChanged += :: readingProgressChanged
    }

    override fun onCleared() {
        super.onCleared()
        BookDownloader2.downloadProgressChanged -= ::progressChanged
        BookDownloader2.downloadDataChanged -= ::progressDataChanged
        BookDownloader2.downloadDataRefreshed -= ::downloadDataRefreshed
        BookDownloader2.downloadRemoved -= ::downloadRemoved
        //BookDownloader2.readingProgressChanged -= :: readingProgressChanged
    }

    val activeRefreshTabs = mutableSetOf<Int>()
    val isRefreshing = MutableLiveData(false)
    internal val _refresh = MutableSharedFlow<Int>(
        extraBufferCapacity = 32
    )
    val refresh = _refresh.asSharedFlow()
}
