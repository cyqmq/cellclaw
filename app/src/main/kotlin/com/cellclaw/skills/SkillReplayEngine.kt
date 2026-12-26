package com.cellclaw.skills

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.cellclaw.agent.TaintPolicy
import com.cellclaw.agent.ToolCatalog
import com.cellclaw.provider.ContentBlock
import com.cellclaw.security.Redaction
import com.cellclaw.service.AccessibilityBridge
import com.cellclaw.tools.ToolInputValidator
import com.cellclaw.tools.ToolRegistry
import com.cellclaw.tools.ToolResult
import com.cellclaw.capability.CapabilityGate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

object SkillExecutionPolicy {
    fun checkDevice(boundDeviceId: String?, currentDeviceId: String?): String? {
        if (boundDeviceId.isNullOrBlank()) return null
        if (currentDeviceId.isNullOrBlank()) return "无法读取当前设备标识（设备绑定 fail-closed）"
        if (boundDeviceId != currentDeviceId) return "该技能绑定到另一台设备，已拒绝在当前设备运行"
        return null
    }

    fun checkPackages(
        allowPackages: List<String>,
        denyPackages: List<String>,
        foregroundPackage: String?
    ): String? {
        if (denyPackages.isEmpty() && allowPackages.isEmpty()) return null
        if (foregroundPackage.isNullOrBlank()) {
            return "无法确定当前前台应用（技能包限制 fail-closed）"
        }
        if (foregroundPackage in denyPackages) {
            return "当前前台应用 $foregroundPackage 在技能黑名单中"
        }
        if (allowPackages.isNotEmpty() && foregroundPackage !in allowPackages) {
            return "当前前台应用 $foregroundPackage 不在技能允许列表中"
        }
        return null
    }
}

object SkillValidator {
    data class Result(val passed: Boolean, val reason: String)

    fun validate(validator: EndStateValidator?, results: List<ToolResult>): Result {
        if (validator == null) return Result(false, "缺少 end_state_validator，确定性技能拒绝盲报成功")
        return when (validator.type.lowercase()) {
            "all_success" -> {
                if (results.isEmpty()) Result(false, "没有任何执行结果")
                else {
                    val failed = results.firstOrNull { !it.success }
                    if (failed != null) Result(false, "步骤执行失败：${failed.error ?: "未知错误"}")
                    else Result(true, "ok")
                }
            }
            "json_path_exists" -> {
                val result = results.getOrNull(validator.step ?: 0)
                    ?: return Result(false, "找不到步骤 ${validator.step ?: 0} 的结果")
                if (!result.success) return Result(false, "步骤执行失败：${result.error ?: "未知错误"}")
                val value = resolvePath(result.data, validator.path.orEmpty())
                if (value != null && value !is JsonNull) Result(true, "ok")
                else Result(false, "结果中不存在字段 ${validator.path}")
            }
            "field_equals" -> {
                val result = results.getOrNull(validator.step ?: 0)
                    ?: return Result(false, "找不到步骤 ${validator.step ?: 0} 的结果")
                if (!result.success) return Result(false, "步骤执行失败：${result.error ?: "未知错误"}")
                val value = resolvePath(result.data, validator.path.orEmpty())
                val actual = (value as? JsonPrimitive)?.content
                if (actual == validator.value) Result(true, "ok")
                else Result(false, "字段 ${validator.path} 实际为 $actual，期望 ${validator.value}")
            }
            "result_contains" -> {
                val result = results.getOrNull(validator.step ?: 0)
                    ?: return Result(false, "找不到步骤 ${validator.step ?: 0} 的结果")
                if (!result.success) return Result(false, "步骤执行失败：${result.error ?: "未知错误"}")
                val needle = validator.text.orEmpty()
                if (needle.isNotEmpty() && result.data?.toString()?.contains(needle) == true) Result(true, "ok")
                else Result(false, "步骤结果不包含「$needle」")
            }
            "non_empty" -> {
                val result = results.getOrNull(validator.step ?: 0)
                    ?: return Result(false, "找不到步骤 ${validator.step ?: 0} 的结果")
                val text = result.data?.toString().orEmpty()
                if (result.success && text.isNotBlank() && text != "{}" && text != "[]" && text != "null") {
                    Result(true, "ok")
                } else {
                    Result(false, "步骤结果为空")
                }
            }
            else -> Result(false, "未知的 end_state_validator 类型：${validator.type}")
        }
    }

    fun resolvePath(root: JsonElement?, path: String): JsonElement? {
        if (root == null) return null
        var current: JsonElement = root
        for (part in path.split('.').filter { it.isNotBlank() }) {
            current = when (current) {
                is JsonObject -> current[part] ?: return null
                is JsonArray -> {
                    val idx = part.toIntOrNull() ?: return null
                    current.getOrNull(idx) ?: return null
                }
                else -> return null
            }
        }
        return current
    }
}

data class SkillReplayCallbacks(
    val approve: suspend (toolName: String, params: JsonObject, forceAsk: Boolean, description: String) -> Boolean,
    val onToolStart: suspend (String, JsonObject) -> Unit = { _, _ -> },
    val onToolResult: suspend (String, ToolResult) -> Unit = { _, _ -> }
)

sealed class SkillReplayOutcome {
    data class Success(val message: String, val results: List<ToolResult>) : SkillReplayOutcome()
    data class Failed(
        val reason: String,
        val validatorPassed: Boolean,
        val results: List<ToolResult>,
        val terminatedByPolicy: Boolean = false
    ) : SkillReplayOutcome()
    data class GateRequired(
        val token: String,
        val actionIndex: Int,
        val gateType: String,
        val key: String,
        val prompt: String,
        val params: Map<String, String>,
        val gateInputs: Map<String, String>,
        val results: List<ToolResult>
    ) : SkillReplayOutcome()
}

/**
 * 确定性技能重放：动作序列 + 参数插值 + 终态校验 + 人工 gate。
 * 不调用任何 LLM；成功与否只由 end_state_validator 决定（成功调用≠成功）。
 */
@Singleton
class SkillReplayEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val toolRegistry: ToolRegistry,
    private val capabilityGate: CapabilityGate
) {
    suspend fun execute(
        skill: Skill,
        conversationId: String,
        initialParams: Map<String, String> = emptyMap(),
        startIndex: Int = 0,
        gateInputs: Map<String, String> = emptyMap(),
        priorResults: List<ToolResult> = emptyList(),
        callbacks: SkillReplayCallbacks
    ): SkillReplayOutcome {
        val currentDeviceId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()
        SkillExecutionPolicy.checkDevice(skill.deviceId, currentDeviceId)?.let { reason ->
            return SkillReplayOutcome.Failed(reason, validatorPassed = false, results = priorResults, terminatedByPolicy = true)
        }

        val params = mutableMapOf<String, String>()
        skill.params.forEach { param ->
            if (param.default.isNotBlank()) params[param.name] = param.default
        }
        params.putAll(initialParams)
        val inputs = gateInputs.toMutableMap()
        val results = priorResults.toMutableList()

        // 必填参数缺失 → 作为 needs_input gate 询问用户
        for (param in skill.params) {
            if (param.required && params[param.name].isNullOrBlank()) {
                return SkillReplayOutcome.GateRequired(
                    token = UUID.randomUUID().toString(),
                    actionIndex = startIndex,
                    gateType = "needs_input",
                    key = param.name,
                    prompt = param.description.ifBlank { "请提供参数「${param.name}」" },
                    params = params,
                    gateInputs = inputs,
                    results = results
                )
            }
        }

        var tainted = false
        var toolActionCount = 0
        for (index in startIndex until skill.actions.size) {
            currentCoroutineContext().ensureActive()
            val action = skill.actions[index]
            when (action.type.lowercase()) {
                "gate", "param_gate", "needs_input" -> {
                    val key = action.key.ifBlank { action.tool.ifBlank { "input" } }
                    val value = inputs[key]
                    if (value.isNullOrBlank()) {
                        return SkillReplayOutcome.GateRequired(
                            token = UUID.randomUUID().toString(),
                            actionIndex = index,
                            gateType = action.tool.ifBlank { "needs_input" },
                            key = key,
                            prompt = action.prompt.ifBlank { "需要你补充输入后才能继续" },
                            params = params,
                            gateInputs = inputs,
                            results = results
                        )
                    }
                    // 已收到输入，继续后续动作
                }
                else -> {
                    toolActionCount++
                    val toolName = action.tool
                    val tool = toolRegistry.get(toolName)
                    if (tool == null) {
                        results.add(ToolResult.error("Unknown tool '$toolName'"))
                        if (action.required) break
                        continue
                    }
                    val resolvedParams = interpolateObject(action.params, params, inputs)
                    val validationError = ToolInputValidator.validate(toolName, resolvedParams)
                    if (validationError != null) {
                        results.add(ToolResult.error(validationError))
                        if (action.required) break
                        continue
                    }
                    val capabilityDecision = capabilityGate.check(tool.capability)
                    if (!capabilityDecision.allowed) {
                        results.add(
                            ToolResult.error(
                                "capability_blocked:${capabilityDecision.blockedReason?.wire}: ${capabilityDecision.message}"
                            )
                        )
                        if (action.required) break
                        continue
                    }
                    SkillExecutionPolicy.checkPackages(
                        skill.allowPackages,
                        skill.denyPackages,
                        AccessibilityBridge.foregroundPackage
                    )?.let { reason ->
                        goHome()
                        return SkillReplayOutcome.Failed(
                            reason = reason,
                            validatorPassed = false,
                            results = results,
                            terminatedByPolicy = true
                        )
                    }
                    val forceAsk = tainted && TaintPolicy.isDangerous(toolName)
                    val title = ToolCatalog.meta(toolName).title
                    val description = buildString {
                        append("技能「${skill.name}」请求执行「$title」")
                        if (forceAsk) append("；本轮已读取外部内容，为防注入需要你确认")
                        val summary = resolvedParams.entries.joinToString("；") { (k, v) -> "$k=${v.toString().take(80)}" }
                        if (summary.isNotBlank()) append("\n参数：$summary")
                    }
                    if (!callbacks.approve(toolName, resolvedParams, forceAsk, description)) {
                        results.add(ToolResult.error(TaintPolicy.deniedByUser(toolName)))
                        if (action.required) break
                        continue
                    }
                    callbacks.onToolStart(toolName, resolvedParams)
                    val result = try {
                        tool.execute(resolvedParams)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ToolResult.error("Execution failed: ${e.message}")
                    }
                    callbacks.onToolResult(toolName, result)
                    results.add(result)
                    if (result.success && TaintPolicy.isExternalContent(toolName)) tainted = true
                    if (!result.success && action.required) break
                }
            }
        }

        val validation = SkillValidator.validate(skill.endValidator, results)
        if (!validation.passed) {
            return SkillReplayOutcome.Failed(
                reason = validation.reason,
                validatorPassed = false,
                results = results
            )
        }

        val message = renderTemplate(skill.responseTemplate, skill.name, params, inputs, results)
        return SkillReplayOutcome.Success(message, results)
    }

    private fun interpolateObject(
        obj: JsonObject,
        params: Map<String, String>,
        gateInputs: Map<String, String>
    ): JsonObject = JsonObject(obj.mapValues { (_, value) -> interpolateElement(value, params, gateInputs) })

    private fun interpolateElement(
        element: JsonElement,
        params: Map<String, String>,
        gateInputs: Map<String, String>
    ): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.mapValues { (_, v) -> interpolateElement(v, params, gateInputs) })
        is JsonArray -> JsonArray(element.map { interpolateElement(it, params, gateInputs) })
        is JsonPrimitive -> {
            if (element.isString) {
                val replaced = replacePlaceholders(element.content) { key ->
                    when {
                        key.startsWith("param.") -> params[key.removePrefix("param.")]
                        key.startsWith("gate.") -> gateInputs[key.removePrefix("gate.")]
                        params.containsKey(key) -> params[key]
                        gateInputs.containsKey(key) -> gateInputs[key]
                        else -> null
                    }
                }
                JsonPrimitive(replaced)
            } else {
                element
            }
        }
    }

    private fun renderTemplate(
        template: String,
        skillName: String,
        params: Map<String, String>,
        gateInputs: Map<String, String>,
        results: List<ToolResult>
    ): String {
        if (template.isBlank()) {
            return "已完成技能「$skillName」（共 ${results.size} 步，终态校验通过）。"
        }
        val rendered = replacePlaceholders(template) { key ->
            when {
                key.startsWith("param.") -> params[key.removePrefix("param.")]
                key.startsWith("gate.") -> gateInputs[key.removePrefix("gate.")]
                key.startsWith("steps.") -> {
                    val rest = key.removePrefix("steps.")
                    val dot = rest.indexOf('.')
                    if (dot <= 0) return@replacePlaceholders null
                    val stepIndex = rest.substring(0, dot).toIntOrNull() ?: return@replacePlaceholders null
                    var path = rest.substring(dot + 1)
                    if (path.startsWith("data.")) path = path.removePrefix("data.") else if (path == "data") path = ""
                    val value = SkillValidator.resolvePath(results.getOrNull(stepIndex)?.data, path)
                    when (value) {
                        is JsonPrimitive -> value.content
                        null, is JsonNull -> ""
                        else -> value.toString()
                    }
                }
                else -> null
            }
        }
        return redactRendered(rendered)
    }

    private fun redactRendered(text: String): String = Redaction.redact(text).trim()

    private fun replacePlaceholders(text: String, resolver: (String) -> String?): String =
        Regex("""\{\{\s*([^{}]+?)\s*}}""").replace(text) { match ->
            resolver(match.groupValues[1]) ?: match.value
        }

    private fun goHome() {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
