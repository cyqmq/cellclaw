package com.cellclaw.tools

/**
 * Shell 命令策略：允许列表 + argv 向量化，不经过 `sh -c`。
 * 引号内的 `;` / `$()` / 管道符只作为普通参数字符，不再被 shell 解释。
 */
object ShellCommandPolicy {

    val ALLOWED_COMMANDS = setOf(
        "ls", "cat", "head", "tail", "wc", "grep", "stat", "file",
        "pwd", "echo", "printf", "date", "df", "du", "uptime", "uname",
        "getprop", "which", "sort", "cut", "tr", "base64", "md5sum",
        "sha256sum", "find", "ps", "id"
    )

    private val FIND_FORBIDDEN = setOf(
        "-exec", "-execdir", "-ok", "-okdir", "-delete",
        "-fprint", "-fprint0", "-fprintf", "-fls"
    )

    private val SHELL_CONTROL_TOKENS = setOf(";", "&&", "||", "|", "&", ">", ">>", "<", "2>", "2>&1")

    data class Validation(val argv: List<String>?, val reason: String?)

    fun validate(command: String): Validation {
        if (command.isBlank()) return Validation(null, "命令不能为空")
        if (command.length > 2000) return Validation(null, "命令过长")
        val argv = tokenize(command) ?: return Validation(null, "命令引号不匹配")
        if (argv.isEmpty()) return Validation(null, "命令不能为空")
        if (argv.drop(1).any { it in SHELL_CONTROL_TOKENS }) {
            return Validation(null, "命令中包含 Shell 控制符；script.exec 不经过 shell，一次只能执行一个只读命令")
        }
        val executable = argv.first().substringAfterLast('/')
        if (executable !in ALLOWED_COMMANDS) {
            return Validation(
                null,
                "script.exec 仅允许只读诊断命令（如 ls/cat/head/tail/grep/find/date/df/getprop 等），系统修改类命令已被拦截"
            )
        }
        if (executable == "find" && argv.any { arg ->
                arg in FIND_FORBIDDEN || arg.startsWith("-exec") || arg.startsWith("-fprint") || arg.startsWith("-ok")
            }
        ) {
            return Validation(null, "find 的 -exec/-delete 等会修改或执行命令的参数已禁用")
        }
        if (executable == "sort" && argv.any { it == "-o" || it.startsWith("--output") || it.matches(Regex("-o.+")) }) {
            return Validation(null, "sort 的输出写文件参数已禁用")
        }
        return Validation(argv, null)
    }

    /** 解析成 argv（支持单双引号与反斜杠转义；不做变量展开、通配符展开或命令替换）。 */
    fun tokenize(command: String): List<String>? {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var escaped = false
        var hasToken = false
        for (ch in command) {
            if (escaped) {
                current.append(ch)
                escaped = false
                hasToken = true
                continue
            }
            when {
                inSingle -> {
                    if (ch == '\'') inSingle = false else current.append(ch)
                }
                inDouble -> {
                    when (ch) {
                        '"' -> inDouble = false
                        '\\' -> escaped = true
                        else -> current.append(ch)
                    }
                }
                ch == '\\' -> escaped = true
                ch == '\'' -> {
                    inSingle = true
                    hasToken = true
                }
                ch == '"' -> {
                    inDouble = true
                    hasToken = true
                }
                ch.isWhitespace() -> {
                    if (hasToken) {
                        result.add(current.toString())
                        current.clear()
                        hasToken = false
                    }
                }
                else -> {
                    current.append(ch)
                    hasToken = true
                }
            }
        }
        if (escaped || inSingle || inDouble) return null
        if (hasToken) result.add(current.toString())
        return result
    }
}
