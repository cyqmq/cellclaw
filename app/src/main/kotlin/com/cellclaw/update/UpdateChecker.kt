package com.cellclaw.update

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationManagerCompat
import com.cellclaw.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 检查 GitHub Releases 是否有新版本，只负责网络与版本比较，不关心下载/安装。
 * 版本号为语义化版本（v0.4.5 -> 0.4.5），与 BuildConfig.VERSION_NAME 比较。
 */
@Singleton
class UpdateChecker @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    data class UpdateInfo(
        val version: String,
        val tag: String,
        val releaseUrl: String,
        val apkUrl: String?,
        val publishedAt: String? = null,
        val body: String? = null,
        val assetName: String? = null,
        val assetSize: Long = 0L,
        /** GitHub Release asset 的 sha256（小写 hex；仅当 GitHub 提供 digest 字段时非空）。 */
        val apkSha256: String? = null
    )

    /** 获取最新 Release，失败或版本号不合法返回 null，不会因此打断正常功能。 */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(LATEST_RELEASE_URL)
                .addHeader("Accept", "application/vnd.github+json")
                .addHeader("User-Agent", "cellclaw")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string() ?: return@runCatching null
                val obj = json.parseToJsonElement(body).jsonObject
                val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                val version = parseVersion(tag) ?: return@runCatching null
                val html = obj["html_url"]?.jsonPrimitive?.contentOrNull ?: ""
                val apkAsset = obj["assets"]?.jsonArray?.firstOrNull {
                    it.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk") == true
                }?.jsonObject
                val apk = apkAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull
                // GitHub Release asset 可提供 digest（如 "sha256:…"）；下载前记录，下载后对照
                val digest = apkAsset?.get("digest")?.jsonPrimitive?.contentOrNull
                    ?.let { UpdateIntegrity.parseSha256Digest(it) }
                UpdateInfo(
                    version = version,
                    tag = tag,
                    releaseUrl = html,
                    apkUrl = apk,
                    publishedAt = obj["published_at"]?.jsonPrimitive?.contentOrNull,
                    body = obj["body"]?.jsonPrimitive?.contentOrNull,
                    assetName = apkAsset?.get("name")?.jsonPrimitive?.contentOrNull,
                    assetSize = apkAsset?.get("size")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                    apkSha256 = digest
                )
            }
        }.getOrNull()
    }

    /** 远端版本是否比当前安装版本新。 */
    fun isNewer(remote: String): Boolean {
        val cur = parseVersion(BuildConfig.VERSION_NAME) ?: return false
        val new = parseVersion(remote) ?: return false
        return compareVersions(cur, new) < 0
    }

    /** 应用是否有通知权限，用于「下载完成，点击安装」这类应用通知。 */
    fun canNotify(): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    companion object {
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/cyqmq/cellclaw/releases/latest"

        /** 从 tag 提取版本号（v0.2.0 -> 0.2.0；v0.2.0-cn -> 0.2.0）。 */
        internal fun parseVersion(tag: String): String? {
            val raw = tag.removePrefix("v").substringBefore("-")
            return raw.takeIf { it.split(".").all { p -> p.toIntOrNull() != null } }
        }

        internal fun compareVersions(a: String, b: String): Int {
            val pa = a.split(".").map { it.toIntOrNull() ?: 0 }
            val pb = b.split(".").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(pa.size, pb.size)) {
                val x = pa.getOrElse(i) { 0 }
                val y = pb.getOrElse(i) { 0 }
                if (x != y) return x.compareTo(y)
            }
            return 0
        }
    }
}
