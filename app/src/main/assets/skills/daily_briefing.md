# 今日早报
category: 资讯
enabled: true

## Description
汇总今天的日程、未读短信、所在位置和电量网络，生成一份简洁的晨间简报。

## Triggers
早报
今日早报
今日简报
每日简报
daily briefing

## Steps
1. 查看当前时间和所在位置
2. 读取今天的日历日程，按时间列出
3. 读取未读短信并提炼要点，不要逐条照抄
4. 检查当前电量和网络状态
5. 汇总成一份简洁的早报：先给结论，再列日程、短信和状态提醒

## Tools
- calendar.query
- sms.read
- location.get
- settings.get
