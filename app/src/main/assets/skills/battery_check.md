# 电量速查
category: 效率
enabled: true
mode: deterministic
fallback: hard

## Description
读取当前电量与充电状态并直接汇报；确定性重放，不调用模型。

## Triggers
电量速查
查电量
当前电量

## Steps
1. 读取设备电量状态
2. 校验返回数据包含电量百分比
3. 直接回复电量结果

## Tools
- settings.get

## Actions
```json
[
  {"type": "tool", "tool": "settings.get", "params": {"info": "battery"}}
]
```

## EndState
```json
{"type": "json_path_exists", "step": 0, "path": "battery.percentage"}
```

## Response
当前电量 {{steps.0.data.battery.percentage}}%（{{steps.0.data.battery.status}}）。
