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




// ResultViewModel entry points: the three initState overloads that load a
// novel (from cache, from a download card, or by apiName + URL). Kept in
// their own file because they are the ViewModel's public construction seam —
// MainActivity's loadPopup helpers call them during navigation, and grouping
// them here keeps Actions focused on in-screen behavior.
internal fun ResultViewModel.initState(card: ResultCached) = viewModelScope.launch {
    isGetLoaded = false
    loadMutex.withLock {
        this@initState.apiName = card.apiName
        repo = Apis.getApiFromNameOrNull(card.apiName)
        loadUrl = card.source

        val data = StreamResponse(
            url = card.source,
            name = card.name,
            data = listOf(),
            author = card.author,
            posterUrl = card.poster,
            rating = card.rating,
            synopsis = card.synopsis,
            tags = card.tags,
            apiName = card.apiName
        )

        load = data
        loadResponse.postValue(Resource.Success(data))
        setState(card.id)
    }
}


internal fun ResultViewModel.initState(card: DownloadFragment.DownloadDataLoaded) = viewModelScope.launch {
    isGetLoaded = false
    loadResponse.postValue(Resource.Loading(card.source))

    loadMutex.withLock {
        this@initState.apiName = card.apiName
        repo = Apis.getApiFromNameOrNull(card.apiName)
        loadUrl = card.source

        val data = StreamResponse(
            url = card.source,
            name = card.name,
            data = listOf(),
            author = card.author,
            posterUrl = card.posterUrl,
            rating = card.rating,
            synopsis = card.synopsis,
            tags = card.tags,
            apiName = card.apiName
        )
        load = data
        loadResponse.postValue(Resource.Success(data))
        setState(card.id)
    }
}


internal fun ResultViewModel.initState(apiName: String, url: String) = viewModelScope.launch {
    isGetLoaded = true
    loadResponse.postValue(Resource.Loading(url))

    loadMutex.withLock {
        this@initState.apiName = apiName
        repo = Apis.getApiFromNameOrNull(apiName)
        loadUrl = url
    }

    val data = repo?.load(url)
    loadMutex.withLock {
        loadResponse.postValue(data) // Post data FIRST
        when (data) {
            is Resource.Success -> {
                val res = data.value
                load = res
                loadUrl = res.url
                val tid = BookDownloader2Helper.generateId(res, apiName)
                setState(tid) // Now checkDuplicates will see the data
            }
            else -> {}
        }
    }
}

