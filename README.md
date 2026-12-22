<p align="center">
  <img src="CellClaw_1.png" alt="CellClaw" width="300"/>
</p>
<p align="center">
# CellClaw
</p>

**面向国人的 Android 自主 AI 助手。** 运行在手机本地，能通过通知栏、悬浮球直接提问，无需电脑。本分支在原版基础上新增了 **8 家国产大模型厂商** 并完成 **全界面汉化**。

---

## ✨ 特性

- 🔔 **通知栏内嵌提问** —— 下拉通知栏，通知条里的输入框直接打字问 AI，无需打开应用
- 🫧 **悬浮球** —— 任意应用上层快速提问
- 🤖 **智能体** —— 33 个工具，用自然语言让 AI 操作手机：发消息、打电话、截图识屏、查天气、定时提醒、控制 App 等
- 📱 **快捷磁贴** —— 通知栏一键截图并让 AI 解释当前屏幕
- 🎤 **语音** —— 语音输入 / 自动朗读回复 / 唤醒词
- 🔐 **本地加密** —— API Key 用 Android Keystore 加密，无遥测、无追踪

---

## 🏢 支持的 AI 厂商

### 国产厂商（本次新增）

| 厂商 | 默认模型 | API Key 获取 |
|---|---|---|
| **DeepSeek 深度求索** | `deepseek-chat` | [platform.deepseek.com](https://platform.deepseek.com/) |
| **Kimi 月之暗面** | `moonshot-v1-8k` | [platform.moonshot.cn](https://platform.moonshot.cn/) |
| **智谱 GLM** | `glm-4-flash` | [open.bigmodel.cn](https://open.bigmodel.cn/) |
| **通义千问 Qwen** | `qwen-plus` | [bailian.console.aliyun.com](https://bailian.console.aliyun.com/) |
| **豆包 Doubao（火山方舟）** | `doubao-pro-32k` | [console.volcengine.com/ark](https://console.volcengine.com/ark) |
| **MiniMax** | `MiniMax-Text-01` | [platform.minimaxi.com](https://platform.minimaxi.com/) |
| **阶跃星辰 StepFun** | `step-2-16k` | [platform.stepfun.com](https://platform.stepfun.com/) |
| **百度文心（千帆）** | `ernie-4.0-8k` | [console.bce.baidu.com/qianfan](https://console.bce.baidu.com/qianfan/) |

### 原版厂商（保留）

Anthropic (Claude) · OpenAI (GPT) · Google (Gemini) · OpenRouter

---

## 📥 安装

1. 从 [Releases](https://github.com/cyqmq/cellclaw/releases) 下载最新的 `CellClaw-v0.2.0-debug.apk`
2. 传到手机，点击安装（需允许"未知来源"）
3. 首次启动按向导配置：

   1. **选择 AI 服务商** —— 推荐选一家国产厂商，粘贴你的 API Key
   2. **设置名字**（可选）
   3. **选择自主级别** —— 建议 **平衡**（读取自动、发送/写入先询问）
   4. **授权** —— 悬浮窗、无障碍服务、通知使用权

4. 启动后，下拉通知栏即可在通知条输入框里直接提问

---

## 🛠 构建

```bash
git clone https://github.com/cyqmq/cellclaw.git
cd cellclaw
./gradlew assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

**要求：** JDK 17、Android SDK 35（`local.properties` 写入 `sdk.dir`）

> 依赖已配置阿里云镜像，国内构建无需翻墙。

---

## 🔒 隐私与安全

- API Key 使用 Android Keystore（AES-256-GCM）加密存储，不落明文
- 所有对话直接发往你选择的 AI 厂商，不经第三方服务器
- 无遥测、无分析、无追踪
- 敏感操作可通过自主级别控制，需要时需生物识别/审批确认

---

## 📄 许可

基于原版 [CellClaw](https://github.com/frido22/cellclaw)（MIT License）修改分发。
