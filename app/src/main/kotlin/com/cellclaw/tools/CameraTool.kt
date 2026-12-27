package com.cellclaw.tools

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

class CameraSnapTool @Inject constructor(
    @ApplicationContext private val context: Context
) : Tool {
    override val name = "camera.snap"
    override val description = "Take a photo using the device camera."
    override val parameters = ToolParameters(
        properties = mapOf(
            "facing" to ParameterProperty("string", "Camera facing: front or back",
                enum = listOf("front", "back"))
        )
    )

    override suspend fun execute(params: JsonObject): ToolResult {
        // UX-1 预检：区分“无摄像头硬件”“未授予相机权限”，返回可直接照做的修复指引
        cameraBlocker()?.let { return ToolResult.error(it) }
        return try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val imageFile = File(
                context.getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                "CELLCLAW_$timestamp.jpg"
            )

            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                val photoUri = FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", imageFile
                )
                putExtra(MediaStore.EXTRA_OUTPUT, photoUri)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)

            ToolResult.success(buildJsonObject {
                put("photo_path", imageFile.absolutePath)
                put("status", "camera_opened")
            })
        } catch (e: Exception) {
            val message = if (e is SecurityException) ToolPreconditions.CAMERA_PERMISSION_MESSAGE
            else "打开相机失败：${e.message ?: "未知错误"}"
            ToolResult.error(message)
        }
    }

    private fun cameraBlocker(): String? = ToolPreconditions.cameraBlocker(
        hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY),
        cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    )
}

class CameraRecordTool @Inject constructor(
    @ApplicationContext private val context: Context
) : Tool {
    override val name = "camera.record"
    override val description = "Start video recording using the device camera."
    override val parameters = ToolParameters(
        properties = mapOf(
            "duration_seconds" to ParameterProperty("integer", "Maximum recording duration in seconds"),
            "facing" to ParameterProperty("string", "Camera facing: front or back",
                enum = listOf("front", "back"))
        )
    )

    override suspend fun execute(params: JsonObject): ToolResult {
        cameraBlocker()?.let { return ToolResult.error(it) }
        return try {
            val intent = Intent(MediaStore.ACTION_VIDEO_CAPTURE).apply {
                val duration = params["duration_seconds"]?.jsonPrimitive?.intOrNull
                if (duration != null) {
                    putExtra(MediaStore.EXTRA_DURATION_LIMIT, duration)
                }
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)

            ToolResult.success(buildJsonObject {
                put("status", "recording_started")
            })
        } catch (e: Exception) {
            val message = if (e is SecurityException) ToolPreconditions.CAMERA_PERMISSION_MESSAGE
            else "无法开始录像：${e.message ?: "未知错误"}"
            ToolResult.error(message)
        }
    }

    private fun cameraBlocker(): String? = ToolPreconditions.cameraBlocker(
        hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY),
        cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    )
}
