/*
 * Copyright (C) 2026 Ahmedsh29
 *
 * This file is part of ShadowNovels.
 *
 * ShadowNovels is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the
 * Free Software Foundation, version 3 of the License.
 *
 * ShadowNovels is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with ShadowNovels. If not, see <https://www.gnu.org/licenses/>.
 */
package com.lagradost.quicknovel.shadowsync

import android.content.Context
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.util.Log
import androidx.preference.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Highlights sync with the PC companion (GET/POST /api/highlights).
 *
 * Records are the PC HighlightRec shape (id, bookId, chapterHref, cfi, text,
 * note, color, timestamps, device, deleted tombstone) plus a phone-only
 * chapterIndex. PC-created records carry an epubjs CFI the phone cannot
 * interpret, so the phone anchors by chapterHref + selected text instead;
 * phone-created records carry cfi="" and anchor the same way on the PC list.
 * Merge is per-id last-write-wins including tombstones, mirroring bookmarks.
 */
object HighlightSync {
    private const val TAG = "HighlightSync"
    private const val PREF_LOCAL = "shadow_highlights_local_v1"

    data class HighlightRec(
        val id: String,
        val bookId: String,
        val name: String = "",
        val chapterHref: String? = null,
        val chapterIndex: Int? = null,
        val cfi: String = "",
        val text: String,
        val note: String = "",
        val color: String = "yellow",
        val createdAt: Long = System.currentTimeMillis(),
        val updatedAt: Long = System.currentTimeMillis(),
        val device: String = "phone",
        val deleted: Boolean = false,
    )

    private val lock = Any()

    @Volatile
    private var cache: Map<String, HighlightRec>? = null

    fun colorInt(name: String?): Int = when (name) {
        "green" -> 0xFF81C784.toInt()
        "blue" -> 0xFF64B5F6.toInt()
        "pink" -> 0xFFF48FB1.toInt()
        else -> 0xFFFFD54D.toInt()
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun loadLocal(context: Context): Map<String, HighlightRec> = synchronized(lock) {
        cache?.let { return@synchronized it }
        val map = mutableMapOf<String, HighlightRec>()
        runCatching {
            val raw = prefs(context).getString(PREF_LOCAL, null) ?: return@runCatching
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val rec = fromJson(arr.optJSONObject(i) ?: continue) ?: continue
                map[rec.id] = rec
            }
        }
        cache = map
        map
    }

    private fun persist(context: Context, map: Map<String, HighlightRec>) {
        synchronized(lock) {
            cache = map
            val arr = JSONArray()
            for (rec in map.values) arr.put(toJson(rec))
            prefs(context).edit().putString(PREF_LOCAL, arr.toString()).apply()
        }
    }

    fun put(context: Context, rec: HighlightRec) {
        val next = loadLocal(context).toMutableMap()
        next[rec.id] = rec
        persist(context, next)
    }

    fun delete(context: Context, id: String): HighlightRec? {
        val current = loadLocal(context)[id] ?: return null
        val tombstone = current.copy(
            deleted = true,
            updatedAt = System.currentTimeMillis(),
            device = "phone",
        )
        put(context, tombstone)
        return tombstone
    }

    fun allForBook(context: Context, bookId: String): List<HighlightRec> =
        loadLocal(context).values
            .filter { it.bookId == bookId && !it.deleted && it.text.isNotBlank() }
            .sortedBy { it.createdAt }

    /** Rewrite record bookIds through a legacy-slug -> hash-id alias map. */
    fun rekey(recs: Map<String, HighlightRec>, aliases: Map<String, String>): Map<String, HighlightRec> {
        var changed = false
        val out = LinkedHashMap<String, HighlightRec>()
        for ((id, rec) in recs) {
            val canon = aliases[rec.bookId]
            if (canon != null && canon != rec.bookId) {
                changed = true
                out[id] = rec.copy(bookId = canon)
            } else {
                out[id] = rec
            }
        }
        return if (changed) out else recs
    }

    fun rekey(context: Context, aliases: Map<String, String>) {
        val current = loadLocal(context)
        val next = rekey(current, aliases)
        if (next !== current) persist(context, next)
    }

    fun recsForChapter(
        context: Context,
        bookId: String,
        chapterIndex: Int,
        chapterHref: String?,
    ): List<HighlightRec> = allForBook(context, bookId).filter {
        matchesChapter(it.chapterIndex, it.chapterHref, chapterIndex, chapterHref)
    }

    /** Chapter identity by phone index, else normalized href (same rules as indexOfChapterHref). */
    fun matchesChapter(
        recChapterIndex: Int?,
        recHref: String?,
        chapterIndex: Int,
        chapterHref: String?,
    ): Boolean {
        if (recChapterIndex != null && recChapterIndex == chapterIndex) return true
        val a = normalizeHref(recHref ?: return false)
        val b = normalizeHref(chapterHref ?: return false)
        if (a.isBlank() || b.isBlank()) return false
        return a == b || a.endsWith("/$b") || b.endsWith("/$a") ||
            a.substringAfterLast('/') == b.substringAfterLast('/')
    }

    fun normalizeHref(h: String): String {
        var out = runCatching { java.net.URLDecoder.decode(h, "UTF-8") }.getOrDefault(h)
        while (out.startsWith("./")) out = out.substring(2)
        return out.trimStart('/')
    }

    /** Per-id last-write-wins merge, tombstones included. */
    fun merge(
        local: Map<String, HighlightRec>,
        remote: Map<String, HighlightRec>,
    ): Map<String, HighlightRec> {
        val out = LinkedHashMap<String, HighlightRec>()
        out.putAll(remote)
        for ((id, rec) in local) {
            val prev = out[id]
            if (prev == null || rec.updatedAt >= prev.updatedAt) out[id] = rec
        }
        return out
    }

    /**
     * Occurrences of [needle] in [text]: exact match first; if none, a
     * whitespace-collapsed match mapped back to original offsets (PC and
     * phone extract chapter text differently around newlines).
     */
    fun findRanges(text: String, needle: String): List<IntRange> {
        val target = needle.trim()
        if (target.isEmpty() || text.isEmpty()) return emptyList()
        val exact = mutableListOf<IntRange>()
        var from = 0
        while (true) {
            val i = text.indexOf(target, from)
            if (i < 0) break
            exact.add(i until i + target.length)
            from = i + target.length
        }
        if (exact.isNotEmpty()) return exact

        val norm = StringBuilder()
        val indexMap = mutableListOf<Int>()
        var inSpace = false
        for (i in text.indices) {
            val c = text[i]
            if (c.isWhitespace()) {
                if (!inSpace && norm.isNotEmpty()) {
                    norm.append(' ')
                    indexMap.add(i)
                }
                inSpace = true
            } else {
                norm.append(c)
                indexMap.add(i)
                inSpace = false
            }
        }
        val needleNorm = target.replace(Regex("\\s+"), " ")
        val normText = norm.toString()
        val out = mutableListOf<IntRange>()
        var fromN = 0
        while (true) {
            val i = normText.indexOf(needleNorm, fromN)
            if (i < 0) break
            val start = indexMap[i]
            var end = indexMap[i + needleNorm.length - 1] + 1
            if (text[indexMap[i + needleNorm.length - 1]].isWhitespace()) {
                while (end < text.length && text[end].isWhitespace()) end++
            }
            out.add(start until end)
            fromN = i + needleNorm.length
        }
        return out
    }

    /** Copy of [text] with this chapter's highlights spanned, or [text] unchanged. */
    fun styledText(
        context: Context,
        bookId: String,
        chapterIndex: Int,
        chapterHref: String?,
        text: CharSequence,
        bookName: String? = null,
    ): CharSequence {
        // bookName match covers the window before the canonical id for this
        // title has been computed this session (binding is synchronous).
        val recs = loadLocal(context).values
            .filter {
                (it.bookId == bookId || (bookName != null && it.name == bookName)) &&
                    !it.deleted && it.text.isNotBlank()
            }
            .filter { matchesChapter(it.chapterIndex, it.chapterHref, chapterIndex, chapterHref) }
        if (recs.isEmpty()) return text
        val spannable = SpannableString(text)
        val plain = text.toString()
        for (rec in recs) {
            for (range in findRanges(plain, rec.text)) {
                if (range.first in 0 until spannable.length && range.last + 1 <= spannable.length) {
                    spannable.setSpan(
                        BackgroundColorSpan(colorInt(rec.color)),
                        range.first,
                        range.last + 1,
                        SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                }
            }
        }
        return spannable
    }

    fun toJson(rec: HighlightRec): JSONObject = JSONObject().apply {
        put("id", rec.id)
        put("bookId", rec.bookId)
        if (rec.name.isNotBlank()) put("name", rec.name)
        if (!rec.chapterHref.isNullOrBlank()) put("chapterHref", rec.chapterHref)
        if (rec.chapterIndex != null) put("chapterIndex", rec.chapterIndex)
        put("cfi", rec.cfi)
        put("text", rec.text)
        if (rec.note.isNotBlank()) put("note", rec.note)
        put("color", rec.color)
        put("createdAt", rec.createdAt)
        put("updatedAt", rec.updatedAt)
        put("device", rec.device)
        if (rec.deleted) put("deleted", true)
    }

    fun fromJson(obj: JSONObject): HighlightRec? = runCatching {
        HighlightRec(
            id = obj.getString("id"),
            bookId = obj.optString("bookId"),
            name = obj.optString("name"),
            chapterHref = obj.optString("chapterHref").ifBlank { null },
            chapterIndex = if (obj.has("chapterIndex")) obj.optInt("chapterIndex") else null,
            cfi = obj.optString("cfi"),
            text = obj.optString("text"),
            note = obj.optString("note"),
            color = obj.optString("color", "yellow").ifBlank { "yellow" },
            createdAt = obj.optLong("createdAt", 0L),
            updatedAt = obj.optLong("updatedAt", 0L),
            device = obj.optString("device", "unknown"),
            deleted = obj.optBoolean("deleted", false),
        )
    }.getOrNull()

    /**
     * Pull remote highlights, merge last-write-wins with the local store,
     * push anything newer locally. Safe to call on every reader resume.
     */
    suspend fun sync(context: Context): Boolean = withContext(Dispatchers.IO) {
        val base = ShadowSync.pcUrl(context)
        if (!ShadowSync.isEnabled(context) || base.isBlank()) return@withContext false
        runCatching {
            val novels = runCatching {
                com.lagradost.quicknovel.db.AppDatabase.getDatabase(context).novelDao().getAll()
            }.getOrDefault(emptyList())
            ShadowSync.ensureHashMigration(context, novels)
            val remote = fetchRemote(base, context)
            val merged = merge(loadLocal(context), remote)
            val changed = merged.values.filter { remote[it.id]?.updatedAt != it.updatedAt }
            if (changed.isNotEmpty()) {
                val body = JSONObject().put(
                    "highlights",
                    JSONArray().apply { changed.forEach { put(toJson(it)) } },
                )
                if (!ShadowSync.httpPostJson("$base/api/highlights", body, context)) {
                    throw IllegalStateException("highlight push failed")
                }
            }
            persist(context, merged)
            ShadowSync.recordSync(context, true, "Highlights synced")
            true
        }.onFailure {
            Log.w(TAG, "highlight sync failed", it)
            ShadowSync.recordSync(context, false, "Highlight sync failed")
        }.getOrDefault(false)
    }

    private fun fetchRemote(base: String, context: Context): Map<String, HighlightRec> {
        val text = ShadowSync.httpGetText("$base/api/highlights", context = context)
            ?: throw IllegalStateException("highlight pull failed")
        val highlights = JSONObject(text).optJSONObject("highlights") ?: JSONObject()
        val out = mutableMapOf<String, HighlightRec>()
        for (id in highlights.keys()) {
            val rec = fromJson(highlights.optJSONObject(id) ?: continue) ?: continue
            out[rec.id] = rec
        }
        return out
    }
}
