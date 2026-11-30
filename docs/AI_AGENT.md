# 小满记账 · AI Agent v2

## 能力概览

### 1. 长期记忆
- 记忆保存在 Android 应用私有 SharedPreferences，仅存于当前设备。
- 只有用户明确表达“记住……”等意图时，模型才允许调用 `remember_preference`。
- 支持 `list_memories` 查看和 `forget_memory` 删除单条记忆；聊天页“记忆管理”支持逐条删除和清空。
- 最多保存 50 条，每条最多 240 字；记忆用于个性化建议，不是账单事实。
- 不允许保存密码、API Key、支付凭证或敏感个人信息。
- 卸载应用或清除应用数据会清除这些记忆；当前没有跨设备同步。

### 2. Function Calling
本地 allow-list 工具：
- `get_month_summary`：指定月份收支汇总。
- `get_category_breakdown`：分类收支统计。
- `get_recent_transactions`：最多 20 条最近账单，只返回有限字段，不返回 source_key。
- `remember_preference`、`list_memories`、`forget_memory`：用户明确授权的记忆操作。

工具参数由本地校验，未知工具会拒绝；单次请求最多执行 5 轮工具调用。工具调用失败会作为工具错误返回给模型，不会直接导致整个聊天流程崩溃。
当前没有允许模型直接新增、修改或删除正式账单的工具。涉及正式账本变更的操作仍须在 App 界面由用户确认。

### 3. 状态管理
- 最近 20 条 user/assistant 对话保存在本地。
- 应用重启后恢复历史对话。
- 任务状态记录为 idle、running、completed 或 failed。
- 不持久化 API Key 到会话记录，也不持久化完整短信/通知原文或工具内部敏感标识。
- 当前任务状态是轻量状态快照，不代表可在进程被系统杀死后恢复正在执行的网络请求；失败任务需用户重新发送。

### 4. 第三方软件连接
- 提供 Android 系统分享入口，将账单导出为 CSV 文本。
- 用户可从系统分享面板选择兼容的表格、云盘或其他应用。
- 分享前由用户主动点击，应用不会后台上传账单。
- 这是基于 Android Sharesheet 的轻量集成，不是 Google Drive/Sheets OAuth API 直连；自动同步、双向同步和云端授权仍属于后续版本。

## 隐私与费用
- 模型服务地址必须为 HTTPS，API Key 使用 Android Keystore AES-GCM 加密。
- 用户主动提问并确认数据共享后才会调用模型服务。
- 发送给模型的内容可能包含问题、最近对话、本月汇总和按需工具结果；本地长期记忆也会作为上下文发送到用户配置的模型服务。
- 用户应阅读模型服务商的数据处理政策。不要将 API Key、密码或支付凭证写入记忆。
- 分享 CSV 会将所选账单字段交给用户在系统分享面板中选择的第三方应用；分享前请确认目标应用可信。

## 配置
- Base URL：`https://api.openai.com/v1`
- Model：`gpt-4o-mini`
- Endpoint：`{Base URL}/chat/completions`
- 可配置兼容 OpenAI Chat Completions 且支持 tools/function calling 的服务商；不同模型的工具调用兼容性可能不同。

## 代码结构
- `ai/AgentMemoryStore.java`：本地长期偏好记忆。
- `ai/AgentSessionStore.java`：本地对话与任务状态。
- `ai/FinanceAgentClient.java`：模型请求、工具调用循环和轮数限制。
- `ai/FinanceTools.java`：本地工具注册、参数校验与执行。
- `integration/ExternalAppConnector.java`：CSV 分享到第三方应用。
- `AssistantActivity.java`：聊天、记忆管理和外部分享界面。

## 尚未实现 / 发布前注意
- Google Drive、Google Sheets、Notion 等 OAuth/API 级连接器尚未直连。
- 没有跨设备记忆同步和云端会话同步。
- 任务状态只记录状态，不支持断点续跑网络请求。
- 真机验证不同模型服务商的并行 tool_calls / tool calling 格式。
- 真机验证不同表格和云盘应用对 CSV 分享内容的接收效果。
- 任何商店发布前需复核隐私政策、权限和数据安全声明。
