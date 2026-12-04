# 小满记账 · Android

一款以本地记账为核心、支持消费候选识别和 AI 财务分析的 Android 应用。

> 当前定位：个人作品展示 / 受控内测。AI Agent、图表和国内应用文件分享已加入开发分支；通知短信模板、不同模型兼容性和第三方应用接收能力仍需真机验证。

## 核心功能

- **本地记账**：手动新增收支，账单本地 SQLite 存储。
- **消费识别**：通知/SMS 解析为待确认候选，用户核对后入账。
- **AI 财务交流**：多轮中文对话、快捷分析、新对话和本地会话状态；支持 DeepSeek、通义千问、自定义 OpenAI 兼容接口和 Mastra 智能体服务（开发模式）切换。
- **长期记忆**：仅按用户明确要求保存非敏感偏好，可查看、删除和清空。
- **Function Calling**：月度汇总、分类分析、账单检索、月份对比、趋势、每日支出、分类占比、商户排行、预算状态和记忆管理。
- **图表分析**：本地数据生成折线图、饼图和横向柱状图，智能体负责解读。
- **月度预算**：本机设置月度总预算并查看执行率。
- **国内应用分享**：通过 FileProvider 分享 CSV 到微信、QQ、支付宝、WPS、飞书、钉钉、企业微信、百度网盘和夸克等兼容应用。
- **CSV 迁移**：支持通过系统文件选择器导入 Android 或网页体验版导出的账单，确认后写入本机账本；相同内容的记录会跳过。

## 技术栈

- Java 17 / Android SDK 35 / minSdk 26
- AndroidX、Material Components
- SQLite、SharedPreferences、Android Keystore
- OkHttp、多服务商 OpenAI-compatible Chat Completions + Function Calling；服务商独立配置和连接测试；Mastra 智能体服务接入（`/api/agents/{agent}/generate`，账本摘要由设备端附带，密钥留在服务端）
- 原生 Canvas 图表、Android Sharesheet / FileProvider
- JUnit 4

## 构建

需要 JDK 17+ 与 Android SDK 35。本机环境当前用 JDK 21（`gradle.properties` 的 `org.gradle.java.home` 指向 `C:/Users/anyihe/.jdks/jdk-21.0.2`），SDK 位于 `C:/Users/anyihe/.android-sdk`（`local.properties` 的 `sdk.dir`）。

> 注意：工作区路径包含中文（`E:\任意工作文件夹\...`）。Gradle 以 UTF-8 写测试 worker 的 @argfile，而 JVM 按平台编码（GBK）读取，会导致单元测试报 `ClassNotFoundException`。因此 `build.gradle` 把构建输出目录设为 ASCII 路径 `C:/xiaoman-build`，源码位置不受影响。构建产物在 `C:/xiaoman-build/app/outputs/apk/debug/app-debug.apk`。

Windows PowerShell：

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

macOS / Linux：

```bash
./gradlew testDebugUnitTest assembleDebug
```

Debug APK：`app/build/outputs/apk/debug/app-debug.apk`（本机因中文路径规避，实际输出在 `C:/xiaoman-build/app/outputs/apk/debug/app-debug.apk`）。

## 网页交互原型

仓库内的 `web/` 提供免依赖的响应式网页原型，可用于浏览器和手机浏览器体验记账流程。详细功能、运行方式与数据边界见 [网页原型说明](web/README.md)。本地预览：

```powershell
python -m http.server 8765 --directory web
```

打开 `http://127.0.0.1:8765/`。手机体验时，将电脑和手机连到同一网络，并使用电脑局域网 IP 访问；安装为 PWA 需要通过 localhost 或 HTTPS。网页账本与 Android 本地 SQLite 当前尚未同步。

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
