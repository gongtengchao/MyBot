# MyBot 🐋

> 一个装在自己手机里的 Android AI 助手 —— 会聊天、会主动找你、记得住对话。

## 简介

MyBot 是一个独立开发的 Android AI 聊天应用，接入 [DeepSeek](https://platform.deepseek.com) 的对话 API。目标不是做一个「聊天框 Demo」，而是做一个能长期待在手机里的私人助手：像人一样说话，按时主动关心你，并逐步具备记忆和动手能力。
## 界面截图

| 设置页 | 聊天 |
| :---: | :---: |
| ![设置页](docs/screenshots/settings.jpg) | ![聊天](docs/screenshots/chat.jpg) |

| 会话列表 | 主动消息通知 |
| :---: | :---: |
| ![会话列表](docs/screenshots/history.jpg) | ![通知](docs/screenshots/notification.jpg) |
## 已实现功能

- [x] **本地配置管理** — DataStore 保存 Base URL / API Key / 模型名
- [x] **流式对话** — SSE 逐字输出，边生成边显示
- [x] **分句发送** — 长回复拆成多条气泡，模拟真人发消息节奏
- [x] **人设系统** — 可配置 system prompt（默认「小鲸鱼」）
- [x] **多会话管理** — 新建 / 切换 / 自动起标题 / 删除
- [x] **本地持久化** — Room 存储会话与消息，重启不丢
- [x] **定时主动消息** — WorkManager 每日触发 + 概率性「不打扰」
- [x] **通知直达** — 点通知直接进入聊天页，消息已入库
- [x] **Markdown 渲染** — 粗体、行内代码、代码块

## 截图

> 待补充（后续放 3~4 张：设置页、聊天页、多会话列表、通知）

## 技术栈

| 分类 | 选型 |
|---|---|
| 语言 | Kotlin |
| UI | Jetpack Compose (Material 3) |
| 本地存储 | Room / DataStore |
| 异步 | Coroutines / Flow |
| 网络 | OkHttp（流式 SSE） |
| 后台任务 | WorkManager |
| 构建 | AGP 9 / Gradle 9 / KSP |
| 最低版本 | Android 7.0 (API 24) |

## 项目结构

