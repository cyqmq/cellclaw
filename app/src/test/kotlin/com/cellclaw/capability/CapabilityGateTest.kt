package com.cellclaw.capability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityGateTest {

    private fun snapshot(locked: CapabilityTier, vararg available: CapabilityTier) =
        CapabilitySnapshot(locked, setOf(CapabilityTier.STANDARD) + available.toSet())

    @Test
    fun `standard tools always pass regardless of locked tier`() {
        val d = CapabilityGate.decide(snapshot(CapabilityTier.STANDARD), ToolCapability.STANDARD)
        assertTrue(d.allowed)
        assertEquals(CapabilityTier.STANDARD, d.via)
    }

    @Test
    fun `locked tier below minimum reports tier_locked even if higher permissions exist`() {
        // 设备上无障碍/Shizuku/Root 都可用，但用户锁定在标准档：绝不静默提权，也不提示去授予权限
        val d = CapabilityGate.decide(
            snapshot(CapabilityTier.STANDARD, CapabilityTier.ACCESSIBILITY, CapabilityTier.SHIZUKU, CapabilityTier.ROOT),
            ToolCapability.SCREEN_OPERATION
        )
        assertFalse(d.allowed)
        assertEquals(CapabilityBlockReason.TIER_LOCKED, d.blockedReason)
        assertEquals("tier_locked", d.blockedReason!!.wire)
        assertTrue(d.message.contains("显式提升档位"))
    }

    @Test
    fun `locked tier high enough but permission missing reports missing_permission`() {
        val d = CapabilityGate.decide(snapshot(CapabilityTier.ACCESSIBILITY), ToolCapability.SCREEN_OPERATION)
        assertFalse(d.allowed)
        assertEquals(CapabilityBlockReason.MISSING_PERMISSION, d.blockedReason)
        assertEquals("missing_permission", d.blockedReason!!.wire)
        assertTrue(d.message.contains("权限/服务尚未就绪"))
        assertTrue(d.message.contains("无障碍"))
        // 修复指引：直接告诉用户去哪里开无障碍
        assertTrue(d.message.contains("系统设置 → 无障碍"))
    }

    @Test
    fun `screen operation can be satisfied by accessibility shizuku or root`() {
        val viaAccessibility = CapabilityGate.decide(
            snapshot(CapabilityTier.ACCESSIBILITY, CapabilityTier.ACCESSIBILITY),
            ToolCapability.SCREEN_OPERATION
        )
        assertTrue(viaAccessibility.allowed)
        assertEquals(CapabilityTier.ACCESSIBILITY, viaAccessibility.via)

        // 锁定 Shizuku 档，但只有无障碍就绪：无障碍仍可完成屏幕操作
        val viaLower = CapabilityGate.decide(
            snapshot(CapabilityTier.SHIZUKU, CapabilityTier.ACCESSIBILITY),
            ToolCapability.SCREEN_OPERATION
        )
        assertTrue(viaLower.allowed)
        assertEquals(CapabilityTier.ACCESSIBILITY, viaLower.via)

        // 锁定 Root 档，只有 Shizuku 就绪：使用 Shizuku，不越权使用更高档
        val viaShizuku = CapabilityGate.decide(
            snapshot(CapabilityTier.ROOT, CapabilityTier.SHIZUKU),
            ToolCapability.SCREEN_OPERATION
        )
        assertTrue(viaShizuku.allowed)
        assertEquals(CapabilityTier.SHIZUKU, viaShizuku.via)

        val viaRoot = CapabilityGate.decide(
            snapshot(CapabilityTier.ROOT, CapabilityTier.ROOT),
            ToolCapability.SCREEN_OPERATION
        )
        assertTrue(viaRoot.allowed)
        assertEquals(CapabilityTier.ROOT, viaRoot.via)
    }

    @Test
    fun `capabilities above the explicit lock are never used`() {
        // 锁定在无障碍，但只有更高级的 Shizuku/Root 就绪：不得静默越权，提示缺无障碍权限
        val highOnly = CapabilityGate.decide(
            snapshot(CapabilityTier.ACCESSIBILITY, CapabilityTier.SHIZUKU, CapabilityTier.ROOT),
            ToolCapability.SCREEN_OPERATION
        )
        assertFalse(highOnly.allowed)
        assertEquals(CapabilityBlockReason.MISSING_PERMISSION, highOnly.blockedReason)

        // 锁定在 Shizuku，只有 Root 就绪：不能借用 Root 完成 Shizuku 专属能力或屏幕操作
        val rootOnly = CapabilityGate.decide(
            snapshot(CapabilityTier.SHIZUKU, CapabilityTier.ROOT),
            ToolCapability.SHIZUKU_SHELL
        )
        assertFalse(rootOnly.allowed)
        assertEquals(CapabilityBlockReason.MISSING_PERMISSION, rootOnly.blockedReason)
    }

    @Test
    fun `dedicated shizuku and root capabilities require their own tier`() {
        val shizukuLocked = CapabilityGate.decide(
            snapshot(CapabilityTier.ACCESSIBILITY, CapabilityTier.ACCESSIBILITY),
            ToolCapability.SHIZUKU_SHELL
        )
        assertFalse(shizukuLocked.allowed)
        assertEquals(CapabilityBlockReason.TIER_LOCKED, shizukuLocked.blockedReason)

        val shizukuReady = CapabilityGate.decide(
            snapshot(CapabilityTier.SHIZUKU, CapabilityTier.SHIZUKU),
            ToolCapability.SHIZUKU_SHELL
        )
        assertTrue(shizukuReady.allowed)
        assertEquals(CapabilityTier.SHIZUKU, shizukuReady.via)

        // 锁定 Root 档但 Shizuku 未接入：Shizuku Shell 仍报缺权限，而不是暗示缺档位
        val shizukuMissing = CapabilityGate.decide(
            snapshot(CapabilityTier.ROOT, CapabilityTier.ROOT),
            ToolCapability.SHIZUKU_SHELL
        )
        assertFalse(shizukuMissing.allowed)
        assertEquals(CapabilityBlockReason.MISSING_PERMISSION, shizukuMissing.blockedReason)

        val rootLocked = CapabilityGate.decide(
            snapshot(CapabilityTier.SHIZUKU, CapabilityTier.SHIZUKU),
            ToolCapability.ROOT_SHELL
        )
        assertFalse(rootLocked.allowed)
        assertEquals(CapabilityBlockReason.TIER_LOCKED, rootLocked.blockedReason)

        val rootReady = CapabilityGate.decide(snapshot(CapabilityTier.ROOT, CapabilityTier.ROOT), ToolCapability.ROOT_SHELL)
        assertTrue(rootReady.allowed)
        assertEquals(CapabilityTier.ROOT, rootReady.via)
    }

    @Test
    fun `tier names fall back to lowest tier on invalid input`() {
        assertEquals(CapabilityTier.STANDARD, CapabilityTier.fromName(null))
        assertEquals(CapabilityTier.STANDARD, CapabilityTier.fromName("ACCESSIBILITY_typo"))
        assertEquals(CapabilityTier.STANDARD, CapabilityTier.fromName("unknown"))
        assertEquals(CapabilityTier.ACCESSIBILITY, CapabilityTier.fromName("accessibility"))
        assertEquals(CapabilityTier.SHIZUKU, CapabilityTier.fromName("shizuku"))
        assertEquals(CapabilityTier.ROOT, CapabilityTier.fromName("ROOT"))
        val snap = snapshot(CapabilityTier.SHIZUKU, CapabilityTier.ACCESSIBILITY, CapabilityTier.ROOT)
        assertEquals(CapabilityTier.ACCESSIBILITY, snap.highestUsableTier())
        // 默认快照（无任何权限）：标准档工具仍可用，屏幕操作报固定档未就绪，绝不静默提权
        val locked = CapabilityTier.fromName(null)
        assertEquals(CapabilityTier.STANDARD, locked)
        val screen = CapabilityGate.decide(CapabilitySnapshot(locked, setOf(CapabilityTier.STANDARD, CapabilityTier.ACCESSIBILITY)), ToolCapability.SCREEN_OPERATION)
        assertFalse(screen.allowed)
        assertEquals(CapabilityBlockReason.TIER_LOCKED, screen.blockedReason)
    }
}
