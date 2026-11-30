# 小满记账 · 智能体接入说明

## 本次新增能力
- 独立的智能助理页面，不改动原有账单、采集和总览页面。
- 支持 OpenAI-compatible Chat Completions 接口，可自行填写 Base URL、模型名和 API Key。
- 支持模型工具调用：按需在本机读取月度收支汇总、分类汇总。
- API Key 使用 Android Keystore 的 AES-GCM 加密后保存在应用私有配置中。
- 模型服务地址必须为 HTTPS，拒绝明文 HTTP、URL 内嵌账号信息、查询参数和片段。更换服务地址时必须重新填写该服务的 API Key，并针对新地址重新确认数据共享。
- 对话上下文仅保留最近 20 条消息，避免聊天时间较长后请求体无限增长。
- 账单明细不会自动批量上传；用户主动提问后，模型请求会携带本月汇总，工具查询只在本机执行。

## 默认配置
- Base URL: https://api.openai.com/v1
- Model: gpt-4o-mini
- Endpoint: {Base URL}/chat/completions

可替换为 DeepSeek、通义千问等提供 OpenAI 兼容接口的服务商地址与模型名。不同服务商对 tool calling 的支持可能不同。

## 隐私与费用
- 使用第三方模型服务时，发送给服务商的提示词包含本月收入、支出、结余和账单笔数；请先阅读所选服务商的数据政策。
- 分类汇总仅在模型主动调用本地工具时生成并返回给模型。
- 每次提问都会产生模型 API 调用费用，费用由模型服务商决定。
- 不要把 API Key 提交到 GitHub、截图或公开日志中。

## 结构
- `ai/AgentSettings.java`: 配置与 Keystore 加密
- `ai/FinanceAgentClient.java`: OpenAI-compatible Agent / tool-calling loop
- `ai/FinanceTools.java`: 只读本地财务工具
- `AssistantActivity.java`: 独立聊天页面

## 验证
使用 Android Studio 打开项目，执行 Gradle Sync，然后运行 app 的 debug 构建。首次使用时填写 Base URL、模型和 API Key。
