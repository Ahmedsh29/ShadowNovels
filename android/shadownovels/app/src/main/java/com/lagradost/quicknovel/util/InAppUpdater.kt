package com.lagradost.quicknovel.util

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.module.kotlin.KotlinFeature
import com.fasterxml.jackson.module.kotlin.KotlinModule
import com.fasterxml.jackson.module.kotlin.readValue
import com.lagradost.quicknovel.MainActivity.Companion.app
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.mvvm.logError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class InAppUpdater {
    companion object {
        private const val GITHUB_RELEASES_URL =
            "https://api.github.com/repos/Ahmedsh29/ShadowNovels/releases/latest"
        private const val RELEASES_PAGE =
            "https://github.com/Ahmedsh29/ShadowNovels/releases/latest"
        private const val PREF_SKIP_UPDATE_VERSION = "skip_update_version"

        data class GithubAsset(
            @JsonProperty("name") val name: String = "",
            @JsonProperty("size") val size: Long = 0,
            @JsonProperty("browser_download_url") val browser_download_url: String = "",
            @JsonProperty("content_type") val content_type: String = "",
        )

        data class GithubRelease(
            @JsonProperty("tag_name") val tag_name: String = "",
            @JsonProperty("body") val body: String = "",
            @JsonProperty("assets") val assets: List<GithubAsset> = emptyList(),
            @JsonProperty("html_url") val html_url: String = "",
        )

        data class Update(
            @JsonProperty("shouldUpdate") val shouldUpdate: Boolean,
            @JsonProperty("updateURL") val updateURL: String?,
            @JsonProperty("updateVersion") val updateVersion: String?,
            @JsonProperty("changelog") val changelog: String?,
            val assetSize: Long = 0,
        )

        private val mapper = JsonMapper.builder().addModule(
            KotlinModule.Builder()
                .withReflectionCacheSize(512)
                .configure(KotlinFeature.NullToEmptyCollection, false)
                .configure(KotlinFeature.NullToEmptyMap, false)
                .configure(KotlinFeature.NullIsSameAsDefault, false)
                .configure(KotlinFeature.SingletonSupport, false)
                .configure(KotlinFeature.StrictNullChecks, false)
                .build()
        )
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false).build()

        private fun parseVersion(raw: String?): List<Int> {
            if (raw.isNullOrBlank()) return emptyList()
            val cleaned = raw.removePrefix("v").removePrefix("V").substringBefore("-")
            return cleaned.split(".").mapNotNull { it.toIntOrNull() }
        }

        private fun isNewerVersion(found: List<Int>, current: List<Int>): Boolean {
            if (found.isEmpty() || current.isEmpty()) return false
            for (i in 0 until maxOf(current.size, found.size)) {
                val f = found.getOrNull(i) ?: 0
                val c = current.getOrNull(i) ?: 0
                if (f > c) return true
                if (f < c) return false
            }
            return false
        }

        private suspend fun Activity.getAppUpdate(): Update {
            return try {
                val headers = mapOf("Accept" to "application/vnd.github.v3+json")
                val response = mapper.readValue<GithubRelease>(app.get(GITHUB_RELEASES_URL, headers = headers).text)

                val foundAsset = response.assets.find { it.content_type == "application/vnd.android.package-archive" }
                    ?: response.assets.find { it.name.endsWith(".apk") }

                val currentVersionName = packageName?.let {
                    packageManager.getPackageInfo(it, 0).versionName
                }

                val foundVersion = parseVersion(response.tag_name).takeIf { it.isNotEmpty() }
                    ?: run {
                        val versionRegex = Regex("""(.*?((\d+)\.(\d+)\.(\d+)).*\.apk)""")
                        foundAsset?.name?.let { versionRegex.find(it)?.groupValues?.get(2) }?.let { parseVersion(it) }
                    }
                    ?: emptyList()

                val current = parseVersion(currentVersionName)
                val shouldUpdate = isNewerVersion(foundVersion, current)

                val versionText = response.tag_name.removePrefix("v").removePrefix("V").ifBlank {
                    foundVersion.joinToString(".")
                }

                Update(
                    shouldUpdate = shouldUpdate,
                    updateURL = foundAsset?.browser_download_url?.takeIf { it.isNotBlank() } ?: response.html_url.ifBlank { RELEASES_PAGE },
                    updateVersion = versionText,
                    changelog = response.body,
                    assetSize = foundAsset?.size ?: 0
                )
            } catch (e: Exception) {
                logError(e)
                Update(false, null, null, null)
            }
        }

        suspend fun Activity.runAutoUpdate(checkAutoUpdate: Boolean = true): Boolean {
            val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
            if (checkAutoUpdate && !settingsManager.getBoolean(getString(R.string.auto_update_key), true)) {
                return false
            }

            val update = getAppUpdate()
            if (!update.shouldUpdate || update.updateURL == null) return false

            val skipped = settingsManager.getString(PREF_SKIP_UPDATE_VERSION, null)
            if (checkAutoUpdate && skipped != null && skipped == update.updateVersion) {
                return false
            }

            withContext(Dispatchers.Main) {
                val currentVersion = try {
                    packageName?.let { packageManager.getPackageInfo(it, 0).versionName } ?: ""
                } catch (_: Throwable) { "" }

                val builder = AlertDialog.Builder(this@runAutoUpdate)
                builder.setTitle(
                    getString(R.string.new_update_found_format).format(currentVersion, update.updateVersion ?: "")
                )
                builder.setMessage(update.changelog?.takeIf { it.isNotBlank() } ?: "A new version of ShadowNovels is available.")

                builder.setPositiveButton("Update") { _, _ ->
                    startUpdateDownload(update)
                }
                builder.setNeutralButton("Skip") { _, _ ->
                    settingsManager.edit().putString(PREF_SKIP_UPDATE_VERSION, update.updateVersion).apply()
                }
                builder.setNegativeButton("Cancel") { _, _ -> }
                builder.show()
            }
            return true
        }

        // In-app update: download the release APK, then hand it to the
        // system installer. Falls back to the browser page when there is
        // no APK asset or the download/install hand-off fails.

        private var downloadJob: Job? = null

        private fun Activity.openBrowser(url: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (e: Exception) {
                logError(e)
            }
        }

        private fun Activity.startUpdateDownload(update: Update) {
            val url = update.updateURL ?: return
            if (!url.substringBefore("?").endsWith(".apk", ignoreCase = true)) {
                openBrowser(url)
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                AlertDialog.Builder(this)
                    .setTitle("Allow installs")
                    .setMessage("ShadowNovels needs permission to install updates. Allow it in the next screen, then tap Update again.")
                    .setPositiveButton("Open settings") { _, _ ->
                        try {
                            startActivity(
                                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (e: Exception) {
                            logError(e)
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                return
            }
            val scope = (this as? ComponentActivity)?.lifecycleScope
            if (scope == null) {
                openBrowser(url)
                return
            }
            downloadJob = scope.launch { downloadAndInstall(update) }
        }

        private suspend fun Activity.downloadAndInstall(update: Update) {
            val url = update.updateURL ?: return
            val version = (update.updateVersion ?: "update").replace(Regex("[^A-Za-z0-9._-]"), "_")
            val dir = File(cacheDir, "updates").apply { mkdirs() }
            val dest = File(dir, "shadownovels-$version.apk")

            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
            val label = TextView(this).apply { text = "Downloading update…" }
            val pad = (24 * resources.displayMetrics.density).toInt()
            val layout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad / 2, pad, 0)
                addView(label)
                addView(bar)
            }
            val dialog = AlertDialog.Builder(this)
                .setTitle("Downloading ShadowNovels ${update.updateVersion ?: ""}")
                .setView(layout)
                .setCancelable(false)
                .setNegativeButton("Cancel") { _, _ -> downloadJob?.cancel() }
                .create()
            dialog.show()

            var failure: Throwable? = null
            try {
                downloadApk(url, dest, update.assetSize) { pct ->
                    withContext(Dispatchers.Main) {
                        if (pct >= 0) {
                            bar.progress = pct
                            label.text = "Downloading… $pct%"
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failure = e
            } finally {
                withContext(NonCancellable + Dispatchers.Main) { runCatching { dialog.dismiss() } }
            }

            if (failure != null) {
                logError(failure)
                Toast.makeText(this, "Update download failed — opening download page", Toast.LENGTH_LONG).show()
                openBrowser(url)
                return
            }
            if (!installApk(dest)) {
                Toast.makeText(this, "Could not install the downloaded update — opening download page", Toast.LENGTH_LONG).show()
                openBrowser(url)
            }
        }

        private suspend fun downloadApk(
            url: String,
            dest: File,
            expectedSize: Long,
            onProgress: suspend (Int) -> Unit,
        ) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "ShadowNovels-Updater")
            }
            try {
                if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: expectedSize
                var done = 0L
                var lastPct = -1
                dest.outputStream().use { out ->
                    conn.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (total > 0 && done < total) throw IllegalStateException("Truncated download ($done/$total)")
            } catch (e: CancellationException) {
                runCatching { dest.delete() }
                throw e
            } catch (e: Throwable) {
                runCatching { dest.delete() }
                throw e
            } finally {
                conn.disconnect()
            }
        }

        private fun Activity.installApk(file: File): Boolean {
            val info = runCatching { packageManager.getPackageArchiveInfo(file.absolutePath, 0) }.getOrNull()
            if (info == null) {
                runCatching { file.delete() }
                return false
            }
            return try {
                val uri = FileProvider.getUriForFile(this, "$packageName.provider", file)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
                true
            } catch (e: Exception) {
                logError(e)
                false
            }
        }
    }
}
