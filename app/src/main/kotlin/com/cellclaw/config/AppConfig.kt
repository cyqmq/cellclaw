package com.cellclaw.config

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppConfig @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("cellclaw_config", Context.MODE_PRIVATE)

    init {
        // v0.5.2 安全迁移：旧版本把「全自动」当作隐式默认并可能在引导时写入。
        // 首次升级时统一回到「平衡」，想用全自动需在「权限与操作确认」里阅读风险提示后主动开启。
        if (!prefs.getBoolean("permission_profile_safe_default_v052", false)) {
            val stored = prefs.getString("permission_profile", null)
            if (stored == null || stored == "FULL_AUTO") {
                prefs.edit()
                    .putString("permission_profile", "BALANCED")
                    .putBoolean("permission_profile_safe_default_v052", true)
                    .apply()
            } else {
                prefs.edit().putBoolean("permission_profile_safe_default_v052", true).apply()
            }
        }
    }

    var providerType: String
        get() = prefs.getString("provider_type", "anthropic") ?: "anthropic"
        set(value) = prefs.edit().putString("provider_type", value).apply()

    var model: String
        get() = prefs.getString("model", "claude-sonnet-4-6") ?: "claude-sonnet-4-6"
        set(value) = prefs.edit().putString("model", value).apply()

    var maxTokens: Int
        get() = prefs.getInt("max_tokens", 4096)
        set(value) = prefs.edit().putInt("max_tokens", value).apply()

    var autoStartOnBoot: Boolean
        get() = prefs.getBoolean("auto_start_boot", false)
        set(value) = prefs.edit().putBoolean("auto_start_boot", value).apply()

    var isSetupComplete: Boolean
        get() = prefs.getBoolean("setup_complete", false)
        set(value) = prefs.edit().putBoolean("setup_complete", value).apply()

    var personalityPrompt: String
        get() = prefs.getString("personality_prompt", "") ?: ""
        set(value) = prefs.edit().putString("personality_prompt", value).apply()

    var userName: String
        get() = prefs.getString("user_name", "") ?: ""
        set(value) = prefs.edit().putString("user_name", value).apply()

    /** 颜色模式：system / light / dark */
    var themeMode: String
        get() = prefs.getString("theme_mode", "system") ?: "system"
        set(value) = prefs.edit().putString("theme_mode", value).apply()

    var voiceEnabled: Boolean
        get() = prefs.getBoolean("voice_enabled", false)
        set(value) = prefs.edit().putBoolean("voice_enabled", value).apply()

    var autoSpeakResponses: Boolean
        get() = prefs.getBoolean("auto_speak_responses", false)
        set(value) = prefs.edit().putBoolean("auto_speak_responses", value).apply()

    /** TTS 语速（0.5~2.0） */
    var ttsSpeechRate: Float
        get() = prefs.getFloat("tts_speech_rate", 1.0f)
        set(value) = prefs.edit().putFloat("tts_speech_rate", value.coerceIn(0.5f, 2.0f)).apply()

    /** TTS 音调（0.5~2.0） */
    var ttsPitch: Float
        get() = prefs.getFloat("tts_pitch", 1.0f)
        set(value) = prefs.edit().putFloat("tts_pitch", value.coerceIn(0.5f, 2.0f)).apply()

    var overlayEnabled: Boolean
        get() = prefs.getBoolean("overlay_enabled", false)
        set(value) = prefs.edit().putBoolean("overlay_enabled", value).apply()

    /** 首次引导选择的使用方式：inapp / full */
    var onboardingMode: String
        get() = prefs.getString("onboarding_mode", "") ?: ""
        set(value) = prefs.edit().putString("onboarding_mode", value).apply()

    /** 悬浮球外观与交互偏好（在应用内可视化调整） */
    var overlayOpacity: Float
        get() = prefs.getFloat("overlay_opacity", 0.94f)
        set(value) = prefs.edit().putFloat("overlay_opacity", value.coerceIn(0.55f, 1f)).apply()

    var overlayPanelWidthDp: Int
        get() = prefs.getInt("overlay_panel_width_dp", 300)
        set(value) = prefs.edit().putInt("overlay_panel_width_dp", value.coerceIn(248, 380)).apply()

    var overlayX: Int
        get() = prefs.getInt("overlay_x", -1)
        set(value) = prefs.edit().putInt("overlay_x", value).apply()

    var overlayY: Int
        get() = prefs.getInt("overlay_y", -1)
        set(value) = prefs.edit().putInt("overlay_y", value).apply()

    var overlayPanelX: Int
        get() = prefs.getInt("overlay_panel_x", -1)
        set(value) = prefs.edit().putInt("overlay_panel_x", value).apply()

    var overlayPanelY: Int
        get() = prefs.getInt("overlay_panel_y", -1)
        set(value) = prefs.edit().putInt("overlay_panel_y", value).apply()

    /** 默认仅显示悬浮球（false）还是直接展开迷你工作台（true） */
    var overlayStartExpanded: Boolean
        get() = prefs.getBoolean("overlay_start_expanded", false)
        set(value) = prefs.edit().putBoolean("overlay_start_expanded", value).apply()

    /** 拖动结束后是否自动吸附到左右屏幕边缘 */
    var overlayEdgeSnap: Boolean
        get() = prefs.getBoolean("overlay_edge_snap", true)
        set(value) = prefs.edit().putBoolean("overlay_edge_snap", value).apply()

    /** 首次引导的全场景演示是否已看 */
    var overlayDemoSeen: Boolean
        get() = prefs.getBoolean("overlay_demo_seen", false)
        set(value) = prefs.edit().putBoolean("overlay_demo_seen", value).apply()

    /** 旧版单供应商模式下已成功对话的模型签名（provider/model），用于状态闭环 */
    var legacyVerifiedModel: String
        get() = prefs.getString("legacy_verified_model", "") ?: ""
        set(value) = prefs.edit().putString("legacy_verified_model", value).apply()

    /** 通知栏提问：在常驻通知里直接输入问题与 CellClaw 对话 */
    var notificationReplyEnabled: Boolean
        get() = prefs.getBoolean("notification_reply_enabled", true)
        set(value) = prefs.edit().putBoolean("notification_reply_enabled", value).apply()

    /** 单次任务最多执行多少轮工具调用；默认 5，避免模型持续 tool_use 时无限循环。 */
    var maxIterations: Int
        get() {
            val stored = prefs.getInt(KEY_MAX_ITERATIONS, DEFAULT_MAX_ITERATIONS)
            return if (stored in MIN_MAX_ITERATIONS..MAX_MAX_ITERATIONS) stored else DEFAULT_MAX_ITERATIONS
        }
        set(value) = prefs.edit().putInt(KEY_MAX_ITERATIONS, value.coerceIn(MIN_MAX_ITERATIONS, MAX_MAX_ITERATIONS)).apply()

    var permissionProfile: String
        get() = prefs.getString("permission_profile", "BALANCED") ?: "BALANCED"
        set(value) = prefs.edit().putString("permission_profile", value).apply()

    var wakeWordEnabled: Boolean
        get() = prefs.getBoolean("wake_word_enabled", false)
        set(value) = prefs.edit().putBoolean("wake_word_enabled", value).apply()

    var heartbeatEnabled: Boolean
        get() = prefs.getBoolean("heartbeat_enabled", true)
        set(value) = prefs.edit().putBoolean("heartbeat_enabled", value).apply()

    /** Whether to poll even when there's no active task context. */
    var heartbeatAlwaysPoll: Boolean
        get() = prefs.getBoolean("heartbeat_always_poll", false)
        set(value) = prefs.edit().putBoolean("heartbeat_always_poll", value).apply()

    /** 自动检查更新 */
    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean("auto_check_updates", true)
        set(value) = prefs.edit().putBoolean("auto_check_updates", value).apply()

    /** 最近一次已通知的更新 tag，避免重复提醒 */
    var lastUpdateNotifiedTag: String
        get() = prefs.getString("last_update_notified_tag", "") ?: ""
        set(value) = prefs.edit().putString("last_update_notified_tag", value).apply()

    /** 最近一次自动检查更新时间（毫秒），用于前台节流 */
    var lastUpdateCheckAt: Long
        get() = prefs.getLong("last_update_check_at", 0L)
        set(value) = prefs.edit().putLong("last_update_check_at", value).apply()

    /** 正在下载 / 已下载的更新信息（用于进程重建后恢复状态） */
    var updateDownloadId: Long
        get() = prefs.getLong("update_download_id", -1L)
        set(value) = prefs.edit().putLong("update_download_id", value).apply()

    var updateVersion: String
        get() = prefs.getString("update_version", "") ?: ""
        set(value) = prefs.edit().putString("update_version", value).apply()

    var updateTag: String
        get() = prefs.getString("update_tag", "") ?: ""
        set(value) = prefs.edit().putString("update_tag", value).apply()

    var updateReleaseUrl: String
        get() = prefs.getString("update_release_url", "") ?: ""
        set(value) = prefs.edit().putString("update_release_url", value).apply()

    var updateApkUrl: String
        get() = prefs.getString("update_apk_url", "") ?: ""
        set(value) = prefs.edit().putString("update_apk_url", value).apply()

    var updateFileName: String
        get() = prefs.getString("update_file_name", "") ?: ""
        set(value) = prefs.edit().putString("update_file_name", value).apply()

    var updateReady: Boolean
        get() = prefs.getBoolean("update_ready", false)
        set(value) = prefs.edit().putBoolean("update_ready", value).apply()

    /** 下载前从 GitHub Release asset.digest 记录的 sha256（小写 hex；旧版本可能为空） */
    var updateSha256: String
        get() = prefs.getString("update_sha256", "") ?: ""
        set(value) = prefs.edit().putString("update_sha256", value).apply()

    /** GitHub Release 声明的 APK 大小（字节；0 表示未知） */
    var updateAssetSize: Long
        get() = prefs.getLong("update_asset_size", 0L)
        set(value) = prefs.edit().putLong("update_asset_size", value).apply()

    /** 最近一次镜像两轮测速结果（JSON 数组：[{origin, latencyMs}]，仅保存域名与延迟，不含任何凭据） */
    var updateMirrorsJson: String
        get() = prefs.getString("update_mirrors_json", "[]") ?: "[]"
        set(value) = prefs.edit().putString("update_mirrors_json", value).apply()

    var updateMirrorsAt: Long
        get() = prefs.getLong("update_mirrors_at", 0L)
        set(value) = prefs.edit().putLong("update_mirrors_at", value).apply()

    /** 高级/开发者选项：默认关闭，开启后在设置里显示技术细节与原始参数 */
    var showDeveloperOptions: Boolean
        get() = prefs.getBoolean("show_developer_options", false)
        set(value) = prefs.edit().putBoolean("show_developer_options", value).apply()

    /** 更新下载源模式：auto（自动测速换源，默认）或 fixed（用户指定单一来源） */
    var updateSourceMode: String
        get() = prefs.getString("update_source_mode", "auto") ?: "auto"
        set(value) = prefs.edit().putString("update_source_mode", value).apply()

    /** 指定下载源：镜像 origin（如 https://ghproxy.net）或 "direct"（直连 GitHub） */
    var updateSourceOrigin: String
        get() = prefs.getString("update_source_origin", "") ?: ""
        set(value) = prefs.edit().putString("update_source_origin", value).apply()

    /** 工具审批策略持久化（全量映射） */
    var savedPolicies: String
        get() = prefs.getString("saved_policies", "") ?: ""
        set(value) = prefs.edit().putString("saved_policies", value).apply()

    /** 切换权限模式前自动保存的微调备份 */
    var policySnapshot: String
        get() = prefs.getString("policy_snapshot", "") ?: ""
        set(value) = prefs.edit().putString("policy_snapshot", value).apply()

    var policySnapshotProfile: String
        get() = prefs.getString("policy_snapshot_profile", "") ?: ""
        set(value) = prefs.edit().putString("policy_snapshot_profile", value).apply()

    /** 未能弹出通知时暂存的新版本，下次打开应用以对话框提示 */
    var pendingUpdateVersion: String
        get() = prefs.getString("pending_update_version", "") ?: ""
        set(value) = prefs.edit().putString("pending_update_version", value).apply()

    var pendingUpdateUrl: String
        get() = prefs.getString("pending_update_url", "") ?: ""
        set(value) = prefs.edit().putString("pending_update_url", value).apply()

    /** 用户点「忽略」的版本号：自动检查遇到该版本不再提示；有新版本时恢复提示 */
    var ignoredUpdateVersion: String
        get() = prefs.getString("ignored_update_version", "") ?: ""
        set(value) = prefs.edit().putString("ignored_update_version", value).apply()

    /** 本地通知 MCP 服务（仅绑定 127.0.0.1） */
    var mcpServerEnabled: Boolean
        get() = prefs.getBoolean("mcp_server_enabled", false)
        set(value) = prefs.edit().putBoolean("mcp_server_enabled", value).apply()

    var mcpAccessToken: String
        get() = prefs.getString("mcp_access_token", "") ?: ""
        set(value) = prefs.edit().putString("mcp_access_token", value).apply()

    /** 能力档位锁：STANDARD / ACCESSIBILITY / SHIZUKU / ROOT；默认最低档 STANDARD，需显式提升，绝不静默提权 */
    var capabilityTierLock: String
        get() = prefs.getString("capability_tier_lock", "STANDARD") ?: "STANDARD"
        set(value) = prefs.edit().putString("capability_tier_lock", value).apply()

    /** MCP 客户端配置（JSON 数组，不含明文令牌；令牌存 SecureKeyStore） */
    var mcpClientServers: String
        get() = prefs.getString("mcp_client_servers", "[]") ?: "[]"
        set(value) = prefs.edit().putString("mcp_client_servers", value).apply()

    fun ensureMcpAccessToken(): String {
        val existing = mcpAccessToken
        if (existing.isNotBlank()) return existing
        val bytes = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val token = android.util.Base64.encodeToString(
            bytes,
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
        )
        mcpAccessToken = token
        return token
    }

    /** 通知证据核验（SerpApi）；缺 key 或搜索失败时一律保留原通知 */
    var notificationEvidenceEnabled: Boolean
        get() = prefs.getBoolean("notification_evidence_enabled", true)
        set(value) = prefs.edit().putBoolean("notification_evidence_enabled", value).apply()

    /** 通知包名黑名单（逗号/空白分隔），命中的包在入口直接拒收 */
    var notificationBlocklist: String
        get() = prefs.getString("notification_blocklist", "") ?: ""
        set(value) = prefs.edit().putString("notification_blocklist", value).apply()

    /** 通知包名白名单（为空表示不限制；非空时只采集名单内的包） */
    var notificationAllowlist: String
        get() = prefs.getString("notification_allowlist", "") ?: ""
        set(value) = prefs.edit().putString("notification_allowlist", value).apply()

    companion object {
        private const val KEY_MAX_ITERATIONS = "max_iterations"
        private const val MIN_MAX_ITERATIONS = 3
        const val DEFAULT_MAX_ITERATIONS = com.cellclaw.agent.ContextBudget.MAX_TOOL_ITERATIONS
        private const val MAX_MAX_ITERATIONS = 50
    }
}
