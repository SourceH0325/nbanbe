package com.example.nbanbe.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val latestVersion: String,
    val currentVersion: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val releasePageUrl: String
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: AppReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object AppUpdateChecker {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    suspend fun checkLatestRelease(
        githubRepo: String,
        currentVersion: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val repo = githubRepo.trim().trim('/')
        if (repo.isBlank() || !repo.contains("/")) {
            return@withContext UpdateCheckResult.Error("GitHub 저장소 경로가 올바르지 않습니다.")
        }

        try {
            val latestResult = fetchJsonObject("https://api.github.com/repos/$repo/releases/latest")
            if (latestResult.rateLimited) {
                return@withContext UpdateCheckResult.Error("GitHub API 요청 제한에 도달했습니다. 잠시 후 다시 시도해 주세요.")
            }
            val listResult = if (latestResult.json == null) {
                fetchFirstReleaseFromList("https://api.github.com/repos/$repo/releases?per_page=1")
            } else {
                null
            }
            if (listResult?.rateLimited == true) {
                return@withContext UpdateCheckResult.Error("GitHub API 요청 제한에 도달했습니다. 잠시 후 다시 시도해 주세요.")
            }
            val latestJson = latestResult.json ?: listResult?.json
                ?: return@withContext UpdateCheckResult.Error("GitHub에 등록된 릴리즈가 아직 없습니다.")

            val rawTag = latestJson.optString("tag_name", "").ifBlank {
                latestJson.optString("name", "")
            }
            val latestClean = normalizeVersion(rawTag)
            val currentClean = normalizeVersion(currentVersion)

            if (latestClean.isBlank()) {
                return@withContext UpdateCheckResult.Error("릴리즈 버전 정보를 읽을 수 없습니다.")
            }

            val htmlUrl = latestJson.optString("html_url", "https://github.com/$repo/releases")
            val body = latestJson.optString("body", "").trim()
            val apkUrl = findBestApkDownloadUrl(latestJson.optJSONArray("assets")) ?: htmlUrl

            if (compareVersions(latestClean, currentClean) > 0) {
                UpdateCheckResult.UpdateAvailable(
                    AppReleaseInfo(
                        latestVersion = latestClean,
                        currentVersion = currentClean,
                        releaseNotes = body,
                        downloadUrl = apkUrl,
                        releasePageUrl = htmlUrl
                    )
                )
            } else {
                UpdateCheckResult.UpToDate(
                    currentVersion = currentClean,
                    latestVersion = latestClean
                )
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("네트워크 오류로 버전을 확인하지 못했습니다.")
        }
    }

    private data class FetchResult(val json: JSONObject?, val rateLimited: Boolean = false)

    private fun fetchJsonObject(url: String): FetchResult {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "nbanbe-android")
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 403 || resp.code == 429) return FetchResult(null, rateLimited = true)
            if (!resp.isSuccessful) return FetchResult(null)
            val body = resp.body?.string() ?: return FetchResult(null)
            return FetchResult(runCatching { JSONObject(body) }.getOrNull())
        }
    }

    private fun fetchFirstReleaseFromList(url: String): FetchResult {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "nbanbe-android")
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 403 || resp.code == 429) return FetchResult(null, rateLimited = true)
            if (!resp.isSuccessful) return FetchResult(null)
            val body = resp.body?.string() ?: return FetchResult(null)
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: return FetchResult(null)
            return FetchResult(if (arr.length() > 0) arr.optJSONObject(0) else null)
        }
    }

    private fun findBestApkDownloadUrl(assets: JSONArray?): String? {
        if (assets == null || assets.length() == 0) return null
        var fallbackApk: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "").lowercase()
            val url = asset.optString("browser_download_url", "")
            if (url.isBlank() || !name.endsWith(".apk")) continue
            if (name.contains("release")) return url
            if (fallbackApk == null) fallbackApk = url
        }
        return fallbackApk
    }

    fun normalizeVersion(raw: String): String {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        return trimmed.substringBefore("-").substringBefore("+").trim()
    }

    fun compareVersions(a: String, b: String): Int {
        val pa = normalizeVersion(a).split(".").map { it.toIntOrNull() ?: 0 }
        val pb = normalizeVersion(b).split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
