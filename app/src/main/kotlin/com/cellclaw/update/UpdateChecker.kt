package com.cellclaw.update

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.cellclaw.BuildConfig
import com.cellclaw.CellClawApp
import com.cellclaw.R
import com.cellclaw.config.AppConfig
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
 * 检查 GitHub Releases 是否有新版本，并弹通知。
 * 版本号为正常格式（如 v0.2.0），无 cn 后缀。
 */
@Singleton
class UpdateChecker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appConfig: AppConfig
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
        val apkUrl: String?
    )

    /** 拉取最新 Release；无更新或失败返回 null。是否启用自动检查由调用方决定 */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/cyqmq/cellclaw/releases/latest")
                .addHeader("Accept", "application/vnd.github+json")
                .addHeader("User-Agent", "cellclaw")
                .get()
                .build()
            val resp = client.newCall(req).execute()
            if (!resp.isSuccessful) return@runCatching null
            val body = resp.body?.string() ?: return@runCatching null
            val obj = json.parseToJsonElement(body).jsonObject
            val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
            val version = parseVersion(tag) ?: return@runCatching null
            val html = obj["html_url"]?.jsonPrimitive?.contentOrNull ?: ""
            val apk = obj["assets"]?.jsonArray?.firstOrNull {
                it.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk") == true
            }?.jsonObject?.get("browser_download_url")?.jsonPrimitive?.contentOrNull
            UpdateInfo(version, tag, html, apk)
        }.getOrNull()
    }

    /** 远端版本是否比当前安装版本新 */
    fun isNewer(remote: String): Boolean {
        val cur = parseVersion(BuildConfig.VERSION_NAME) ?: return false
        val new = parseVersion(remote) ?: return false
        return compareVersions(cur, new) < 0
    }

    /** 应用是否既有通知权限、又开启了通知渠道 */
    fun canNotify(): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** 发送更新通知；同版本不重复提醒。返回是否真正弹出了通知 */
    fun notifyUpdate(info: UpdateInfo): Boolean {
        if (appConfig.lastUpdateNotifiedTag == info.tag) return true
        if (!canNotify()) return false
        val openUrl = info.apkUrl ?: info.releaseUrl
        if (openUrl.isBlank()) return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(openUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pi = PendingIntent.getActivity(
            context, 1001, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CellClawApp.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("发现新版本 v${info.version}")
            .setContentText("CellClaw 新版本已发布，点击前往下载安装。")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.notify(UPDATE_NOTIFICATION_ID, notification)
        appConfig.lastUpdateNotifiedTag = info.tag
        return true
    }

    /** 从 tag 解析版本号，如 v0.2.0 -> 0.2.0；v0.2.0-cn -> 0.2.0 */
    private fun parseVersion(tag: String): String? {
        val raw = tag.removePrefix("v").substringBefore("-")
        return raw.takeIf { it.split(".").all { p -> p.toIntOrNull() != null } }
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    companion object {
        private const val UPDATE_NOTIFICATION_ID = 1000
    }
}
