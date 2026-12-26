package com.cellclaw.tools

import com.cellclaw.security.WriteOnlyVault
import kotlinx.serialization.json.*
import javax.inject.Inject

/**
 * 密码/密钥保险库（只写不读）：模型可以帮用户把密码存进去、列出条目、删除或校验候选值，
 * 但没有任何读取/导出明文的能力，从接口层面杜绝泄露给模型或聊天记录。
 */
class VaultTool @Inject constructor(
    private val vault: WriteOnlyVault
) : Tool {
    override val name = "vault.manage"
    override val description = """Write-only local vault for passwords and secrets. Stored secrets can NEVER be read back or exported.
Actions:
- save: Store or overwrite a secret (name, secret)
- list: List entry names and update times (never returns secrets)
- remove: Delete an entry (name)
- verify: Check whether candidate matches the stored secret (name, candidate); returns only matched true/false"""
    override val parameters = ToolParameters(
        properties = mapOf(
            "action" to ParameterProperty("string", "Action to perform", enum = listOf("save", "list", "remove", "verify")),
            "name" to ParameterProperty("string", "Entry name (letters, digits, _ . - or Chinese, max 64 chars)"),
            "secret" to ParameterProperty("string", "Secret to store (save only)"),
            "candidate" to ParameterProperty("string", "Candidate value to verify (verify only)")
        ),
        required = listOf("action")
    )

    override suspend fun execute(params: JsonObject): ToolResult {
        val action = params["action"]?.jsonPrimitive?.contentOrNull
            ?: return ToolResult.error("Missing 'action' parameter")
        val name = params["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        return when (action) {
            "save" -> {
                val secret = params["secret"]?.jsonPrimitive?.contentOrNull
                    ?: return ToolResult.error("Missing 'secret' for save")
                if (vault.save(name, secret)) {
                    ToolResult.success(buildJsonObject {
                        put("saved", true)
                        put("name", name)
                        put("readable", false)
                    })
                } else {
                    ToolResult.error("Invalid entry name or empty secret (name: letters, digits, _ . - or Chinese, max 64 chars)")
                }
            }
            "list" -> ToolResult.success(buildJsonObject {
                putJsonArray("entries") {
                    vault.list().forEach { meta ->
                        add(buildJsonObject {
                            put("name", meta.name)
                            put("updated_at", meta.updatedAt)
                        })
                    }
                }
                put("readable", false)
            })
            "remove" -> {
                val removed = vault.remove(name)
                ToolResult.success(buildJsonObject {
                    put("removed", removed)
                    put("name", name)
                })
            }
            "verify" -> {
                val candidate = params["candidate"]?.jsonPrimitive?.contentOrNull
                    ?: return ToolResult.error("Missing 'candidate' for verify")
                val exists = vault.exists(name)
                val matched = exists && vault.verify(name, candidate)
                ToolResult.success(buildJsonObject {
                    put("exists", exists)
                    put("matched", matched)
                })
            }
            else -> ToolResult.error("Unknown action: $action")
        }
    }
}
