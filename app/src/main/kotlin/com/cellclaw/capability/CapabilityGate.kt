package com.cellclaw.capability

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import com.cellclaw.config.AppConfig
import com.cellclaw.service.CellClawAccessibility
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 四档能力叠加：标准 → 无障碍 → Shizuku → Root。
 * 用户显式锁定最高可用档位；能力门只会使用 ≤ 锁定档且真实就绪的能力，绝不静默提权。
 */
enum class CapabilityTier(val level: Int, val label: String) {
    STANDARD(0, "标准"),
    ACCESSIBILITY(1, "无障碍"),
    SHIZUKU(2, "Shizuku"),
    ROOT(3, "Root");

    companion object {
        /** 缺失或非法值一律 fail-closed 回落到最低档 STANDARD，避免配置错误被静默视为更高的无障碍档。 */
        fun fromName(raw: String?): CapabilityTier =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: STANDARD
    }
}

/** 工具声明的能力需求；一项能力可由多个档位中的任意一个满足（如操作屏幕 = 无障碍 / Shizuku / Root 任一）。 */
enum class ToolCapability(val label: String, val satisfiedBy: List<CapabilityTier>) {
    STANDARD("标准能力", listOf(CapabilityTier.STANDARD)),
    SCREEN_OPERATION(
        "操作屏幕 / 读取界面",
        listOf(CapabilityTier.ACCESSIBILITY, CapabilityTier.SHIZUKU, CapabilityTier.ROOT)
    ),
    SHIZUKU_SHELL("Shizuku Shell", listOf(CapabilityTier.SHIZUKU)),
    ROOT_SHELL("Root Shell", listOf(CapabilityTier.ROOT));

    val minTier: CapabilityTier get() = satisfiedBy.minBy { it.level }
}

/** 当前能力快照：用户锁定的最高档 + 实际已就绪的档位。 */
data class CapabilitySnapshot(
    val lockedTier: CapabilityTier,
    val available: Set<CapabilityTier>
) {
    fun highestUsableTier(): CapabilityTier? =
        available.filter { it.level <= lockedTier.level }.maxByOrNull { it.level }
}

enum class CapabilityBlockReason(val wire: String) {
    /** 固定档未就绪：锁定的最高档低于该能力的最低档，应先显式提升档位，而不是重复去授权 */
    TIER_LOCKED("tier_locked"),

    /** 缺权限：锁定档位足够，但对应权限 / 服务尚未就绪 */
    MISSING_PERMISSION("missing_permission")
}

data class CapabilityDecision(
    val allowed: Boolean,
    val via: CapabilityTier? = null,
    val blockedReason: CapabilityBlockReason? = null,
    val message: String = ""
)

@Singleton
class CapabilityGate @Inject constructor(
    private val status: CapabilityStatusProvider
) {
    fun snapshot(): CapabilitySnapshot = status.snapshot()

    fun check(capability: ToolCapability): CapabilityDecision = decide(snapshot(), capability)

    companion object {
        fun decide(snapshot: CapabilitySnapshot, capability: ToolCapability): CapabilityDecision {
            if (capability == ToolCapability.STANDARD) {
                return CapabilityDecision(true, CapabilityTier.STANDARD)
            }
            val locked = snapshot.lockedTier
            val min = capability.minTier
            if (locked.level < min.level) {
                return CapabilityDecision(
                    allowed = false,
                    blockedReason = CapabilityBlockReason.TIER_LOCKED,
                    message = "当前能力档位固定为「${locked.label}」，低于「${capability.label}」所需的最低档「${min.label}」。" +
                        "请先在 设置 → 助手与通知 → 能力档位 中显式提升档位；在此之前不会请求额外权限，也不会静默提权。"
                )
            }
            // 只考虑 ≤ 锁定档的候选档位：即使设备上存在更高权限，未解锁也不会被使用
            val candidates = capability.satisfiedBy.filter { it.level <= locked.level }
            val via = candidates.filter { it == CapabilityTier.STANDARD || it in snapshot.available }
                .minByOrNull { it.level }
            if (via != null) return CapabilityDecision(true, via)

            val allowedLabels = candidates.joinToString(" / ") { it.label }
            return CapabilityDecision(
                allowed = false,
                blockedReason = CapabilityBlockReason.MISSING_PERMISSION,
                message = "能力档位已允许（${allowedLabels}），但对应权限/服务尚未就绪：「${capability.label}」需要「${allowedLabels}」中任意一项已开启。请授予其中一项权限后重试。"
            )
        }
    }
}

/** 读取真实就绪状态：当前版本只内置无障碍一档；Shizuku / Root 未接入，始终视为未就绪。 */
@Singleton
class CapabilityStatusProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appConfig: AppConfig
) {
    fun snapshot(): CapabilitySnapshot {
        val available = mutableSetOf(CapabilityTier.STANDARD)
        if (isAccessibilityEnabled()) available += CapabilityTier.ACCESSIBILITY
        return CapabilitySnapshot(
            lockedTier = CapabilityTier.fromName(appConfig.capabilityTierLock),
            available = available
        )
    }

    fun isAccessibilityEnabled(): Boolean {
        val expected = ComponentName(context, CellClawAccessibility::class.java)
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull().orEmpty()
        if (enabled.isEmpty()) return false
        return enabled.split(':').any { entry ->
            entry.equals(expected.flattenToString(), ignoreCase = true) ||
                entry.equals(expected.flattenToShortString(), ignoreCase = true)
        }
    }
}
