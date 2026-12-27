<p align="center">
  <img src="CellClaw_1.png" alt="CellClaw" width="300"/>
</p>

# CellClaw

**运行在手机本地的 Android AI 助手。** 下拉通知栏或点悬浮球就能直接提问，不用切应用、不用连电脑。模型服务商可自由切换，对话直接发往你选择的厂商。

---

## ✨ 特性

- 🔔 **通知栏提问** —— 下拉通知栏，在通知条里直接输入，展开即可见原生回复框
- 🫧 **悬浮球** —— 在任意应用上层快速提问
- 🤖 **智能体** —— 40+ 个内置工具，用自然语言让 AI 操作手机：发消息、打电话、截图识屏、查天气、定时提醒、控制 App 等
- 📱 **快捷磁贴** —— 通知栏一键截图并让 AI 解释当前屏幕
- 🎤 **语音** —— 语音输入 / 自动朗读回复 / 唤醒词
- 🔐 **本地加密** —— API Key 用 Android Keystore 加密，无遥测、无追踪
- 🛡️ **可靠执行** —— 供应商限速 AIMD 与响应头限速、重复调用守卫、崩溃后检查点续跑、工具结果 DATA 栅栏与 taint 审批；工具按当前能力档 / 无障碍 / 运行时权限 / 硬件动态过滤，模型只看到本机真正可用的工具（子代理同样过滤），无障碍与相机等入口先预检并返回带修复指引的错误（不再空等超时或只报系统异常）；无障碍命令接收器仅限本应用投递（API 33+ `RECEIVER_NOT_EXPORTED`，旧版签名级权限，其他应用无法驱动无障碍或窃屏）；`script.exec` 仅允许只读命令且读取路径白名单限 `/sdcard` 族与应用自身目录（`/proc`、`/sys`、`/etc`、其他应用私有目录一律拒绝），超时/取消立即终止子进程，审计日志单次原子写入
- 🧩 **确定性技能重放** —— 技能可声明固定动作序列、参数与终态校验器，零 LLM 调用完成并验证成功；需要验证码/补充输入时暂停等待人工回复后继续
- 🔌 **本地通知 MCP** —— 仅监听 `127.0.0.1:8765`，通过 MCP JSON-RPC 暴露 `getCurrentNotifications` / `waitForNotification` / `stopWaitingForNotification` / `getNotificationDigest` / `getInterruptDecisions` / `recordInterruptionFeedback` / `dismissNotification` / `dismissNotifications` / `markNotificationsOpened` 与 SSE `notifications/message` 推送；支持 `?level=critical` 分级过滤、先分组再打开、批量清除确认门；Bearer 令牌鉴权、限流与 DNS rebinding 防护
- 🧭 **零 LLM 通知分级与入口拒收** —— 采集时同步按 priority/category/ongoing 分级（critical / important / informational / noise），无需模型调用；银行、验证码、2FA、健康类包名与自身包、黑/白名单在入口直接拒收，不进入内存、不上送 MCP；文本统一脱敏并截断 500 字
- 🛡️ **证据验证后再打扰** —— 对限时、降价、订票、安全声明等非即时通知先用 SerpApi 实时检索核验，再决定替换为「已核验 / 安全提醒 · 简洁原因 + 可检查来源」或静默；搜索或评估失败一律保留原通知；来电、闹钟、消息、邮件、社交、导航、系统、进度等类别 fail-open 直接送达
- 🔁 **反馈回路与双通道** —— 替换通知自带「下次安静 / 应该提醒」按钮，反馈只形成带时间衰减的概率倾向（仅将聚合计数落盘，不含任何通知内容），不固化成按应用静音的硬规则；有声「已核验提醒」与静音「已静默通知汇总（建议复核 recap）」分通道，全部决策可审计（内存中，不落盘）
- 💾 **零落盘内存环** —— 通知仅驻留内存：最多 500 条 / 1 小时 / 按 id 去重，绝不写入磁盘；digest 只给顶 5（上限 10）条 + “…and N more” + 唯一应用计数；触发类应用按 30 秒批量交付（pending 上限 200，失败 5s×n 退避重试，跳过 group summary）
- 🔐 **只写保险库** —— `vault.manage` 可把密码/密钥加密保存、列出条目、删除或校验候选值，但永不回读明文，从接口层杜绝把密码交给模型或写进聊天记录
- 🧵 **崩溃面包屑与 crash-guard** —— 环形缓冲最近 100 条 / 每条 ≤200 字的操作轨迹；自定义 UncaughtExceptionHandler 链到上一处理器（Crashlytics 等继续工作），把「线程 + 堆栈 + 面包屑 + customData」经 `sanitizeSensitiveInfo` 脱敏（API Key / 手机号 / 凭据）后原子写入本机，最多 20 份；下次启动 `pendingReport()` / `clearReport()` 读取与清除，发后台崩溃通知，并通过 AlarmManager 自动重启（重启时间戳持久化到 SharedPreferences，跨进程生效：2 分钟内最多 3 次，防“启动即崩”死循环）
- 🪜 **能力档位门** —— 标准 → 无障碍 → Shizuku → Root 四档叠加，默认锁定最低档「标准」，需在设置中显式提升，且绝不静默提权（缺失/非法配置回退标准档）；工具声明所需能力（`app.automate` / `screen.read` / `screen.capture` / `messaging.read` / `messaging.reply` / `email.send` 需要屏幕操作，无障碍 / Shizuku / Root 任一就绪即可，但仍受锁定档上限约束）；被拦截时区分 `tier_locked`（固定档未就绪，提示显式提升档位）与 `missing_permission`（缺权限/服务，避免重复授权）
- 🧑‍🤝‍🧑 **子智能体** —— `spawn_agent` 按固定模板（助手 / 模型 / 工具白名单 / 审批策略 / 最大轮次 / 超时）在后台启动子代理并立即返回，主对话可继续；`wait_agent` / `list_agents` / `cancel_agent` 取回结果、查看进度或取消，完成后发通知；工具结果脱敏、截断并作为不可信 DATA 栅栏；SAFE_ONLY 策略只放行全局审批为自动的白名单工具
- 🔗 **MCP 客户端与端点安全** —— 支持 Streamable HTTP、旧版 SSE（指数退避重连 + 重连后自动重新握手，**endpoint 必须与 baseUrl 同源**，跨源直接拒绝）与 stdio 子进程三种传输；支持自定义请求头与 bearer / basic / header / query-token 四种令牌方式；工具以 `mcp__服务__工具` 注册进助手（默认需审批，移除/禁用即注销，服务名前缀冲突会被拒绝且不覆盖先到者）；`PublicCredentialGuard` 纯词法判定、不做 DNS 解析：**公网 http 一律拒绝**（无论是否携带凭据），`Mcp-Session-Id` 等会话头按敏感头处理；形似私网 IPv4（`127.1`、`2130706433`、`0x7f000001`、`0177.0.0.1` 等）永不获得 TLS 例外；重定向逐跳检查，跨主机剥离敏感头，query 令牌只回填到同源跳；所有传输 suspend 可取消
- 🗜️ **压缩规划** —— 运行内与手动「压缩历史上下文」共用同一套 `ContextCompactor`：末尾至少 6 条消息永远保留原文，切点只能落在普通用户轮边界（绝不切在工具结果上、不拆散 tool_use / tool_result 配对），复用并续写已存检查点摘要，按历史总条数对齐重新加载后的覆盖范围；安全边界回退后用「新摘要 + 实际尾部」重新核算预算，超预算时只对额外纳入的旧消息做内容级截短，末尾 6 条原文仍超预算则标记 `overBudget` 告警
- ⬆️ **应用内更新（多源镜像 + 完整性门禁）** —— 下载前对 GitHub 地址做两轮镜像测速（2.2s 快筛 + 7s 复测，真实 Range 请求，返回 text/html 判不可用），按延迟逐源尝试、失败自动换源，末位兜底直连 GitHub 并逐源列出失败原因；设置 → 高级 →「更新下载源」可选择「自动选择」或「指定来源」（内置 / 已测速镜像 / 自定义镜像地址 / 直连 GitHub，指定源失败不自动换源并提示改回自动），也可一键抓取推荐源清单（git.hiwiki.org/zh-CN/mirrors）并查看测速顺序；安装包只写 `<名称>.<任务ID>.part`，fsync 后通过 PK 魔数 / zip EOCD / 逐条 CRC / GitHub Release sha256 摘要比对才 rename，签名校验保留为最终安装屏障；约 8MB 分段、最多 5 段并发、每段内存攒 256KB 进锁落盘，DNS 抖动/断流在同节点用 Range 续传，非 2xx 带状态码失败、206 必须匹配 Content-Range、服务端回 200 忽略 Range 时自动降级单连接重下
- 🧠 **长期记忆** —— 自动记住你的称呼、偏好与明确要求记住的事，并在后续对话中作为背景资料带入；只保存在本机
- 📚 **本地资料与证据问答** —— 导入 txt / md 文本资料，检索命中后按编号 `[n]` 引用；资料不足时客户端会强制返回固定拒答文案，敏感资料仅端侧模型可用

---

## 🏢 AI 服务商

添加模型时内置以下预设，会自动填好接口格式和 API 地址。**预设只是快捷填写，不是已内置可用的模型**——每个模型都需要你自己添加并填入 API Key。

| 服务商 | 默认模型 | API Key 获取 |
|---|---|---|
| **DeepSeek 深度求索** | `deepseek-chat` | [platform.deepseek.com](https://platform.deepseek.com/) |
| **Kimi 月之暗面** | `moonshot-v1-8k` | [platform.moonshot.cn](https://platform.moonshot.cn/) |
| **智谱 GLM** | `glm-4-flash` | [open.bigmodel.cn](https://open.bigmodel.cn/) |
| **通义千问 Qwen** | `qwen-plus` | [bailian.console.aliyun.com](https://bailian.console.aliyun.com/) |
| **豆包 Doubao（火山方舟）** | `doubao-pro-32k` | [console.volcengine.com/ark](https://console.volcengine.com/ark) |
| **MiniMax** | `MiniMax-Text-01` | [platform.minimaxi.com](https://platform.minimaxi.com/) |
| **阶跃星辰 StepFun** | `step-2-16k` | [platform.stepfun.com](https://platform.stepfun.com/) |
| **百度文心（千帆）** | `ernie-4.0-8k` | [console.bce.baidu.com/qianfan](https://console.bce.baidu.com/qianfan/) |
| **Anthropic (Claude)** | `claude-sonnet-4-6` | [console.anthropic.com](https://console.anthropic.com/) |
| **OpenAI (GPT)** | `gpt-5.2` | [platform.openai.com](https://platform.openai.com/) |
| **Google (Gemini)** | `gemini-3-flash-preview` | [aistudio.google.com](https://aistudio.google.com/) |
| **OpenRouter** | `google/gemini-2.5-flash` | [openrouter.ai](https://openrouter.ai/) |

以上都没覆盖？选 **自定义**，填任意 OpenAI 兼容接口（`/v1/chat/completions`）的地址即可。

---

## 📥 安装

1. 从 [Releases](https://github.com/cyqmq/cellclaw/releases/latest) 下载最新版本的 `CellClaw-v*.apk`
2. 传到手机，点击安装（需允许"未知来源"）
3. 首次启动按向导配置：

   1. **添加模型** —— 选服务商预设，粘贴你的 API Key，可一键拉取该账号的模型列表
   2. **设置名字**（可选）
   3. **选择自主级别** —— 建议 **平衡**（读取自动、发送/写入先询问）
   4. **授权** —— 悬浮窗、无障碍服务、通知使用权

4. 启动后，下拉通知栏展开通知即可直接提问

---

## 🛠 构建

```bash
git clone https://github.com/cyqmq/cellclaw.git
cd cellclaw
./gradlew assembleDebug   # 调试包
./gradlew assembleRelease # 正式包，需在 local.properties 配置签名
```

产物：`app/build/outputs/apk/debug/app-debug.apk` / `app/build/outputs/apk/release/app-release.apk`

**要求：** JDK 17、Android SDK 35（`local.properties` 写入 `sdk.dir`）

正式包签名配置（`local.properties`，不要提交）：

```properties
RELEASE_STORE_FILE=C:\\path\\to\\release.jks
RELEASE_STORE_PASSWORD=...
RELEASE_KEY_ALIAS=cellclaw
RELEASE_KEY_PASSWORD=...
```

> 依赖已配置阿里云镜像，国内构建无需额外代理。

---

## 🔒 隐私与安全

- API Key 使用 Android Keystore（AES-256-GCM）加密存储，不落明文；长期记忆、审计日志与本地资料片段使用 Keystore 包裹 DEK + HKDF 派生密钥做字段级 AES-GCM 加密
- 云备份与设备迁移不携带应用数据（`allowBackup=false`）
- 所有对话直接发往你选择的 AI 厂商，不经第三方服务器
- 无遥测、无分析、无追踪
- 敏感操作按当前权限模式逐项确认；高风险工具与危险命令有额外校验，Shell 执行会写入本机审计日志
- 只允许 HTTPS 模型地址；仅用户显式添加的「自定义」模型可连接本机 HTTP（例如 Ollama）

---

## 📄 许可

基于原版 [CellClaw](https://github.com/frido22/cellclaw)（MIT License）修改分发。
