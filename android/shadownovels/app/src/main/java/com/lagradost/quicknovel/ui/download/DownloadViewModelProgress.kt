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


internal fun DownloadViewModel.sortArray(
    currentArray: ArrayList<DownloadFragment.DownloadDataLoaded>,
): List<DownloadFragment.DownloadDataLoaded> {
    val newSortingMethod = getKey(DOWNLOAD_SETTINGS, DOWNLOAD_SORTING_METHOD) ?: DEFAULT_SORT
    setKey(DOWNLOAD_SETTINGS, DOWNLOAD_SORTING_METHOD, newSortingMethod)

    val filtered = currentArray.filter { matchesQuery(it.name) }.toMutableList()

    when (newSortingMethod) {
        ALPHA_SORT -> {
            filtered.sortBy { t -> t.name }
        }

        REVERSE_ALPHA_SORT -> {
            filtered.sortByDescending { t -> t.name }
        }

        DOWNLOADSIZE_SORT -> {
            filtered.sortByDescending { t -> t.downloadedCount }
        }

        REVERSE_DOWNLOADSIZE_SORT -> {
            filtered.sortBy { t -> t.downloadedCount }
        }

        DOWNLOADPRECENTAGE_SORT -> {
            filtered.sortByDescending { t -> t.downloadedCount.toFloat() / t.downloadedTotal }
        }

        REVERSE_DOWNLOADPRECENTAGE_SORT -> {
            filtered.sortBy { t -> t.downloadedCount.toFloat() / t.downloadedTotal }
        }

        REVERSE_LAST_ACCES_SORT -> {
            filtered.sortBy { t ->
                (getKey<Long>(
                    DOWNLOAD_EPUB_LAST_ACCESS,
                    t.id.toString(),
                    0
                )!!)
            }
        }

        LAST_UPDATED_SORT -> {
            if (filtered.any { it.lastDownloaded == null }) {
                filtered.sortByDescending { t ->
                    (getKey<Long>(
                        DOWNLOAD_EPUB_LAST_ACCESS,
                        t.id.toString(),
                        0
                    )!!)
                }
            }
            filtered.sortByDescending { it.lastDownloaded ?: 0L }
        }

        REVERSE_LAST_UPDATED_SORT -> {
            if (filtered.any { it.lastDownloaded == null }) {
                filtered.sortByDescending { t ->
                    (getKey<Long>(
                        DOWNLOAD_EPUB_LAST_ACCESS,
                        t.id.toString(),
                        0
                    )!!)
                }
            }
            filtered.sortBy { it.lastDownloaded ?: 0L }
        }
        //DEFAULT_SORT, LAST_ACCES_SORT
        else -> {
            filtered.sortByDescending { t ->
                (getKey<Long>(
                    DOWNLOAD_EPUB_LAST_ACCESS,
                    t.id.toString(),
                    0
                )!!)
            }
        }
    }

    return if (activeQuery.isNotBlank()) {
        filtered.sortedByDescending { getRelevanceScore(it.name) }
    } else {
        filtered
    }
}


internal fun DownloadViewModel.sortNormalArray(
    currentArray: ArrayList<ResultCached>,
): List<ResultCached> {
    val newSortingMethod =
        getKey(DOWNLOAD_SETTINGS, DOWNLOAD_NORMAL_SORTING_METHOD) ?: DEFAULT_SORT
    setKey(DOWNLOAD_SETTINGS, DOWNLOAD_NORMAL_SORTING_METHOD, newSortingMethod)

    val filtered = currentArray.filter { matchesQuery(it.name) }.toMutableList()

    when (newSortingMethod) {
        ALPHA_SORT -> {
            filtered.sortBy { t -> t.name }
        }

        REVERSE_ALPHA_SORT -> {
            filtered.sortByDescending { t -> t.name }
        }

        REVERSE_LAST_ACCES_SORT -> {
            filtered.sortBy { t ->
                (getKey<Long>(
                    DOWNLOAD_EPUB_LAST_ACCESS,
                    t.id.toString(),
                    0
                )!!)
            }
        }
        // DEFAULT_SORT, LAST_ACCES_SORT
        else -> {
            filtered.sortByDescending { t ->
                (getKey<Long>(
                    DOWNLOAD_EPUB_LAST_ACCESS,
                    t.id.toString(),
                    0
                )!!)
            }
        }
    }

    return if (activeQuery.isNotBlank()) {
        filtered.sortedByDescending { getRelevanceScore(it.name) }
    } else {
        filtered
    }
}

// QN-Enhanced: Optimized background sorting to prevent UI lag with 10k items

internal fun DownloadViewModel.progressChanged(data: Pair<Int, DownloadProgressState>) =
    viewModelScope.launchSafe(Dispatchers.Default) {
        cardsDataMutex.withLock {
            val (id, state) = data
            val newState = state.eta(context ?: return@launchSafe)
            val current = cardsData[id] ?: return@withLock // Only update if we already know about this card
            
            cardsData[id] = current.copy(
                downloadedCount = state.progress,
                downloadedTotal = state.total,
                state = state.state,
                ETA = newState,
                // Occasionally refresh readCount too, though it mostly changes on readEpub
                readCount = if (state.progress % 10 == 0L) getKey<Int>(DOWNLOAD_EPUB_SIZE, id.toString()) ?: current.readCount else current.readCount
            )
        }
        cardsUpdateFlow.tryEmit(Unit)
    }


internal fun DownloadViewModel.downloadRemoved(id: Int) = viewModelScope.launchSafe(Dispatchers.Default) {
    cardsDataMutex.withLock {
        cardsData -= id
    }
    cardsUpdateFlow.tryEmit(Unit)
}


internal fun DownloadViewModel.progressDataChanged(data: Pair<Int, DownloadFragment.DownloadData>) =
    viewModelScope.launchSafe(Dispatchers.Default) {
        cardsDataMutex.withLock {
            val (id, value) = data
            val displayName = com.lagradost.quicknovel.ui.download.BookMetaEdits.getName(id) ?: value.name
            cardsData[id] = cardsData[id]?.copy(
                source = value.source,
                name = displayName,
                author = value.author,
                posterUrl = value.posterUrl,
                rating = value.rating,
                peopleVoted = value.peopleVoted,
                views = value.views,
                synopsis = value.synopsis,
                tags = value.tags,
                apiName = value.apiName,
                lastUpdated = value.lastUpdated,
                lastDownloaded = value.lastDownloaded
            ) ?: run {
                DownloadFragment.DownloadDataLoaded(
                    source = value.source,
                    name = com.lagradost.quicknovel.ui.download.BookMetaEdits.getName(id) ?: value.name,
                    author = value.author,
                    posterUrl = value.posterUrl,
                    rating = value.rating,
                    peopleVoted = value.peopleVoted,
                    views = value.views,
                    synopsis = value.synopsis,
                    tags = value.tags,
                    apiName = value.apiName,
                    downloadedCount = 0,
                    downloadedTotal = 0,
                    ETA = "",
                    state = DownloadState.Nothing,
                    id = id,
                    generating = false,
                    lastUpdated = value.lastUpdated,
                    lastDownloaded = value.lastDownloaded,
                    readCount = getKey(DOWNLOAD_EPUB_SIZE, id.toString()) ?: 0,
                )
            }
        }
        cardsUpdateFlow.tryEmit(Unit)
    }


@Suppress("UNUSED_PARAMETER")
internal fun DownloadViewModel.downloadDataRefreshed(_id: Int) = viewModelScope.launchSafe {
    fetchAllData(true)
}

