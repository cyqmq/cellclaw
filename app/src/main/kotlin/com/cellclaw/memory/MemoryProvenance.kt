package com.cellclaw.memory

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

enum class MemoryProvenance {
    /** 用户在对话中亲口说出的内容 */
    USER_STATED,
    /** 模型推断或摘要生成的内容，仅可 recall，不自动注入 */
    INFERRED,
    /** 每日整理生成的内容，仅可 recall，不自动注入 */
    DAILY_SUMMARY
}

/**
 * 仅在 AgentLoop 处理真实用户消息时放入 CoroutineContext，
 * SemanticMemory 据此判定 USER_STATED；缺少该上下文时 fail-closed，不写入用户事实。
 */
class UserUtterance(val text: String) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<UserUtterance>
}
