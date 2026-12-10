package com.lagradost.quicknovel.ui.download
import com.lagradost.quicknovel.sanitizeFilename
import com.lagradost.quicknovel.getDirectory
import com.lagradost.quicknovel.renameNovelOnDisk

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


internal fun DownloadViewModel.renameBookAlert(card: DownloadFragment.DownloadDataLoaded) {
    val act = activity ?: return
    val input = android.widget.EditText(act).apply {
        setText(card.name)
        setSelection(text?.length ?: 0)
        hint = "Book name"
        setSingleLine(true)
        setPadding(48, 32, 48, 16)
    }
    com.google.android.material.dialog.MaterialAlertDialogBuilder(act)
        .setTitle("Edit name")
        .setView(input)
        .setPositiveButton("Save") { _, _ ->
            val newName = input.text?.toString()?.trim().orEmpty()
            if (newName.isNotBlank() && newName != card.name) {
                ioSafe {
                    // Move on-disk folder so cover/files stay attached.
                    BookDownloader2Helper.renameNovelOnDisk(act, card.apiName, card.author, card.name, newName)
                    val dao = com.lagradost.quicknovel.db.AppDatabase.getDatabase(act).novelDao()
                    dao.updateName(card.id, newName)
                    // Update filePath if it pointed inside the old name folder.
                    val oldDir = BookDownloader2Helper.getDirectory(
                        BookDownloader2Helper.sanitizeFilename(card.apiName),
                        BookDownloader2Helper.sanitizeFilename(card.author ?: ""),
                        BookDownloader2Helper.sanitizeFilename(card.name)
                    )
                    val newDir = BookDownloader2Helper.getDirectory(
                        BookDownloader2Helper.sanitizeFilename(card.apiName),
                        BookDownloader2Helper.sanitizeFilename(card.author ?: ""),
                        BookDownloader2Helper.sanitizeFilename(newName)
                    )
                    val fp = card.filePath
                    if (!fp.isNullOrBlank() && fp.contains(oldDir)) {
                        dao.updateFilePath(card.id, fp.replace(oldDir, newDir))
                    }
                    BookMetaEdits.setName(card.id, newName)
                    cardsDataMutex.withLock {
                        val cur = cardsData[card.id]
                        if (cur != null) cardsData[card.id] = cur.copy(name = newName, filePath = if (!fp.isNullOrBlank() && fp.contains(oldDir)) fp.replace(oldDir, newDir) else fp)
                    }
                    cardsUpdateFlow.tryEmit(Unit)
                }
            }
        }
        .setNegativeButton("Cancel", null)
        .show()
}


internal fun DownloadViewModel.getRelevanceScore(title: String): Int {
    if (activeQuery.isBlank()) return 0
    val titleLower = title.lowercase()
    val queryLower = activeQuery
    
    // 1. Exact case-insensitive match
    if (titleLower == queryLower) return 1000
    
    // 2. Starts with query
    if (titleLower.startsWith(queryLower)) return 800
    
    // 3. Starts with query after stripping "the ", "a ", "an "
    val cleanTitle = titleLower.replaceFirst(Regex("^(the|a|an)\\s+"), "")
    if (cleanTitle.startsWith(queryLower)) return 700
    
    // 4. Contains query as a whole word
    val wordRegex = Regex("\\b${Regex.escape(queryLower)}\\b")
    if (wordRegex.containsMatchIn(titleLower)) return 600
    
    // 5. Substring match
    if (titleLower.contains(queryLower)) return 400
    
    // 6. All query words exist in the title
    val queryWords = queryLower.split("\\s+".toRegex()).filter { it.isNotEmpty() }
    if (queryWords.isNotEmpty()) {
        val allWordsMatch = queryWords.all { word -> titleLower.contains(word) }
        if (allWordsMatch) return 300
    }
    
    // 7. Fallback to fuzzy search only if partial ratio is high (>= 75)
    val fuzzy = FuzzySearch.partialRatio(titleLower, queryLower)
    if (fuzzy >= 75) return 100 + fuzzy
    
    return 0
}


internal fun DownloadViewModel.matchesQuery(x: String): Boolean {
    if (activeQuery.isBlank()) return true
    return getRelevanceScore(x) > 0
}


