package com.lagradost.quicknovel.shadowsync

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Highlights → markdown export (spec #53, phone side; PC shipped earlier).
 * Format mirrors the PC generator (pc/web/src/main.tsx
 * highlightsToMarkdown): per-book `# Title`, blockquoted text, optional
 * note line, then `> — Ch. N · YYYY-MM-DD`. Markdown only — the Anki TSV
 * half of the original spec was dropped by the maintainer.
 */
object HighlightExport {

    /** Live = not tombstoned, non-blank text; oldest first. */
    fun liveHighlights(recs: List<HighlightSync.HighlightRec>): List<HighlightSync.HighlightRec> =
        recs.filter { !it.deleted && it.text.isNotBlank() }.sortedBy { it.createdAt }

    fun chapterLabel(rec: HighlightSync.HighlightRec): String = when {
        rec.chapterIndex != null -> "Ch. ${rec.chapterIndex + 1}"
        !rec.chapterHref.isNullOrBlank() -> rec.chapterHref
            .substringAfterLast('/')
            .replace(Regex("\\.(xhtml|html)$", RegexOption.IGNORE_CASE), "")
        else -> "Unknown chapter"
    }

    fun highlightsToMarkdown(recs: List<HighlightSync.HighlightRec>, bookName: String): String {
        val utcDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val lines = mutableListOf("# ${bookName.ifBlank { "Highlights" }}", "")
        for (r in liveHighlights(recs)) {
            for (line in r.text.split("\r\n", "\n", "\r")) lines += "> $line"
            if (r.note.isNotBlank()) lines += "> — note: ${r.note}"
            val whenText = if (r.createdAt > 0) utcDate.format(Date(r.createdAt)) else ""
            lines += "> — ${chapterLabel(r)}${if (whenText.isNotBlank()) " · $whenText" else ""}"
            lines += ""
        }
        return lines.joinToString("\n")
    }

    /** All-books export: per-book sections grouped by book, sorted by name. */
    fun allHighlightsToMarkdown(recs: List<HighlightSync.HighlightRec>): String {
        val live = liveHighlights(recs)
        if (live.isEmpty()) return ""
        val byBook = live.groupBy { it.bookId }
        val parts = byBook.values
            .map { list -> list to (list.firstOrNull()?.name?.ifBlank { null } ?: "Unknown book") }
            .sortedBy { it.second.lowercase(Locale.ROOT) }
            .map { (list, name) -> highlightsToMarkdown(list, name) }
        return parts.joinToString("\n")
    }

    fun hasLiveHighlights(recs: List<HighlightSync.HighlightRec>): Boolean =
        recs.any { !it.deleted && it.text.isNotBlank() }

    /**
     * Writes [markdown] to a cache file and opens the Android share sheet
     * for it. Returns false when there is nothing to share.
     */
    fun shareMarkdown(context: Context, markdown: String, fileName: String = "shadownovels-highlights.md"): Boolean {
        if (markdown.isBlank()) return false
        return runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, fileName)
            file.writeText(markdown)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/markdown"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "ShadowNovels highlights")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share highlights"))
            true
        }.getOrDefault(false)
    }
}
