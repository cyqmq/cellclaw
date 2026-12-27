package com.cellclaw.tools

/**
 * Shell 命令策略：允许列表 + argv 向量化，不经过 `sh -c`。
 * 引号内的 `;` / `$()` / 管道符只作为普通参数字符，不再被 shell 解释。
 *
 * G-M5：只读命令同样不能任意读文件——对会读取文件的命令（cat/head/tail/grep/find/base64/md5sum…）
 * 做路径白名单校验：只允许 /sdcard 族（[DEFAULT_ALLOWED_ROOTS]）与调用方追加的应用自身目录；
 * /data/data、/proc、/sys、/system 等一律拒绝（词法归一化，拦截 `..` 逃逸）。
 */
object ShellCommandPolicy {

    val ALLOWED_COMMANDS = setOf(
        "ls", "cat", "head", "tail", "wc", "grep", "stat", "file",
        "pwd", "echo", "printf", "date", "df", "du", "uptime", "uname",
        "getprop", "which", "sort", "cut", "tr", "base64", "md5sum",
        "sha256sum", "find", "ps", "id"
    )

    /** 默认允许的读取根（/sdcard 族）；应用目录由 ScriptExecTool 追加。 */
    val DEFAULT_ALLOWED_ROOTS = listOf(
        "/sdcard", "/storage/emulated/0", "/storage/self/primary", "/mnt/sdcard"
    )

    /** 会读取文件/目录内容的命令：其路径参数必须落在允许的读取根内。 */
    private val FILE_READ_COMMANDS = setOf(
        "ls", "cat", "head", "tail", "wc", "grep", "stat", "file",
        "sort", "cut", "base64", "md5sum", "sha256sum", "find", "du"
    )

    /** 选项后跟“非路径值”（模式/数字/格式）的选项：跳过其值，不当作路径。 */
    private val NON_PATH_VALUE_OPTIONS = mapOf(
        "head" to setOf("-n", "-c", "--lines", "--bytes"),
        "tail" to setOf("-n", "-c", "--lines", "--bytes"),
        "grep" to setOf(
            "-e", "--regexp", "-m", "--max-count", "-A", "--after-context", "-B", "--before-context",
            "-C", "--context", "--include", "--exclude", "--exclude-dir", "--label"
        ),
        "cut" to setOf("-d", "--delimiter", "-f", "--fields", "-b", "--bytes", "-c", "--characters", "--output-delimiter"),
        "sort" to setOf("-k", "--key", "-t", "--field-separator", "-S", "--buffer-size", "--parallel", "--batch-size"),
        "stat" to setOf("-c", "--format", "--printf"),
        "du" to setOf("--exclude", "--max-depth", "-d", "--block-size")
    )

    /** 选项后跟“路径值”的选项：其值按路径白名单校验。 */
    private val PATH_VALUE_OPTIONS = mapOf(
        "grep" to setOf("-f", "--file"),
        "sort" to setOf("-T", "--temporary-directory"),
        "file" to setOf("-m", "--magic-file", "-f", "--files-from"),
        "wc" to setOf("--files0-from")
    )

    private val FIND_FORBIDDEN = setOf(
        "-exec", "-execdir", "-ok", "-okdir", "-delete",
        "-fprint", "-fprint0", "-fprintf", "-fls"
    )

    private val FIND_LEADING_FLAGS = setOf("-H", "-L", "-P")

    private val SHELL_CONTROL_TOKENS = setOf(";", "&&", "||", "|", "&", ">", ">>", "<", "2>", "2>&1")

    data class Validation(val argv: List<String>?, val reason: String?)

    fun validate(command: String, allowedReadRoots: List<String> = DEFAULT_ALLOWED_ROOTS): Validation {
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
        if (executable in FILE_READ_COMMANDS) {
            checkReadPaths(executable, argv, allowedReadRoots)?.let { return Validation(null, it) }
        }
        return Validation(argv, null)
    }

    /** 校验会读取文件的命令的路径参数；返回 null 表示全部落在允许的读取根内。 */
    private fun checkReadPaths(executable: String, argv: List<String>, allowedRoots: List<String>): String? {
        if (executable == "find") {
            // find 的起始路径位于第一个表达式（以 '-' 开头）之前；表达式里的 -name 模式等不当作路径
            var i = 1
            while (i < argv.size && argv[i] in FIND_LEADING_FLAGS) i++
            while (i < argv.size && !argv[i].startsWith("-")) {
                validatePathArg(executable, argv[i], allowedRoots)?.let { return it }
                i++
            }
            return null
        }
        val nonPathOptions = NON_PATH_VALUE_OPTIONS[executable].orEmpty()
        val pathOptions = PATH_VALUE_OPTIONS[executable].orEmpty()
        var patternConsumed = executable != "grep"
        var hasRegexpOption = false
        var endOfOptions = false
        var i = 1
        while (i < argv.size) {
            val token = argv[i]
            if (!endOfOptions && token == "--") {
                endOfOptions = true
                i++
                continue
            }
            if (!endOfOptions && token.startsWith("-") && token.length > 1) {
                val option = if (token.startsWith("--") && token.contains('=')) token.substringBefore('=') else token
                if (option in pathOptions) {
                    if (token.contains('=')) {
                        validatePathArg(executable, token.substringAfter('='), allowedRoots)?.let { return it }
                    } else if (i + 1 < argv.size) {
                        validatePathArg(executable, argv[i + 1], allowedRoots)?.let { return it }
                        i++
                    }
                    i++
                    continue
                }
                if (option in nonPathOptions) {
                    if (executable == "grep" && (option == "-e" || option == "--regexp")) hasRegexpOption = true
                    if (!token.contains('=')) i++ // 跳过选项值
                    i++
                    continue
                }
                i++
                continue
            }
            // 非选项参数
            if (executable == "grep" && !hasRegexpOption && !patternConsumed) {
                patternConsumed = true // grep 的第一个非选项参数是匹配模式，不是路径
            } else {
                validatePathArg(executable, token, allowedRoots)?.let { return it }
            }
            i++
        }
        return null
    }

    private fun validatePathArg(executable: String, raw: String, allowedRoots: List<String>): String? {
        val token = raw.trim()
        if (token.isEmpty() || token == "-" || token == "/dev/null") return null
        if (token.startsWith("~")) return "$executable 不允许使用 ~ 路径：$token"
        val normalized = normalizePath(token) ?: return "$executable 的参数不是合法路径：$token"
        val roots = allowedRoots.mapNotNull { normalizePath(it) }
        val allowed = roots.any { normalized == it || normalized.startsWith("$it/") }
        if (!allowed) {
            return "$executable 只能访问 /sdcard 族或应用自身目录；已拒绝路径：$token"
        }
        return null
    }

    /**
     * 词法归一化路径（不触碰文件系统）：相对路径按应用进程工作目录 `/` 解析；
     * 处理 `.` 与 `..` 逃逸；含 NUL 字符返回 null。
     */
    fun normalizePath(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it == '\u0000' }) return null
        val absolute = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        val segments = ArrayDeque<String>()
        for (part in absolute.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeLast()
                else -> segments.addLast(part)
            }
        }
        return "/" + segments.joinToString("/")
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
