package com.lagradost.quicknovel.shadowsync

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Custom-font sync PC <-> phone (spec #57). The PC fonts API already exists
 * (list/download/upload under .shadownovels/fonts/); the phone reader lists
 * filesDir/fonts live, so pulling is just downloading missing files there.
 * Pull runs inside the normal book sync; push is manual-only from Settings
 * so a whole font dir never uploads by surprise. Fonts match by filename
 * (same name+size on the PC list is not re-downloaded — the list API carries
 * names only, so same-name-different-bytes is skipped per spec).
 */
object FontSync {
    private const val TAG = "FontSync"
    val FONT_EXTS = setOf(".ttf", ".otf", ".woff", ".woff2")
    const val MAX_FONT_BYTES = 20 * 1024 * 1024

    fun fontsDir(context: Context): File = File(context.filesDir, "fonts").apply { mkdirs() }

    fun isFontFileName(name: String): Boolean {
        if (name.contains('/') || name.contains('\\')) return false
        val lower = name.lowercase()
        return FONT_EXTS.any { lower.endsWith(it) }
    }

    /** Remote names the phone lacks (pure; unit-tested). */
    fun missingFonts(remote: List<String>, localNames: Set<String>): List<String> =
        remote.filter { it !in localNames && isFontFileName(it) }

    /** Local names the PC lacks (pure; unit-tested). */
    fun fontsToPush(localNames: Collection<String>, remoteNames: Set<String>): List<String> =
        localNames.filter { it !in remoteNames && isFontFileName(it) }

    private fun remoteFontNames(context: Context): List<String>? {
        val base = ShadowSync.pcUrl(context)
        if (!ShadowSync.isEnabled(context) || base.isBlank()) return null
        val text = ShadowSync.httpGetText("$base/api/fonts", readTimeout = 15000, context = context)
            ?: return null
        val arr = JSONObject(text).optJSONArray("fonts") ?: return null
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { n -> n.isNotBlank() } }
    }

    /** Download fonts the PC has that this phone lacks. Returns count pulled. */
    suspend fun pullMissingFonts(context: Context): Int = withContext(Dispatchers.IO) {
        val remote = remoteFontNames(context) ?: return@withContext 0
        val base = ShadowSync.pcUrl(context)
        val dir = fontsDir(context)
        val local = dir.listFiles()?.map { it.name }?.toSet().orEmpty()
        var pulled = 0
        for (name in missingFonts(remote, local)) {
            val bytes = runCatching {
                ShadowSync.httpGetBytes(
                    "$base/api/fonts/" + URLEncoder.encode(name, "UTF-8"), context
                )
            }.getOrNull() ?: continue
            if (bytes.isEmpty() || bytes.size > MAX_FONT_BYTES) continue
            val ok = runCatching {
                val tmp = File(dir, "$name.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(File(dir, name))) {
                    tmp.copyTo(File(dir, name), overwrite = true)
                    tmp.delete()
                }
                true
            }.onFailure { Log.w(TAG, "font pull failed for $name", it) }.getOrDefault(false)
            if (ok) pulled++
        }
        if (pulled > 0) Log.i(TAG, "pulled $pulled font(s) from PC")
        pulled
    }

    /** Upload local custom fonts the PC lacks. Returns count pushed. */
    suspend fun pushFonts(context: Context): Int = withContext(Dispatchers.IO) {
        if (!ShadowSync.isEnabled(context)) return@withContext 0
        val base = ShadowSync.pcUrl(context)
        if (base.isBlank()) return@withContext 0
        val remote = remoteFontNames(context)?.toSet() ?: return@withContext 0
        val dir = fontsDir(context)
        val localFiles = dir.listFiles()?.filter {
            it.isFile && isFontFileName(it.name) && it.length() in 1..MAX_FONT_BYTES.toLong()
        }.orEmpty()
        var pushed = 0
        for (name in fontsToPush(localFiles.map { it.name }, remote)) {
            val file = localFiles.firstOrNull { it.name == name } ?: continue
            val ok = runCatching {
                val conn = (URL("$base/api/fonts?name=" + URLEncoder.encode(name, "UTF-8"))
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 30000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/octet-stream")
                    ShadowSync.applyAuth(this, context)
                }
                file.inputStream().use { input -> conn.outputStream.use { out -> input.copyTo(out) } }
                val code = conn.responseCode
                runCatching { conn.inputStream.close() }
                conn.disconnect()
                code in 200..299
            }.onFailure { Log.w(TAG, "font push failed for $name", it) }.getOrDefault(false)
            if (ok) pushed++
        }
        if (pushed > 0) Log.i(TAG, "pushed $pushed font(s) to PC")
        pushed
    }
}
