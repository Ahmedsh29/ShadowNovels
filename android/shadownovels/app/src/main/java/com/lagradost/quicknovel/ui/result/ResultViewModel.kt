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


class ResultViewModel : ViewModel() {
    companion object {
        val chapterSortingMethods = arrayOf(
            SortingMethod(R.string.chapter_sort, CHAPTER_SORT, REVERSE_CHAPTER_SORT),
            SortingMethod(R.string.last_read_sort, LAST_ACCES_SORT, REVERSE_LAST_ACCES_SORT),
        )
        var sortChapterBy by PreferenceDelegate(RESULT_CHAPTER_SORT, CHAPTER_SORT, Int::class)

        var filterChapterByDownloads by PreferenceDelegate(
            RESULT_CHAPTER_FILTER_DOWNLOADED,
            false,
            Boolean::class
        )
        var filterChapterByBookmarked by PreferenceDelegate(
            RESULT_CHAPTER_FILTER_BOOKMARKED,
            false,
            Boolean::class
        )
        var filterChapterByRead by PreferenceDelegate(
            RESULT_CHAPTER_FILTER_READ,
            true,
            Boolean::class
        )
        var filterChapterByUnread by PreferenceDelegate(
            RESULT_CHAPTER_FILTER_UNREAD,
            true,
            Boolean::class
        )
    }

    val selectedChapters = MutableLiveData<Set<String>>(emptySet())
    val isInSelectionMode = MutableLiveData<Boolean>(false)
    val isBatchDownloading = MutableLiveData<Boolean>(false)

    internal fun orderChapters(list: List<ChapterData>): List<ChapterData> {
        val filterRead = filterChapterByRead
        val filterUnread = filterChapterByUnread
        val filterDownloaded = filterChapterByDownloads
        val filterBookmarked = filterChapterByBookmarked
        val state = downloadState.value
        val sort = sortChapterBy

        return list.filter { chapter ->
            val read = hasReadChapter(chapter)
            val bookmarked = hasBookmarkedChapter(chapter)
            val downloaded = (state != null && state.progress > (chapterIndex(chapter) ?: Int.MAX_VALUE))
            
            val passesReadFilter = if (filterRead == filterUnread) true 
                                   else if (filterRead) read 
                                   else !read

            val passesBookmarkFilter = if (filterBookmarked) bookmarked else true
            val passesDownloadFilter = if (filterDownloaded) downloaded else true

            passesReadFilter && passesBookmarkFilter && passesDownloadFilter
        }.let { filtered ->
            when (sort) {
                REVERSE_CHAPTER_SORT -> filtered.asReversed()
                LAST_ACCES_SORT -> filtered.sortedByDescending { getChapterReadTime(it) ?: 0L }
                REVERSE_LAST_ACCES_SORT -> filtered.sortedBy { getChapterReadTime(it) ?: 0L }
                else -> filtered // CHAPTER_SORT
            }
        }
    }

    var repo: APIRepository? = null

    var isGetLoaded = false

    var id: MutableLiveData<Int> = MutableLiveData<Int>(-1)
    var readState: MutableLiveData<ReadType> = MutableLiveData<ReadType>(ReadType.NONE)
    var bookmarkState: MutableLiveData<Int> = MutableLiveData<Int>(-1)
    val duplicateBookmarkState = MutableLiveData<Int?>(null)

    var apiName : String = ""

    /*This is to detect whether it actually returned to
     the fragment after reading a chapter, and thus update the list of chapters.*/
    var isResume = false

    val currentTabIndex: MutableLiveData<Int> by lazy {
        MutableLiveData<Int>(0)
    }

    val currentTabPosition: MutableLiveData<Int> by lazy {
        MutableLiveData<Int>(0)
    }

    internal val loadMutex = Mutex()
    internal lateinit var load: LoadResponse

    internal fun isLoadInitialized(): Boolean = ::load.isInitialized
    internal var loadId: Int = 0
    internal var loadUrl: String = ""
    var hasLoaded: Boolean = false
    val userNote: MutableLiveData<String?> = MutableLiveData(null)
    val isSyncEnabledDisplay: MutableLiveData<Boolean> = MutableLiveData(false)


    val loadResponse: MutableLiveData<Resource<LoadResponse>?> =
        MutableLiveData<Resource<LoadResponse>?>()

    val chapters: MutableLiveData<List<ChapterData>?> =
        MutableLiveData<List<ChapterData>?>()

    val reviews: MutableLiveData<Resource<ArrayList<UserReview>>> by lazy {
        MutableLiveData<Resource<ArrayList<UserReview>>>()
    }
    internal var currentReviews: ArrayList<UserReview> = arrayListOf()

    internal val reviewPage: MutableLiveData<Int> by lazy {
        MutableLiveData<Int>(0)
    }

    internal val loadMoreReviewsMutex = Mutex()
    internal var cachedChapters: HashMap<ChapterData, Int> = hashMapOf()

    internal var updateNoteJob: Job? = null
    internal fun String.normalize(): String {
        return this.lowercase().replace(Regex("[^a-z0-9]"), "").trim()
    }

    init {
        // BookDownloader2.downloadDataChanged += ::progressDataChanged
        BookDownloader2.downloadProgressChanged += ::progressChanged
        BookDownloader2.downloadRemoved += ::downloadRemoved
    }

    override fun onCleared() {
        super.onCleared()
        BookDownloader2.downloadProgressChanged -= ::progressChanged
        //BookDownloader2.downloadDataChanged -= ::progressDataChanged
        BookDownloader2.downloadRemoved -= ::downloadRemoved
    }

    val downloadState: MutableLiveData<DownloadProgressState> by lazy {
        MutableLiveData<DownloadProgressState>(null)
    }
    internal var downloadStateValue: DownloadProgressState? = null

}

data class NoteWrapper(val note: String? = "")