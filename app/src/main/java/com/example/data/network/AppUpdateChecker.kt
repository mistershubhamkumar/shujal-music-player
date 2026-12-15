package com.example.data.network

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val releaseTitle: String,
    val changelog: String,
    val downloadPageUrl: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long = 0L,
    val publishedAt: String = "",
    val forceUpdate: Boolean = false
) {
    val formattedSize: String
        get() = if (apkSizeBytes > 0L) {
            "${"%.1f".format(apkSizeBytes / (1024.0 * 1024.0))} MB"
        } else {
            ""
        }
}

class AppUpdateChecker {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * Checks GitHub Pages (`update.json`) first and falls back to the GitHub Releases API.
     * Returns `AppUpdateInfo` when a newer version is available, or `null` when up to date.
     */
    suspend fun checkForUpdate(
        githubRepo: String = BuildConfig.GITHUB_REPO,
        updateJsonUrl: String = BuildConfig.UPDATE_JSON_URL,
        downloadPageUrl: String = BuildConfig.DOWNLOAD_PAGE_URL,
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val slug = parseGitHubRepoSlug(githubRepo)
            val pagesJsonUrl = updateJsonUrl.takeIf { it.startsWith("https://") }
                ?: slug?.let {
                    val (owner, repo) = it.split("/")
                    "https://$owner.github.io/$repo/update.json"
                }

            val defaultDownloadPage = downloadPageUrl.takeIf { it.startsWith("https://") }
                ?: slug?.let {
                    val (owner, repo) = it.split("/")
                    "https://$owner.github.io/$repo/"
                }.orEmpty()

            if (pagesJsonUrl.isNullOrBlank() && slug == null) {
                return@runCatching null
            }

            // 1. Try GitHub Pages update.json (fastest, zero API rate limit)
            val fromPages = pagesJsonUrl?.let { url ->
                runCatching {
                    val cacheBusted = if (url.contains("?")) "$url&t=${System.currentTimeMillis()}"
                    else "$url?t=${System.currentTimeMillis()}"
                    fetchUrl(cacheBusted)?.let { body ->
                        parseUpdateJson(body, defaultDownloadPage)
                    }
                }.getOrNull()
            }

            // 2. Fallback to GitHub Releases API (works even before GitHub Pages is turned on)
            val remote = fromPages ?: slug?.let { repoSlug ->
                runCatching {
                    fetchUrl(
                        url = "https://api.github.com/repos/$repoSlug/releases/latest",
                        acceptHeader = "application/vnd.github+json"
                    )?.let { body ->
                        parseGitHubReleaseJson(body, repoSlug, defaultDownloadPage)
                    }
                }.getOrNull()
            } ?: return@runCatching null

            if (isNewerVersion(remote.versionCode, remote.versionName, currentVersionCode, currentVersionName)) {
                remote
            } else {
                null
            }
        }
    }

    private fun fetchUrl(url: String, acceptHeader: String = "application/json"): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "ShujalMusicPlayer/${BuildConfig.VERSION_NAME}")
            .header("Accept", acceptHeader)
            .header("Cache-Control", "no-cache")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        private fun JsonObject.str(key: String, default: String = ""): String =
            this[key]?.jsonPrimitive?.contentOrNull ?: default

        fun parseGitHubRepoSlug(raw: String?): String? {
            val cleaned = raw?.trim().orEmpty()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removeSuffix(".git")
                .trim('/')
            val parts = cleaned.split("/").filter { it.isNotBlank() }
            return if (parts.size == 2) "${parts[0]}/${parts[1]}" else null
        }

        fun parseUpdateJson(jsonStr: String, fallbackDownloadPage: String = ""): AppUpdateInfo? {
            val obj = runCatching { json.parseToJsonElement(jsonStr).jsonObject }.getOrNull() ?: return null
            val versionCode = obj["versionCode"]?.jsonPrimitive?.intOrNull ?: 0
            val versionName = obj.str("versionName").trim()
            if (versionCode <= 0 && versionName.isBlank()) return null

            val apkUrl = obj.str("apkDownloadUrl").trim()
            val pageUrl = obj.str("downloadPageUrl").trim()
                .ifBlank { fallbackDownloadPage }
                .ifBlank { apkUrl }

            return AppUpdateInfo(
                versionCode = versionCode,
                versionName = versionName.ifBlank { "1.$versionCode" },
                releaseTitle = obj.str("releaseTitle", "Shujal Music v$versionName").ifBlank { "New Update Available" },
                changelog = obj.str("changelog", "New improvements and bug fixes.").ifBlank { "New improvements and bug fixes." },
                downloadPageUrl = pageUrl,
                apkDownloadUrl = apkUrl.ifBlank { pageUrl },
                apkSizeBytes = obj["apkSizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                publishedAt = obj.str("publishedAt").take(10),
                forceUpdate = obj["forceUpdate"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        }

        fun parseGitHubReleaseJson(
            jsonStr: String,
            repoSlug: String,
            fallbackDownloadPage: String = ""
        ): AppUpdateInfo? {
            val obj = runCatching { json.parseToJsonElement(jsonStr).jsonObject }.getOrNull() ?: return null
            val tag = obj.str("tag_name").trim()
            if (tag.isBlank()) return null

            val buildMatch = Regex("-b(\\d+)$", RegexOption.IGNORE_CASE).find(tag)
            val parsedCode = buildMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val cleanVersionName = tag
                .removePrefix("v")
                .removePrefix("V")
                .replace(Regex("-b\\d+$", RegexOption.IGNORE_CASE), "")
                .ifBlank { tag }

            var apkUrl = ""
            var apkSize = 0L
            val assets = runCatching { obj["assets"]?.jsonArray }.getOrNull()
            if (assets != null) {
                for (el in assets) {
                    val asset = runCatching { el.jsonObject }.getOrNull() ?: continue
                    val name = asset.str("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.str("browser_download_url")
                        apkSize = asset["size"]?.jsonPrimitive?.longOrNull ?: 0L
                        break
                    }
                }
            }

            val htmlUrl = obj.str("html_url", "https://github.com/$repoSlug/releases/latest")
            val pageUrl = fallbackDownloadPage.ifBlank { htmlUrl }

            return AppUpdateInfo(
                versionCode = parsedCode,
                versionName = cleanVersionName,
                releaseTitle = obj.str("name", "Shujal Music v$cleanVersionName").ifBlank { "Shujal Music v$cleanVersionName" },
                changelog = obj.str("body", "Latest Android update from GitHub.").ifBlank { "Latest Android update from GitHub." },
                downloadPageUrl = pageUrl,
                apkDownloadUrl = apkUrl.ifBlank { htmlUrl },
                apkSizeBytes = apkSize,
                publishedAt = obj.str("published_at").take(10),
                forceUpdate = false
            )
        }

        fun isNewerVersion(
            remoteVersionCode: Int,
            remoteVersionName: String,
            currentVersionCode: Int,
            currentVersionName: String
        ): Boolean {
            if (remoteVersionCode > 0 && currentVersionCode > 0 && remoteVersionCode != currentVersionCode) {
                return remoteVersionCode > currentVersionCode
            }
            val remoteParts = remoteVersionName.removePrefix("v").removePrefix("V")
                .split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            val currentParts = currentVersionName.removePrefix("v").removePrefix("V")
                .split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            val maxLen = maxOf(remoteParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }
    }
}
