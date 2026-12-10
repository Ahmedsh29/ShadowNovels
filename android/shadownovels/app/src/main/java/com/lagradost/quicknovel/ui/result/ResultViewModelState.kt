package com.lagradost.quicknovel.ui.result
import com.lagradost.quicknovel.downloadInfo

import android.content.DialogInterface
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toUri
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.quicknovel.APIRepository
import kotlinx.coroutines.Job
import com.lagradost.quicknovel.CommonActivity.showToast
import com.lagradost.quicknovel.BaseApplication.Companion.context
import com.lagradost.quicknovel.BaseApplication.Companion.getKey
import com.lagradost.quicknovel.BaseApplication.Companion.getKeys
import com.lagradost.quicknovel.BaseApplication.Companion.removeKey
import com.lagradost.quicknovel.BaseApplication.Companion.setKey
import com.lagradost.quicknovel.BookDownloader2
import com.lagradost.quicknovel.BookDownloader2.downloadProgress
import com.lagradost.quicknovel.BookDownloader2Helper
import com.lagradost.quicknovel.generateId
import com.lagradost.quicknovel.ChapterData
import com.lagradost.quicknovel.CommonActivity.activity
import com.lagradost.quicknovel.DOWNLOAD_EPUB_LAST_ACCESS
import com.lagradost.quicknovel.DownloadActionType
import com.lagradost.quicknovel.DownloadProgressState
import com.lagradost.quicknovel.DownloadState
import com.lagradost.quicknovel.EPUB_CURRENT_POSITION
import com.lagradost.quicknovel.EPUB_CURRENT_POSITION_CHAPTER
import com.lagradost.quicknovel.EPUB_CURRENT_POSITION_READ_AT
import com.lagradost.quicknovel.EPUB_CURRENT_POSITION_SCROLL_CHAR
import com.lagradost.quicknovel.HISTORY_FOLDER
import com.lagradost.quicknovel.LoadResponse
import com.lagradost.quicknovel.PreferenceDelegate
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.RESULT_BOOKMARK
import com.lagradost.quicknovel.RESULT_BOOKMARK_STATE
import com.lagradost.quicknovel.RESULT_CHAPTER_FILTER_BOOKMARKED
import com.lagradost.quicknovel.RESULT_CHAPTER_FILTER_DOWNLOADED
import com.lagradost.quicknovel.RESULT_CHAPTER_FILTER_READ
import com.lagradost.quicknovel.RESULT_CHAPTER_FILTER_UNREAD
import com.lagradost.quicknovel.RESULT_CHAPTER_SORT
import com.lagradost.quicknovel.StreamResponse
import com.lagradost.quicknovel.UserReview
import com.lagradost.quicknovel.mvvm.Resource
import com.lagradost.quicknovel.mvvm.launchSafe
import com.lagradost.quicknovel.ui.ReadType
import com.lagradost.quicknovel.ui.download.CHAPTER_SORT
import com.lagradost.quicknovel.ui.download.DownloadFragment
import com.lagradost.quicknovel.ui.download.LAST_ACCES_SORT
import com.lagradost.quicknovel.ui.download.LAST_UPDATED_SORT
import com.lagradost.quicknovel.ui.download.REVERSE_CHAPTER_SORT
import com.lagradost.quicknovel.ui.download.REVERSE_LAST_ACCES_SORT
import com.lagradost.quicknovel.ui.download.REVERSE_LAST_UPDATED_SORT
import com.lagradost.quicknovel.ui.download.SortingMethod
import com.lagradost.quicknovel.util.Apis
import com.lagradost.quicknovel.util.Coroutines.ioSafe
import com.lagradost.quicknovel.util.ResultCached
import com.lagradost.quicknovel.RESULT_CHAPTER_BOOKMARK
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections



internal fun ResultViewModel.findDuplicateState(name: String, author: String?): Int? {
    val cleanName = name.normalize()
    if (cleanName.isEmpty()) return null
    val cleanAuthor = author?.normalize()

    val bookmarkedKeys = getKeys(RESULT_BOOKMARK_STATE) ?: return null
    for (key in bookmarkedKeys) {
        val idStr = key.substringAfter("/")
        if (idStr == loadId.toString()) continue // Skip current provider

        // Robust check: must have both name and author match if author is available
        val cached = getKey<ResultCached>(RESULT_BOOKMARK, idStr)
        if (cached != null) {
            val cachedName = cached.name.normalize()
            val cachedAuthor = cached.author?.normalize()

            val nameMatch = cachedName == cleanName
            val authorMatch = if (!cleanAuthor.isNullOrBlank() && !cachedAuthor.isNullOrBlank()) {
                cachedAuthor == cleanAuthor
            } else true // Relaxed match if one is missing

            if (nameMatch && authorMatch) {
                val state = getKey<Int>(RESULT_BOOKMARK_STATE, idStr) ?: -1
                if (state != -1) return state
            }
        }
    }
    return null
}


internal fun ResultViewModel.checkDuplicates() {
    val novel = if (isLoadInitialized()) load else ((loadResponse.value as? Resource.Success)?.value ?: return)
    duplicateBookmarkState.postValue(findDuplicateState(novel.name, novel.author))
}


internal fun ResultViewModel.progressChanged(data: Pair<Int, DownloadProgressState>) =
    viewModelScope.launch {
        val (id, state) = data
        loadMutex.withLock {
            if (!hasLoaded || id != loadId) return@launch
            setDownloadState(state)
        }
    }

/*fun progressDataChanged(data: Pair<Int, DownloadFragment.DownloadData>) =
    viewModelScope.launch {
        val (id, downloadData) = data
        loadMutex.withLock {
            if (!hasLoaded || id != loadId) return@launch

        }
    }*/


internal fun ResultViewModel.downloadRemoved(id: Int) = viewModelScope.launch {
    loadMutex.withLock {
        if (!hasLoaded || id != loadId) return@launch
        insertZeroData()
    }
}


internal fun ResultViewModel.insertZeroData() = viewModelScope.launch {
    loadMutex.withLock {
        if (!hasLoaded) return@launch

        val dbState = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val ctx = context ?: return@withContext null
                com.lagradost.quicknovel.db.AppDatabase.getDatabase(ctx).novelDao().getById(loadId)
            } catch (t: Throwable) {
                com.lagradost.quicknovel.mvvm.logError(t)
                null
            }
        }

        BookDownloader2.downloadInfoMutex.withLock {
            if (dbState != null && dbState.downloadStatus != null) {
                val stateEnum = dbState.downloadStatus.let { statusInt ->
                    DownloadState.values().getOrNull(statusInt)
                } ?: DownloadState.Nothing

                val inMemory = downloadProgress[loadId]
                val new = DownloadProgressState(
                    state = stateEnum,
                    progress = dbState.downloadProgress ?: inMemory?.progress ?: 0L,
                    total = dbState.downloadTotal ?: inMemory?.total ?: (load as? StreamResponse)?.data?.size?.toLong() ?: 1L,
                    downloaded = dbState.downloadProgress ?: inMemory?.downloaded ?: 0L,
                    lastUpdatedMs = System.currentTimeMillis(),
                    etaMs = null
                )
                downloadProgress[loadId] = new
                setDownloadState(new)
            } else {
                val current = downloadProgress[loadId]
                if (current != null) {
                    setDownloadState(current)
                } else {
                    BookDownloader2Helper.downloadInfo(
                        context,
                        load.author,
                        load.name,
                        load.apiName
                    )?.let { info ->
                        val new = DownloadProgressState(
                            state = DownloadState.Nothing,
                            progress = info.progress,
                            total = info.total,
                            downloaded = info.downloaded,
                            lastUpdatedMs = System.currentTimeMillis(),
                            etaMs = null
                        )
                        downloadProgress[loadId] = new
                        setDownloadState(new)
                    } ?: run {
                        val new = DownloadProgressState(
                            state = DownloadState.Nothing,
                            progress = 0,
                            total = (load as? StreamResponse)?.data?.size?.toLong() ?: 1,
                            downloaded = 0,
                            lastUpdatedMs = System.currentTimeMillis(),
                            etaMs = null
                        )
                        setDownloadState(new)
                    }
                }
            }
        }
    }
}


internal fun ResultViewModel.setState(tid: Int) {
    loadId = tid
    id.postValue(tid)

    val state = getKey<Int>(RESULT_BOOKMARK_STATE, tid.toString()) ?: -1
    bookmarkState.postValue(state)
    readState.postValue(ReadType.fromSpinner(state))

    setKey(
        DOWNLOAD_EPUB_LAST_ACCESS, tid.toString(), System.currentTimeMillis()
    )
    reCacheChapters()

    val savedWrapper = getKey<NoteWrapper>("RESULT_USER_NOTE", tid.toString())
    val note = savedWrapper?.note
    userNote.value = note

    updateBookmarkData()
    checkDuplicates()

    hasLoaded = true

    // insert a download progress if not found
    insertZeroData()

    if (isLoadInitialized()) {
        reorderChapters(load)
    }
}


