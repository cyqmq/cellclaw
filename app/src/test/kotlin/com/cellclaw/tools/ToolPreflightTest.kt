package com.cellclaw.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolPreflightTest {

    @Test
    fun `camera blocker distinguishes missing hardware from missing permission`() {
        assertEquals(ToolPreconditions.CAMERA_NO_HARDWARE_MESSAGE, ToolPreconditions.cameraBlocker(hasCamera = false, cameraGranted = false))
        assertEquals(ToolPreconditions.CAMERA_NO_HARDWARE_MESSAGE, ToolPreconditions.cameraBlocker(hasCamera = false, cameraGranted = true))
        assertEquals(ToolPreconditions.CAMERA_PERMISSION_MESSAGE, ToolPreconditions.cameraBlocker(hasCamera = true, cameraGranted = false))
        assertNull(ToolPreconditions.cameraBlocker(hasCamera = true, cameraGranted = true))
        // 错误文案必须包含可操作的修复指引，而不是系统异常原文
        assertTrue(ToolPreconditions.CAMERA_PERMISSION_MESSAGE.contains("系统设置"))
        assertTrue(ToolPreconditions.CAMERA_PERMISSION_MESSAGE.contains("相机"))
        assertTrue(ToolPreconditions.CAMERA_PERMISSION_MESSAGE.contains("允许"))
    }

    @Test
    fun `location sensor and accessibility guidance are actionable`() {
        assertEquals(ToolPreconditions.LOCATION_PERMISSION_MESSAGE, ToolPreconditions.locationBlocker(fineGranted = false, coarseGranted = false))
        assertNull(ToolPreconditions.locationBlocker(fineGranted = true, coarseGranted = false))
        assertNull(ToolPreconditions.locationBlocker(fineGranted = false, coarseGranted = true))
        assertTrue(ToolPreconditions.LOCATION_PERMISSION_MESSAGE.contains("系统设置"))

        assertNull(ToolPreconditions.sensorBlocker(hasSensors = true))
        assertEquals(ToolPreconditions.SENSOR_UNAVAILABLE_MESSAGE, ToolPreconditions.sensorBlocker(hasSensors = false))

        // 无障碍超时错误翻译为带修复指引的提示，其他错误保留原文
        assertEquals(
            ToolPreconditions.ACCESSIBILITY_DISCONNECTED_MESSAGE,
            ToolPreconditions.accessibilityError("Timeout waiting for accessibility result")
        )
        assertEquals("其他错误", ToolPreconditions.accessibilityError("其他错误"))
        assertEquals(ToolPreconditions.ACCESSIBILITY_DISCONNECTED_MESSAGE, ToolPreconditions.accessibilityError(null))
        assertTrue(ToolPreconditions.ACCESSIBILITY_DISABLED_MESSAGE.contains("系统设置 → 无障碍"))
        assertTrue(ToolPreconditions.ACCESSIBILITY_DISCONNECTED_MESSAGE.contains("无障碍"))
        val generic = ToolPreconditions.permissionDeniedMessage("读取日历", "日历")
        assertNotNull(generic)
        assertTrue(generic.contains("权限") && generic.contains("日历") && generic.contains("系统设置"))
    }
}
