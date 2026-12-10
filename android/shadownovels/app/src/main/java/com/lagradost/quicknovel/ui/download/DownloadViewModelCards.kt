package com.lagradost.quicknovel.ui.download
import com.lagradost.quicknovel.readEpubLoaded
import com.lagradost.quicknovel.readEpubForCard
import com.lagradost.quicknovel.stream
import com.lagradost.quicknovel.addPendingAction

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


internal fun DownloadViewModel.updateCategories(newList: List<CategoryItem>) {
    _readList.value = newList
    val customList = newList.filter { !it.isSystem }
    val orderList = newList.map { it.id }
    val mapper = com.fasterxml.jackson.module.kotlin.jacksonObjectMapper()
    setKey(DOWNLOAD_SETTINGS, "CUSTOM_CATEGORIES", mapper.writeValueAsString(customList))
    setKey(DOWNLOAD_SETTINGS, "CATEGORIES_ORDER", mapper.writeValueAsString(orderList))
    loadAllData(false)
}


internal fun DownloadViewModel.addCategory(name: String) {
    val current = readList
    val maxId = (current.maxByOrNull { it.id }?.id ?: 10).coerceAtLeast(10)
    val newItem = CategoryItem(maxId + 1, null, name, false)
    updateCategories(current + newItem)
}


internal fun DownloadViewModel.deleteCategory(id: Int) {
    updateCategories(readList.filter { it.id != id })
}


internal fun DownloadViewModel.renameCategory(id: Int, newName: String) {
    updateCategories(readList.map { if (it.id == id) it.copy(name = newName) else it })
}




internal fun DownloadViewModel.switchPage(position: Int) {
    setKey(DOWNLOAD_SETTINGS, CURRENT_TAB, position)
    currentTab.postValue(position)
}


internal fun DownloadViewModel.refreshCard(card: DownloadFragment.DownloadDataLoaded) {
    DownloadFileWorkManager.download(card, context ?: return)
}


internal fun DownloadViewModel.pause(card: DownloadFragment.DownloadDataLoaded) {
    BookDownloader2.addPendingAction(card.id, DownloadActionType.Pause)
}


internal fun DownloadViewModel.resume(card: DownloadFragment.DownloadDataLoaded) {
    BookDownloader2.addPendingAction(card.id, DownloadActionType.Resume)
}


internal fun DownloadViewModel.load(card: ResultCached) {
    loadResult(card.source, card.apiName)
}


internal fun DownloadViewModel.stream(card: ResultCached) {
    BookDownloader2.stream(card)
}


internal fun DownloadViewModel.search(query: String) {
    if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
        searchQuery.value = query
    } else {
        searchQuery.postValue(query)
    }
    activeQuery = query.lowercase()
    resortJob?.cancel()
    resortJob = resortAllData()
}


internal fun DownloadViewModel.readEpub(card: DownloadFragment.DownloadDataLoaded) = ioSafe {
    try {
        cardsDataMutex.withLock {
            cardsData[card.id] = cardsData[card.id]?.copy(generating = true) ?: return@withLock
        }
        postCards()
        BookDownloader2.readEpubForCard(card)
    } finally {
        setKey(DOWNLOAD_EPUB_LAST_ACCESS, card.id.toString(), System.currentTimeMillis())
        cardsDataMutex.withLock {
            val current = cardsData[card.id] ?: return@withLock
            cardsData[card.id] = current.copy(
                generating = false,
                readCount = getKey<Int>(DOWNLOAD_EPUB_SIZE, card.id.toString()) ?: 0
            )
        }
        postCards()
    }
}


@WorkerThread
internal suspend fun DownloadViewModel.refreshInternal() {
    val allValues = cardsDataMutex.withLock {
        cardsData.values
    }
    // Disable automatic downloading of updates to prevent unintentional background activity.
    // Users should manually start downloads for specific novels.
    /*for (card in values) {
        if (card.downloadedTotal <= 0 || (card.downloadedCount * 100 / card.downloadedTotal) > 90) {
            BookDownloader2.downloadWorkThread(card)
        }
    }*/
}


internal fun DownloadViewModel.refresh() {
    DownloadFileWorkManager.refreshAll(this, context ?: return)
}


internal fun DownloadViewModel.refreshReadingProgress(){
    DownloadFileWorkManager.refreshAllReadingProgress(this, context ?: return, currentTab.value ?: 1)
}


