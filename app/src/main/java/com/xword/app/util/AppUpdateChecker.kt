package com.xword.app.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lightweight, zero-dependency GitHub Releases update checker for XWord.
 * Queries the public GitHub latest-release endpoint only on explicit user action.
 */
object AppUpdateChecker {

    const val REPO_OWNER = "tporion"
    const val REPO_NAME = "XWord"
    const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val RELEASES_URL = "$REPO_URL/releases"
    const val LATEST_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"

    private const val MAX_RESPONSE_BYTES = 512 * 1024

    data class ReleaseInfo(
        val tagName: String,
        val versionName: String,
        val releaseTitle: String,
        val body: String,
        val htmlUrl: String,
        val apkDownloadUrl: String?,
        val apkFileName: String?,
        val apkSizeBytes: Long,
        val hasUpdate: Boolean
    )

    /**
     * Compares two SemVer-like version strings (ignoring leading 'v'/'V' and pre-release/build tags).
     * Returns > 0 if [remote] is newer than [local], 0 if equal, < 0 if older.
     */
    fun compareVersions(remote: String, local: String): Int {
        val rParts = parseVersionSegments(remote)
        val lParts = parseVersionSegments(local)
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val rv = rParts.getOrElse(i) { 0 }
            val lv = lParts.getOrElse(i) { 0 }
            if (rv != lv) return rv.compareTo(lv)
        }
        return 0
    }

    private fun parseVersionSegments(raw: String): List<Int> {
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        if (cleaned.isEmpty()) return listOf(0)
        return cleaned.split('.').map { it.trim().toIntOrNull() ?: 0 }
    }

    suspend fun checkLatestRelease(currentVersion: String): Result<ReleaseInfo> =
        withContext(Dispatchers.IO) {
            checkLatestReleaseBlocking(currentVersion)
        }

    internal fun checkLatestReleaseBlocking(currentVersion: String): Result<ReleaseInfo> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(LATEST_API_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "XWord/$currentVersion")
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val rawBody = stream?.use { readBoundedUtf8(it, MAX_RESPONSE_BYTES) }.orEmpty()

            when (code) {
                in 200..299 -> {
                    val json = JSONObject(rawBody)
                    val tagName = json.optString("tag_name").trim()
                    if (tagName.isEmpty()) {
                        return Result.failure(RuntimeException("未读取到有效版本号"))
                    }
                    val versionName = tagName.removePrefix("v").removePrefix("V")
                    val releaseTitle = json.optString("name").trim().ifBlank { tagName }
                    val body = json.optString("body").trim()
                    val rawHtmlUrl = json.optString("html_url").trim()
                    val htmlUrl = if (isTrustedReleaseUrl(rawHtmlUrl)) rawHtmlUrl else RELEASES_URL

                    var apkUrl: String? = null
                    var apkName: String? = null
                    var apkSize = 0L
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i) ?: continue
                            val name = asset.optString("name").trim()
                            if (name.endsWith(".apk", ignoreCase = true)) {
                                val candidate = asset.optString("browser_download_url").trim()
                                if (isTrustedReleaseUrl(candidate)) {
                                    apkUrl = candidate
                                    apkName = name
                                    apkSize = asset.optLong("size", 0L).coerceAtLeast(0L)
                                    break
                                }
                            }
                        }
                    }

                    Result.success(
                        ReleaseInfo(
                            tagName = tagName,
                            versionName = versionName,
                            releaseTitle = releaseTitle,
                            body = body,
                            htmlUrl = htmlUrl,
                            apkDownloadUrl = apkUrl,
                            apkFileName = apkName,
                            apkSizeBytes = apkSize,
                            hasUpdate = compareVersions(versionName, currentVersion) > 0
                        )
                    )
                }

                403 -> Result.failure(RuntimeException("GitHub 接口请求频繁，请稍后重试或前往发布页查看"))
                404 -> Result.failure(RuntimeException("暂未检测到正式发布版本"))
                else -> Result.failure(RuntimeException("检查更新失败 ($code)"))
            }
        } catch (_: Exception) {
            Result.failure(RuntimeException("无法连接 GitHub，请检查网络或代理"))
        } finally {
            conn?.disconnect()
        }
    }

    fun isTrustedReleaseUrl(rawUrl: String): Boolean {
        if (rawUrl.isBlank()) return false
        return try {
            val uri = java.net.URI(rawUrl)
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "https") return false
            val host = uri.host?.lowercase() ?: return false
            when (host) {
                "github.com" -> {
                    val path = uri.rawPath.orEmpty().lowercase()
                    if (path.contains("..")) return false
                    val prefix = "/${REPO_OWNER.lowercase()}/${REPO_NAME.lowercase()}"
                    path == prefix || path.startsWith("$prefix/")
                }
                "objects.githubusercontent.com",
                "release-assets.githubusercontent.com" -> true
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun readBoundedUtf8(stream: InputStream, maxBytes: Int): String {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = stream.read(buf, 0, toRead)
            if (n <= 0) break
            baos.write(buf, 0, n)
            total += n
        }
        return baos.toString(Charsets.UTF_8.name())
    }
}
