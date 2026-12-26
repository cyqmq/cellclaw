package com.cellclaw.notifications

data class NotificationDigestResult(
    val headline: String,
    val lines: List<String>,
    val omitted: Int,
    val uniqueApps: Int,
    val total: Int
) {
    fun render(): String = buildString {
        append(headline)
        for (line in lines) {
            append('\n')
            append(line)
        }
        if (omitted > 0) {
            append("\n…and ")
            append(omitted)
            append(" more")
        }
    }
}

/**
 * 通知摘要：顶 10/5（默认最多 5 条、上限 10 条）+ “...and N” + 唯一应用计数。
 * “一句摘要”只保留最值得处理的一条与总数，其余折叠，避免把整屏通知倒给用户或模型。
 */
object NotificationDigest {
    fun digest(
        notifications: List<CapturedNotification>,
        top: Int = 5,
        maxTop: Int = 10
    ): NotificationDigestResult {
        if (notifications.isEmpty()) {
            return NotificationDigestResult("没有需要处理的通知。", emptyList(), 0, 0, 0)
        }
        val limit = top.coerceIn(1, maxTop)
        val sorted = notifications.sortedWith(
            compareByDescending<CapturedNotification> { it.importance.rank }
                .thenByDescending { it.timestamp }
        )
        val shown = sorted.take(limit)
        val uniqueApps = notifications.map { it.packageName }.distinct().size
        val headline = "共 ${notifications.size} 条通知，来自 $uniqueApps 个应用"
        return NotificationDigestResult(
            headline = headline,
            lines = shown.map { line(it) },
            omitted = (notifications.size - shown.size).coerceAtLeast(0),
            uniqueApps = uniqueApps,
            total = notifications.size
        )
    }

    fun oneLine(notifications: List<CapturedNotification>): String {
        if (notifications.isEmpty()) return "没有新通知。"
        val sorted = notifications.sortedWith(
            compareByDescending<CapturedNotification> { it.importance.rank }
                .thenByDescending { it.timestamp }
        )
        val top = sorted.first()
        val uniqueApps = notifications.map { it.packageName }.distinct().size
        val rest = notifications.size - 1
        val restText = if (rest > 0) "；其余 $rest 条已折叠" else ""
        val headline = top.title.take(30).ifBlank { "(无标题)" }
        val body = top.text.take(60)
        return "一件事：${appName(top.packageName)} $headline${if (body.isNotBlank()) "：$body" else ""}$restText（共 ${notifications.size} 条 / $uniqueApps 个应用）"
    }

    fun line(n: CapturedNotification): String {
        val marker = when (n.importance) {
            NotificationImportance.CRITICAL -> "‼"
            NotificationImportance.IMPORTANT -> "!"
            NotificationImportance.INFORMATIONAL -> "·"
            NotificationImportance.NOISE -> "~"
        }
        val title = n.title.take(40).ifBlank { "(无标题)" }
        val text = n.text.take(80)
        return "$marker ${appName(n.packageName)} · $title${if (text.isNotBlank()) " — $text" else ""}"
    }

    fun appName(packageName: String): String = when (packageName) {
        "com.tencent.mm" -> "微信"
        "com.tencent.mobileqq" -> "QQ"
        "com.android.mms", "com.google.android.apps.messaging", "com.samsung.android.messaging" -> "短信"
        "com.android.email", "com.google.android.gm", "com.tencent.androidqqmail" -> "邮件"
        "com.android.dialer", "com.google.android.dialer", "com.android.contacts" -> "电话"
        "com.android.deskclock", "com.google.android.deskclock", "com.oneplus.deskclock" -> "时钟"
        "com.android.systemui" -> "系统"
        else -> packageName.substringAfterLast('.').ifBlank { packageName }
    }
}
