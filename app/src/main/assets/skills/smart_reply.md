# 智能回复
category: 沟通
enabled: true

## Description
查看最近的通知，打开对应聊天，读取上下文后起草回复，经你确认再发送。

## Triggers
智能回复
帮我回复
聊天回复
smart reply

## Steps
1. 查看最近 5 分钟内的通知，找出最可能需要回复的聊天消息
2. 打开对应的聊天应用
3. 读取当前聊天内容，理解上下文
4. 如果聊天中有图片，先截图并识别图片内容
5. 根据上下文起草一条得体的回复
6. 把草稿发给你确认；只有在你明确同意后，才发送这条回复

## Tools
- notification.listen
- messaging.open
- messaging.read
- screen.capture
- vision.analyze
- messaging.reply
