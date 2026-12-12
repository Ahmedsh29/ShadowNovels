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
import android.util.Log
import androidx.preference.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import com.lagradost.quicknovel.DataStore.getKey
import com.lagradost.quicknovel.EPUB_CURRENT_POSITION_READ_AT
import com.lagradost.quicknovel.getFilenameIMG
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * ShadowNovels progress sync with the PC companion.
 *
 * Contract: see sync/PROGRESS_FORMAT.md in the ShadowNovels repo.
 * The PC companion serves GET/POST /api/progress on the LAN.
 */
object ShadowSync {
    private const val TAG = "ShadowSync"
    const val PREF_PC_URL = "shadow_pc_sync_url"
    const val PREF_PC_TOKEN = "shadow_pc_sync_token"
    const val PREF_ENABLED = "shadow_sync_enabled"
    const val PREF_LAST_SYNC_AT = "shadow_last_sync_at"
    const val PREF_LAST_SYNC_OK = "shadow_last_sync_ok"
    const val PREF_LAST_SYNC_MSG = "shadow_last_sync_msg"
    const val PREF_CONTINUE_NAME = "shadow_continue_name"
    const val PREF_CONTINUE_PCT = "shadow_continue_pct"
    const val PREF_CONTINUE_CHAPTER = "shadow_continue_chapter"
    const val PREF_CONTINUE_PATH = "shadow_continue_path"
    const val PREF_CONTINUE_HREF = "shadow_continue_href"
    const val PREF_LAST_WORKER_SIG = "shadow_last_worker_sig"
    const val PREF_BOOKMARKS_SNAPSHOT = "shadow_bookmarks_snapshot"
    const val PREF_BOOKMARKS_APPLIED = "shadow_bookmarks_applied"
    const val PREF_HASH_IDS = "shadow_book_hash_ids_v1"
    const val PREF_SERVER_IDS = "shadow_pc_book_ids_v1"
    const val PREF_HASH_MIGRATION = "shadow_hash_migration_v1"

    data class Progress(
        val id: String,
        val name: String,
        val percent: Double,
        val chapterHref: String? = null,
        val chapterIndex: Int? = null,
        val scrollOffset: Int? = null,
        val intraPercent: Double? = null,
        val cfi: String? = null,
        val updatedAt: Long = System.currentTimeMillis(),
        val device: String = "phone",
    )

    data class BookmarkRec(
        val id: String,
        val name: String,
        val bookmarkType: Int,
        val updatedAt: Long = System.currentTimeMillis(),
        val device: String = "phone",
    )

    data class BackupEntry(
        val name: String,
        val savedAt: Long,
        val bookCount: Int,
    )

    data class ConnectionTest(val ok: Boolean, val message: String)

    data class ChapterHit(
        val id: String,
        val name: String,
        val bookTitle: String,
        val chapter: String,
        val href: String,
    )

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(PREF_ENABLED, false)

    fun pcUrl(context: Context): String =
        prefs(context).getString(PREF_PC_URL, "")?.trim()?.trimEnd('/') ?: ""

    fun pcToken(context: Context): String =
        prefs(context).getString(PREF_PC_TOKEN, "")?.trim().orEmpty()

    /** `Authorization` header value for a token, or null when unset (spec #39). */
    fun authHeaderValue(token: String): String? =
        token.trim().takeIf { it.isNotBlank() }?.let { "Bearer $it" }

    internal fun applyAuth(conn: HttpURLConnection, context: Context?) {
        if (context == null) return
        authHeaderValue(pcToken(context))?.let { conn.setRequestProperty("Authorization", it) }
    }

    /** Token query param from a `shadownovels://connect?url=…&token=…` link/QR payload. */
    fun tokenFromConnectLink(raw: String): String? =
        Regex("[?&]token=([^&]+)").find(raw)?.groupValues?.getOrNull(1)
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            ?.trim()?.takeIf { it.isNotEmpty() }

    fun bookId(name: String): String {
        val stem = name.replace(Regex("\\.epub$", RegexOption.IGNORE_CASE), "")
        return stem.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "book" }
    }

    /** Canonical content-hash Book ID (spec #33): "b_" + 16 hex of SHA-256. */
    fun hashIdForBytes(bytes: ByteArray): String =
        "b_" + java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }.take(16)

    fun hashIdFromFullHex(fullHex: String?): String? =
        if (fullHex != null && fullHex.matches(Regex("[0-9a-fA-F]{64}"))) {
            "b_" + fullHex.lowercase(Locale.ROOT).take(16)
        } else {
            null
        }

    /** EPUB file for a novel filePath (file or folder path), or null. */
    fun epubFileForPath(path: String?): java.io.File? {
        if (path.isNullOrBlank()) return null
        val file = java.io.File(path)
        return when {
            file.isFile && file.name.endsWith(".epub", true) -> file
            file.isDirectory -> file.walkTopDown().firstOrNull {
                it.isFile && it.name.endsWith(".epub", true)
            }
            else -> null
        }
    }

    private val syncIdCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Last computed sync id for a title (sync-thread writes, UI-thread reads). */
    fun cachedSyncIdForTitle(title: String): String? = syncIdCache[title]

    private fun rememberSyncId(title: String, id: String): String {
        syncIdCache[title] = id
        return id
    }

    /**
     * Content-hash id for a local EPUB file, cached in prefs keyed by path
     * with (size, mtime) validation so steady-state sync never re-hashes.
     * Returns null when the file is missing/unreadable. IO only.
     */
    fun hashIdForFile(context: Context, file: java.io.File): String? {
        if (!file.isFile) return null
        val key = file.absolutePath
        val cache = runCatching { JSONObject(prefs(context).getString(PREF_HASH_IDS, "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        val hit = cache.optJSONObject(key)
        val size = file.length()
        val mtime = file.lastModified()
        if (hit != null && hit.optLong("s") == size && hit.optLong("m") == mtime) {
            hit.optString("id").takeIf { it.isNotBlank() }?.let { return it }
        }
        val id = runCatching { "b_" + sha256File(file).take(16) }.getOrNull() ?: return null
        cache.put(key, JSONObject().put("id", id).put("s", size).put("m", mtime))
        prefs(context).edit().putString(PREF_HASH_IDS, cache.toString()).apply()
        return id
    }

    /** Hash id from the novel's stored SHA-256, else from its local file. IO only. */
    fun localHashId(context: Context, novel: com.lagradost.quicknovel.db.NovelEntity): String? =
        hashIdFromFullHex(novel.hash)
            ?: epubFileForPath(novel.filePath)?.let { hashIdForFile(context, it) }

    private fun cachedServerIdMap(context: Context): Map<String, String> {
        val obj = runCatching { JSONObject(prefs(context).getString(PREF_SERVER_IDS, "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        val out = mutableMapOf<String, String>()
        for (k in obj.keys()) out[k] = obj.optString(k)
        return out
    }

    /**
     * PC catalog id lookup keys (relative name, basename, title) -> hash id.
     * Refreshed from GET /api/books when reachable; falls back to the cache.
     * IO only.
     */
    suspend fun serverBookIdMap(context: Context): Map<String, String> {
        val base = pcUrl(context)
        if (isEnabled(context) && base.isNotBlank()) {
            runCatching {
                val text = httpGetText("$base/api/books", readTimeout = 15000, context = context)
                    ?: return@runCatching
                val arr = JSONObject(text).optJSONArray("books") ?: return@runCatching
                val map = mutableMapOf<String, String>()
                for (i in 0 until arr.length()) {
                    val b = arr.optJSONObject(i) ?: continue
                    val id = b.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val name = b.optString("name").takeIf { it.isNotBlank() } ?: continue
                    map[name] = id
                    map[name.substringAfterLast('/')] = id
                    b.optString("title").takeIf { it.isNotBlank() }?.let { map[it] = id }
                }
                if (map.isNotEmpty()) {
                    prefs(context).edit()
                        .putString(PREF_SERVER_IDS, JSONObject(map).toString()).apply()
                    return map
                }
            }
        }
        return cachedServerIdMap(context)
    }

    /** Canonical sync id for one novel: stored/file hash, else PC catalog, else legacy slug. */
    suspend fun syncIdForNovel(
        context: Context,
        novel: com.lagradost.quicknovel.db.NovelEntity,
    ): String {
        localHashId(context, novel)?.let { return rememberSyncId(novel.name, it) }
        val server = serverBookIdMap(context)
        val src = novel.source
        val byName = server[novel.name]
            ?: server[novel.filePath?.let { java.io.File(it).name } ?: ""]
            ?: if (src.endsWith(".epub", true) && !src.contains("://") && !src.startsWith("/")) {
                server[src] ?: server[src.substringAfterLast('/')]
            } else {
                null
            }
        if (byName != null) return rememberSyncId(novel.name, byName)
        val fromNameParam = Regex("[?&]name=([^&]+)").find(src)?.groupValues?.getOrNull(1)
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
        if (fromNameParam != null) {
            (server[fromNameParam] ?: server[fromNameParam.substringAfterLast('/')])
                ?.let { return rememberSyncId(novel.name, it) }
        }
        // Last resort for books with no local file and no PC catalog entry:
        // slug identity keeps them syncing (the server alias-resolves it when
        // a catalog file later matches) instead of silently not syncing.
        return rememberSyncId(novel.name, bookId(novel.name))
    }

    /**
     * Canonical sync id for a book opened by title (spec #33): the novel's
     * content-hash id when it has a stored/local file hash, else the PC
     * catalog id for its source/title, else the legacy slug (removed once
     * every synced book carries a hash id).
     */
    suspend fun syncIdForTitle(context: Context, title: String): String = withContext(Dispatchers.IO) {
        val byTitle = bookId(title)
        val novels = runCatching {
            com.lagradost.quicknovel.db.AppDatabase.getDatabase(context).novelDao().getAll()
        }.getOrNull()
        if (novels != null) ensureHashMigration(context, novels)
        val novel = novels?.firstOrNull { it.name == title || bookId(it.name) == byTitle }
        if (novel != null) {
            syncIdForNovel(context, novel)
        } else {
            val server = serverBookIdMap(context)
            (server[title] ?: server[byTitle])?.let { rememberSyncId(title, it) } ?: byTitle
        }
    }

    private val migrationLock = Any()

    /**
     * One-time rekey of phone-side stores keyed by legacy slug ids (bookmark
     * snapshot/applied prefs, highlights) to content-hash ids. Idempotent:
     * guarded by PREF_HASH_MIGRATION after the first successful pass.
     */
    internal suspend fun ensureHashMigration(
        context: Context,
        novels: List<com.lagradost.quicknovel.db.NovelEntity>,
    ) {
        if (prefs(context).getInt(PREF_HASH_MIGRATION, 0) >= 1) return
        synchronized(migrationLock) {
            if (prefs(context).getInt(PREF_HASH_MIGRATION, 0) >= 1) return
            runCatching {
                val aliases = mutableMapOf<String, String>()
                val ambiguous = mutableSetOf<String>()
                for (novel in novels) {
                    val hashId = localHashId(context, novel) ?: continue
                    for (slug in listOf(novel.name, novel.filePath?.let { java.io.File(it).name } ?: "")) {
                        if (slug.isBlank()) continue
                        val key = bookId(slug)
                        val prev = aliases[key]
                        if (prev != null && prev != hashId) ambiguous += key else aliases[key] = hashId
                    }
                }
                aliases.keys.removeAll(ambiguous)
                if (aliases.isNotEmpty()) {
                    rekeyBookmarkPrefs(context, aliases)
                    HighlightSync.rekey(context, aliases)
                }
                prefs(context).edit().putInt(PREF_HASH_MIGRATION, 1).apply()
            }.onFailure { Log.w(TAG, "hash id migration failed", it) }
        }
    }

    private fun rekeyBookmarkPrefs(context: Context, aliases: Map<String, String>) {
        val p = prefs(context)
        // Snapshot: {bid: {"t": type, "n": name}} — on collision prefer a
        // non-zero bookmark type.
        runCatching {
            val snap = JSONObject(p.getString(PREF_BOOKMARKS_SNAPSHOT, "{}") ?: "{}")
            val out = JSONObject()
            for (bid in snap.keys()) {
                val rec = snap.optJSONObject(bid) ?: continue
                val canon = aliases[bid] ?: bid
                val prev = out.optJSONObject(canon)
                if (prev == null || (prev.optInt("t") == 0 && rec.optInt("t") != 0)) {
                    out.put(canon, rec)
                }
            }
            p.edit().putString(PREF_BOOKMARKS_SNAPSHOT, out.toString()).apply()
        }
        // Applied: {bid: updatedAt} — on collision keep the max timestamp.
        runCatching {
            val applied = JSONObject(p.getString(PREF_BOOKMARKS_APPLIED, "{}") ?: "{}")
            val out = JSONObject()
            for (bid in applied.keys()) {
                val canon = aliases[bid] ?: bid
                val ts = applied.optLong(bid, 0L)
                if (ts > out.optLong(canon, 0L)) out.put(canon, ts)
            }
            p.edit().putString(PREF_BOOKMARKS_APPLIED, out.toString()).apply()
        }
    }

    fun recordSync(context: Context, ok: Boolean, msg: String) {
        prefs(context).edit()
            .putLong(PREF_LAST_SYNC_AT, System.currentTimeMillis())
            .putBoolean(PREF_LAST_SYNC_OK, ok)
            .putString(PREF_LAST_SYNC_MSG, msg)
            .apply()
    }

    fun recordContinue(
        context: Context,
        name: String,
        percent: Double? = null,
        chapterIndex: Int? = null,
        filePath: String? = null,
        chapterHref: String? = null,
    ) {
        val p = prefs(context)
        val sameBook = p.getString(PREF_CONTINUE_NAME, null) == name
        val edit = p.edit().putString(PREF_CONTINUE_NAME, name)
        if (percent != null) edit.putFloat(PREF_CONTINUE_PCT, percent.toFloat())
        if (chapterIndex != null) edit.putInt(PREF_CONTINUE_CHAPTER, chapterIndex + 1)
        if (chapterHref != null) edit.putString(PREF_CONTINUE_HREF, chapterHref)
        val path = filePath ?: if (sameBook) p.getString(PREF_CONTINUE_PATH, null) else null
        edit.putString(PREF_CONTINUE_PATH, path)
        edit.apply()
        runCatching { ContinueReadingWidget.updateAll(context) }
    }

    internal fun httpGetText(url: String, readTimeout: Int = 4000, context: Context? = null): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 3000
            this.readTimeout = readTimeout
            applyAuth(this, context)
        }
        val text = conn.inputStream.bufferedReader().readText()
        conn.disconnect()
        text
    }.getOrNull()

    internal fun httpPostJson(url: String, body: JSONObject, context: Context? = null): Boolean = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 3000
            readTimeout = 5000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            applyAuth(this, context)
        }
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val ok = conn.responseCode in 200..299
        conn.disconnect()
        ok
    }.getOrDefault(false)

    fun bookmarkToJson(rec: BookmarkRec): JSONObject = JSONObject().apply {
        put("id", rec.id)
        put("name", rec.name)
        put("bookmarkType", rec.bookmarkType)
        put("updatedAt", rec.updatedAt)
        put("device", rec.device)
    }

    fun bookmarkFromJson(obj: JSONObject): BookmarkRec? = runCatching {
        BookmarkRec(
            id = obj.getString("id"),
            name = obj.optString("name", obj.getString("id")),
            bookmarkType = obj.optInt("bookmarkType", 0),
            updatedAt = obj.optLong("updatedAt", 0L),
            device = obj.optString("device", "unknown"),
        )
    }.getOrNull()

    /**
     * Automatic starred-book (bookmarkType) sync, both ways, last-write-wins
     * per book. Pushes local changes since the last snapshot, then applies
     * newer remote records. Safe to call on every reader resume.
     */
    suspend fun syncBookmarks(context: Context): Boolean = withContext(Dispatchers.IO) {
        val base = pcUrl(context)
        if (!isEnabled(context) || base.isBlank()) return@withContext false
        runCatching {
            val db = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context)
            val dao = db.novelDao()
            val novels = dao.getAll()
            val p = prefs(context)

            ensureHashMigration(context, novels)
            val idsByNovel = novels.associate { it.id to syncIdForNovel(context, it) }

            // Push local changes (including removals) since last snapshot.
            val snapshot = runCatching { JSONObject(p.getString(PREF_BOOKMARKS_SNAPSHOT, "{}") ?: "{}") }
                .getOrDefault(JSONObject())
            val current = novels.filter { it.bookmarkType != null && it.bookmarkType != 0 }
                .associateBy { idsByNovel[it.id] ?: bookId(it.name) }
            val now = System.currentTimeMillis()
            val changed = org.json.JSONArray()
            for ((bid, novel) in current) {
                val prev = snapshot.optJSONObject(bid)
                if (prev == null || prev.optInt("t") != novel.bookmarkType) {
                    changed.put(bookmarkToJson(BookmarkRec(bid, novel.name, novel.bookmarkType ?: 0, now)))
                }
            }
            for (bid in snapshot.keys()) {
                if (bid !in current) {
                    val prev = snapshot.optJSONObject(bid)
                    changed.put(bookmarkToJson(BookmarkRec(bid, prev?.optString("n") ?: bid, 0, now)))
                }
            }
            if (changed.length() > 0) {
                if (!httpPostJson("$base/api/bookmarks", JSONObject().put("bookmarks", changed), context)) {
                    throw IllegalStateException("bookmark push failed")
                }
                val snap = JSONObject()
                for ((bid, novel) in current) {
                    snap.put(bid, JSONObject().put("t", novel.bookmarkType ?: 0).put("n", novel.name))
                }
                p.edit().putString(PREF_BOOKMARKS_SNAPSHOT, snap.toString()).apply()
            }

            // Pull and apply newer remote records.
            val text = httpGetText("$base/api/bookmarks", context = context) ?: throw IllegalStateException("bookmark pull failed")
            val books = JSONObject(text).optJSONObject("books") ?: JSONObject()
            val applied = runCatching { JSONObject(p.getString(PREF_BOOKMARKS_APPLIED, "{}") ?: "{}") }
                .getOrDefault(JSONObject())
            val appliedEdit = p.edit()
            for (bid in books.keys()) {
                val rec = bookmarkFromJson(books.getJSONObject(bid)) ?: continue
                if (rec.updatedAt <= applied.optLong(bid, 0L)) continue
                val novel = novels.firstOrNull {
                    idsByNovel[it.id] == rec.id || it.name == rec.name
                }
                if (novel != null) {
                    dao.updateBookmarkType(novel.id, rec.bookmarkType.takeIf { it != 0 })
                }
                applied.put(bid, rec.updatedAt)
            }
            appliedEdit.putString(PREF_BOOKMARKS_APPLIED, applied.toString()).apply()
            recordSync(context, true, "Bookmarks synced")
            true
        }.onFailure {
            Log.w(TAG, "bookmark sync failed", it)
            recordSync(context, false, "Bookmark sync failed")
        }.getOrDefault(false)
    }

    /** Upload every local EPUB missing on the PC. Returns the upload count. */
    suspend fun uploadMissingBooks(context: Context): Int = withContext(Dispatchers.IO) {
        if (!isEnabled(context) || pcUrl(context).isBlank()) return@withContext 0
        runCatching {
            val db = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context)
            val novels = db.novelDao().getAll()
            val existing = listPcBookKeys(context)
            var uploaded = 0
            for (n in novels) {
                val path = n.filePath ?: continue
                val file = java.io.File(path)
                val epub = when {
                    file.isFile && file.name.endsWith(".epub", true) -> file
                    file.isDirectory -> file.walkTopDown().firstOrNull { it.isFile && it.name.endsWith(".epub", true) }
                    else -> null
                } ?: continue
                val hashId = hashIdFromFullHex(n.hash) ?: hashIdForFile(context, epub)
                if (hashId != null && existing.contains(hashId)) continue
                if (uploadBook(context, epub, n.name + ".epub")) uploaded++
            }
            uploaded
        }.onFailure { Log.w(TAG, "uploadMissingBooks failed", it) }.getOrDefault(0)
    }

    /** Download every EPUB the PC has that this device does not. Returns the download count. */
    suspend fun downloadMissingBooks(context: Context): Int = withContext(Dispatchers.IO) {
        if (!isEnabled(context) || pcUrl(context).isBlank()) return@withContext 0
        runCatching {
            val base = pcUrl(context)
            val db = com.lagradost.quicknovel.db.AppDatabase.getDatabase(context)
            val dao = db.novelDao()
            val importDir = java.io.File(context.filesDir, "Imports").apply { mkdirs() }
            // Undo the first download pass, which turned every file in a PC
            // series folder into a separate phone book. Those inserts are
            // recognisable by the synopsis marker + folder source path;
            // real imports/downloads never have both.
            ensureHashMigration(context, dao.getAll())
            var removed = 0
            for (n in dao.getAll()) {
                val isBuggyFolderCopy = n.synopsis?.startsWith("Synced from ShadowNovels PC.") == true &&
                    n.source.contains("/") && n.source.endsWith(".epub", true)
                if (!isBuggyFolderCopy) continue
                dao.delete(n)
                n.filePath?.let { path ->
                    val f = java.io.File(path)
                    if (f.isFile && f.parentFile?.canonicalPath == importDir.canonicalPath) f.delete()
                }
                removed++
            }
            if (removed > 0) recordSync(context, true, "Removed $removed duplicate volume book(s)")
            val localIds = mutableSetOf<String>()
            for (n in dao.getAll()) {
                (hashIdFromFullHex(n.hash)
                    ?: epubFileForPath(n.filePath)?.let { hashIdForFile(context, it) })
                    ?.let { localIds += it }
            }
            val text = httpGetText("$base/api/books", readTimeout = 15000, context = context)
                ?: throw IllegalStateException("book list pull failed")
            val arr = JSONObject(text).optJSONArray("books") ?: return@withContext 0
            // Second cleanup pass, matched against the PC list itself: any
            // local entry that is a volume file of a series folder whose
            // book already exists on this device is a duplicate, whatever
            // synopsis/source the first pass recorded.
            val folderSources = mutableSetOf<String>()
            val volumeTitleIdsByFolder = mutableMapOf<String, MutableSet<String>>()
            for (i in 0 until arr.length()) {
                val pc = arr.optJSONObject(i) ?: continue
                val pcName = pc.optString("name").takeIf { it.isNotBlank() } ?: continue
                if (!pcName.contains('/')) continue
                val folder = pcName.substringBeforeLast('/')
                folderSources += pcName
                val ids = volumeTitleIdsByFolder.getOrPut(folder) { mutableSetOf() }
                pc.optString("title").takeIf { it.isNotBlank() }?.let { ids += bookId(it) }
                ids += bookId(pcName.substringAfterLast('/'))
            }
            val novelsNow = dao.getAll()
            val presentFolders = volumeTitleIdsByFolder.keys.filter { folder ->
                novelsNow.any { bookId(it.name) == bookId(folder) }
            }.toSet()
            var removedVolumes = 0
            for (n in novelsNow) {
                val fromFolderFile = n.source in folderSources
                val titleFolder = presentFolders.firstOrNull { folder ->
                    bookId(n.name) in (volumeTitleIdsByFolder[folder] ?: emptySet())
                }
                if (!fromFolderFile && titleFolder == null) continue
                // Never delete the series book itself (its title id equals
                // the folder id; a volume may share that exact title).
                if (titleFolder != null && !fromFolderFile && bookId(n.name) == bookId(titleFolder)) continue
                dao.delete(n)
                n.filePath?.let { path ->
                    val f = java.io.File(path)
                    if (f.isFile && f.parentFile?.canonicalPath == importDir.canonicalPath) f.delete()
                }
                removedVolumes++
            }
            if (removedVolumes > 0) recordSync(context, true, "Removed $removedVolumes duplicate volume book(s)")
            localIds.clear()
            for (n in dao.getAll()) {
                (hashIdFromFullHex(n.hash)
                    ?: epubFileForPath(n.filePath)?.let { hashIdForFile(context, it) })
                    ?.let { localIds += it }
            }
            var downloaded = 0
            for (i in 0 until arr.length()) {
                val pc = arr.optJSONObject(i) ?: continue
                val pcName = pc.optString("name").takeIf { it.isNotBlank() } ?: continue
                val pcId = pc.optString("id").takeIf { it.isNotBlank() } ?: bookId(pcName)
                val pcTitle = pc.optString("title").takeIf { it.isNotBlank() }
                // PC series folders are sections, not books: volume files
                // must never become separate phone books. The series book
                // itself is the root-level EPUB, synced on its own.
                if (pcName.contains('/')) { localIds += pcId; continue }
                if (pcId in localIds) continue
                val title = pcTitle
                    ?: pcName.substringAfterLast('/').replace(Regex("\\.epub$", RegexOption.IGNORE_CASE), "")
                val author = pc.optString("author").takeIf { it.isNotBlank() } ?: "Unknown Author"
                val entityId = "${com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE}${author}${title}".hashCode()
                if (dao.getById(entityId) != null) { localIds += pcId; continue }
                val tmp = java.io.File(importDir, "$pcId.download.tmp")
                val bytes = downloadBookBytes(base, pcName, tmp, context) ?: continue
                val hash = sha256File(tmp)
                if (dao.getByHash(hash) != null) { tmp.delete(); localIds += pcId; continue }
                val dest = java.io.File(importDir, "$hash.epub")
                if (dest.exists()) tmp.delete()
                else if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
                if (pc.optBoolean("hasCover", false)) {
                    runCatching {
                        val coverFileName = com.lagradost.quicknovel.BookDownloader2Helper.getFilenameIMG(
                            com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE, author, title)
                        val coverBytes = httpGetBytes(
                            "$base/api/cover?name=" + java.net.URLEncoder.encode(pcName, "UTF-8"), context)
                        if (coverBytes != null) {
                            java.io.File(context.filesDir.toString() + coverFileName).apply {
                                parentFile?.mkdirs()
                                writeBytes(coverBytes)
                            }
                        }
                    }
                }
                dao.insert(
                    com.lagradost.quicknovel.db.NovelEntity(
                        id = entityId,
                        source = pcName,
                        name = title,
                        author = author,
                        posterUrl = com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE,
                        rating = 0,
                        peopleVoted = 0,
                        views = 0,
                        synopsis = "Synced from ShadowNovels PC.\n\nFile Size: ${android.text.format.Formatter.formatFileSize(context, bytes)}",
                        tags = arrayListOf("EPUB"),
                        apiName = com.lagradost.quicknovel.BookDownloader2Helper.IMPORT_SOURCE,
                        lastUpdated = System.currentTimeMillis(),
                        lastDownloaded = System.currentTimeMillis(),
                        filePath = dest.absolutePath,
                        formatType = "epub",
                        hash = hash
                    )
                )
                localIds += pcId
                downloaded++
            }
            if (downloaded > 0) recordSync(context, true, "Downloaded $downloaded book(s) from PC")
            runCatching { FontSync.pullMissingFonts(context) }
            downloaded
        }.onFailure { Log.w(TAG, "downloadMissingBooks failed", it) }.getOrDefault(0)
    }

    private fun downloadBookBytes(base: String, pcName: String, dest: java.io.File, context: Context): Long? = runCatching {
        val url = "$base/api/book?name=" + java.net.URLEncoder.encode(pcName, "UTF-8")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 120000
            applyAuth(this, context)
        }
        if (conn.responseCode !in 200..299) { conn.disconnect(); return@runCatching null }
        var total = 0L
        conn.inputStream.use { input ->
            dest.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    total += n
                }
            }
        }
        conn.disconnect()
        if (total <= 0L) null else total
    }.getOrNull().also { if (it == null) dest.delete() }

    internal fun httpGetBytes(url: String, context: Context): ByteArray? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 30000
            applyAuth(this, context)
        }
        if (conn.responseCode !in 200..299) { conn.disconnect(); return@runCatching null }
        val bytes = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        bytes
    }.getOrNull()

    private fun sha256File(file: java.io.File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun toJson(p: Progress): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("name", p.name)
        put("percent", p.percent)
        put("updatedAt", p.updatedAt)
        put("device", p.device)
        if (p.chapterHref != null) put("chapterHref", p.chapterHref)
        if (p.chapterIndex != null) put("chapterIndex", p.chapterIndex)
        if (p.scrollOffset != null) put("scrollOffset", p.scrollOffset)
        if (p.intraPercent != null) put("intraPercent", p.intraPercent)
        if (p.cfi != null) put("cfi", p.cfi)
    }

    fun fromJson(obj: JSONObject): Progress? = runCatching {
        Progress(
            id = obj.getString("id"),
            name = obj.optString("name", obj.getString("id")),
            percent = obj.optDouble("percent", 0.0),
            chapterHref = obj.optString("chapterHref").ifBlank { null },
            chapterIndex = if (obj.has("chapterIndex")) obj.optInt("chapterIndex") else null,
            scrollOffset = if (obj.has("scrollOffset")) obj.optInt("scrollOffset") else null,
            intraPercent = if (obj.has("intraPercent")) obj.optDouble("intraPercent") else null,
            cfi = obj.optString("cfi").ifBlank { null },
            updatedAt = obj.optLong("updatedAt", 0L),
            device = obj.optString("device", "unknown"),
        )
    }.getOrNull()

    suspend fun push(context: Context, progress: Progress): Boolean = withContext(Dispatchers.IO) {
        val base = pcUrl(context)
        if (!isEnabled(context) || base.isBlank()) return@withContext false
        val ok = runCatching {
            val conn = (URL("$base/api/progress").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 3000
                readTimeout = 4000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                applyAuth(this, context)
            }
            val body = JSONObject().put("book", toJson(progress)).toString().toByteArray()
            conn.outputStream.use { it.write(body) }
            val success = conn.responseCode in 200..299
            conn.disconnect()
            success
        }.onFailure { Log.w(TAG, "push failed", it) }.getOrDefault(false)
        if (ok) {
            recordSync(context, true, "Progress saved")
            recordContinue(context, progress.name, progress.percent, progress.chapterIndex, chapterHref = progress.chapterHref)
        } else {
            recordSync(context, false, "Progress save failed")
        }
        ok
    }

    /**
     * Decides which chapter a remote (PC) record maps to on this device.
     * Exact href resolution wins over percent (percent assumes uniform chapter
     * sizes and drifts by a chapter when they vary); records older than the
     * last local read are ignored (last-write-wins). Returns null to apply nothing.
     */
    fun resolveRemoteChapter(
        chapterHref: String?,
        percent: Double,
        totalChapters: Int,
        localIndex: Int,
        remoteUpdatedAt: Long,
        localReadAt: Long,
        nowMs: Long,
        indexOfHref: (String) -> Int?,
    ): Int? {
        if (totalChapters <= 0) return null
        val hrefIdx = chapterHref?.let(indexOfHref)
        val remoteIdx = hrefIdx
            ?: kotlin.math.floor(percent.coerceIn(0.0, 1.0) * totalChapters.toDouble()).toInt()
                .coerceIn(0, totalChapters - 1)
        if (remoteIdx == localIndex && remoteUpdatedAt <= localReadAt) return null
        if (remoteUpdatedAt <= localReadAt) return null
        if (remoteUpdatedAt <= nowMs - 7L * 24 * 60 * 60 * 1000) return null
        val localUnset = localIndex == Int.MIN_VALUE || localIndex <= 0
        val localPct = if (localIndex == Int.MIN_VALUE) -1.0 else localIndex.toDouble() / totalChapters
        val shouldApply = hrefIdx != null || localUnset || percent > localPct + 0.01
        return if (shouldApply) remoteIdx else null
    }

    /**
     * True when a remote record is genuinely newer than the last local read:
     * another device's record with a read timestamp after ours. No recorded
     * local read (0) loses to any remote record: without a stamp there is no
     * evidence the local position was ever read.
     */
    fun isRemoteNewer(remoteDevice: String?, remoteUpdatedAt: Long, localReadAt: Long): Boolean =
        !remoteDevice.isNullOrBlank() && remoteDevice != "phone" &&
            remoteUpdatedAt > localReadAt

    /**
     * True when pushing the local position would overwrite a genuinely newer
     * remote Progress record. Single shared decision for both push paths
     * (background worker and reader); the resume-time pull remains the
     * authority that adopts the remote position.
     */
    fun shouldSkipPush(
        remote: Progress?,
        localReadAt: Long,
        localChapterIndex: Int = Int.MIN_VALUE,
    ): Boolean {
        if (remote == null) return false
        // Local position ahead of the remote record: the local read is newer
        // in the book even if its timestamps look older (e.g. pushes were
        // blocked by a VPN while reading, then the PC re-stamped its stale
        // position). Ahead always pushes — the server accepts it, and the
        // pull path then sees our own record instead of adopting backwards.
        val remoteIdx = remote.chapterIndex
        if (remoteIdx != null && localChapterIndex > remoteIdx) return false
        return isRemoteNewer(remote.device, remote.updatedAt, localReadAt)
    }

    /** Last local read timestamp for a chapter, or 0 when never recorded. */
    fun localReadAt(context: Context, name: String, chapterIndex: Int): Long =
        runCatching {
            context.getKey<Long>(EPUB_CURRENT_POSITION_READ_AT, "$name/$chapterIndex")
        }.getOrNull() ?: 0L

    /** Progress snapshots held by the PC companion, newest first; null when unreachable. */
    suspend fun listBackups(context: Context): List<BackupEntry>? = withContext(Dispatchers.IO) {
        if (!isEnabled(context) || pcUrl(context).isBlank()) return@withContext null
        val text = httpGetText("${pcUrl(context)}/api/progress/backups", readTimeout = 15000, context = context)
            ?: return@withContext null
        runCatching {
            val arr = JSONObject(text).optJSONArray("backups") ?: return@withContext null
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                BackupEntry(name, o.optLong("savedAt"), o.optInt("bookCount"))
            }
        }.getOrNull()
    }

    /** Restore the named PC snapshot; the PC snapshots current progress first. */
    suspend fun restoreBackup(context: Context, name: String): Boolean = withContext(Dispatchers.IO) {
        if (!isEnabled(context) || pcUrl(context).isBlank()) return@withContext false
        val ok = httpPostJson("${pcUrl(context)}/api/progress/restore", JSONObject().put("backup", name), context)
        if (ok) recordSync(context, true, "Progress restored")
        ok
    }

    /** Fetch-only progress read: no prefs side effects (background worker use). */
    suspend fun fetchProgress(context: Context, bookId: String): Progress? = withContext(Dispatchers.IO) {
        if (!isEnabled(context) || pcUrl(context).isBlank()) return@withContext null
        runCatching {
            val conn = (URL("${pcUrl(context)}/api/progress").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 4000
                applyAuth(this, context)
            }
            val text = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            val root = JSONObject(text)
            val books = root.optJSONObject("books") ?: return@withContext null
            val obj = books.optJSONObject(bookId) ?: return@withContext null
            fromJson(obj)
        }.getOrNull()
    }

    suspend fun pull(context: Context, bookId: String): Progress? {
        val rec = fetchProgress(context, bookId) ?: return null
        recordSync(context, true, "Progress loaded")
        recordContinue(context, rec.name, rec.percent, rec.chapterIndex, chapterHref = rec.chapterHref)
        return rec
    }

    suspend fun testUrl(context: Context, rawUrl: String): ConnectionTest = withContext(Dispatchers.IO) {
        val base = rawUrl.trim().trimEnd('/')
        if (base.isBlank()) return@withContext ConnectionTest(false, "PC URL is empty")
        runCatching {
            val conn = (URL("$base/api/progress").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 4000
                applyAuth(this, context)
            }
            val code = conn.responseCode
            if (code == 401) {
                conn.disconnect()
                return@withContext ConnectionTest(
                    false,
                    "PC rejected the pairing token (401) — scan the QR in the PC 'Connect phone' drawer"
                )
            }
            val text = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            if (code !in 200..299) return@withContext ConnectionTest(false, "HTTP $code")
            val books = JSONObject(text).optJSONObject("books")
            val count = books?.length() ?: 0
            ConnectionTest(true, "Connected ($count synced book${if (count == 1) "" else "s"})")
        }.getOrElse { e -> ConnectionTest(false, e.message ?: "Connection failed") }
    }

    suspend fun testConnection(context: Context): ConnectionTest = withContext(Dispatchers.IO) {
        val base = pcUrl(context)
        if (!isEnabled(context) || base.isBlank()) return@withContext ConnectionTest(false, "PC sync is off or URL is empty")
        val result = testUrl(context, base)
        recordSync(context, result.ok, result.message)
        result
    }

    suspend fun listPcBookIds(context: Context): Set<String> = withContext(Dispatchers.IO) {
        val base = pcUrl(context)
        if (!isEnabled(context) || base.isBlank()) return@withContext emptySet()
        runCatching {
            val conn = (URL("$base/api/books").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 5000
                applyAuth(this, context)
            }
            val text = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            val arr = JSONObject(text).optJSONArray("books") ?: return@withContext emptySet()
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() }
            }.toSet()
        }.onFailure { Log.w(TAG, "list books failed", it) }.getOrDefault(emptySet())
    }

    /**
     * Upload-dedupe keys for PC books: canonical content-hash ids only.
     * Phone books resolve to the same hash from their local file, so no
     * title/filename matching is needed (spec #33).
     */
    suspend fun listPcBookKeys(context: Context): Set<String> = withContext(Dispatchers.IO) {
        val base = pcUrl(context)
        if (!isEnabled(context) || base.isBlank()) return@withContext emptySet()
        runCatching {
            val text = httpGetText("$base/api/books", readTimeout = 15000, context = context) ?: return@withContext emptySet()
            val arr = JSONObject(text).optJSONArray("books") ?: return@withContext emptySet()
            val keys = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val b = arr.optJSONObject(i) ?: continue
                b.optString("id").takeIf { it.isNotBlank() }?.let { keys += it }
            }
            keys
        }.onFailure { Log.w(TAG, "list book keys failed", it) }.getOrDefault(emptySet())
    }

    /** Library-wide chapter-title search on the PC companion (GET /api/search). */
    suspend fun searchChapters(context: Context, query: String): List<ChapterHit> =
        withContext(Dispatchers.IO) {
            val base = pcUrl(context)
            val q = query.trim()
            if (!isEnabled(context) || base.isBlank() || q.length < 2) return@withContext emptyList()
            runCatching {
                val encoded = java.net.URLEncoder.encode(q, "UTF-8")
                val text = httpGetText("$base/api/search?q=$encoded", readTimeout = 15000, context = context)
                    ?: return@withContext emptyList()
                val arr = JSONObject(text).optJSONArray("results") ?: return@withContext emptyList()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    ChapterHit(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        bookTitle = o.optString("bookTitle"),
                        chapter = o.optString("chapter"),
                        href = o.optString("href"),
                    )
                }
            }.onFailure { Log.w(TAG, "chapter search failed", it) }.getOrDefault(emptyList())
        }

    suspend fun uploadBook(context: Context, file: java.io.File, name: String): Boolean = withContext(Dispatchers.IO) {
        val base = pcUrl(context)
        if (!isEnabled(context) || base.isBlank() || !file.exists()) return@withContext false
        runCatching {
            val safeName = if (name.lowercase(Locale.ROOT).endsWith(".epub")) name else "$name.epub"
            val conn = (URL("$base/api/upload?name=" + java.net.URLEncoder.encode(safeName, "UTF-8")).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/epub+zip")
                applyAuth(this, context)
            }
            file.inputStream().use { input -> conn.outputStream.use { output -> input.copyTo(output) } }
            val code = conn.responseCode
            runCatching { conn.inputStream.close() }
            conn.disconnect()
            code in 200..299
        }.onFailure { Log.w(TAG, "upload failed for $name", it) }.getOrDefault(false)
    }
}
