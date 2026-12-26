package com.cellclaw.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.cellclaw.provider.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

class VisionAnalyzeTool @Inject constructor(
    @ApplicationContext private val context: Context,
    private val providerManager: ProviderManager
) : Tool {
    override val name = "vision.analyze"
    override val description = """Analyze an image using AI vision capabilities.
Takes a file path to an image and a question about it.
Returns the AI's analysis of the image content.
Useful for understanding screenshots, photos, or any visual content."""
    override val parameters = ToolParameters(
        properties = mapOf(
            "file_path" to ParameterProperty("string", "Path to the image file to analyze"),
            "question" to ParameterProperty("string", "Question or prompt about the image (e.g. 'describe what you see', 'what app is open?')")
        ),
        required = listOf("file_path", "question")
    )

    override suspend fun execute(params: JsonObject): ToolResult {
        val filePath = params["file_path"]?.jsonPrimitive?.contentOrNull
            ?: return ToolResult.error("Missing 'file_path' parameter")
        val question = params["question"]?.jsonPrimitive?.contentOrNull
            ?: return ToolResult.error("Missing 'question' parameter")

        val activeModel = providerManager.activeModelConfig()
        if (activeModel != null && !activeModel.supportsVision) {
            return ToolResult.error("当前模型未开启「支持视觉」，请到模型设置中开启或切换支持视觉的模型")
        }

        val file = File(filePath)
        if (!file.exists()) {
            return ToolResult.error("File not found: $filePath")
        }

        return try {
            val (base64, mediaType) = prepareImage(file)
            val request = CompletionRequest(
                systemPrompt = "You are a vision analysis assistant. Analyze the provided image and answer the user's question concisely.",
                messages = listOf(
                    Message(
                        role = Role.USER,
                        content = listOf(
                            ContentBlock.Image(base64Data = base64, mediaType = mediaType),
                            ContentBlock.Text(question)
                        )
                    )
                ),
                maxTokens = 1024
            )

            val response = providerManager.activeProvider().complete(request)
            val text = response.content
                .filterIsInstance<ContentBlock.Text>()
                .filter { !it.thought }
                .joinToString("") { it.text }

            // 只有分析成功才清理自动截图缓存的临时文件，且绝不删除用户自己的图片
            if (isTemporaryScreenshot(file)) {
                runCatching { file.delete() }
            }

            ToolResult.success(buildJsonObject {
                put("analysis", text)
                put("file_path", filePath)
            })
        } catch (e: Exception) {
            // 失败时保留原文件，方便重试或手动查看
            ToolResult.error("Vision analysis failed: ${e.message}")
        }
    }

    /** 解码并压缩为 JPEG（最大边 1024px，质量 82），减少 base64 体积与图像 token 消耗。 */
    private suspend fun prepareImage(file: File): Pair<String, String> = withContext(Dispatchers.Default) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw ProviderException("无法读取图片尺寸")
        }
        var sampleSize = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > MAX_DIMENSION * 2) {
            sampleSize *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sampleSize }
        ) ?: throw ProviderException("无法解码图片")

        val largest = maxOf(decoded.width, decoded.height)
        val scaled = if (largest > MAX_DIMENSION) {
            val ratio = MAX_DIMENSION.toFloat() / largest
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            decoded
        }
        try {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP) to "image/jpeg"
        } finally {
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
        }
    }

    private fun isTemporaryScreenshot(file: File): Boolean {
        val screenshotDir = File(context.cacheDir, "screenshots").absolutePath
        return runCatching { file.canonicalPath.startsWith(screenshotDir) }.getOrDefault(false)
    }

    companion object {
        private const val MAX_DIMENSION = 1024
        private const val JPEG_QUALITY = 82
    }
}
