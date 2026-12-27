package com.cellclaw.update

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 已测速镜像条目（持久化到 AppConfig，用于下次下载直接按延迟排序）。 */
@Serializable
data class MirrorEndpoint(val origin: String, val latencyMs: Long = 0L)

/** 单个下载候选：镜像源（`<origin>/<原始 GitHub URL>`）或末位直连 GitHub。 */
data class UpdateDownloadCandidate(val name: String, val url: String, val isDirect: Boolean = false)

object MirrorDefaults {
    /** 内置 ghproxy 系镜像；探测/下载失败自动换下一个，最后兜底直连 GitHub。 */
    val BUILTIN_ORIGINS = listOf(
        "https://ghproxy.net",
        "https://ghfast.top",
        "https://fastgit.cc",
        "https://gh-proxy.com"
    )

    /** 推荐源结构化清单（一键抓取）。 */
    const val DIRECTORY_URL = "https://git.hiwiki.org/zh-CN/mirrors"

    /** 两轮分级测速：2.2s 快筛 + 7s 复测。 */
    const val PROBE_QUICK_TIMEOUT_MS = 2_200L
    const val PROBE_RETEST_TIMEOUT_MS = 7_000L
    const val PROBE_QUICK_BYTES = 64L * 1024
    const val PROBE_RETEST_BYTES = 256L * 1024

    /** 测速结果缓存有效期（6 小时）。 */
    const val MIRROR_CACHE_TTL_MS = 6L * 60 * 60 * 1000
    /** 一键抓取最多解析的候选数（清单 66 候选）。 */
    const val MAX_FETCH_CANDIDATES = 66
    /** 复测/保留的镜像数量上限。 */
    const val MAX_RETAINED_MIRRORS = 12

    const val USER_AGENT = "CellClaw-Update"

    /** 下载源选择：自动（测速排序、逐源尝试、自动换源）或指定单一来源。 */
    const val SOURCE_MODE_AUTO = "auto"
    const val SOURCE_MODE_FIXED = "fixed"
    /** 指定来源为「直连 GitHub」时的保留标记。 */
    const val DIRECT_SOURCE = "direct"
    const val DIRECT_SOURCE_NAME = "直连 GitHub"
}

object MirrorNormalizer {
    /**
     * 把任意镜像节点写法归一化为纯 origin（`scheme://host[:port]`）：
     * - 丢弃 `…/go/xxx` 之类的路径前缀，避免拼出 `…/go/xxx/https://github.com/…`（必 404）；
     * - 丢弃节点后内嵌的原始 URL（`https://ghproxy.net/https://github.com/…` → `https://ghproxy.net`）；
     * - 不带 scheme 的裸域名（如 `ghproxy.net`）按 https 处理；
     * - 丢弃查询串/片段/凭据/非法端口。非法返回 null。
     */
    fun normalizeOrigin(raw: String): String? {
        var text = raw.trim()
        if (text.isEmpty()) return null
        text = text.substringBefore(' ').substringBefore('\t').substringBefore('\n')
        if (!text.contains("://")) text = "https://$text"
        if (!text.startsWith("https://", ignoreCase = true) && !text.startsWith("http://", ignoreCase = true)) return null
        val schemeEnd = text.indexOf("://")
        val scheme = text.substring(0, schemeEnd).lowercase()
        val rest = text.substring(schemeEnd + 3)
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#').trim()
        if (authority.isEmpty() || authority.contains('@') || authority.contains(' ')) return null
        val host = authority.substringBefore(':').lowercase().trimEnd('.')
        if (host.isEmpty() || !host.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
        if (!host.contains('.') && host != "localhost") return null
        val portPart = authority.substringAfter(':', "")
        val port = if (authority.contains(':')) portPart.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null else null
        val candidate = if (port != null && !((scheme == "https" && port == 443) || (scheme == "http" && port == 80))) {
            "$scheme://$host:$port"
        } else {
            "$scheme://$host"
        }
        val parsed = candidate.toHttpUrlOrNull() ?: return null
        val omitPort = (parsed.scheme == "https" && parsed.port == 443) || (parsed.scheme == "http" && parsed.port == 80)
        return "${parsed.scheme}://${parsed.host}" + (if (omitPort) "" else ":${parsed.port}")
    }

    /** 把原始 GitHub 下载地址挂到归一化镜像前缀后：`<origin>/<originalUrl>`。 */
    fun buildMirrorUrl(origin: String, originalUrl: String): String? {
        val base = normalizeOrigin(origin) ?: return null
        val target = originalUrl.trim()
        if (!target.startsWith("https://") && !target.startsWith("http://")) return null
        return "$base/$target"
    }

    /** 只有 GitHub / GitHubusercontent 的地址才走镜像（其它域名直连，避免把无关 URL 交给代理）。 */
    fun shouldMirror(apkUrl: String): Boolean {
        val host = apkUrl.toHttpUrlOrNull()?.host?.lowercase() ?: return false
        return host == "github.com" || host.endsWith(".github.com") ||
            host == "githubusercontent.com" || host.endsWith(".githubusercontent.com")
    }

    fun hostOf(urlOrOrigin: String): String? = urlOrOrigin.toHttpUrlOrNull()?.host?.lowercase()

    fun isGithubHost(host: String): Boolean =
        host == "github.com" || host.endsWith(".github.com") ||
            host == "githubusercontent.com" || host.endsWith(".githubusercontent.com")

    fun displayName(origin: String): String =
        hostOf(origin)?.removePrefix("www.") ?: origin

    /**
     * 生成候选顺序：按传入顺序（已按测速延迟排序）的镜像源，同 host 只保留一条；
     * 末尾始终兜底直连 GitHub（且直连不会与首选镜像重复）。
     * [includeDirectFallback] 为 false 时只返回镜像候选（用于「指定下载源」模式）。
     */
    fun buildCandidates(
        apkUrl: String,
        orderedOrigins: List<String>,
        includeDirectFallback: Boolean = true
    ): List<UpdateDownloadCandidate> {
        val out = mutableListOf<UpdateDownloadCandidate>()
        if (shouldMirror(apkUrl)) {
            val seenHosts = mutableSetOf<String>()
            for (raw in orderedOrigins) {
                val origin = normalizeOrigin(raw) ?: continue
                val host = hostOf(origin) ?: continue
                if (isGithubHost(host)) continue
                if (!seenHosts.add(host)) continue
                val mirrorUrl = buildMirrorUrl(origin, apkUrl) ?: continue
                out += UpdateDownloadCandidate(displayName(origin), mirrorUrl, isDirect = false)
            }
        }
        if (includeDirectFallback || out.isEmpty()) {
            out += UpdateDownloadCandidate(MirrorDefaults.DIRECT_SOURCE_NAME, apkUrl, isDirect = true)
        }
        return out
    }
}

/**
 * 下载源选择（自动 / 指定）的纯逻辑：校验指定的来源，并生成对应的候选顺序。
 * - 自动（默认）：按测速顺序给出全部镜像 + 末位直连 GitHub；
 * - 指定镜像：只尝试该镜像，不自动换源；
 * - 指定直连：只直连 GitHub；
 * - 指定来源无效或为 GitHub 自身时视为未指定，回退自动模式（fail-safe）。
 */
object UpdateSourceSelection {
    /** 归一化用户指定的来源：返回 `direct` 或非 GitHub 的镜像 origin；无效返回 null。 */
    fun normalizeFixed(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.equals(MirrorDefaults.DIRECT_SOURCE, ignoreCase = true)) return MirrorDefaults.DIRECT_SOURCE
        val origin = MirrorNormalizer.normalizeOrigin(text) ?: return null
        val host = MirrorNormalizer.hostOf(origin) ?: return null
        if (MirrorNormalizer.isGithubHost(host)) return null
        return origin
    }

    /** 指定模式下用户选择的来源；自动模式或配置无效时返回 null。 */
    fun fixedOrigin(mode: String?, raw: String?): String? {
        if (mode != MirrorDefaults.SOURCE_MODE_FIXED) return null
        return normalizeFixed(raw)
    }

    fun displayLabel(fixedOrigin: String): String =
        if (fixedOrigin == MirrorDefaults.DIRECT_SOURCE) MirrorDefaults.DIRECT_SOURCE_NAME
        else MirrorNormalizer.displayName(fixedOrigin)

    fun buildCandidates(
        apkUrl: String,
        mode: String?,
        fixedRaw: String?,
        orderedAutoOrigins: List<String>
    ): List<UpdateDownloadCandidate> {
        if (!MirrorNormalizer.shouldMirror(apkUrl)) {
            return listOf(UpdateDownloadCandidate(MirrorDefaults.DIRECT_SOURCE_NAME, apkUrl, isDirect = true))
        }
        val fixed = fixedOrigin(mode, fixedRaw)
        if (fixed != null) {
            return if (fixed == MirrorDefaults.DIRECT_SOURCE) {
                listOf(UpdateDownloadCandidate(MirrorDefaults.DIRECT_SOURCE_NAME, apkUrl, isDirect = true))
            } else {
                MirrorNormalizer.buildCandidates(apkUrl, listOf(fixed), includeDirectFallback = false)
            }
        }
        return MirrorNormalizer.buildCandidates(apkUrl, orderedAutoOrigins)
    }
}

/** 推荐源结构化清单解析（JSON / Markdown / HTML 均可）：提取 URL → 归一化为 origin → 排除非镜像域名/静态资源。 */
object MirrorListParser {
    private val urlRegex = Regex("""https?://[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%-]+""")
    private val assetExt = Regex("""\.(png|jpe?g|gif|svg|ico|css|js|webp|woff2?|ttf|otf|map|json|xml|txt|md|apk|zip|gz|pdf)(\?|$)""", RegexOption.IGNORE_CASE)
    private val excludedHosts = setOf(
        "github.com", "api.github.com", "gist.github.com", "raw.githubusercontent.com",
        "objects.githubusercontent.com", "user-images.githubusercontent.com", "githubassets.com",
        "git.hiwiki.org", "hiwiki.org", "www.hiwiki.org", "w3.org", "www.w3.org", "schema.org",
        "fonts.googleapis.com", "fonts.gstatic.com", "creativecommons.org", "opensource.org",
        "gnu.org", "www.gnu.org", "apache.org", "www.apache.org", "mozilla.org", "developer.mozilla.org",
        "beian.miit.gov.cn"
    )

    fun extractOrigins(text: String, limit: Int = MirrorDefaults.MAX_FETCH_CANDIDATES): List<String> {
        if (text.isBlank()) return emptyList()
        val origins = LinkedHashSet<String>()
        for (match in urlRegex.findAll(text)) {
            val raw = match.value.trimEnd('.', ',', ';', ')', ']', '}', '"', '\'', '>', '`')
            val http = raw.toHttpUrlOrNull() ?: continue
            val host = http.host.lowercase()
            if (isExcludedHost(host)) continue
            if (assetExt.containsMatchIn(http.encodedPath)) continue
            val origin = MirrorNormalizer.normalizeOrigin(raw) ?: continue
            origins += origin
            if (origins.size >= limit) break
        }
        return origins.toList()
    }

    private fun isExcludedHost(host: String): Boolean =
        host in excludedHosts || host.endsWith(".hiwiki.org") || host.endsWith(".github.com") ||
            host.endsWith(".githubusercontent.com") || host.endsWith(".githubassets.com")
}
