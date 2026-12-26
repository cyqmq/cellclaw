package com.cellclaw.agent

import javax.inject.Inject
import javax.inject.Singleton

enum class PermissionProfile(val displayName: String, val description: String) {
    FULL_AUTO(
        "全自动",
        "所有操作自动放行、不再询问。方便但风险最高，只建议在完全信任时使用。"
    ),
    BALANCED(
        "平衡",
        "基础读取自动放行；发送、删除、读取短信/通知/通话记录以及自动操作会先问你。"
    ),
    CAUTIOUS(
        "谨慎",
        "除基础读取外，其余操作都先问你。"
    )
}

@Singleton
class AutonomyPolicy @Inject constructor() {

    private val policies = mutableMapOf<String, ToolApprovalPolicy>()

    init {
        applyProfile(PermissionProfile.BALANCED)
    }

    fun applyProfile(profile: PermissionProfile) {
        policies.clear()
        policies.putAll(baseline(profile))
    }

    fun restore(restored: Map<String, ToolApprovalPolicy>) {
        policies.clear()
        for (tool in allTools) {
            restored[tool]?.let { policies[tool] = it }
        }
        if (policies.isEmpty()) applyProfile(PermissionProfile.BALANCED)
    }

    fun getPolicy(toolName: String): ToolApprovalPolicy {
        return policies[toolName] ?: ToolApprovalPolicy.ASK
    }

    fun setPolicy(toolName: String, policy: ToolApprovalPolicy) {
        policies[toolName] = policy
    }

    fun bulkSetPolicy(toolNames: Collection<String>, policy: ToolApprovalPolicy) {
        for (tool in toolNames) policies[tool] = policy
    }

    fun allPolicies(): Map<String, ToolApprovalPolicy> = policies.toMap()

    /** 相对当前权限模式默认值被手动改过的工具数量 */
    fun customizedCount(profile: PermissionProfile): Int {
        val base = baseline(profile)
        return allTools.count { tool -> base[tool] != policies[tool] }
    }

    fun encode(map: Map<String, ToolApprovalPolicy>): String =
        map.entries.joinToString(";") { "${it.key}=${it.value.name}" }

    fun decode(raw: String?): Map<String, ToolApprovalPolicy> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = mutableMapOf<String, ToolApprovalPolicy>()
        for (part in raw.split(";")) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            val tool = part.substring(0, idx)
            val policy = runCatching {
                ToolApprovalPolicy.valueOf(part.substring(idx + 1))
            }.getOrNull() ?: continue
            out[tool] = policy
        }
        return out
    }

    companion object {
        val allTools: List<String> = ToolCatalog.all.map { it.name }

        /** 高敏感读取：即使「平衡」模式也必须先询问，避免短信/通知/通话记录默认可发往外部模型 */
        val sensitiveReads = setOf(
            "sms.read", "phone.log", "notification.listen", "messaging.read",
            "clipboard.read", "location.get", "screen.capture"
        )

        private val readOps = setOf(
            "contacts.search", "calendar.query",
            "file.read", "file.list", "settings.get",
            "sensor.read", "notification.send",
            "browser.search", "browser.open", "screen.read",
            "vision.analyze", "knowledge.search",
            "wait_agent", "list_agents", "cancel_agent",
            "heartbeat.context"
        )

        private val appControl = setOf(
            "app.launch"
        )

        private val basicReads = setOf(
            "contacts.search", "calendar.query",
            "file.read", "file.list", "settings.get", "sensor.read",
            "browser.search", "browser.open", "knowledge.search"
        )

        /** 某权限模式下的默认策略 */
        fun baseline(profile: PermissionProfile): Map<String, ToolApprovalPolicy> {
            return allTools.associateWith { tool ->
                when (profile) {
                    PermissionProfile.FULL_AUTO -> ToolApprovalPolicy.AUTO
                    PermissionProfile.BALANCED -> when {
                        tool in sensitiveReads -> ToolApprovalPolicy.ASK
                        tool in readOps -> ToolApprovalPolicy.AUTO
                        tool in appControl -> ToolApprovalPolicy.AUTO
                        else -> ToolApprovalPolicy.ASK
                    }
                    PermissionProfile.CAUTIOUS -> when {
                        tool in basicReads -> ToolApprovalPolicy.AUTO
                        else -> ToolApprovalPolicy.ASK
                    }
                }
            }
        }
    }
}

enum class ToolApprovalPolicy {
    AUTO,  // Always allow
    ASK,   // Prompt user
    DENY   // Never allow
}
