package com.cellclaw.agent

/** 工具分类，按风险从高到低排列 */
enum class ToolCategory(val displayName: String) {
    FILES("文件与脚本"),
    COMMUNICATE("通信与日程"),
    DEVICE("设备与应用控制"),
    READ("读取与查询"),
    OTHER("其他")
}

enum class ToolRisk(val label: String) {
    LOW("只读"),
    MEDIUM("敏感"),
    HIGH("高危")
}

data class ToolMeta(
    val name: String,
    val title: String,
    val description: String,
    val category: ToolCategory,
    val risk: ToolRisk
)

/** 所有内置工具的中文名称、说明、分类和风险等级。 */
object ToolCatalog {
    val all: List<ToolMeta> = listOf(
        // ---- 文件与脚本 ----
        ToolMeta("file.write", "写入文件", "新建或覆盖设备上的文件，可能修改或破坏数据", ToolCategory.FILES, ToolRisk.HIGH),
        ToolMeta("script.exec", "执行 Shell 命令", "在设备上直接运行命令行脚本，权限等同于终端", ToolCategory.FILES, ToolRisk.HIGH),

        // ---- 通信与日程 ----
        ToolMeta("sms.send", "发送短信", "以你的名义向指定号码发送短信", ToolCategory.COMMUNICATE, ToolRisk.HIGH),
        ToolMeta("phone.call", "拨打电话", "向指定号码发起通话", ToolCategory.COMMUNICATE, ToolRisk.HIGH),
        ToolMeta("email.send", "发送邮件", "通过 Gmail 撰写并直接发送邮件", ToolCategory.COMMUNICATE, ToolRisk.HIGH),
        ToolMeta("messaging.reply", "回复消息", "在聊天应用中发送消息回复对方", ToolCategory.COMMUNICATE, ToolRisk.HIGH),
        ToolMeta("messaging.open", "打开聊天", "打开指定会话窗口", ToolCategory.COMMUNICATE, ToolRisk.MEDIUM),
        ToolMeta("contacts.add", "添加联系人", "向通讯录写入新联系人", ToolCategory.COMMUNICATE, ToolRisk.MEDIUM),
        ToolMeta("calendar.create", "创建日程", "向日历写入新的日程事件", ToolCategory.COMMUNICATE, ToolRisk.MEDIUM),
        ToolMeta("schedule.manage", "管理定时任务", "创建或删除定时提醒和后台任务", ToolCategory.COMMUNICATE, ToolRisk.MEDIUM),
        ToolMeta("notification.send", "发送通知", "向本机通知栏推送提醒", ToolCategory.COMMUNICATE, ToolRisk.LOW),

        // ---- 设备与应用控制 ----
        ToolMeta("app.automate", "自动操作应用", "模拟点击、输入和滑动来操作其他应用界面", ToolCategory.DEVICE, ToolRisk.HIGH),
        ToolMeta("app.launch", "启动应用", "按名称或包名打开已安装的应用", ToolCategory.DEVICE, ToolRisk.MEDIUM),
        ToolMeta("screen.capture", "屏幕截图", "截取当前屏幕画面，可能包含聊天、密码等隐私内容", ToolCategory.DEVICE, ToolRisk.HIGH),
        ToolMeta("screen.read", "读取屏幕内容", "读取当前界面的控件结构与文字", ToolCategory.DEVICE, ToolRisk.MEDIUM),
        ToolMeta("camera.snap", "拍照", "调用摄像头拍摄照片", ToolCategory.DEVICE, ToolRisk.MEDIUM),
        ToolMeta("camera.record", "录像", "调用摄像头录制视频", ToolCategory.DEVICE, ToolRisk.MEDIUM),
        ToolMeta("clipboard.write", "写入剪贴板", "覆盖剪贴板当前内容", ToolCategory.DEVICE, ToolRisk.LOW),

        // ---- 读取与查询 ----
        ToolMeta("sms.read", "读取短信", "查看收件箱中的短信内容", ToolCategory.READ, ToolRisk.MEDIUM),
        ToolMeta("contacts.search", "搜索联系人", "按姓名或号码查找联系人", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("calendar.query", "查询日程", "按日期范围读取日历事件", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("location.get", "获取位置", "读取当前 GPS 位置并解析地址", ToolCategory.READ, ToolRisk.MEDIUM),
        ToolMeta("clipboard.read", "读取剪贴板", "读取剪贴板当前内容", ToolCategory.READ, ToolRisk.MEDIUM),
        ToolMeta("file.read", "读取文件", "读取设备上的文件内容", ToolCategory.READ, ToolRisk.MEDIUM),
        ToolMeta("file.list", "列出文件", "查看目录下的文件列表", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("settings.get", "读取设备状态", "读取电量、Wi-Fi、亮度等系统状态", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("sensor.read", "读取传感器", "读取加速度、陀螺仪、光线等传感器数据", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("phone.log", "读取通话记录", "查看最近来电、去电和未接电话", ToolCategory.READ, ToolRisk.MEDIUM),
        ToolMeta("notification.listen", "监听通知", "读取其他应用弹出的通知内容", ToolCategory.READ, ToolRisk.MEDIUM),
        ToolMeta("messaging.read", "读取消息", "读取聊天应用中的消息", ToolCategory.READ, ToolRisk.MEDIUM),
        ToolMeta("browser.search", "网页搜索", "联网搜索并返回结果摘要", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("browser.open", "打开网页", "用默认浏览器打开链接", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("vision.analyze", "图像识别", "分析截图或图片内容", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("knowledge.search", "查询本地资料", "从本地资料库检索片段并返回带编号的证据", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("knowledge.add", "保存到本地资料", "把用户提供的文本保存到本地资料库供后续检索引用", ToolCategory.FILES, ToolRisk.MEDIUM),
        ToolMeta("vault.manage", "保险库（只写）", "保存密码/密钥但永不回读；仅可列出、删除或校验候选值", ToolCategory.READ, ToolRisk.MEDIUM),
        ToolMeta("spawn_agent", "派发子代理", "按模板（助手/模型/工具白名单/审批策略/最大轮次/超时）在后台启动子代理，长活转交后可继续对话", ToolCategory.OTHER, ToolRisk.MEDIUM),
        ToolMeta("wait_agent", "等待子代理", "等待子代理完成并取回结果（有限超时，不会无限阻塞）", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("list_agents", "查看子代理", "列出运行中与已完成的子代理及结果摘要", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("cancel_agent", "取消子代理", "终止运行中的子代理", ToolCategory.READ, ToolRisk.LOW),
        ToolMeta("heartbeat.context", "获取后台上下文", "读取定时任务所需的当前设备上下文", ToolCategory.READ, ToolRisk.LOW)
    )

    private val byName = all.associateBy { it.name }

    fun meta(name: String): ToolMeta =
        byName[name] ?: ToolMeta(name, name, "未登记的工具", ToolCategory.OTHER, ToolRisk.MEDIUM)
}
