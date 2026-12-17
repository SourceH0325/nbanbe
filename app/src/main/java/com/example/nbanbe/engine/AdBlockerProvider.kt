package com.example.nbanbe.engine

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class AdBlockerReleaseInfo(
    val extensionId: String = UBLOCK_ORIGIN_ID,
    val name: String = "uBlock Origin",
    val version: String,
    val downloadUrl: String
) {
    companion object {
        const val UBLOCK_ORIGIN_ID = "uBlock0@raymondhill.net"
    }
}

interface AdBlockerProvider {
    suspend fun fetchLatestRelease(): List<AdBlockerReleaseInfo>
    suspend fun downloadXpi(context: Context, release: AdBlockerReleaseInfo): File
}

class RemoteAdBlockerProvider : AdBlockerProvider {

    companion object {
        private const val TAG = "AdBlockerProvider"
        private const val AMO_UBO_URL =
            "https://addons.mozilla.org/api/v5/addons/addon/ublock-origin/"
        private const val GITHUB_UBO_URL =
            "https://api.github.com/repos/gorhill/uBlock/releases/latest"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun fetchLatestRelease(): List<AdBlockerReleaseInfo> = withContext(Dispatchers.IO) {
        val candidates = mutableListOf<AdBlockerReleaseInfo>()
        fetchFromAmo(AMO_UBO_URL)?.let { candidates.add(it) }
        fetchFromGithub(GITHUB_UBO_URL)?.let { candidates.add(it) }
        candidates
    }

    override suspend fun downloadXpi(
        context: Context,
        release: AdBlockerReleaseInfo
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "extensions").apply { mkdirs() }
        val safeVersion = release.version.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val targetFile = File(dir, "ubo_$safeVersion.xpi")

        val request = Request.Builder()
            .url(release.downloadUrl)
            .header("User-Agent", "nbanbe-GeckoView/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("XPI download failed: HTTP ${response.code}")
            }
            val body = response.body ?: throw IllegalStateException("Empty XPI response body")
            targetFile.outputStream().use { out ->
                body.byteStream().copyTo(out)
            }
        }
        // Clean up older downloaded ubo_*.xpi files so internal storage doesn't grow indefinitely
        runCatching {
            dir.listFiles { file ->
                file.isFile &&
                    file.name.startsWith("ubo_") &&
                    file.name.endsWith(".xpi") &&
                    file.name != targetFile.name
            }?.forEach { oldFile -> oldFile.delete() }
        }
        targetFile
    }

    private fun fetchFromAmo(apiUrl: String): AdBlockerReleaseInfo? {
        return try {
            val request = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/json")
                .header("User-Agent", "nbanbe-GeckoView/1.0")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val json = JSONObject(body)
                val currentVersion = json.optJSONObject("current_version") ?: return null
                val version = currentVersion.optString("version", "")
                val fileObj = currentVersion.optJSONObject("file")
                    ?: currentVersion.optJSONArray("files")?.optJSONObject(0)
                    ?: return null
                val url = fileObj.optString("url", "")
                if (version.isBlank() || url.isBlank()) return null

                AdBlockerReleaseInfo(
                    version = version,
                    downloadUrl = url
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "AMO query failed for uBlock Origin: ${e.message}")
            null
        }
    }

    private fun fetchFromGithub(apiUrl: String): AdBlockerReleaseInfo? {
        return try {
            val request = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "nbanbe-GeckoView/1.0")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").removePrefix("v")
                val assets = json.optJSONArray("assets") ?: return null

                var xpiUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val assetName = asset.optString("name", "").lowercase()
                    if (assetName.endsWith(".xpi") && assetName.contains("firefox")) {
                        xpiUrl = asset.optString("browser_download_url", "")
                        if (assetName.contains("signed")) break
                    }
                }
                if (tag.isBlank() || xpiUrl.isNullOrBlank()) return null

                AdBlockerReleaseInfo(
                    version = tag,
                    downloadUrl = xpiUrl
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "GitHub query failed for uBlock Origin: ${e.message}")
            null
        }
    }
}
