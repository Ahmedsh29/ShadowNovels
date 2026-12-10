package com.lagradost.quicknovel.ui.result
import com.lagradost.quicknovel.download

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



internal fun ResultViewModel.toggleSelection(url: String) {
    val current = selectedChapters.value ?: emptySet()
    if (current.contains(url)) {
        selectedChapters.postValue(current - url)
    } else {
        selectedChapters.postValue(current + url)
    }
}


internal fun ResultViewModel.selectRange(urls: List<String>) {
    val current = selectedChapters.value ?: emptySet()
    selectedChapters.postValue(current + urls)
}


internal fun ResultViewModel.selectAll() {
    val streamRes = (loadResponse.value as? Resource.Success)?.value as? StreamResponse ?: return
    selectedChapters.postValue(streamRes.data.map { it.url }.toSet())
}


internal fun ResultViewModel.clearSelection() {
    selectedChapters.postValue(emptySet())
}


internal fun ResultViewModel.setSelectionMode(enabled: Boolean) {
    if (!enabled) clearSelection()
    isInSelectionMode.postValue(enabled)
}


internal fun ResultViewModel.isChapterBookmarked(chapter: ChapterData): Boolean {
    return getKey(RESULT_CHAPTER_BOOKMARK, chapter.url, false) ?: false
}


internal fun ResultViewModel.setChapterBookmark(chapter: ChapterData, bookmark: Boolean) {
    if (bookmark) {
        setKey(RESULT_CHAPTER_BOOKMARK, chapter.url, true)
    } else {
        removeKey(RESULT_CHAPTER_BOOKMARK, chapter.url)
    }
}


internal fun ResultViewModel.toggleChapterBookmark(chapter: ChapterData) {
    setChapterBookmark(chapter, !isChapterBookmarked(chapter))
}


internal fun ResultViewModel.executeBatchMarkRead(read: Boolean) {
    val selected = selectedChapters.value ?: return
    val streamRes = (loadResponse.value as? Resource.Success)?.value as? StreamResponse ?: return
    val ctx = context ?: return
    val editor = com.lagradost.quicknovel.DataStore.editor(ctx)
    val timeToSet = System.currentTimeMillis()
    streamRes.data.filter { selected.contains(it.url) }.forEach { chapterData ->
        val index = chapterIndex(chapterData) ?: return@forEach
        val path = com.lagradost.quicknovel.DataStore.getFolderName(EPUB_CURRENT_POSITION_READ_AT, "${streamRes.name}/$index")
        if (read) {
            editor.setKey(path, timeToSet)
        } else {
            editor.removeKey(path)
        }
    }
    editor.apply()
    chapters.postValue(orderChapters(streamRes.data))
    setSelectionMode(false)
}


internal fun ResultViewModel.executeBatchBookmark(bookmark: Boolean) {
    val selected = selectedChapters.value ?: return
    val streamRes = (loadResponse.value as? Resource.Success)?.value as? StreamResponse ?: return
    val ctx = context ?: return
    val editor = com.lagradost.quicknovel.DataStore.editor(ctx)
    streamRes.data.filter { selected.contains(it.url) }.forEach { chapterData ->
        val path = com.lagradost.quicknovel.DataStore.getFolderName(RESULT_CHAPTER_BOOKMARK, chapterData.url)
        if (bookmark) {
            editor.setKey(path, true)
        } else {
            editor.removeKey(path)
        }
    }
    editor.apply()
    chapters.postValue(orderChapters(streamRes.data))
    setSelectionMode(false)
}


internal fun ResultViewModel.executeBatchDownload() {
    val selected = selectedChapters.value ?: return
    val streamRes = (loadResponse.value as? Resource.Success)?.value as? StreamResponse ?: return
    val indices = streamRes.data.mapIndexedNotNull { index: Int, chapter: ChapterData ->
        if (selected.contains(chapter.url)) index else null
    }

    if (indices.isEmpty()) return

    isBatchDownloading.postValue(true)
    viewModelScope.launchSafe {
        val res = loadResponse.value
        if (res is Resource.Success && res.value is StreamResponse) {
            // We'll use a new batch download method in BookDownloader2
            BookDownloader2.download(res.value, context ?: return@launchSafe, indices)
        }
        isBatchDownloading.postValue(false)
        setSelectionMode(false)
    }
}


internal fun ResultViewModel.reorderChapters() {
    when (val response = this.loadResponse.value) {
        is Resource.Success -> {
            reorderChapters(response.value)
        }

        else -> {}
    }
}


internal fun ResultViewModel.reorderChapters(response: LoadResponse) {
    when (response) {
        is StreamResponse -> {
            chapters.postValue(orderChapters(response.data))
        }

        else -> chapters.postValue(null)
    }
}



internal fun ResultViewModel.hasBookmarkedChapter(chapter: ChapterData): Boolean {
    return getKey<Boolean>(RESULT_CHAPTER_BOOKMARK, chapter.url) == true
}


internal fun ResultViewModel.clear() {
    loadResponse.postValue(null)
    chapters.postValue(null)
}


internal fun ResultViewModel.hasReadChapter(chapter: ChapterData): Boolean {
    return getChapterReadTime(chapter) != null
}


internal fun ResultViewModel.getChapterReadTime(chapter: ChapterData): Long? {
    val streamResponse =
        (load as? StreamResponse) ?: return null
    val index = chapterIndex(chapter) ?: return null
    return getKey<Long>(
        EPUB_CURRENT_POSITION_READ_AT,
        "${streamResponse.name}/$index"
    )
}


internal fun ResultViewModel.setReadChapter(chapter: ChapterData, value: Boolean): Boolean {
    val streamResponse =
        (load as? StreamResponse) ?: return false
    val index = chapterIndex(chapter) ?: return false

    if (value) {
        setKey(
            EPUB_CURRENT_POSITION_READ_AT,
            "${streamResponse.name}/$index",
            System.currentTimeMillis()
        )
    } else {
        removeKey(
            EPUB_CURRENT_POSITION_READ_AT,
            "${streamResponse.name}/$index",
        )
    }

    return true
}


