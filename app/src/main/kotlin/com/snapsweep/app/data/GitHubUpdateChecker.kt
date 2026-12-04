package com.snapsweep.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val versionName: String,
    val tagName: String,
    val downloadUrl: String,
    val apkSizeBytes: Long,
    val releaseNotes: String,
)

object GitHubUpdateChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/codic-yeeshu/SnapSweep/releases/latest"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 10_000

    private val semVerRegex = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:[-+].*)?$""")

    suspend fun fetchLatestRelease(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val connection = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "SnapSweep-Android")
            }
            try {
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IOException("GitHub API returned HTTP $code")
                }
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                parseLatestReleaseJson(body)
                    ?: throw IOException("Could not parse latest release details")
            } finally {
                connection.disconnect()
            }
        }
    }

    internal fun parseLatestReleaseJson(rawJson: String): ReleaseInfo? {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val tagName = root.optString("tag_name", "").trim()
        val parsedVersion = parseSemVer(tagName) ?: return null
        val versionName = "${parsedVersion.first}.${parsedVersion.second}.${parsedVersion.third}"

        var apkUrl = ""
        var apkSize = 0L
        val assets = root.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                val url = asset.optString("browser_download_url", "").trim()
                if (name.endsWith(".apk", ignoreCase = true) && isTrustedDownloadUrl(url)) {
                    apkUrl = url
                    apkSize = asset.optLong("size", 0L).coerceAtLeast(0L)
                    break
                }
            }
        }

        val fallbackUrl = root.optString("html_url", "").trim()
        val downloadUrl = when {
            apkUrl.isNotEmpty() -> apkUrl
            isTrustedDownloadUrl(fallbackUrl) -> fallbackUrl
            else -> return null
        }

        val notes = root.optString("body", "").trim()
        return ReleaseInfo(
            versionName = versionName,
            tagName = tagName,
            downloadUrl = downloadUrl,
            apkSizeBytes = apkSize,
            releaseNotes = notes,
        )
    }

    internal fun parseSemVer(raw: String): Triple<Int, Int, Int>? {
        val match = semVerRegex.matchEntire(raw.trim()) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].toIntOrNull() ?: return null
        return Triple(major, minor, patch)
    }

    internal fun isNewerVersion(candidate: String, current: String): Boolean {
        val cand = parseSemVer(candidate) ?: return false
        val curr = parseSemVer(current) ?: return false
        return when {
            cand.first != curr.first -> cand.first > curr.first
            cand.second != curr.second -> cand.second > curr.second
            else -> cand.third > curr.third
        }
    }

    private fun isTrustedDownloadUrl(url: String): Boolean =
        url.startsWith("https://github.com/codic-yeeshu/SnapSweep/") ||
            url.startsWith("https://objects.githubusercontent.com/")
}
