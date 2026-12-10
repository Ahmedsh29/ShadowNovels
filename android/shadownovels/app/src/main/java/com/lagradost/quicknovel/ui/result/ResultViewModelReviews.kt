package com.lagradost.quicknovel.ui.result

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



internal fun ResultViewModel.loadMoreReviews(url: String) {
    viewModelScope.launch {
        if (loadMoreReviewsMutex.isLocked) return@launch
        val api = repo ?: return@launch
        loadMoreReviewsMutex.withLock {
            val loadPage = (reviewPage.value ?: 0) + 1
            if (loadPage == 1) {
                reviews.postValue(Resource.Loading())
            }
            when (val data = api.loadReviews(url, loadPage, false)) {
                is Resource.Success -> {
                    val moreReviews = data.value
                    currentReviews.addAll(moreReviews)

                    reviews.postValue(Resource.Success(currentReviews))
                    reviewPage.postValue(loadPage)
                }

                else -> {}
            }
        }
    }
}


internal fun ResultViewModel.reCacheChapters() {
    val streamResponse = (load as? StreamResponse)
    if (streamResponse == null) {
        cachedChapters = hashMapOf()
        return
    }
    val out = hashMapOf<ChapterData, Int>()
    streamResponse.data.mapIndexed { index, chapterData ->
        out[chapterData] = index
    }
    cachedChapters = out
}


internal fun ResultViewModel.addToHistory() = viewModelScope.launchSafe {
    // we wont add it to history from cache
    if (!isGetLoaded) return@launchSafe
    loadMutex.withLock {
        if (!hasLoaded) return@launchSafe
        setKey(
            HISTORY_FOLDER, loadId.toString(), ResultCached(
                loadUrl,
                load.name,
                apiName,
                loadId,
                load.author,
                load.posterUrl,
                load.tags,
                load.rating,
                (load as? StreamResponse)?.data?.size ?: 1,
                System.currentTimeMillis(),
                synopsis = load.synopsis
            )
        )
    }
}

// requireContext().setKey(DOWNLOAD_TOTAL, localId.toString(), res.data .size)
// loadReviews()


internal fun ResultViewModel.updateBookmarkData() {
    // dont update data if preview because that data is from cache
    if (!isGetLoaded && getKey<ResultCached>(RESULT_BOOKMARK, loadId.toString()) != null) {
        return
    }
    val totalChapters = (load as? StreamResponse)?.data?.size ?: 1
    val currentCached = getKey<ResultCached>(RESULT_BOOKMARK, loadId.toString())
    val isSyncEnabled = currentCached?.isSyncEnabled ?: false
    isSyncEnabledDisplay.postValue(isSyncEnabled)

    setKey(
        RESULT_BOOKMARK, loadId.toString(), ResultCached(
            loadUrl,
            load.name,
            apiName,
            loadId,
            load.author,
            load.posterUrl,
            load.tags,
            load.rating,
            totalChapters,
            System.currentTimeMillis(),
            synopsis = load.synopsis,
            isSyncEnabled = isSyncEnabled
        )
    )
}


