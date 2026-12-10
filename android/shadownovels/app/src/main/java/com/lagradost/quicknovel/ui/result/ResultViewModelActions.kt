package com.lagradost.quicknovel.ui.result
import com.lagradost.quicknovel.deleteNovel
import com.lagradost.quicknovel.changeDownloadStart
import com.lagradost.quicknovel.readEpubLoaded
import com.lagradost.quicknovel.download
import com.lagradost.quicknovel.addPendingAction
import com.lagradost.quicknovel.stream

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



internal fun ResultViewModel.openInBrowser() = viewModelScope.launchSafe {
    loadMutex.withLock {
        if (loadUrl.isBlank()) return@launchSafe
        val i = Intent(Intent.ACTION_VIEW)
        i.data = loadUrl.toUri()
        activity?.startActivity(i)
    }
}


internal fun ResultViewModel.switchTab(index: Int?, position: Int?) {
    val newPos = index ?: return
    val tabId = position ?: return
    currentTabPosition.postValue(tabId)
    currentTabIndex.postValue(newPos)
    if (tabId == 1 && currentReviews.isEmpty()) {
        loadMoreReviews(verify = false)
    }
    if (tabId == 3) {
        reorderChapters()
    } else {
        // chapters.postValue(null)
    }
}


internal fun ResultViewModel.readEpub() = viewModelScope.launchSafe {
    loadMutex.withLock {
        if (!hasLoaded) return@launchSafe
        addToHistory()
        val downloadedCount = com.lagradost.quicknovel.BaseApplication.getKey<Int>(com.lagradost.quicknovel.DOWNLOAD_EPUB_SIZE, loadId.toString(), 0) ?: 0
        BookDownloader2.readEpubLoaded(loadId, downloadState.value?.progress?.toInt() ?: downloadedCount, load.author, load.name, apiName, load.synopsis)
    }
}


internal fun ResultViewModel.chapterIndex(chapter: ChapterData): Int? {
    return cachedChapters[chapter]
}


internal fun ResultViewModel.streamRead(chapter: ChapterData? = null) = ioSafe {
    loadMutex.withLock {
        if (!hasLoaded) return@ioSafe
        addToHistory()

        chapter?.let {
            // TODO BETTER STORE
            val streamResponse =
                ((loadResponse.value as? Resource.Success)?.value as? StreamResponse)
                    ?: return@let
            val index = chapterIndex(chapter)
            if (index != null && index >= 0) {
                setReadChapter(chapter, true)
                setKey(EPUB_CURRENT_POSITION, streamResponse.name, index)
                setKey(
                    EPUB_CURRENT_POSITION_CHAPTER,
                    streamResponse.name,
                    streamResponse.data[index].name
                )
                setKey(
                    EPUB_CURRENT_POSITION_SCROLL_CHAR, streamResponse.name, 0,
                )
            }
        }

        BookDownloader2.stream(load, apiName)
    }
}

/** paused => resume,
 *  downloading => pause,
 *  done / pending => nothing,
 *  else => download
 * */

internal fun ResultViewModel.downloadOrPause() = viewModelScope.launchSafe {
    loadMutex.withLock {
        if (!hasLoaded) return@launchSafe

        BookDownloader2.downloadInfoMutex.withLock {
            downloadProgress[loadId]?.let { downloadState ->
                when (downloadState.state) {
                    DownloadState.IsPaused, DownloadState.IsStopped, DownloadState.IsFailed -> BookDownloader2.addPendingAction(
                        loadId,
                        DownloadActionType.Resume
                    )

                    DownloadState.IsDownloading -> BookDownloader2.addPendingAction(
                        loadId,
                        DownloadActionType.Pause
                    )

                    DownloadState.IsDone, DownloadState.IsPending -> {

                    }

                    else -> BookDownloader2.download(load, context ?: return@launchSafe)
                }
            } ?: run {
                BookDownloader2.download(load, context ?: return@launchSafe)
            }
        }
    }
}


internal fun ResultViewModel.pause() = viewModelScope.launchSafe {
    loadMutex.withLock {
        if (!hasLoaded) return@launchSafe

        BookDownloader2.downloadInfoMutex.withLock {
            downloadProgress[loadId]?.let { downloadState ->
                when (downloadState.state) {
                    DownloadState.IsDownloading -> BookDownloader2.addPendingAction(
                        loadId,
                        DownloadActionType.Pause
                    )

                    else -> {

                    }
                }
            }
        }
    }
}


internal fun ResultViewModel.stop() = viewModelScope.launchSafe {
    loadMutex.withLock {
        if (!hasLoaded) return@launchSafe

        BookDownloader2.downloadInfoMutex.withLock {
            downloadProgress[loadId]?.let { downloadState ->
                when (downloadState.state) {
                    DownloadState.Nothing, DownloadState.IsDone, DownloadState.IsStopped, DownloadState.IsFailed -> {

                    }

                    else -> {
                        BookDownloader2.addPendingAction(
                            loadId,
                            DownloadActionType.Stop
                        )
                    }
                }
            }
        }
    }
}


internal fun ResultViewModel.downloadFrom(start: Int?) = viewModelScope.launchSafe {
    loadMutex.withLock {
        if (!hasLoaded) return@launchSafe
        val api = repo ?: return@launchSafe
        BookDownloader2.downloadInfoMutex.withLock {
            BookDownloader2.changeDownloadStart(load, api, start)
            downloadProgress[loadId]?.let { downloadState ->
                when (downloadState.state) {
                    DownloadState.IsPaused -> BookDownloader2.addPendingAction(
                        loadId,
                        DownloadActionType.Resume
                    )

                    DownloadState.IsPending -> {

                    }

                    // DownloadState.IsDone
                    else -> BookDownloader2.download(load, context ?: return@launchSafe)
                }
            } ?: run {
                BookDownloader2.download(load, context ?: return@launchSafe)
            }
        }
    }
}


internal fun ResultViewModel.download() = viewModelScope.launchSafe {
    loadMutex.withLock {
        if (!hasLoaded) return@launchSafe
        BookDownloader2.downloadInfoMutex.withLock {
            downloadProgress[loadId]?.let { downloadState ->
                when (downloadState.state) {
                    DownloadState.IsPaused -> BookDownloader2.addPendingAction(
                        loadId,
                        DownloadActionType.Resume
                    )

                    DownloadState.IsDone, DownloadState.IsPending -> {

                    }

                    else -> BookDownloader2.download(load, context ?: return@launchSafe)
                }
            } ?: run {
                BookDownloader2.download(load, context ?: return@launchSafe)
            }
        }
    }
}



internal fun ResultViewModel.isInReviews(): Boolean {
    return currentTabIndex.value == 1
}


internal fun ResultViewModel.deleteAlert() = viewModelScope.launch {
    loadMutex.withLock {
        if (!hasLoaded) return@launch
        val dialogClickListener = DialogInterface.OnClickListener { _, which ->
            when (which) {
                DialogInterface.BUTTON_POSITIVE -> {
                    delete()
                }

                DialogInterface.BUTTON_NEGATIVE -> {
                }
            }
        }
        val act = activity ?: return@launch
        val builder: AlertDialog.Builder = AlertDialog.Builder(act)
        builder.setMessage(act.getString(R.string.permanently_delete_format).format(load.name))
            .setTitle(R.string.delete)
            .setPositiveButton(R.string.delete, dialogClickListener)
            .setNegativeButton(R.string.cancel, dialogClickListener)
            .show()
    }
}


internal fun ResultViewModel.delete() = viewModelScope.launch {
    loadMutex.withLock {
        if (!hasLoaded) return@launch
        BookDownloader2.deleteNovel(load.author, load.name, apiName)
    }
}


internal fun ResultViewModel.getNote(): String? = userNote.value


internal fun ResultViewModel.updateNote(note: String?) {
    userNote.postValue(note)
    viewModelScope.launch {
        if (note.isNullOrBlank()) {
            removeKey("RESULT_USER_NOTE", loadId.toString())
        } else {
            setKey("RESULT_USER_NOTE", loadId.toString(), NoteWrapper(note))
        }
        loadMutex.withLock {
            if (!hasLoaded) return@launch
            updateBookmarkData()
            checkDuplicates()
            addToHistory()
        }
    }
}

internal fun ResultViewModel.bookmark(state: Int) = viewModelScope.launch {
    if (state != -1) { // -1 is Unbookmark
        // 1. Check current ID (Standard flow)
        val currentState = getKey<Int>(folder = RESULT_BOOKMARK_STATE, path = loadId.toString()) ?: -1
        if (currentState != -1 && currentState != state) {
            showToast(R.string.already_in_library)
        }

        // 2. Synchronous robust duplicate check (Cross-provider)
        val novel = (loadResponse.value as? Resource.Success)?.value
        if (novel != null) {
            val duplicate = findDuplicateState(novel.name, novel.author)
            if (duplicate != null && currentState == -1) {
                val context = context
                val catName = if (context != null) {
                    val systemCat = com.lagradost.quicknovel.ui.download.DownloadViewModel.systemCategories.find { it.id == duplicate }
                    if (systemCat != null) {
                        context.getString(systemCat.stringRes ?: R.string.bookmark)
                    } else {
                        val json = getKey<String>(com.lagradost.quicknovel.DOWNLOAD_SETTINGS, "CUSTOM_CATEGORIES", "[]") ?: "[]"
                        val mapper = com.lagradost.quicknovel.DataStore.mapper
                        val customCats = try { mapper.readValue(json, object : com.fasterxml.jackson.core.type.TypeReference<List<com.lagradost.quicknovel.ui.download.CategoryItem>>() {}) } catch(t: Throwable) { emptyList() }
                        val customCat = customCats.find { it.id == duplicate }
                        customCat?.name ?: "Library"
                    }
                } else "Library"
                
                showToast(if (context != null) context.getString(R.string.already_in_library) + " ($catName)" else "Already in Library ($catName)")
                
                // Trigger UI to show where it is
                duplicateBookmarkState.postValue(duplicate)
                return@launch
            }
        }
    }

    loadMutex.withLock {
        if (!hasLoaded) return@launch
        if (state == -1) {
            removeKey(RESULT_BOOKMARK_STATE, loadId.toString())
            removeKey(RESULT_BOOKMARK, loadId.toString())
        } else {
            setKey(
                RESULT_BOOKMARK_STATE, loadId.toString(), state
            )
            updateBookmarkData()
        }
        bookmarkState.postValue(state)
        readState.postValue(ReadType.fromSpinner(state))

        // SSOT: Sync with Room Database
        val context = context ?: return@withLock
        ioSafe {
            val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context).novelDao()
            if (state == -1) {
                dao.updateBookmarkType(loadId, null)
            } else {
                val existing = dao.getById(loadId)
                if (existing != null) {
                    dao.updateBookmarkType(loadId, state)
                } else {
                    dao.insert(
                        com.lagradost.quicknovel.db.NovelEntity(
                            id = loadId,
                            source = loadUrl,
                            name = load.name,
                            author = load.author,
                            posterUrl = load.posterUrl,
                            rating = load.rating,
                            peopleVoted = (load as? StreamResponse)?.peopleVoted,
                            views = (load as? StreamResponse)?.views,
                            synopsis = load.synopsis,
                            tags = load.tags,
                            apiName = apiName,
                            lastUpdated = null,
                            lastDownloaded = null,
                            bookmarkType = state
                        )
                    )
                }
            }
        }

        com.lagradost.quicknovel.ui.download.DownloadViewModel.bookmarkChanged.emit(Unit)
    }
}


internal fun ResultViewModel.toggleSyncEnabled() = viewModelScope.launch {
    loadMutex.withLock {
        if (!hasLoaded) return@launch
        val currentCached = getKey<ResultCached>(RESULT_BOOKMARK, loadId.toString()) ?: return@launch
        val isSyncEnabled = !currentCached.isSyncEnabled
        isSyncEnabledDisplay.postValue(isSyncEnabled)
        setKey(
            RESULT_BOOKMARK, loadId.toString(), currentCached.copy(isSyncEnabled = isSyncEnabled)
        )
    }
}


internal fun ResultViewModel.share() = viewModelScope.launch {
    loadMutex.withLock {
        if (!hasLoaded) return@launch

        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/plain"
        i.putExtra(Intent.EXTRA_SUBJECT, load.name)
        i.putExtra(Intent.EXTRA_TEXT, loadUrl)
        activity?.startActivity(Intent.createChooser(i, load.name))
    }
}


internal fun ResultViewModel.loadMoreReviews(verify: Boolean = true) = viewModelScope.launch {
    loadMutex.withLock {
        if (!hasLoaded) return@launch
        if (verify && currentTabIndex.value == 0) return@launch
        loadMoreReviews(loadUrl)
    }
}


internal fun ResultViewModel.setDownloadState(state: DownloadProgressState) {
    downloadStateValue = state
    downloadState.postValue(state)
}


