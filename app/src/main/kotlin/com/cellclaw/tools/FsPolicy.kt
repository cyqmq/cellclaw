package com.cellclaw.tools

import java.io.File

/**
 * 文件系统访问策略：先 canonicalPath 再查前缀，阻止 `..` 与软链逃逸。
 * 拒绝系统目录；读只允许应用目录与 /sdcard 族；写只允许 /sdcard 族与应用自己的目录。
 */
object FsPolicy {

    private val DENIED_PREFIXES = listOf(
        "/system", "/proc", "/sys", "/data/data", "/data/local/tmp",
        "/data/system", "/data/app", "/vendor", "/product", "/odm",
        "/etc", "/root"
    )

    fun validateRead(target: File, allowedRoots: List<File>): String? =
        validate(target, allowedRoots, forWrite = false)

    fun validateWrite(target: File, allowedRoots: List<File>): String? =
        validate(target, allowedRoots, forWrite = true)

    private fun validate(target: File, allowedRoots: List<File>, forWrite: Boolean): String? {
        val canonical = runCatching { target.canonicalFile }.getOrElse { return "无法解析路径" }
        val path = canonical.absolutePath.replace('\\', '/')
        if (isProtectedPath(path)) {
            return "该路径位于受保护的系统或私有目录，已拒绝访问"
        }
        val allowed = allowedRoots.any { root ->
            val rootPath = runCatching { root.canonicalFile }.getOrNull()
                ?.absolutePath?.replace('\\', '/') ?: return@any false
            isWithinRoot(rootPath, path)
        }
        if (!allowed) {
            return if (forWrite) "只能写入 /sdcard 或应用自己的目录" else "只能读取 /sdcard 或应用自己的目录"
        }
        return null
    }

    internal fun isProtectedPath(path: String): Boolean =
        DENIED_PREFIXES.any { path == it || path.startsWith("$it/") }

    internal fun isWithinRoot(rootPath: String, targetPath: String): Boolean =
        targetPath == rootPath || targetPath.startsWith("$rootPath/")
}
