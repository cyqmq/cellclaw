package com.cellclaw.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorSourcesTest {

    @Test
    fun `normalize origin strips prefix paths embedded urls and normalizes bare hosts`() {
        assertEquals("https://ghproxy.net", MirrorNormalizer.normalizeOrigin("https://ghproxy.net"))
        assertEquals("https://ghproxy.net", MirrorNormalizer.normalizeOrigin("https://ghproxy.net/"))
        assertEquals(
            "https://ghproxy.net",
            MirrorNormalizer.normalizeOrigin("https://ghproxy.net/https://github.com/o/r/releases/download/v1.0.0/a.apk")
        )
        assertEquals("https://mirror.example", MirrorNormalizer.normalizeOrigin("https://mirror.example/go/ghproxy"))
        assertEquals("https://ghproxy.net", MirrorNormalizer.normalizeOrigin("ghproxy.net"))
        assertEquals("https://ghfast.top", MirrorNormalizer.normalizeOrigin("https://GHFAST.top:443/"))
        assertEquals("http://127.0.0.1:8080", MirrorNormalizer.normalizeOrigin("http://127.0.0.1:8080/go/x?y=1#z"))
        assertEquals("https://gh-proxy.com", MirrorNormalizer.normalizeOrigin("  https://gh-proxy.com/path  "))
        assertNull(MirrorNormalizer.normalizeOrigin(""))
        assertNull(MirrorNormalizer.normalizeOrigin("ftp://mirror.example"))
        assertNull(MirrorNormalizer.normalizeOrigin("https://exa mple.com"))
        assertNull(MirrorNormalizer.normalizeOrigin("https://"))
        assertNull(MirrorNormalizer.normalizeOrigin("not a url"))
    }

    @Test
    fun `mirror url never concatenates node prefix paths or duplicated urls`() {
        val target = "https://github.com/o/r/releases/download/v1.0.0/app.apk"
        val fromMessyPrefix = MirrorNormalizer.buildMirrorUrl(
            "https://ghproxy.net/go/gh/https://github.com/o/r/releases/download/v1",
            target
        )
        assertEquals("https://ghproxy.net/$target", fromMessyPrefix)
        val bare = MirrorNormalizer.buildMirrorUrl("mirror.example/go/xyz", target)!!
        assertEquals("https://mirror.example/$target", bare)
        assertFalse(bare.contains("/go/"))
        assertFalse(bare.contains("https://https://"))
        assertNull(MirrorNormalizer.buildMirrorUrl("ftp://bad", target))
        assertNull(MirrorNormalizer.buildMirrorUrl("https://ghproxy.net", "not-a-url"))
    }

    @Test
    fun `candidates order mirrors by input dedupe host and always fall back to direct github`() {
        val target = "https://github.com/o/r/releases/download/v1/app.apk"
        val candidates = MirrorNormalizer.buildCandidates(
            target,
            listOf(
                "https://ghproxy.net",
                "https://ghproxy.net/extra",
                "https://ghfast.top/go/x",
                "https://github.com",
                "ftp://bad",
                "https://gh-proxy.com"
            )
        )
        assertEquals(
            listOf("ghproxy.net", "ghfast.top", "gh-proxy.com", "直连 GitHub"),
            candidates.map { it.name }
        )
        assertTrue(candidates.dropLast(1).all { !it.isDirect && it.url.contains("/https://github.com/") && !it.url.contains("/go/") })
        val direct = candidates.last()
        assertTrue(direct.isDirect)
        assertEquals(target, direct.url)

        // 非 GitHub 地址不走镜像，只保留直连
        val other = MirrorNormalizer.buildCandidates("https://example.com/app.apk", listOf("https://ghproxy.net"))
        assertEquals(1, other.size)
        assertTrue(other.single().isDirect)

        // 内置镜像包含题述四家
        assertTrue(MirrorDefaults.BUILTIN_ORIGINS.containsAll(listOf("https://ghproxy.net", "https://ghfast.top", "https://fastgit.cc", "https://gh-proxy.com")))
        assertTrue(MirrorNormalizer.shouldMirror(target))
        assertFalse(MirrorNormalizer.shouldMirror("https://example.com/app.apk"))
    }

    @Test
    fun `fixed source selection validates single mirror direct and falls back to auto when invalid`() {
        val target = "https://github.com/o/r/releases/download/v1/app.apk"

        // 归一化指定源：镜像 origin / 直连 / 非法与 GitHub 自身回 null
        assertEquals("https://ghproxy.net", UpdateSourceSelection.normalizeFixed("https://ghproxy.net/go/gh"))
        assertEquals("direct", UpdateSourceSelection.normalizeFixed("DIRECT"))
        assertNull(UpdateSourceSelection.normalizeFixed(""))
        assertNull(UpdateSourceSelection.normalizeFixed("ftp://mirror.example"))
        assertNull(UpdateSourceSelection.normalizeFixed("https://github.com/cyqmq/cellclaw"))
        assertNull(UpdateSourceSelection.normalizeFixed("https://raw.githubusercontent.com/x/y"))

        // 自动模式或无效配置 → 走自动候选（包含直连兜底）
        val auto = UpdateSourceSelection.buildCandidates(target, MirrorDefaults.SOURCE_MODE_AUTO, "https://ghproxy.net", listOf("https://ghproxy.net", "https://ghfast.top"))
        assertEquals(listOf("ghproxy.net", "ghfast.top", "直连 GitHub"), auto.map { it.name })
        val invalidFixed = UpdateSourceSelection.buildCandidates(target, MirrorDefaults.SOURCE_MODE_FIXED, "not a url", listOf("https://ghproxy.net"))
        assertEquals(listOf("ghproxy.net", "直连 GitHub"), invalidFixed.map { it.name })

        // 指定镜像：只有一个候选，不自动换源
        val fixedMirror = UpdateSourceSelection.buildCandidates(target, MirrorDefaults.SOURCE_MODE_FIXED, "https://ghfast.top/xxx", listOf("https://ghproxy.net"))
        assertEquals(listOf("ghfast.top"), fixedMirror.map { it.name })
        assertFalse(fixedMirror.single().isDirect)
        assertEquals("https://ghfast.top/$target", fixedMirror.single().url)

        // 指定直连：只直连 GitHub
        val fixedDirect = UpdateSourceSelection.buildCandidates(target, MirrorDefaults.SOURCE_MODE_FIXED, "direct", listOf("https://ghproxy.net"))
        assertEquals(listOf("直连 GitHub"), fixedDirect.map { it.name })
        assertTrue(fixedDirect.single().isDirect)
        assertEquals(target, fixedDirect.single().url)

        // 非 GitHub 地址永远直连
        val other = UpdateSourceSelection.buildCandidates("https://example.com/app.apk", MirrorDefaults.SOURCE_MODE_FIXED, "https://ghproxy.net", emptyList())
        assertEquals(listOf("直连 GitHub"), other.map { it.name })

        assertEquals("ghproxy.net", UpdateSourceSelection.displayLabel("https://ghproxy.net"))
        assertEquals("直连 GitHub", UpdateSourceSelection.displayLabel("direct"))
    }

    @Test
    fun `mirror list parser extracts normalizes dedupes and excludes non mirror hosts`() {
        val text = """
            # 镜像列表
            | 名称 | 前缀 |
            | ghproxy | https://ghproxy.net/https://github.com |
            | ghfast | https://ghfast.top/go/gh |
            | fastgit | https://fastgit.cc |
            | dup | https://ghproxy.net/other |
            | github | https://github.com/o/r |
            | docs | https://git.hiwiki.org/zh-CN/mirrors |
            | logo | https://ghproxy.net/assets/logo.png |
            {"mirrors":[{"prefix":"https://gh-proxy.com"},{"prefix":"https://gh-proxy.com/"}]}
            ![img](https://cdn.example.org/icon.svg)
        """.trimIndent()
        val origins = MirrorListParser.extractOrigins(text)
        assertEquals(
            listOf("https://ghproxy.net", "https://ghfast.top", "https://fastgit.cc", "https://gh-proxy.com"),
            origins
        )
        assertEquals(listOf("https://ghproxy.net", "https://ghfast.top"), MirrorListParser.extractOrigins(text, limit = 2))
        assertTrue(MirrorListParser.extractOrigins("").isEmpty())
        assertTrue(MirrorListParser.extractOrigins("no urls here").isEmpty())
    }
}
