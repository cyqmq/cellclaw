package com.cellclaw.provider

import com.cellclaw.tools.ParameterProperty
import com.cellclaw.tools.ToolApiDefinition
import com.cellclaw.tools.ToolParameters
import kotlinx.serialization.json.*

/**
 * 各服务商工具定义的唯一序列化入口。
 * Anthropic / OpenAI 兼容 / Gemini 都从这里生成 schema，避免四份手写逻辑漂移。
 */
object ToolSchema {

    /** 只保留各家函数名允许的字符；当前工具名中的点号统一替换为下划线。 */
    fun sanitizeName(name: String): String = name.replace(Regex("[^A-Za-z0-9_-]"), "_")

    /** Anthropic：tools[] = { name, description, input_schema } */
    fun toAnthropicFormat(tools: List<ToolApiDefinition>): JsonArray = buildJsonArray {
        for (tool in tools) {
            add(buildJsonObject {
                put("name", tool.name)
                put("description", tool.description)
                put("input_schema", parameterSchema(tool.inputSchema, uppercaseTypes = false))
            })
        }
    }

    /**
     * OpenAI / OpenRouter：tools[] = { type: "function", function: { name, description, parameters } }
     * 传入 [toolNameMap] 时启用函数名清洗，并记录「清洗后名称 → 原始工具名」映射。
     */
    fun toOpenAIFormat(
        tools: List<ToolApiDefinition>,
        toolNameMap: MutableMap<String, String>? = null
    ): JsonArray = buildJsonArray {
        for (tool in tools) {
            val apiName = if (toolNameMap != null) {
                sanitizeName(tool.name).also { toolNameMap[it] = tool.name }
            } else {
                tool.name
            }
            add(buildJsonObject {
                put("type", "function")
                putJsonObject("function") {
                    put("name", apiName)
                    put("description", tool.description)
                    put("parameters", parameterSchema(tool.inputSchema, uppercaseTypes = false))
                }
            })
        }
    }

    /**
     * Gemini：返回 function_declarations 数组，调用方放进 tools[0].function_declarations。
     * Gemini Schema 的类型名需要大写（OBJECT / STRING / INTEGER ...）。
     */
    fun toGeminiFormat(
        tools: List<ToolApiDefinition>,
        toolNameMap: MutableMap<String, String>? = null
    ): JsonArray = buildJsonArray {
        for (tool in tools) {
            val apiName = sanitizeName(tool.name).also { toolNameMap?.put(it, tool.name) }
            add(buildJsonObject {
                put("name", apiName)
                put("description", tool.description)
                put("parameters", parameterSchema(tool.inputSchema, uppercaseTypes = true))
            })
        }
    }

    private fun parameterSchema(parameters: ToolParameters, uppercaseTypes: Boolean): JsonObject =
        buildJsonObject {
            put("type", if (uppercaseTypes) parameters.type.uppercase() else parameters.type)
            putJsonObject("properties") {
                for ((key, prop) in parameters.properties) {
                    putJsonObject(key) { putProperty(prop, uppercaseTypes) }
                }
            }
            if (parameters.required.isNotEmpty()) {
                putJsonArray("required") { parameters.required.forEach { add(it) } }
            }
        }

    private fun JsonObjectBuilder.putProperty(prop: ParameterProperty, uppercaseTypes: Boolean) {
        put("type", if (uppercaseTypes) prop.type.uppercase() else prop.type)
        put("description", prop.description)
        prop.enum?.let { enumValues ->
            putJsonArray("enum") { enumValues.forEach { add(it) } }
        }
    }
}
