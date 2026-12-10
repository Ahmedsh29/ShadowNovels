package com.lagradost.quicknovel.util

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AlertDialog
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class InAppUpdater {
    companion object {
        private const val GITHUB_RELEASES_URL =
            "https://api.github.com/repos/Ahmedsh29/ShadowNovels/releases/latest"
        private const val RELEASES_PAGE =
            "https://github.com/Ahmedsh29/ShadowNovels/releases/latest"
        private const val PREF_SKIP_UPDATE_VERSION = "skip_update_version"

        data class GithubAsset(
            @JsonProperty("name") val name: String = "",
            @JsonProperty("size") val size: Int = 0,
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
                    changelog = response.body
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
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.updateURL))
                    startActivity(intent)
                }
                builder.setNeutralButton("Skip") { _, _ ->
                    settingsManager.edit().putString(PREF_SKIP_UPDATE_VERSION, update.updateVersion).apply()
                }
                builder.setNegativeButton("Cancel") { _, _ -> }
                builder.show()
            }
            return true
        }
    }
}
