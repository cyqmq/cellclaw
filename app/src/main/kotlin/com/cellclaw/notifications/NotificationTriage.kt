package com.cellclaw.notifications

import java.net.URI

enum class NotificationImportance(val rank: Int, val wire: String) {
    NOISE(0, "noise"),
    INFORMATIONAL(1, "informational"),
    IMPORTANT(2, "important"),
    CRITICAL(3, "critical");

    companion object {
        fun fromWire(raw: String?): NotificationImportance = entries.firstOrNull {
            it.wire.equals(raw?.trim(), ignoreCase = true)
        } ?: INFORMATIONAL
    }
}

data class TriageResult(
    val importance: NotificationImportance,
    val category: String,
    val reason: String
)

/**
 * 零 LLM / 零 token 的通知启发式分级：采集时同步执行。
 */
object NotificationTriage {
    private val importantCategories = setOf("call", "alarm", "msg", "email", "social")
    private val noiseCategories = setOf("promo", "recommendation")
    private val informationalCategories = setOf(
        "status", "transport", "service", "progress", "sys", "navigation"
    )
    private val failOpenCategories = setOf(
        "call", "alarm", "msg", "email", "social",
        "status", "navigation", "service", "progress", "sys", "transport"
    )

    fun normalizeCategory(raw: String?): String = raw?.trim()?.lowercase().orEmpty()

    fun triage(
        priority: Int?,
        category: String?,
        title: String,
        text: String,
        isOngoing: Boolean
    ): TriageResult {
        val normalized = normalizeCategory(category).ifBlank { inferCategory("$title $text") }
        if ((priority ?: 0) >= 1) {
            return TriageResult(NotificationImportance.CRITICAL, normalized, "priority>=1")
        }
        if (normalized in importantCategories) {
            return TriageResult(NotificationImportance.IMPORTANT, normalized, "category:$normalized")
        }
        if (normalized in noiseCategories) {
            return TriageResult(NotificationImportance.NOISE, normalized, "category:$normalized")
        }
        if (normalized in informationalCategories) {
            return TriageResult(NotificationImportance.INFORMATIONAL, normalized, "category:$normalized")
        }
        if (isOngoing) {
            return TriageResult(NotificationImportance.INFORMATIONAL, normalized, "ongoing")
        }
        return TriageResult(NotificationImportance.INFORMATIONAL, normalized, "default")
    }

    fun isFailOpen(triage: TriageResult): Boolean =
        triage.importance == NotificationImportance.CRITICAL || triage.category in failOpenCategories

    fun inferCategory(text: String): String {
        val lower = text.lowercase()
        return when {
            // 促销/推荐关键词优先：避免无 category 的营销文案因为含「消息/call」被误判为重要
            containsAny(lower, listOf("限时", "优惠", "折扣", "特价", "秒杀", "促销", "领券", "立减", "满减", "广告", "deal", "discount", "promo", "sale")) -> "promo"
            containsAny(lower, listOf("为你推荐", "猜你喜欢", "推荐", "recommend")) -> "recommendation"
            containsAny(lower, listOf("未接来电", "来电", "incoming call", "missed call")) -> "call"
            containsAny(lower, listOf("闹钟", "alarm", "clock")) -> "alarm"
            containsAny(lower, listOf("短信", "消息", "message", "微信", "qq", "chat")) -> "msg"
            containsAny(lower, listOf("邮件", "email", "mail", "gmail")) -> "email"
            containsAny(lower, listOf("关注", "评论", "点赞", "social", "follow", "like")) -> "social"
            containsAny(lower, listOf("导航", "路线", "路口", "navigation", "route")) -> "navigation"
            containsAny(lower, listOf("航班", "车次", "列车", "地铁", "公交", "transport", "flight")) -> "transport"
            containsAny(lower, listOf("下载", "进度", "更新中", "progress", "downloading")) -> "progress"
            containsAny(lower, listOf("客服", "服务", "service")) -> "service"
            containsAny(lower, listOf("电量", "网络", "状态", "status")) -> "status"
            containsAny(lower, listOf("系统", "权限", "存储", "system")) -> "sys"
            else -> "other"
        }
    }

    private fun containsAny(text: String, keywords: List<String>): Boolean =
        keywords.any { text.contains(it) }
}

/**
 * 采集入口过滤：银行/验证码/2FA/健康类包在进入内存与 MCP 之前直接拒收；
 * 自身包、blocklist、可选 allowlist 同样在此处阻断。
 */
object NotificationIngressFilter {
    private val protectedSegments = listOf(
        ".banking", ".bank", ".authenticator", ".otp", ".health", ".medical", ".2fa", ".totp"
    )
    /** 不带点的关键词：按包名分段匹配，覆盖 com.foo.healthapp / com.foo.app2fa 等变体 */
    private val protectedKeywords = listOf(
        "banking", "bank", "authenticator", "otp", "health", "medical", "2fa", "totp"
    )

    fun isProtectedPackage(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        if (protectedSegments.any { pkg.contains(it) }) return true
        return pkg.split('.').any { segment -> protectedKeywords.any { keyword -> segment.contains(keyword) } }
    }

    fun parseList(raw: String): Set<String> =
        raw.split(Regex("[,，;；\\s]+")).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    fun rejectReason(
        packageName: String,
        ownPackage: String,
        blocklist: Set<String>,
        allowlist: Set<String>
    ): String? {
        val pkg = packageName.lowercase()
        if (pkg == ownPackage.lowercase()) return "own_package"
        if (pkg in blocklist) return "blocklist"
        if (isProtectedPackage(pkg)) return "protected_package"
        if (allowlist.isNotEmpty() && pkg !in allowlist) return "not_allowlisted"
        return null
    }

    fun truncate(text: String, maxLength: Int = 500): String =
        if (text.length <= maxLength) text else text.take(maxLength)
}

enum class EvidencePlanType { COMMERCE, TRAVEL, SECURITY }

data class EvidencePlan(
    val type: EvidencePlanType,
    val queries: List<String>,
    val claimSummary: String
)

data class EvidenceSource(
    val title: String,
    val url: String,
    val snippet: String
)

enum class InterruptAction(val wire: String) {
    DELIVER_ORIGINAL("deliver_original"),
    REPLACED("replaced"),
    QUIET("quiet")
}

data class EvidenceEvaluation(
    val action: InterruptAction,
    val reason: String,
    val reasonCode: String,
    val confidence: Double,
    val summary: String? = null,
    val sources: List<EvidenceSource> = emptyList()
)

/**
 * 先把通知声明路由到证据计划；critical 与即时通信/导航/系统等类别直接 fail-open 不检索。
 */
object EvidencePlanner {
    private val commerceKeywords = listOf(
        "限时", "优惠", "折扣", "特价", "降价", "促销", "秒杀", "领券", "优惠券",
        "库存", "抢购", "仅剩", "到手价", "立减", "满减", "price", "deal", "discount", "sale", "stock"
    )
    private val travelKeywords = listOf(
        "航班", "机票", "票价", "航班号", "起飞", "酒店", "车票", "火车", "高铁", "行程",
        "flight", "fare", "ticket"
    )
    private val securityKeywords = listOf(
        "安全", "漏洞", "威胁", "泄露", "诈骗", "攻击", "security", "breach", "vulnerability", "alert"
    )

    fun plan(triage: TriageResult, title: String, text: String): EvidencePlan? {
        if (NotificationTriage.isFailOpen(triage)) return null
        val combined = "$title $text".trim()
        if (combined.isEmpty()) return null
        val lower = combined.lowercase()
        val type = when {
            travelKeywords.any { lower.contains(it) } -> EvidencePlanType.TRAVEL
            commerceKeywords.any { lower.contains(it) } -> EvidencePlanType.COMMERCE
            securityKeywords.any { lower.contains(it) } -> EvidencePlanType.SECURITY
            else -> return null
        }
        val core = combined.replace(Regex("\\s+"), " ").trim().take(100)
        val queries = when (type) {
            EvidencePlanType.COMMERCE -> listOf("$core 价格 库存 官方", "$core 优惠 活动 时间")
            EvidencePlanType.TRAVEL -> listOf("$core 航班 票价 官方", "$core 行程 价格")
            EvidencePlanType.SECURITY -> listOf("$core 官方 公告", "$core 安全 来源")
        }.map { it.take(200) }
        return EvidencePlan(type, queries, core)
    }
}

object NotificationEvidenceEvaluator {
    private val contradictionMarkers = listOf(
        "谣言", "假的", "虚假", "诈骗", "骗局", "辟谣", "不实", "scam", "fraud", "fake", "false", "hoax"
    )

    fun evaluate(
        plan: EvidencePlan,
        results: List<EvidenceSource>,
        quietTendency: Double = 0.0
    ): EvidenceEvaluation {
        if (results.isEmpty()) {
            return EvidenceEvaluation(
                InterruptAction.DELIVER_ORIGINAL,
                "搜索无结果，保留原通知",
                "no_search_results",
                0.0
            )
        }
        val terms = keyTerms(plan.claimSummary)
        val corpus = results.joinToString(" ") { "${it.title} ${it.snippet}" }.lowercase()
        val hits = terms.count { corpus.contains(it) }
        val score = if (terms.isEmpty()) 0.0 else hits.toDouble() / terms.size
        val hasContradiction = contradictionMarkers.any { corpus.contains(it) }
        val threshold = (0.35 + quietTendency.coerceIn(-0.25, 0.25)).coerceIn(0.1, 0.6)
        if (hasContradiction && score < threshold) {
            // 安全类声明只提示，绝不自动静默
            if (plan.type == EvidencePlanType.SECURITY) {
                val best = results.maxByOrNull { overlap(plan.claimSummary, "${it.title} ${it.snippet}") } ?: results.first()
                val domain = domainOf(best.url).ifBlank { "web" }
                return EvidenceEvaluation(
                    InterruptAction.REPLACED,
                    "安全类声明存在争议，仅提示不静默（$domain）",
                    "security_hint",
                    0.6,
                    summary = "安全提醒：该声明存在争议，请以官方来源为准。来源：$domain",
                    sources = results.take(3)
                )
            }
            return EvidenceEvaluation(
                InterruptAction.QUIET,
                "搜索结果显示该声明可能不实",
                "contradicted",
                0.7,
                sources = results.take(3)
            )
        }
        if (score >= 0.25) {
            val best = results.maxByOrNull { overlap(plan.claimSummary, "${it.title} ${it.snippet}") } ?: results.first()
            val domain = domainOf(best.url).ifBlank { "web" }
            val summary = buildString {
                append("已核验：")
                append(plan.claimSummary.take(60))
                append("。来源：").append(domain)
                if (results.size > 1) append(" 等 ${results.size} 条")
            }
            return EvidenceEvaluation(
                InterruptAction.REPLACED,
                "找到匹配来源（$domain）",
                "supported",
                (0.4 + score).coerceAtMost(0.95),
                summary = summary,
                sources = results.take(3)
            )
        }
        return EvidenceEvaluation(
            InterruptAction.DELIVER_ORIGINAL,
            "证据不足，保留原通知",
            "insufficient_overlap",
            score
        )
    }

    fun keyTerms(text: String): Set<String> {
        val lower = text.lowercase()
        val terms = linkedSetOf<String>()
        Regex("[a-z0-9_]{2,}").findAll(lower).forEach { terms.add(it.value) }
        Regex("[\\u4e00-\\u9fff]+").findAll(lower).forEach { match ->
            val run = match.value
            if (run.length <= 2) terms.add(run)
            else for (i in 0 until run.length - 1) terms.add(run.substring(i, i + 2))
        }
        return terms
    }

    private fun overlap(claim: String, candidate: String): Int {
        val lower = candidate.lowercase()
        return keyTerms(claim).count { lower.contains(it) }
    }

    fun domainOf(url: String): String =
        runCatching { URI(url).host?.removePrefix("www.").orEmpty() }.getOrDefault("")
}
