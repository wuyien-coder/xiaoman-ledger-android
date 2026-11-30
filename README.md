# 小满记账 · Android

一款以本地记账为核心、支持消费通知候选识别和 AI 财务问答的 Android 记账应用。

> 当前定位：个人使用 / 作品展示 / 内测版本。通知和短信模板适配仍需在目标手机上验证；Debug APK 构建通过不等于已完成所有真机验收。

## 功能

- **本地记账**：手动新增收入和支出，按账单列表查看和筛选。
- **消费通知识别**：用户主动授权通知访问后，仅处理内置 allow-list 中的支付、电商和部分银行 App 通知。
- **短信账单识别**：用户明确授权短信权限后，可接收新短信并扫描最近 90 天内最多 500 条收件箱短信。
- **确认后入账**：自动识别结果先进入独立的待确认队列；用户可以修改金额、商户、收支类型和分类，确认后才写入正式账本。
- **重复提示**：同一来源通过稳定来源键避免重复；不同来源的相似记录保留在待确认列表并提示核对，不以金额和时间相近为由自动合并。
- **AI 财务助理**：支持 OpenAI-compatible Chat Completions 与工具调用，可查询本月收支汇总和分类统计。
- **本地密钥保护**：API Key 使用 Android Keystore AES-GCM 加密后存储；模型服务地址只允许 HTTPS。

## 技术栈

- Java 17
- Android Gradle Plugin / Gradle Wrapper
- AndroidX、Material Components
- SQLite（正式账本与待确认队列分库）
- OkHttp
- JUnit 4

## 环境要求

- Android Studio（支持项目使用的 Android Gradle Plugin）
- JDK 17
- Android SDK Platform 35
- Android 8.0（API 26）及以上设备

## 构建与运行

Windows PowerShell：

```powershell
.gradlew.bat testDebugUnitTest assembleDebug
```

macOS / Linux：

```bash
./gradlew testDebugUnitTest assembleDebug
```

Debug APK 输出路径：

```
app/build/outputs/apk/debug/app-debug.apk
```

安装到已连接的 Android 设备：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

GitHub Actions 会运行单元测试和 Debug APK 构建，并将 APK 作为构建产物上传（保留期限以 workflow 配置为准）。

## 首次使用

1. 安装 APK，打开「小满记账」。
2. 在总览页手动记一笔，确认基本账本功能正常。
3. 进入「采集」页，阅读用途说明后，再按需要开启短信采集或通知采集。
4. 通知采集需要在 Android 系统设置中授予通知访问权限；短信采集需要授予短信读取/接收权限。
5. 产生消费后，打开「待确认账单」，核对金额、商户、收支类型和分类；确认后才进入正式账本。
6. 如需停止采集，可在「采集」页撤回采集同意；这会关闭短信和通知采集，但保留已保存账单。
7. 使用 AI 助理时，填写 HTTPS Base URL、模型名称和 API Key。第一次发送问题前会出现数据共享确认。

## 支持范围与限制

### 通知来源

内置 allow-list 包含：
- 支付宝、微信、云闪付
- 美团、京东
- 若干常见银行 App 包名（具体包名以 `PaymentAppRegistry.java` 为准）

银行 App 包名可能因厂商、地区和版本不同而变化，需要在实际设备上核对。即使 App 在 allow-list 中，也只有通知实际展示了可识别的金额和交易信息时才能生成候选记录。

### 短信来源

短信识别依赖系统短信权限和银行短信模板。当前扫描最近 90 天、最多 500 条收件箱短信；不保证覆盖所有银行、所有交易类型或所有短信格式。验证码、普通余额提醒以及方向不明确的转账通知会被跳过。

### Android 平台限制

- 通知访问权限覆盖面较广。应用只在代码中处理 allow-list 中的来源，但系统授权本身并非只针对某一个支付 App。
- 不读取支付 App 私有数据库，不抓取屏幕，不使用无障碍服务模拟操作，也不绕过第三方 App 的安全机制。
- 部分 Android 厂商的后台管理、省电策略可能影响通知监听和短信广播的及时性。
- 短信权限属于敏感权限；公开上架应用商店前，必须单独核对目标商店的短信权限政策和适用资格。当前版本更适合个人安装和受控测试。

## 隐私与数据处理

- 正式账本和待确认候选保存在应用本地 SQLite 数据库。
- 不保存完整短信或通知原文，只保留解析出的金额、类型、商户、分类、时间、来源和去重键。
- 未经用户确认的候选不会写入正式账本。
- AI 助理只在用户主动发送问题并同意后，向所配置的模型服务发送问题、对话上下文和本月收支汇总；需要更细统计时，分类汇总由本地只读工具按需返回。
- 模型服务商会按照其自身政策处理收到的数据；调用可能产生费用。更换模型服务地址时需要重新填写对应 API Key，并重新确认数据共享。
- API Key 不应提交到代码仓库、截图或公开日志。
- 应用关闭 Android 自动备份；卸载应用或清除数据会导致本机账本丢失，请自行做好必要的数据留存。

## 项目结构

```
app/src/main/java/com/xiaoman/ledger/
  ai/                 AI 配置、模型客户端、本地财务工具
  collect/            通知监听、短信接收、解析、待确认队列
  data/               账本数据模型、SQLite、偏好设置
  ui/                 总览、账单、采集和手动记账界面
  AssistantActivity.java
  PendingBillsActivity.java
docs/
  AI_AGENT.md
  CONSUMPTION_TRACKING.md
```

## 验证状态

- GitHub Actions：自动执行 `testDebugUnitTest` 与 `assembleDebug`。
- 单元测试：覆盖部分账单解析场景，以及短信实时接收/历史扫描的稳定身份。
- **尚需人工验收**：不同品牌 Android 设备上的权限流程、通知模板、银行短信模板、后台存活、AI 服务商兼容性、长时间使用与数据恢复。
- 当前 CI 产物是 Debug APK，不是已签名的正式发布包。

## 文档

- [消费追踪与确认入账](docs/CONSUMPTION_TRACKING.md)
- [AI 助理接入说明](docs/AI_AGENT.md)
- [发布前验收清单](docs/RELEASE_CHECKLIST.md)
