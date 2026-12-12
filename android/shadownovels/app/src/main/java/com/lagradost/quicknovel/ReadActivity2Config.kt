package com.lagradost.quicknovel

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.Voice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.TextView
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.EditText
import android.widget.LinearLayout
import android.net.Uri
import androidx.preference.PreferenceManager
import com.facebook.shimmer.ShimmerFrameLayout
import com.lagradost.quicknovel.ui.roundedbg.RoundedBgTextView
import com.lagradost.quicknovel.util.UsageStatsManager
import com.lagradost.quicknovel.util.DrawerHelper
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.animation.doOnEnd
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.children
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.jaredrummler.android.colorpicker.ColorPickerDialog
import com.jaredrummler.android.colorpicker.ColorPickerDialogListener
import com.lagradost.quicknovel.CommonActivity.showToast
import android.util.Log
import com.lagradost.quicknovel.DataStore.getKey
import com.lagradost.quicknovel.DataStore.setKey
import com.lagradost.quicknovel.util.ResultCached
import com.lagradost.quicknovel.TTSNotifications.TTS_NOTIFICATION_ID
import com.lagradost.quicknovel.databinding.ColorRoundCheckmarkBinding
import com.lagradost.quicknovel.databinding.DialogMlDownloadBinding
import com.lagradost.quicknovel.databinding.ReadBottomSettingsBinding
import com.lagradost.quicknovel.util.UIHelper.colorFromAttribute
import com.lagradost.quicknovel.shadowsync.HighlightSync
import com.lagradost.quicknovel.shadowsync.ShadowSync
import androidx.core.content.FileProvider
import com.lagradost.quicknovel.db.AppDatabase
import com.lagradost.quicknovel.ui.reader.HighlightsBottomSheet
import com.lagradost.quicknovel.ui.reader.LibraryChapterSearchSheet
import java.io.File
import java.util.UUID
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lagradost.quicknovel.util.UIHelper.fixPaddingStatusbar
import com.lagradost.quicknovel.util.UIHelper.getStatusBarHeight
import com.lagradost.quicknovel.util.UIHelper.popupMenu
import com.lagradost.quicknovel.util.getSafeInt
import com.lagradost.quicknovel.util.getSafeFloat
import com.lagradost.quicknovel.util.UIHelper.systemFonts
import com.lagradost.quicknovel.databinding.ReadMainBinding
import com.lagradost.quicknovel.databinding.SingleOverscrollChapterBinding
import com.lagradost.quicknovel.util.bindBackgroundEffects
import com.lagradost.quicknovel.util.getBackgroundEffectState
import com.lagradost.quicknovel.mvvm.Resource
import com.lagradost.quicknovel.mvvm.observe
import com.lagradost.quicknovel.mvvm.observeNullable
import com.lagradost.quicknovel.ui.CONFIG_COLOR
import com.lagradost.quicknovel.ui.CONFIG_FONT
import com.lagradost.quicknovel.ui.CONFIG_FONT_BOLD
import com.lagradost.quicknovel.databinding.ReadThemePickerBinding
import com.lagradost.quicknovel.ui.OrientationType
import com.lagradost.quicknovel.ui.ReadingType
import com.lagradost.quicknovel.ui.ScrollIndex
import com.lagradost.quicknovel.ui.ScrollVisibilityIndex
import com.lagradost.quicknovel.ui.ScrollVisibilityItem
import com.lagradost.quicknovel.ui.TextAdapter
import com.lagradost.quicknovel.ui.TextConfig
import com.lagradost.quicknovel.ui.TextVisualLine
import com.lagradost.quicknovel.ui.DictionaryBottomSheet
import com.lagradost.quicknovel.ui.TranslationBottomSheet
import com.lagradost.quicknovel.ui.ViewHolderState
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.lagradost.quicknovel.util.Coroutines.ioSafe
import com.lagradost.quicknovel.util.SingleSelectionHelper.showDialog
import com.lagradost.quicknovel.util.applyGlassStyle
import com.lagradost.quicknovel.util.divCeil
import com.lagradost.quicknovel.util.toPx
import com.lagradost.quicknovel.util.AuraTransparencyHelper
import java.lang.Integer.max
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlin.properties.Delegates



internal fun ReadActivity2.updateOtherTextConfig(config: TextConfig) {
    config.setArgs(binding.loadingText, CONFIG_FONT or CONFIG_COLOR)
    config.setArgs(binding.readBattery, CONFIG_FONT or CONFIG_COLOR or CONFIG_FONT_BOLD)
    config.setArgs(binding.readTimeClock, CONFIG_FONT or CONFIG_COLOR or CONFIG_FONT_BOLD)
    config.setArgs(binding.readLoadingProgressBar)
}


internal fun ReadActivity2.updatePadding() {
    val h = viewModel.paddingHorizontal.toPx
    val v = viewModel.paddingVertical.toPx
    binding.realText.apply {
        if (paddingLeft == h && paddingRight == h && paddingBottom == v && paddingTop == v) return
        setPadding(
            h,
            v,
            h,
            v
        )
        scrollToDesired()
    }
}


@SuppressLint("NotifyDataSetChanged")
internal fun ReadActivity2.updateTextAdapterConfig() {
    // this did not work so I just rebind everything, it does not happend often so idc
    textAdapter.notifyDataSetChanged()
    updateOtherTextConfig(textAdapter.config)
    /* binding.realText.apply {
         for (idx in 0..childCount) {//textLayoutManager.findFirstVisibleItemPosition()..textLayoutManager.findLastVisibleItemPosition()) {
             val viewHolder = getChildViewHolder(getChildAt(idx) ?: continue) ?: continue
             if (viewHolder !is TextAdapter.TextAdapterHolder) continue
             viewHolder.setConfig(textAdapter.config)
         }
     }*/
}


internal fun ReadActivity2.postDesired(view: View) {
    val currentDesired = viewModel.desiredIndex
    view.post {
        viewModel.desiredIndex = currentDesired
        scrollToDesired()
        updateTTSLine(viewModel.ttsLine.value)
    }
}


internal fun ReadActivity2.pushShadowProgress(force: Boolean = false) {
    val ctx = this
    val name = runCatching { viewModel.book.title() }.getOrNull() ?: return
    val idx = viewModel.desiredIndex ?: return
    // No resume pull yet this session: a restored/stale index must not push.
    if (lastShadowPullAtMs == 0L) return
    val total = runCatching { viewModel.book.size().coerceAtLeast(1) }.getOrDefault(1)
    if (idx.index !in 0 until total) return
    val percent = (idx.index.toDouble() / total.toDouble()).coerceIn(0.0, 1.0)
    updateShadowFinishedStamp(percent)
    val chapterHref = runCatching { viewModel.book.getChapterHref(idx.index) }.getOrNull()
    // Keep the continue prefs (background-sync source) fresh even when the
    // push below cannot reach the PC.
    ShadowSync.recordContinue(ctx, name, percent, idx.index, chapterHref = chapterHref)
    val pushKey = "${ShadowSync.bookId(name)}:${idx.index}:${idx.char}"
    if (!force && pushKey == lastShadowPushKey) return
    lifecycleScope.launch {
        val syncId = ShadowSync.syncIdForTitle(ctx, name)
        val localReadAt = ShadowSync.localReadAt(ctx, name, idx.index)
        val remote = ShadowSync.fetchProgress(ctx, syncId)
        if (ShadowSync.shouldSkipPush(remote, localReadAt, idx.index)) {
            Log.i("ShadowSync", "reader push skipped: PC record newer for $name")
            return@launch
        }
        lastShadowPushKey = pushKey
        val chapterLen = viewModel.chapterCharLength(idx.index)
        val intra = if (chapterLen != null && chapterLen > 0) {
            idx.char.toDouble() / chapterLen.toDouble()
        } else null
        val rec = ShadowSync.Progress(
            id = syncId,
            name = name,
            percent = percent,
            chapterHref = chapterHref,
            chapterIndex = idx.index,
            scrollOffset = idx.char,
            intraPercent = intra,
            updatedAt = System.currentTimeMillis(),
            device = "phone",
        )
        ShadowSync.push(ctx, rec)
    }
}


internal fun ReadActivity2.pullShadowProgressOnce() {
    val now = System.currentTimeMillis()
    if (now - lastShadowPullAtMs < 15000L) return
    lastShadowPullAtMs = now
    shadowPullInFlight = true
    val ctx = this
    // The book reveals as soon as it initializes locally; sync must never
    // gate visibility. Only the remote position fetch is time-capped, and
    // bookmarks/highlights sync after the position decision, off the
    // critical path. A late adoption still conceals only its own seek.
    lifecycleScope.launch {
        try {
            // The book loads async; onResume can beat the parse on slow devices,
            // which used to skip the pull for the whole session.
            var waitedMs = 0L
            while (!viewModel.isBookInitialized && waitedMs < 15_000L) {
                kotlinx.coroutines.delay(200)
                waitedMs += 200
            }
            val name = runCatching { viewModel.book.title() }.getOrNull() ?: return@launch
            val remote = kotlinx.coroutines.withTimeoutOrNull(2500) {
                val sid = ShadowSync.syncIdForTitle(ctx, name)
                ShadowSync.pull(ctx, sid)
            }
            lifecycleScope.launch {
                ShadowSync.syncBookmarks(ctx)
                HighlightSync.sync(ctx)
            }
            if (remote == null) return@launch
            if (remote.device == "phone" || remote.updatedAt <= 0L) return@launch
            // Let local restore settle.
            kotlinx.coroutines.delay(1200)
            val total = runCatching { viewModel.book.size().coerceAtLeast(1) }.getOrDefault(1)
            val target = ShadowSync.resolveRemoteChapter(
                chapterHref = remote.chapterHref,
                percent = remote.percent,
                totalChapters = total,
                localIndex = viewModel.currentIndex,
                remoteUpdatedAt = remote.updatedAt,
                // read_at keys are stored per chapter ("<title>/<index>").
                localReadAt = getKey<Long>(EPUB_CURRENT_POSITION_READ_AT, "${name}/${viewModel.currentIndex}") ?: 0L,
                nowMs = System.currentTimeMillis(),
                indexOfHref = { href -> runCatching { viewModel.book.indexOfChapterHref(href) }.getOrNull() },
            ) ?: return@launch
            // Remote is genuinely newer: conceal only this seek so the switch
            // itself is not seen, then reveal at the remote line.
            val previousIndex = viewModel.currentIndex
            shadowPositionPending = true
            binding.readNormalLayout.alpha = 0f
            viewModel.seekToChapter(target)
            updateShadowFinishedStamp(if (total > 0) target.toDouble() / total.toDouble() else 0.0)
            // Exact line: jump to the remote intra-chapter position once the
            // chapter has loaded (seekToChapter loads it asynchronously).
            var exactChar = remote.scrollOffset
            if (exactChar == null && remote.intraPercent != null) {
                kotlinx.coroutines.delay(700)
                exactChar = viewModel.chapterCharLength(target)?.let { (remote.intraPercent * it).toInt() }
            }
            if (exactChar != null && exactChar > 0) {
                kotlinx.coroutines.delay(700)
                val inner = viewModel.innerCharToIndex(target, exactChar) ?: 0
                viewModel.scrollToDesired(ScrollIndex(target, inner, exactChar), stampReadAt = false)
            }
            if (target != previousIndex || (exactChar != null && exactChar > 0)) {
                val chapterName = viewModel.book.getChapterTitle(target).asStringNull(ctx)
                showToast(if (chapterName != null) "Synced from PC · $chapterName" else "Synced from PC")
            }
        } finally {
            shadowPullInFlight = false
            shadowPositionPending = false
            binding.readNormalLayout.alpha = 1f
            binding.readOpeningOverlay.isVisible = false
            stopOpeningPulse()
        }
    }
}


internal fun ReadActivity2.updateShadowFinishedStamp(percent: Double) {
    binding.readFinishedStamp.isVisible = percent >= 0.995
}

internal fun ReadActivity2.createShadowHighlight(text: String, chapterIndex: Int) {
    val trimmed = text.trim()
    if (trimmed.isBlank()) return
    val ctx = this
    val name = runCatching { viewModel.book.title() }.getOrNull() ?: return
    val now = System.currentTimeMillis()
    val href = runCatching { viewModel.book.getChapterHref(chapterIndex) }.getOrNull()
    lifecycleScope.launch {
        val rec = HighlightSync.HighlightRec(
            id = UUID.randomUUID().toString(),
            bookId = ShadowSync.syncIdForTitle(ctx, name),
            name = name,
            chapterHref = href,
            chapterIndex = chapterIndex,
            cfi = "",
            text = trimmed,
            color = "yellow",
            createdAt = now,
            updatedAt = now,
            device = "phone",
        )
        HighlightSync.put(ctx, rec)
        updateTextAdapterConfig()
        showToast("Highlighted")
        HighlightSync.sync(ctx)
    }
}

internal fun ReadActivity2.showShadowHighlights() {
    val ctx = this
    val name = runCatching { viewModel.book.title() }.getOrNull() ?: return
    val sheet = HighlightsBottomSheet()
    lifecycleScope.launch {
        sheet.highlights = HighlightSync.allForBook(ctx, ShadowSync.syncIdForTitle(ctx, name))
        presentShadowHighlightsSheet(sheet)
    }
}

internal fun ReadActivity2.presentShadowHighlightsSheet(sheet: HighlightsBottomSheet) {
    sheet.onOpenHighlight = { rec ->
        val idx = rec.chapterIndex
            ?: rec.chapterHref?.let { runCatching { viewModel.book.indexOfChapterHref(it) }.getOrNull() }
        if (idx != null) viewModel.seekToChapter(idx) else showToast("Chapter not found in this book")
    }
    sheet.onDeleteHighlight = { rec ->
        HighlightSync.delete(this@presentShadowHighlightsSheet, rec.id)
        updateTextAdapterConfig()
        lifecycleScope.launch { HighlightSync.sync(this@presentShadowHighlightsSheet) }
    }
    sheet.show(supportFragmentManager, "highlights")
}

/** One-shot seek to a chapter href passed via intent (library chapter search results). */
internal fun ReadActivity2.applyShadowTargetHrefOnce() {
    val href = intent.getStringExtra("shadow_target_href")?.takeIf { it.isNotBlank() } ?: return
    intent.removeExtra("shadow_target_href")
    shadowPositionPending = true
    binding.readNormalLayout.alpha = 0f
    lifecycleScope.launch {
        try {
            var waitedMs = 0L
            while (!viewModel.isBookInitialized && waitedMs < 15_000L) {
                kotlinx.coroutines.delay(200)
                waitedMs += 200
            }
            val idx = runCatching { viewModel.book.indexOfChapterHref(href) }.getOrNull() ?: return@launch
            viewModel.seekToChapter(idx)
            kotlinx.coroutines.delay(800)
        } finally {
            shadowPositionPending = false
            binding.readNormalLayout.alpha = 1f
            binding.readOpeningOverlay.isVisible = false
            stopOpeningPulse()
        }
    }
}

/** One-shot seek to a chapter index passed via intent (Continue widget "Next chapter"). */
internal fun ReadActivity2.applyShadowTargetIndexOnce() {
    if (!intent.hasExtra("shadow_target_index")) return
    val index = intent.getIntExtra("shadow_target_index", -1)
    intent.removeExtra("shadow_target_index")
    if (index < 0) return
    shadowPositionPending = true
    binding.readNormalLayout.alpha = 0f
    lifecycleScope.launch {
        try {
            var waitedMs = 0L
            while (!viewModel.isBookInitialized && waitedMs < 15_000L) {
                kotlinx.coroutines.delay(200)
                waitedMs += 200
            }
            val size = runCatching { viewModel.book.size() }.getOrNull() ?: return@launch
            if (size <= 0) return@launch
            viewModel.seekToChapter(index.coerceIn(0, size - 1))
            kotlinx.coroutines.delay(800)
        } finally {
            shadowPositionPending = false
            binding.readNormalLayout.alpha = 1f
            binding.readOpeningOverlay.isVisible = false
            stopOpeningPulse()
        }
    }
}

internal fun ReadActivity2.showLibraryChapterSearch() {
    val ctx = this
    val sheet = LibraryChapterSearchSheet()
    sheet.onResultSelected = { hit ->
        val currentName = runCatching { viewModel.book.title() }.getOrNull()
        lifecycleScope.launch {
        val currentSyncId = currentName?.let { ShadowSync.syncIdForTitle(ctx, it) }
        if (currentSyncId != null && currentSyncId == hit.id) {
            val idx = runCatching { viewModel.book.indexOfChapterHref(hit.href) }.getOrNull()
            if (idx != null) viewModel.seekToChapter(idx) else showToast("Chapter not found in this book")
        } else {
            val novel = runCatching {
                AppDatabase.getDatabase(ctx).novelDao().getAll()
                    .firstOrNull {
                        it.name == hit.name || it.source == hit.name ||
                            ShadowSync.localHashId(ctx, it) == hit.id
                    }
            }.getOrNull()
            val file = novel?.filePath?.let { File(it) }
            val epub = file?.let { f ->
                when {
                    f.isFile && f.name.endsWith(".epub", true) -> f
                    f.isDirectory -> f.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".epub", true) }
                    else -> null
                }
            } ?: run {
                showToast("That book is not on this device")
                return@launch
            }
            val uri = runCatching {
                FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", epub)
            }.getOrDefault(Uri.fromFile(epub))
            val openIntent = Intent(ctx, ReadActivity2::class.java).apply {
                setDataAndType(uri, "quickstream")
                putExtra("shadow_target_href", hit.href)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            ctx.startActivity(openIntent)
            }
        }
    }
    sheet.show(supportFragmentManager, "library_chapter_search")
}


internal fun ReadActivity2.ensureShadowBookUploaded() {
    if (didUploadShadowBook) return
    didUploadShadowBook = true
    val ctx = this
    lifecycleScope.launch {
        var waitedMs = 0L
        while (!viewModel.isBookInitialized && waitedMs < 15_000L) {
            kotlinx.coroutines.delay(200)
            waitedMs += 200
        }
        val name = runCatching { viewModel.book.title() }.getOrNull() ?: return@launch
        // Reading history: record every opened book (all open paths funnel
        // through here). Previously only the online-preview flow wrote
        // HISTORY_FOLDER entries, so locally read books never appeared.
        withContext(Dispatchers.IO) {
            val historyNovel = AppDatabase.getDatabase(ctx).novelDao().getAll()
                .firstOrNull { it.name == name }
            if (historyNovel != null) {
                setKey(
                    HISTORY_FOLDER, historyNovel.id.toString(), ResultCached(
                        historyNovel.source,
                        historyNovel.name,
                        historyNovel.apiName,
                        historyNovel.id,
                        historyNovel.author,
                        historyNovel.posterUrl,
                        historyNovel.tags,
                        historyNovel.rating,
                        historyNovel.downloadTotal?.toInt() ?: 0,
                        System.currentTimeMillis(),
                        synopsis = historyNovel.synopsis
                    )
                )
            }
        }
        val existing = ShadowSync.listPcBookKeys(ctx)
        val id = ShadowSync.syncIdForTitle(ctx, name)
        if (existing.contains(id)) return@launch
        val db = com.lagradost.quicknovel.db.AppDatabase.getDatabase(ctx)
        val novel = withContext(Dispatchers.IO) {
            db.novelDao().getAll().firstOrNull {
                it.name == name || ShadowSync.localHashId(ctx, it) == id
            }
        } ?: return@launch
        val path = novel.filePath ?: return@launch
        val file = java.io.File(path)
        val epub = when {
            file.isFile && file.name.endsWith(".epub", true) -> file
            file.isDirectory -> file.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".epub", true) }
            else -> null
        } ?: return@launch
        ShadowSync.recordContinue(ctx, name, null, null, epub.absolutePath)
        ShadowSync.uploadBook(ctx, epub, name + ".epub")
    }
}


internal fun ReadActivity2.showFonts() {
    val currentFontName = viewModel.textFont ?: ""
    val sheet = com.lagradost.quicknovel.ui.reader.FontPickerBottomSheet.newInstance(
        currentFontName,
        binding.readNormalLayout.id
    )
    sheet.setListeners(
        onFontSelected = { fontFile ->
            viewModel.textFont = fontFile.file?.name ?: ""
        },
        onDeleteFont = { fontFile ->
            fontFile.file?.delete()
            showToast("Font deleted")
        },
        onAddCustomFont = {
            selectFontLauncher.launch("*/*")
        }
    )
    sheet.show(supportFragmentManager, "font_picker")
}


internal fun ReadActivity2.saveCustomFont(uri: android.net.Uri) {
    try {
        val contentResolver = contentResolver
        var name = "custom_font_${System.currentTimeMillis()}.ttf"
        val cursor = contentResolver.query(uri, null, null, null, null)
        if (cursor != null) {
            try {
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (index != -1) {
                        name = cursor.getString(index)
                    }
                }
            } finally {
                cursor.close()
            }
        }

        if (!name.endsWith(".ttf", ignoreCase = true) && !name.endsWith(".otf", ignoreCase = true)) {
            showToast("Please select a valid font (.ttf or .otf)")
            return
        }

        val tempFile = java.io.File(cacheDir, "temp_font_validate.ttf")
        contentResolver.openInputStream(uri)?.use { input ->
            tempFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }

        try {
            android.graphics.Typeface.createFromFile(tempFile.absolutePath)
            
            val folder = java.io.File(filesDir, "fonts")
            if (!folder.exists()) folder.mkdirs()
            val destFile = java.io.File(folder, name)
            tempFile.copyTo(destFile, overwrite = true)
            
            showToast("Font added: ${com.lagradost.quicknovel.util.UIHelper.parseFontFileName(name)}")
            viewModel.textFont = name
            binding.root.post { showFonts() }
        } catch (t: Throwable) {
            showToast("Invalid font format")
            tempFile.delete()
        }
        tempFile.delete()
    } catch (t: Throwable) {
        com.lagradost.quicknovel.mvvm.logError(t)
        showToast("Failed to save font")
    }
}



/*  private fun updateTimeText() {
      val string = if (viewModel.time12H) "hh:mm a" else "HH:mm"

      val currentTime: String = SimpleDateFormat(string, Locale.getDefault()).format(Date())

      binding.readTime.text = currentTime
      binding.readTime.postDelayed({ -> updateTimeText() }, 1000)
  }*/


internal fun ReadActivity2.setProgressOfOverscroll(index: Int, progress: Float) {
    val id = generateId(5, index, 0, 0)
    ((binding.realText.findViewHolderForItemId(id) as? ViewHolderState<*>)?.view as? SingleOverscrollChapterBinding)?.let {
        it.progress.max = 10000
        it.progress.progress = (progress.absoluteValue * 10000.0f).toInt()
        it.progress.alpha = if (progress.absoluteValue > 0.05f) 1.0f else 0.0f
    }
}


