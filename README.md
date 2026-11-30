# 小满记账 · Android

一款以本地记账为核心、支持消费候选识别和 AI 财务分析的 Android 应用。

> 当前定位：个人作品展示 / 受控内测。AI Agent、图表和国内应用文件分享已加入开发分支；通知短信模板、不同模型兼容性和第三方应用接收能力仍需真机验证。

## 核心功能

- **本地记账**：手动新增收支，账单本地 SQLite 存储。
- **消费识别**：通知/SMS 解析为待确认候选，用户核对后入账。
- **AI 财务交流**：多轮中文对话、快捷分析、新对话和本地会话状态；支持 DeepSeek、通义千问和自定义 OpenAI 兼容接口切换。
- **长期记忆**：仅按用户明确要求保存非敏感偏好，可查看、删除和清空。
- **Function Calling**：月度汇总、分类分析、账单检索、月份对比、趋势、每日支出、分类占比、商户排行、预算状态和记忆管理。
- **图表分析**：本地数据生成折线图、饼图和横向柱状图，智能体负责解读。
- **月度预算**：本机设置月度总预算并查看执行率。
- **国内应用分享**：通过 FileProvider 分享 CSV 到微信、QQ、支付宝、WPS、飞书、钉钉、企业微信、百度网盘和夸克等兼容应用。

## 技术栈

- Java 17 / Android SDK 35 / minSdk 26
- AndroidX、Material Components
- SQLite、SharedPreferences、Android Keystore
- OkHttp、多服务商 OpenAI-compatible Chat Completions + Function Calling；服务商独立配置和连接测试
- 原生 Canvas 图表、Android Sharesheet / FileProvider
- JUnit 4

## 构建

Windows PowerShell：

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

macOS / Linux：

```bash
./gradlew testDebugUnitTest assembleDebug
```

Debug APK：`app/build/outputs/apk/debug/app-debug.apk`。

## 国内第三方连接说明

当前微信、QQ、支付宝、WPS、飞书、钉钉、企业微信、百度网盘和夸克连接采用用户主动 CSV 文件分享，并非 OAuth/API 自动同步。平台级 API 直连需要开放平台资质、用户授权和安全服务端。应用不会读取这些第三方应用的私有数据库或绕过平台限制。

## 隐私与边界

- 正式账本、预算、记忆和会话默认保存在本机。
- AI 只在用户主动发送问题并确认数据共享后调用所配置的模型服务。
- 图表指标由本地账本数据计算，模型不能直接写入正式账单。
- CSV 文件只在用户主动选择目标应用后分享。
- API Key 由 Android Keystore 加密；模型服务地址仅允许 HTTPS。
- 短信权限属于敏感权限，应用商店上架前需审查对应政策。
- 当前 Debug APK 不等于正式签名发布包；仍需真机测试、正式签名和隐私政策审查。

## 文档
- [AI Agent v3](docs/AI_AGENT.md)
- [消费追踪与确认入账](docs/CONSUMPTION_TRACKING.md)
- [发布前验收清单](docs/RELEASE_CHECKLIST.md)
