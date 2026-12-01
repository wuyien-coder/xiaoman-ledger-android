# 小满记账 4.0.0 系统架构设计 —— 去账号化 · App 直连模型 · 只填密钥

> 架构师：高见远　|　范围：Android 3.0.1 → 4.0.0（versionCode 4 → 5）
> 输入：team-lead 冻结决策（去账号化 + App 直连模型修订）+ 现有仓库逐文件核对 + 产品经理 PRD 验收口径。
> 本文只做设计，仅更新 `docs/` 三份文档；不改动任何源码、不构建、不提交 commit。
> 配套图：`docs/class-diagram.mermaid`、`docs/sequence-diagram.mermaid`（第 3、4 节内联同源内容）。

---

## 0. 本次修订要点（相对上一版网关中继方案，整体重做非补丁）

| 维度 | 旧方案（已废弃） | 4.0.0 定稿方案 |
|---|---|---|
| 联网链路 | App → 本机 FastAPI 网关 → DeepSeek | **App 直连 `https://api.deepseek.com/v1/chat/completions`**，无中间跳 |
| 密钥请求头 | `X-LLM-Api-Key`（自定义） | **标准 `Authorization: Bearer <key>`** |
| 端点/模型 | 服务端 env 配置 | **编译常量内置**（`MODEL_ENDPOINT` / `MODEL_NAME=deepseek-flash`），不暴露用户 UI |
| agent-server | 4.0.0 运行时依赖、无状态化改造 | **历史归档，不再是运行时依赖**；仅保留最小 `/health` |
| 版本出口 | 7 处（含 agent-server 联动） | **4 处**（Android 侧 + 两份 CHANGELOG），不再与 agent-server 联动 |
| 错误码 | 网关侧 40004/大量协议码 | **Android 本地状态码 6 个**，DeepSeek/HTTP 错误统一映射降级 |
| 使用门槛 | 需启动电脑后端 | **用户只填密钥即可联网**，无需任何后端 |

---

## Part A　系统设计

### 1. 实现方案与选型

#### 1.1 需求难点与结论

| 难点 | 结论 |
|---|---|
| 去掉中继后谁来做 prompt 编排与输出校验 | 全部收敛到端侧：`GatewayClient` 负责构造 OpenAI 兼容 body（意图 + 白名单槽位 + 占位符指令），`GatewayContract.parseChatCompletion()` 负责解析 `choices[0].message.content` 并做占位符/数字/chart 校验，`AnalyzeTool` + `SafeFormatter` 用本机数值填充占位符——这两者零改动 |
| 密钥如何安全传递且符合模型接口 | 用标准 `Authorization: Bearer <key>` 头（OpenAI 兼容惯例）；body 只有协议化 prompt，**绝不含账目明细**；不进 URL/query/log/response |
| 端点/模型如何"内置且不暴露" | `GatewayContract` 中编译常量 `MODEL_ENDPOINT`/`MODEL_NAME`；构建期可用 `BuildConfig` 覆盖做部署定制，但助手页不提供任何输入框 |
| 密钥如何"填一次、重启免输、不明文、不进备份" | 复用已在依赖中的 `security-crypto:1.1.0`，新建 `SecretStore` + `KeystoreSecretStore`（`MasterKey` AES256_GCM + `EncryptedSharedPreferences`）；Manifest 已 `allowBackup=false`/`usesCleartextTraffic=false` |
| 3.0.x 账号数据如何清理且不迁移 | 客户端 `LegacyAccountPurger` 首启幂等删除整个旧 prefs 文件 + Prefs 账号镜像字段；agent-server 账号代码全部删除/归档 |
| 任何失败都不能崩 UI、明细绝不出域 | 保留 LiteAgent 本地优先 + `AnalyzeTool` 本地模板兜底；无 key / 网络失败 / 模型错误 / 校验失败一律降级为 `AgentResult.local`，不抛 UI |

#### 1.2 框架与库选型（最小改动）

- **Android（Java 17 / minSdk26 / targetSdk35）**：不引入新框架、新依赖。
  - 网络：`HttpsURLConnection`（`GatewayClient` 内直连），复用现有超时/取消模式。
  - 密钥：`androidx.security:security-crypto:1.1.0`（已在 `app/build.gradle`）。
  - 保留不动：`LiteAgent`/`ToolRegistry`/`LocalMetrics`/`SafeFormatter`（含 3.0.1 正则转义修复）/`MPAndroidChart`/4 Tab/`DbLedgerStore` + SQLite（`DB_VERSION=2`、`category_rules`）。
- **agent-server**：降级为历史归档存根，仅 `app.py` 的 `/health` 保留；不参与 Android 构建/运行/联调。

#### 1.3 架构模式

端侧本地优先（local-first）+ 可选直连模型增强；工具注册表（ToolRegistry）+ 状态机（LiteAgent）；端侧"prompt 白名单化 → 模型占位符输出 → 端侧校验 → 本机数值注入"四段式，保证模型只看到枚举化意图与时间/分类范围，**永远看不到账目明细**。

#### 1.4 关键设计决定（冻结口径落地点）

1. **端点与模型**：`MODEL_ENDPOINT = https://api.deepseek.com/v1/chat/completions`、`MODEL_NAME = deepseek-flash`（编译常量，可在 `BuildConfig` 覆盖；用户 UI 不暴露）。
2. **密钥头**：标准 `Authorization: Bearer <key>`；只在该请求头出现，不进 URL/query/body/log/response。
3. **错误码**：Android 侧保留 `0/40001/40003/42901/50001/50002/50302`（其中 40001 为被零改动工具层引用的本地状态码）；删除 `40002/40101/40102/40103/40301/40401/40901/42201/42202/42902/50301`；**不新增任何错误码**，`SCHEMA_VERSION=1` 不变。
4. **DeepSeek/HTTP 错误映射**：401/403/4xx/5xx/网络异常 → `50001`；连接/读取超时 → `50002`；模型 429 → `42901`；模型输出含数字/未注册占位符/非法 chart → `40003`。全部走本地降级，不抛 UI、不弹原始异常。
5. **待明确事项闭包**（上一版 5 项全部按 team-lead 默认闭包，见第 6 节）：隐私告知沿用现有文案并补充"密钥仅存本机、直连模型、明细不上云"；Keystore 不可用退化为仅本地模式且 App 不崩；升级删除旧 SecurePreferences 文件与 Prefs 账号镜像字段（幂等）；无需保留旧 MasterKey alias；40004 取消。

---

### 2. 文件列表（相对路径）

图例：**[新]** 新增　**[改]** 修改　**[删]** 删除/归档　**[不动]** 明确保持零变更

#### 2.1 Android（`app/src/main`、`app/src/test`）

| 文件 | 动作 | 一句话职责 |
|---|---|---|
| `app/build.gradle` | [改] | `versionCode 5` / `versionName "4.0.0"`；可选 `buildConfigField` 暴露 MODEL_ENDPOINT/MODEL_NAME 供构建期覆盖；`security-crypto:1.1.0` 保留 |
| `java/com/xiaoman/ledger/secret/SecretStore.java` | [新] | 密钥存储接口：`getApiKey/hasApiKey/saveApiKey/clearApiKey/getLocalMask`，明文仅内存瞬时 |
| `java/com/xiaoman/ledger/secret/KeystoreSecretStore.java` | [新] | `MasterKey(AES256_GCM)` + `EncryptedSharedPreferences`（键 AES256_SIV、值 AES256_GCM），pref 名 `xiaoman_secure_secret` |
| `java/com/xiaoman/ledger/secret/LegacyAccountPurger.java` | [新] | 首启幂等删除整个旧 `xiaoman_secure_account` 文件 + Prefs 账号镜像字段 |
| `java/com/xiaoman/ledger/agent/GatewayClient.java` | [改→重写] | 去掉 TokenStore/Bearer 刷新；改为直连 `MODEL_ENDPOINT`，`Authorization: Bearer <key>`，构造白名单 body、解析 OpenAI 响应、错误映射；保留 `isConfigured()`/`cancel()` |
| `java/com/xiaoman/ledger/agent/GatewayContract.java` | [改] | 更新错误码常量集（删账号码、保留 6 个）；加 `MODEL_ENDPOINT`/`MODEL_NAME`/`AUTH_HEADER`/`AUTH_SCHEME`；加 `parseChatCompletion()`/`errorCodeFromHttp()` 新映射；`CLIENT_VERSION` 继续引用 `BuildConfig` |
| `java/com/xiaoman/ledger/data/Prefs.java` | [改] | 删除全部账号镜像字段与方法（email/key_configured/gateway_url/gateway_model）；新增 `isLegacyPurged`/`setLegacyPurged`/`clearLegacyAccountFields`；`gateway_enabled` 语义改为"直连增强开关" |
| `java/com/xiaoman/ledger/ui/AssistantFragment.java` | [改] | 助手页内联密钥控件与隐私流程；`rebuildAgent(new GatewayClient(secretStore))`；三态文案；删除账号入口；UI 标注本地/直连来源 |
| `java/com/xiaoman/ledger/MainActivity.java` | [改] | 移除顶部"账号与密钥"按钮监听与 import |
| `res/layout/fragment_assistant.xml` | [改] | 删 `edit_gateway_url`/`edit_gateway_model`/`button_gateway_apply`/`button_account_assistant`；新增 `edit_llm_key`(textPassword)/`button_key_save`/`button_key_delete`/`text_key_status`；保留 `switch_gateway`/`text_gateway_status`/`button_withdraw`/`button_about` |
| `res/layout/activity_main.xml` | [改] | 删除 `button_account` |
| `res/values/strings.xml` | [改] | 删全部 `account_*` 与 401/409/422 账号错误文案；更新 `assistant_gateway_privacy`/`about_privacy` 为直连口径；新增密钥操作提示文案 |
| `java/com/xiaoman/ledger/ui/AboutDialog.java` | [改] | fallback 文案首行改 4.0.0；隐私摘要改"密钥存本机、直连模型、明细不上云" |
| `res/raw/changelog.md` | [改] | 新增 4.0.0 MAJOR 条目 |
| `CHANGELOG.md`（仓库根） | [改] | 新增 4.0.0 MAJOR 条目 |
| `java/com/xiaoman/ledger/account/TokenStore.java` | [删] | 账号会话接口 |
| `java/com/xiaoman/ledger/account/SecureTokenStore.java` | [删] | 账号令牌存储 |
| `java/com/xiaoman/ledger/account/HttpAccountApi.java` | [删] | 账号 HTTP API |
| `java/com/xiaoman/ledger/account/AccountApi.java` | [删] | 账号 API 定义 |
| `java/com/xiaoman/ledger/account/AccountRepository.java` | [删] | 账号仓储 |
| `java/com/xiaoman/ledger/account/AuthException.java` | [删] | 鉴权异常 |
| `java/com/xiaoman/ledger/ui/AccountDialog.java` | [删] | 账号页 |
| `res/layout/dialog_account.xml` | [删] | 账号页布局 |
| `src/test/java/com/xiaoman/ledger/account/AccountContractTest.java` | [删] | 账号契约单测 |

**明确零改动（[不动]）**：`agent/LiteAgent.java`（仅注释可微调，逻辑不动）、`agent/tools/*`（含 `AnalyzeTool`/`AddTool`/`ChartTool`/`CorrectCategoryTool`/`QueryTool`）、`agent/SafeFormatter.java`、`agent/LocalMetrics.java`、`agent/chart/*`、`collect/*`、`data/Transaction*` + `TransactionDbHelper`（`DB_VERSION=2`）、`ui/OverviewFragment`/`BillsFragment`/`CollectionFragment`、`res/menu/bottom_nav.xml`、`AndroidManifest.xml`（权限/开关已满足）、`app/proguard-rules.pro`。3.0.1 的崩溃修复正则保持原样。

#### 2.2 agent-server（历史归档，非 4.0.0 运行时）

| 文件 | 动作 | 一句话职责 |
|---|---|---|
| `agent-server/app.py` | [改→最小] | 仅保留 FastAPI 实例 + `GET /health`（`{"status":"ok","schema_version":1,"version":"archived"}`）；移除全部 infer/auth/account 路由与中间件 |
| `agent-server/README.md` | [改] | 顶部标注"ARCHIVED — 非 4.0.0 运行时依赖"，删除账号/网关契约文档 |
| `agent-server/routes_auth.py` | [删/归档] | `/v1/auth/*` |
| `agent-server/routes_account.py` | [删/归档] | `/v1/account/*` |
| `agent-server/schemas_account.py` | [删/归档] | 账号 Pydantic 模型 |
| `agent-server/security.py` | [删/归档] | Argon2/JWT |
| `agent-server/crypto.py` | [删/归档] | 信封加密 |
| `agent-server/deps.py` | [删/归档] | Bearer 解析 |
| `agent-server/models.py` | [删/归档] | users/refresh_tokens/user_keys/account_prefs 四表 |
| `agent-server/services.py` | [删/归档] | AuthService/KeyService |
| `agent-server/config.py` | [删/归档] | JWT/KEK/LLM 配置 |
| `agent-server/llm.py`、`responses.py`、`schemas.py`、`secret_header.py` | [删/归档] | 网关链路与校验 |
| `agent-server/database.py`、`graph/*` | [删/归档] | 数据库与图编排 |
| `agent-server/migrations/versions/0001_initial.py` | [删/归档] | 账号四表初始迁移 |
| `agent-server/migrations/versions/0002_drop_account_schema.py` | [删/归档] | 上一版设计的删表迁移（直连方案不再需要） |
| `agent-server/tests/test_auth.py`、`test_keys.py`、`test_api.py`、`test_migration.py`、`test_secret_header.py`、`test_graph.py`、`conftest.py` | [删/归档] | 网关/账号测试 |
| `agent-server/requirements.txt` | [改] | 仅保留 `fastapi`/`uvicorn`，供 `/health` 历史演示；不参与 Android |

> 归档方式：可直接删除，或移入 `agent-server/deprecated/` 并加 README 说明；二选一由工程师按仓库习惯决定，均不影响 4.0.0 运行时。

---

### 3. 数据结构与接口

#### 3.1 类图（Mermaid，与 `docs/class-diagram.mermaid` 同源）

```mermaid
classDiagram
    direction LR

    class SecretStore {
        <<interface>>
        +String getApiKey()
        +boolean hasApiKey()
        +void saveApiKey(String apiKey)
        +void clearApiKey()
        +String getLocalMask()
    }
    class KeystoreSecretStore {
        -SharedPreferences encryptedPrefs
        -String PREF_NAME = "xiaoman_secure_secret"
        -String KEY_API_KEY = "llm_api_key"
        +KeystoreSecretStore(Context ctx)
        +String getApiKey()
        +boolean hasApiKey()
        +void saveApiKey(String apiKey)
        +void clearApiKey()
        +String getLocalMask()
        -MasterKey buildMasterKey()$
    }
    class LegacyAccountPurger {
        -Context ctx
        +LegacyAccountPurger(Context ctx)
        +void purgeIfNeeded()
        -void deleteLegacySecureAccountPrefsFile()
        -void removePrefsAccountMirrors()
        -void markPurged()
    }
    SecretStore <|.. KeystoreSecretStore : implements
    KeystoreSecretStore ..> LegacyAccountPurger : first-launch cleanup

    class GatewayClient {
        -String endpointUrl
        -String model
        -SecretStore secretStore
        -volatile HttpsURLConnection activeConnection
        +GatewayClient(SecretStore secretStore)
        +GatewayClient(String endpointUrl, String model, SecretStore secretStore)
        +boolean isConfigured()
        +InferResponse infer(InferRequest request)
        #InferResponse sendOnce(String apiKey, InferRequest request)$
        +void cancel()
    }
    class GatewayContract {
        <<utility>>
        +String CLIENT_VERSION = BuildConfig.VERSION_NAME
        +String MODEL_ENDPOINT = "https://api.deepseek.com/v1/chat/completions"
        +String MODEL_NAME = "deepseek-flash"
        +String AUTH_HEADER = "Authorization"
        +String AUTH_SCHEME = "Bearer "
        +InferRequest from(AgentState state, String requestId)$
        +InferResponse parseChatCompletion(String json, String requestId)$
        +String errorCodeFromHttp(int status)$
    }
    class InferRequest { +String toJson() }
    class InferResponse {
        +boolean isSuccess()
        +String getErrorCode()
        +Data getData()
    }
    GatewayClient --> SecretStore : reads api key per request
    GatewayClient --> GatewayContract : build body / parse OpenAI response
    GatewayContract *-- InferRequest
    GatewayContract *-- InferResponse
    note for GatewayClient "Direct HTTPS to MODEL_ENDPOINT with Authorization: Bearer <key>. No FastAPI hop. Ledger details never in body."

    class Prefs {
        -SharedPreferences prefs
        +boolean isGatewayEnabled()
        +void setGatewayEnabled(boolean value)
        +void clearLegacyAccountFields()
        +boolean isLegacyPurged()
        +void setLegacyPurged(boolean value)
    }
    class AgentContext {
        -GatewayClient gateway
        -boolean gatewayEnabled
        +GatewayClient getGateway()
        +boolean isGatewayEnabled()
    }
    class LiteAgent {
        +AgentResult submit(String text)
        +AgentResult confirm(Double amount, String category)
        +void cancel()
        +void withdraw()
    }
    class AnalyzeTool { +AgentResult run(AgentState state, AgentContext context) }
    class AssistantFragment {
        -SecretStore secretStore
        -GatewayClient gateway
        -LiteAgent agent
        +void onApiKeySaved(String key)
        +void onApiKeyDeleted()
        +void requestGatewayConsent()
        +void refreshData()
        -void rebuildAgent()
    }
    AssistantFragment --> SecretStore
    AssistantFragment --> GatewayClient : creates with secretStore
    AssistantFragment --> LiteAgent
    LiteAgent --> AgentContext
    AgentContext --> GatewayClient
    LiteAgent --> AnalyzeTool
    AnalyzeTool ..> SecretStore : hasApiKey() gate before network
    note for AssistantFragment "Inline key controls: edit_llm_key / button_key_save / button_key_delete / text_key_status. Key never in Prefs or logs."

    class ArchivedHealthApp {
        <<module : agent-server/app.py>>
        +dict health()$
    }
    note for ArchivedHealthApp "Only /health remains for historical demo. No infer/auth/account routes."

    class DeepSeek {
        <<external>>
        +String POST /v1/chat/completions
    }
    GatewayClient ..> DeepSeek : HTTPS + Bearer key + whitelisted prompt
    DeepSeek ..> GatewayClient : choices[0].message.content (JSON)
```

#### 3.2 `SecretStore` 接口（Android，新增）

```java
public interface SecretStore {
    String getApiKey();             // 明文仅内存瞬时；调用方用完即弃，禁止缓存/打印
    boolean hasApiKey();            // 冷启动恢复判断，不暴露明文
    void saveApiKey(String apiKey); // 加密写入 Keystore 支撑的 EncryptedSharedPreferences
    void clearApiKey();             // 删除密钥 = 清 Keystore + 置空，之后零网络请求
    String getLocalMask();          // 仅本地 UI："****"+后4位；不落盘/不回显/不进日志
}
```

`KeystoreSecretStore` 实现要点：
- `MasterKey.Builder(ctx).setKeyScheme(AES256_GCM).build()`；
- `EncryptedSharedPreferences.create(ctx, "xiaoman_secure_secret", masterKey, AES256_SIV, AES256_GCM)`；
- 构造失败（Keystore 不可用）→ 内部退化为"无密钥"空实现（`hasApiKey()==false`），**App 仅本地模式、不崩溃**（冻结口径 4）。

#### 3.3 `GatewayClient` 新构造与直连 infer 流程

```java
public GatewayClient(SecretStore secretStore);                        // 使用 GatewayContract 内置端点/模型
public GatewayClient(String endpointUrl, String model, SecretStore secretStore); // 测试/构建覆盖
public boolean isConfigured();                                        // https + 端点非空
public InferResponse infer(InferRequest request);                     // 单请求，无刷新重试
protected InferResponse sendOnce(String apiKey, InferRequest request);
public void cancel();                                                 // disconnect 中止在途
```

`infer` 流程：
1. `!isConfigured()` → `failure(ERR_LLM_ERROR /* 50001 */, "endpoint not configured")`；
2. `apiKey = secretStore.getApiKey()`；空 → `failure(ERR_KEY_NOT_CONFIGURED /* 50302 */)`；
3. `sendOnce(apiKey, request)`：
   - `HttpsURLConnection` POST `MODEL_ENDPOINT`；
   - 头：`Authorization: Bearer <apiKey>`、`Content-Type: application/json; charset=utf-8`、`Accept: application/json`；
   - body：OpenAI 兼容 JSON（见 3.4），由 `GatewayContract` 从 `InferRequest` 的白名单槽位构造；
4. HTTP 非 2xx → `errorCodeFromHttp(status)`；异常 → `ERR_TIMEOUT(50002)` / `ERR_LLM_ERROR(50001)`；
5. HTTP 200 → 读取 `choices[0].message.content` 字符串 → `GatewayContract.parseChatCompletion(content, requestId)`；
6. 校验失败（数字/未注册占位符/非法 chart_config）→ `failure(40003)`；成功 → `InferResponse.success(Data)`；
7. 全部包络返回，**不抛 UI**；完全移除 `TokenStore`/`TokenRefresher`/`TransientTokenStore`/401 刷新分支。

#### 3.4 直连请求 / 响应契约

**请求（发往 DeepSeek，标准 OpenAI Chat Completions）**
```http
POST https://api.deepseek.com/v1/chat/completions
Authorization: Bearer <用户密钥>
Content-Type: application/json; charset=utf-8

{
  "model": "deepseek-flash",
  "messages": [
    {"role": "system", "content": "<端侧 SYSTEM_PROMPT：只输出 JSON(narrative/metrics/advice/chart_config)；narrative/advice 禁止阿拉伯数字，只能用占位符 trend_direction|top_category|top_category_pct|top_category_share|dominant_category|peak_month；metrics 必须是占位符子集；chart_config 仅枚举字段，禁止金额/数值/明细>"},
    {"role": "user", "content": "intent=ANALYSIS\nslots={period=LAST_6M, type=expense, category=ALL, metric=TREND, chart_type=line, dimension=month, aggregation=sum}"}
  ],
  "temperature": 0.2,
  "stream": false
}
```
> body 只含**枚举化意图 + 白名单槽位 + 占位符指令**；无 `amount`/`merchant`/`note`/`raw_text`/`transactions`，无账目明细，无密钥。
>
> **序列化层硬拦截（发布门禁，直连架构下隐私关键）**：直连后服务端三层白名单防线（`_reject_details`/`extra=forbid`/`guard_output`）已不存在，`GatewayContract` 的 body 构造是**唯一出域关口**，必须做硬拦截而非"不主动填"：
> 1. `InferRequest.putSlot()` 仅接受 `SlotKeys.isAllowed()` 的键，禁字段**在入口即拒**（不静默留存）；`getSerializedSlots()` 序列化时二次白名单过滤。
> 2. 构造 OpenAI `messages[].content` 时只从 `getSerializedSlots()` 取值，不读取 `state` 的原始槽位/`rawText`/`localRawText`。
> 3. 端侧输出校验（`parseChatCompletion` 的数字/未注册占位符/非法 chart 三类）与 `AnalyzeTool`/`SafeFormatter` 构成另两道端侧防线；三道全在 App 内，模型端无兜底。
> 4. 任何禁字段若出现在 body（含被伪装进 user content 字符串）视为 P0 缺陷，QA 抓包门禁必须拦截。

**响应（DeepSeek 返回，端侧只取 content）**
```json
{"choices":[{"message":{"role":"assistant",
  "content":"{\"narrative\":\"近半年支出{{trend_direction}}，最大类别为{{top_category}}。\",\"metrics\":[\"trend_direction\",\"top_category\"],\"advice\":[\"给{{top_category}}设一个月度上限\"],\"chart_config\":{\"type\":\"line\",\"dimension\":\"month\",\"aggregation\":\"sum\",\"metric\":\"expense\",\"period\":\"LAST_6M\",\"title_key\":\"trend_6m\",\"limit\":6}}"},
  "finish_reason":"stop"}]}
```
> `parseChatCompletion()` 解析 content（可能是带转义的 JSON 字符串，需正确处理两层 JSON），复用原 `InferResponse.parse()` 的占位符/chart 严格校验逻辑；`AnalyzeTool` 用 `SafeFormatter` + `LocalMetrics` 注入本机数值后展示，链路零改动。

#### 3.5 错误码总表（Android `GatewayContract`，端侧本地状态码）

| 码 | 常量 | 语义 | 状态 |
|---|---|---|---|
| `0` | `ERR_OK` | 成功 | 保留 |
| `40001` | `ERR_INVALID_REQUEST` | 本地请求/意图无效（工具层依赖） | 保留（零改动依赖） |
| `40003` | `ERR_WHITELIST_VIOLATION` | 白名单违规（输出含数字/未注册占位符/非法 chart） | 保留 |
| `42901` | `ERR_RATE_LIMITED` | 模型返回 429/限流 | 保留 |
| `50001` | `ERR_LLM_ERROR` | 模型/网络错误（含 401/403/4xx/5xx） | 保留 |
| `50002` | `ERR_TIMEOUT` | 连接/读取超时 | 保留 |
| `50302` | `ERR_KEY_NOT_CONFIGURED` | 未配置密钥 | 保留 |
| ~~40002/40101/40102/40103/40301/40401/40901/42201/42202/42902/50301~~ | — | 网关/账号语义 | **移除** |
| ~~40004~~ | — | 版本不兼容 | **取消，不新增** |

> 关键核对：零改动文件 `LiteAgent`/`SafeFormatter`/`AddTool`/`CorrectCategoryTool`/`AnalyzeTool`/`AgentResult` 引用 `ERR_OK(0)`/`ERR_INVALID_REQUEST(40001)`/`ERR_WHITELIST_VIOLATION(40003)`/`ERR_LLM_ERROR(50001)`，这些必须保留以保证编译通过。被删常量仅在待改的 `GatewayClient`/`GatewayContractTest` 与待删账号代码中引用。

**DeepSeek/HTTP → 本地状态码映射（`errorCodeFromHttp`）**
- `429` → `42901`；`401/403/404/4xx` → `50001`；`5xx` → `50001`；其他 → `50001`；连接/读取超时（异常名含 Timeout）→ `50002`。
- 输出校验失败 → `40003`；无密钥 → `50302`；未配置端点 → `50001`。
- 所有失败 = 本地降级 + UI 标注，**不弹原始异常/堆栈**。

#### 3.6 幂等清理与 3.0.x 数据处理

- `LegacyAccountPurger.purgeIfNeeded()`：用 Prefs 布尔标记 `legacy_purged_v4` 保证幂等；首启删除整个 `xiaoman_secure_account` EncryptedSharedPreferences 文件（含其旧 MasterKey alias，无需单独保留）+ `Prefs` 中 `account_email_hint`/`account_key_configured`/`gateway_base_url`/`gateway_model` 镜像字段。
- 不迁移任何 3.0.x 账号数据；agent-server 四表删除/归档。
- 旧客户端连 4.0.0：无账号/无网关路由概念；新版 App 不再访问本机后端，故无兼容契约问题。

---

### 4. 程序调用流程（Mermaid 时序图，与 `docs/sequence-diagram.mermaid` 同源）

**场景 1：首次填密钥 → 同意隐私告知 → 自动开启（App 直连）**

```mermaid
sequenceDiagram
    autonumber
    actor U as 用户
    participant AF as AssistantFragment
    participant SS as KeystoreSecretStore
    participant PR as Prefs
    participant GC as GatewayClient
    U->>AF: 在 edit_llm_key 粘贴 API Key，点 button_key_save
    AF->>AF: 弹隐私告知（密钥仅存本机/直连模型/明细不上云）
    U->>AF: 点击「同意并开启」
    AF->>SS: saveApiKey(key)
    SS->>SS: MasterKey(AES256_GCM) + EncryptedSharedPreferences 加密落盘
    SS-->>AF: 保存成功（内存 key 变量即弃）
    AF->>AF: 清空 edit_llm_key，text_key_status 显示本地掩码
    AF->>PR: setGatewayEnabled(true)
    AF->>GC: rebuildAgent(new GatewayClient(secretStore))
    AF->>AF: refreshData() → 三态文案「AI 增强已开启（可随时关闭）」
    Note over AF,GC: 无需启动电脑后端即可联网；账目明细仍只在本机
```

**场景 2：冷启动恢复密钥**

```mermaid
sequenceDiagram
    autonumber
    actor U as 用户
    participant AF as AssistantFragment
    participant SS as KeystoreSecretStore
    participant PR as Prefs
    participant GC as GatewayClient
    U->>AF: 冷启动 App / 打开助手 Tab
    AF->>SS: hasApiKey()
    SS-->>AF: true（Keystore 恢复，用户无需重输）
    AF->>PR: isGatewayEnabled()
    PR-->>AF: true / false
    AF->>GC: new GatewayClient(secretStore)（内置端点/模型为编译常量）
    AF->>AF: rebuildAgent + refreshData() → 对应三态文案
    Note over AF: 掩码可见但明文不可见；关闭开关无需再次输入密钥
```

**场景 3：删除密钥 → 立即断网 → 完全本地**

```mermaid
sequenceDiagram
    autonumber
    actor U as 用户
    participant AF as AssistantFragment
    participant AG as LiteAgent
    participant GC as GatewayClient
    participant SS as KeystoreSecretStore
    participant PR as Prefs
    U->>AF: 点 button_key_delete → 二次确认
    U->>AF: 确认删除
    AF->>AG: cancel()
    AG->>GC: cancel() → disconnect() 中止在途请求
    AF->>SS: clearApiKey() → 清空 Keystore 条目
    SS-->>AF: cleared
    AF->>PR: setGatewayEnabled(false)
    AF->>GC: rebuildAgent(new GatewayClient(...), enabled=false)
    AF->>AF: refreshData() →「完全本地 · 未配置密钥」
    Note over AG,GC: 之后所有提问走本地模板，零网络请求
```

**场景 4：未填密钥 / 失败 / 模型错误 → 本地降级并 UI 标注**

```mermaid
sequenceDiagram
    autonumber
    actor U as 用户
    participant AF as AssistantFragment
    participant AG as LiteAgent
    participant AT as AnalyzeTool
    participant GC as GatewayClient
    U->>AF: 提问「近半年趋势怎么样」
    AF->>AG: submit(text)（后台单线程）
    AG->>AG: Nlu.parse + 工具编排（全部本地）
    AG->>AT: run(state, context)
    AT->>AT: 本地模板先算好 fallback
    AT->>GC: isConfigured() / secretStore.hasApiKey()
    alt 未填密钥 / 开关关闭
        GC-->>AT: false
        AT-->>AG: AgentResult.local(fallback, 50302)
    else 已开启但网络/模型失败
        AT->>GC: infer(request)
        GC-->>AT: InferResponse.failure(50001/50002/42901/40003)
        AT-->>AG: AgentResult.local(fallback, errorCode)
    end
    AG-->>AF: AgentResult（本地，不抛异常）
    AF->>AF: 显示本地解读 +「本地解读」标注 + 本地图表
    Note over AF: 无原始异常/堆栈、无崩溃；助手页与 4 Tab 正常
```

**场景 5：端到端 —— App 直连 DeepSeek（无 FastAPI 跳）**

```mermaid
sequenceDiagram
    autonumber
    participant AT as AnalyzeTool
    participant GC as Android GatewayClient
    participant SS as KeystoreSecretStore
    participant GC2 as GatewayContract
    participant DS as api.deepseek.com/v1/chat/completions
    AT->>GC: infer(InferRequest.from(state))
    GC->>SS: getApiKey()
    SS-->>GC: apiKey（内存）
    GC->>GC2: build body（intent + 白名单 slots + 占位符指令；无账目明细）
    GC->>DS: POST HTTPS，Authorization: Bearer <key>
    alt HTTP 401/403/4xx/5xx 或超时
        DS-->>GC: 错误状态
        GC->>GC2: errorCodeFromHttp → 50001/50002/42901
        GC-->>AT: failure（本地降级）
    else HTTP 200
        DS-->>GC: choices[0].message.content（JSON 字符串）
        GC->>GC2: parseChatCompletion(content)
        alt 含数字/未注册占位符/非法 chart_config
            GC2-->>GC: failure(40003)
            GC-->>AT: failure（本地降级）
        else 通过校验
            GC2-->>GC: InferResponse success(Data)
            GC-->>AT: success → SafeFormatter 用本机数值注入占位符
        end
    end
    Note over GC,DS: 密钥只在 Authorization 头；不进 URL/body/log；无账号、无常驻数据库
```

**场景 6：3.0.x 升级首启幂等清理**

```mermaid
sequenceDiagram
    autonumber
    participant AF as AssistantFragment
    participant LP as LegacyAccountPurger
    participant PR as Prefs
    participant FS as 文件系统/Keystore
    AF->>LP: purgeIfNeeded()（首启）
    LP->>PR: isLegacyPurged()
    alt 已清理
        PR-->>LP: true → 直接返回（幂等）
    else 未清理
        LP->>FS: 删除整个 xiaoman_secure_account 文件
        LP->>PR: clearLegacyAccountFields()（账号镜像字段）
        LP->>PR: setLegacyPurged(true)
        Note over LP: 不迁移旧账号数据；旧 MasterKey alias 随文件删除一并失效
    end
```

---

### 5. 隐私与安全

#### 5.1 上云字段 vs 绝不上云字段

- **允许出域（仅此一类）**：`model`（编译常量）、`system prompt`（占位符指令）、`intent`（枚举）、白名单槽位 `period/type/category/metric/chart_type/dimension/aggregation/locale`、以及模型返回的占位符文本与协议枚举 `chart_config`。
- **绝不出域**：`amount`、`merchant`、`note`、`timestamp`、`exact_date`、`source_key`、`account`、`raw_text`、`free_text`、`bill`、`transactions`（沿用 `FORBIDDEN_FIELDS` 语义），以及任何账目明细、短信/通知原文、SQLite 行、用户身份信息。端侧 `InferRequest` 对禁字段做**序列化层硬拦截**（入口拒 + 序列化二次过滤，见 3.4 节），body 无密钥——直连架构下端侧是唯一出域关口，无服务端兜底。
- **密钥**：只在 `Authorization: Bearer` 头出现，不进 URL/query/body/log/response；服务端（DeepSeek）仅用于鉴权调用，App 侧不落库、不记日志、不回显。

#### 5.2 密钥传输 / 保存 / 清除

| 环节 | 措施 |
|---|---|
| 传输 | 仅 `Authorization: Bearer` 头；`usesCleartextTraffic=false` + `isConfigured()` 校验 https；端点硬编码 https |
| 保存 | `MasterKey(AES256_GCM)` 包裹的 `EncryptedSharedPreferences`（文件名 `xiaoman_secure_secret`，键 AES256_SIV、值 AES256_GCM）；`allowBackup=false` → 不进备份；明文不写普通 `Prefs`/SQLite |
| 显示 | 保存后立即 `edit_llm_key.setText("")`；仅本地掩码 `****后4位`；任何 UI/日志/响应不出现完整密钥 |
| 清除 | `clearApiKey()` 清 Keystore 条目 + 关开关 + `cancel()` 中止在途 + 重建 agent；之后 `hasApiKey()==false`，`AnalyzeTool` 网络分支不可达，零网络请求 |

#### 5.3 日志脱敏

- 客户端：`GatewayClient` catch 只返回异常类名映射的状态码，不打印 key/body/响应原文；`SecretStore` 不提供明文 toString。
- 服务端归档：`/health` 无请求体、无密钥概念。
- 所有失败提示按 `errorCode` 映射友好文案，不弹原始异常/堆栈。

#### 5.4 3.0.x 数据清理（不迁移）

- 客户端 `LegacyAccountPurger` 首启幂等：删除整个 `xiaoman_secure_account` 文件 + Prefs 账号镜像字段；用 `legacy_purged_v4` 标记防重复；不迁移旧账号数据。
- agent-server 账号四表与 auth/keys 代码删除/归档；无 Alembic 0002 迁移（直连方案不需要）。
- Keystore 不可用时退化为仅本地模式，App 不崩（冻结口径 4）。

---

### 6. Anything UNCLEAR —— 待明确事项（全部按 team-lead 默认值闭包，无阻塞）

| # | 事项 | 闭包结论（默认值） |
|---|---|---|
| ① | 隐私告知文案 | 沿用现有 `assistant_gateway_privacy` 并补充"密钥仅存本机、直连模型、明细不上云"；`about_privacy` 同步 |
| ② | Keystore 不可用 | 退化为仅本地模式（`hasApiKey()==false`），App 不崩 |
| ③ | 3.0.x 账号数据 | 升级即删：删除旧 `xiaoman_secure_account` 文件与 Prefs 账号镜像字段，幂等；不迁移 |
| ④ | 旧 MasterKey alias | 无需保留，随删除整个旧 prefs 文件一并失效 |
| ⑤ | 40004 / 错误码新增 | 取消 40004，不新增任何错误码，`SCHEMA_VERSION=1` 不变 |

---

## Part B　任务分解

### 7. 依赖包变化

**Android（`app/build.gradle`）**：零新增、零删除。保留 `androidx.security:security-crypto:1.1.0`、MPAndroidChart、Material、AppCompat、Fragment 等全部现有依赖；MPAndroidChart/图表/SQLite 零变更。

**agent-server（归档）**：`requirements.txt` 收缩为仅 `fastapi`/`uvicorn`（供 `/health` 历史演示）；删除 argon2-cffi/PyJWT/cryptography/email-validator/langgraph/langchain-openai/SQLAlchemy/alembic 等全部运行时依赖。不参与 Android 构建/运行/联调。

### 8. 任务列表（按依赖排序，≤5 个，T01 为基础设施）

#### T01　项目基础设施、版本出口与隐私文案　[P0]　依赖：无
- **源文件**：`app/build.gradle`、`CHANGELOG.md`、`app/src/main/res/raw/changelog.md`、`app/src/main/java/com/xiaoman/ledger/ui/AboutDialog.java`、`app/src/main/res/values/strings.xml`
- **内容**：版本 4.0.0 / versionCode 5 与 **4 处出口**一致（见共享知识）；`buildConfigField` 可选暴露 MODEL_ENDPOINT/MODEL_NAME；strings 删除全部 `account_*` 与账号错误文案，落隐私告知/操作提示/三态文案。

#### T02　密钥存储层 + 3.0.x 幂等清理　[P0]　依赖：T01
- **源文件**：`secret/SecretStore.java`[新]、`secret/KeystoreSecretStore.java`[新]、`secret/LegacyAccountPurger.java`[新]、`data/Prefs.java`、`src/test/.../secret/SecretStoreTest.java`[新]
- **内容**：Keystore 加密存储（pref 名 `xiaoman_secure_secret`）；Keystore 不可用退化仅本地；首启幂等删除旧 `xiaoman_secure_account` 文件与 Prefs 账号镜像字段；Prefs 去账号字段、加 `legacy_purged_v4`。

#### T03　直连模型客户端与契约重写　[P0]　依赖：T01、T02
- **源文件**：`agent/GatewayClient.java`[重写]、`agent/GatewayContract.java`[改]、`src/test/.../agent/GatewayContractTest.java`[改]、`src/test/.../agent/GatewayClientDirectTest.java`[新]
- **内容**：去 TokenStore/Bearer 刷新；直连 `MODEL_ENDPOINT`，`Authorization: Bearer <key>`；构造白名单 body（无账目明细）；解析 `choices[0].message.content` 并做占位符/chart 校验；错误码收敛为 6 个 + DeepSeek/HTTP 映射；删除账号码与 40002/50301；`CLIENT_VERSION` 保持引用 `BuildConfig`。

#### T04　UI 去账号化 + 助手页集成　[P0]　依赖：T02、T03
- **源文件**：`ui/AssistantFragment.java`、`MainActivity.java`、`res/layout/fragment_assistant.xml`、`res/layout/activity_main.xml`；删除 `ui/AccountDialog.java`、`res/layout/dialog_account.xml`、`src/test/.../account/AccountContractTest.java`
- **内容**：助手页内联密钥控件（`edit_llm_key`/`button_key_save`/`button_key_delete`/`text_key_status`）+ 隐私告知（`MaterialAlertDialogBuilder`）+ 保存即开启/拒绝不保存；三态文案；删除密钥=清 Keystore+关开关+中止+重建+回完全本地；UI 标注本地/直连来源；4 Tab/助手页不崩。

#### T05　agent-server 归档 + 全量回归与 QA 交付　[P1]　依赖：T01（归档部分可与 T02/T03/T04 并行）
- **源文件**：`agent-server/app.py`[最小]、`README.md`[归档说明]、`requirements.txt`[收缩]；删除/归档 `routes_auth.py`/`routes_account.py`/`schemas_account.py`/`security.py`/`crypto.py`/`deps.py`/`models.py`/`services.py`/`config.py`/`llm.py`/`responses.py`/`schemas.py`/`database.py`/`graph/*`/`migrations/*`/`tests/*`；产出 QA 回归清单
- **内容**：agent-server 收缩为最小 `/health` 历史存根；账号代码清零；执行第 8.1 节 QA 清单（含设备实测）。

#### 8.1 QA 回归清单（交付给 QA）

1. **账号代码清零**：全局搜 `account.` 包/`TokenStore`/`/v1/auth`/`/v1/account`/JWT/Argon2/APP_MASTER_KEY → 0 命中（归档目录除外）。
2. **只填密钥即可联网 + 模型 ID 冒烟（关键）**：设备断开机器的 FastAPI 后端（或确认未启动），App 内填真实 key → 提问 → 走直连解读（UI 标注"直连/网关解读"），抓包可见请求直达 `api.deepseek.com`，无任何本机后端地址。**同一次冒烟顺带确认端点路径**：当前设计用 `https://api.deepseek.com/v1/chat/completions`，而官方 base URL 为 `https://api.deepseek.com`（OpenAI 兼容 `/v1` 前缀通常可用）；若真机该路径全量降级，工程师改用官方 base URL 拼接 `/chat/completions`，并用 `BuildConfig` 覆盖常量，避免上线后全量降级。`deepseek-flash` 模型 ID 已核对官方有效且支持 Json Output，非风险项。
3. **设备实测助手页不崩溃（关键）**：真机冷启动点「助手」Tab、发送、确认、改分类、画图、删除密钥后再进助手页，均无崩溃；40 项 Android 单测全绿（含 3.0.1 正则修复）。
4. **密钥不落盘/不进日志/不回显**：普通 Prefs/SQLite/Logcat 无 key；`EncryptedSharedPreferences` 为密文；`adb backup` 无密钥；所有响应无 key 与掩码。
5. **删除即断网**：删 key 后抓包 → 0 个 `api.deepseek.com` 请求；在途请求被 `cancel()` 中止；状态回「完全本地 · 未配置密钥」。
6. **冷启动恢复**：填一次 → 杀进程重启 → `hasApiKey()==true`、无需重输；关开关不删密钥。
7. **保存即开启/拒绝保持本地**：同意后开关打开；拒绝则密钥不保存、保持完全本地。
8. **错误映射与降级**：无 key→50302；超时→50002；401/429/5xx→50001/42901；输出含数字→40003；均显示本地解读 + 标注，无原始异常/堆栈。
9. **明细绝不出域**：抓包 body 仅 `model`/`messages`(system+白名单 slots)/`temperature`/`stream`，无金额/商户/备注/原文/明细/用户身份。
10. **白名单不被突破（发布门禁）**：伪造含 `amount/merchant/raw_text/transactions` 的槽位，验证 `InferRequest.putSlot()` 入口即拒且 `getSerializedSlots()` 二次过滤，抓包 body 中**零出现**（含伪装进 user content 字符串的情况）；模型输出未注册占位符或数字 → 40003 降级。此项为直连架构核心隐私门禁，不通过不得发布。
11. **幂等清理**：3.0.x 数据设备升级 → 旧 prefs 文件与账号镜像字段消失，二次启动无异常；Keystore 不可用机型仅本地模式不崩。
12. **版本出口**：4 处（build.gradle、根 CHANGELOG、res/raw/changelog、AboutDialog fallback）均为 4.0.0；agent-server 不再联动；`GatewayContract.CLIENT_VERSION` 取自 `BuildConfig`。

### 9. 共享知识（工程师必读）

- **链路**：App →(HTTPS + `Authorization: Bearer <key>`)→ `https://api.deepseek.com/v1/chat/completions`，模型 `deepseek-flash`（编译常量，UI 不暴露）。**无任何本机后端**。
- **body 白名单 + 硬拦截**：`model`/`messages`(system 占位符指令 + user 枚举 intent&slots)/`temperature`/`stream`；禁 `amount`/`merchant`/`note`/`raw_text`/`transactions` 与账目明细；无密钥字段。直连下端侧是唯一出域关口：`putSlot()` 入口拒禁字段 + `getSerializedSlots()` 序列化二次过滤，不可只"不主动填"。
- **错误码（不新增）**：`0/40001/40003/42901/50001/50002/50302`；删 `40002/40101/40102/40103/40301/40401/40901/42201/42202/42902/50301`；取消 40004；`SCHEMA_VERSION=1`。DeepSeek/HTTP 错误统一映射为本地降级，不抛 UI。
- **三处必须保留常量**：`ERR_OK`/`ERR_INVALID_REQUEST`/`ERR_WHITELIST_VIOLATION`/`ERR_LLM_ERROR` 被零改动工具层引用，删除会导致编译失败。
- **版本出口（最终 4 处，不再联动 agent-server）**：① `app/build.gradle`（4.0.0 / versionCode 5）；② `CHANGELOG.md`（根）；③ `app/src/main/res/raw/changelog.md`；④ `app/src/main/java/com/xiaoman/ledger/ui/AboutDialog.java` fallback。`GatewayContract.CLIENT_VERSION` 自动跟随 `BuildConfig.VERSION_NAME`，不算独立出口。
- **助手页 UI 元素**：新增 `edit_llm_key`(textPassword)/`button_key_save`/`button_key_delete`/`text_key_status`；删除 `edit_gateway_url`/`edit_gateway_model`/`button_gateway_apply`/`button_account_assistant`；保留 `switch_gateway`/`text_gateway_status`/`button_withdraw`/`button_about`。
- **三态文案**：`完全本地 · 未配置密钥` / `AI 增强已开启（可随时关闭）` / `已配置密钥 · 增强关闭 · 账目明细绝不上云`。旧"未登录/已登录但未配置密钥"两态删除。
- **隐私告知 `assistant_gateway_privacy`**：沿用现有文案 + 补充"密钥仅存本机、直连模型、明细不上云"；`about_privacy` 同步。
- **操作提示**：空密钥「请先粘贴 API Key」；保存成功「密钥已保存；本机加密存储，可随时删除。」；删除二次确认「删除后本机密钥不可恢复，且立即停止联网。是否继续？」；删除成功「密钥已删除；已停止联网，账目仍只在本机。」；未填却开启「请先填写 API Key 再开启 AI 增强。」降级不弹原始异常/堆栈。
- **密钥生命周期**：`getApiKey()` 明文仅内存瞬时；保存后立即清输入框；掩码仅本地；删 key = 清 Keystore + 关开关 + `cancel()` + 重建 agent + 回完全本地。
- **测试基线**：Android `@Test` 40 项全绿（含 3.0.1 正则修复）；agent-server 测试随归档移除，不再要求 35 项。

### 10. 任务依赖图

```mermaid
graph LR
    T01[T01 基础设施+版本+文案] --> T02[T02 密钥存储+幂等清理]
    T01 --> T03[T03 直连客户端+契约重写]
    T02 --> T03
    T03 --> T04[T04 UI去账号+集成]
    T02 --> T04
    T01 --> T05[T05 agent-server归档+QA回归]
    T04 --> T05
    classDef p0 fill:#315D49,color:#fff,stroke:#233f34;
    classDef p1 fill:#EAA276,color:#3a2410,stroke:#c9834f;
    class T01,T02,T03,T04 p0;
    class T05 p1;
```

> 并行建议：T02（密钥存储）可与 T03 的非密钥部分并行准备；T05 的 agent-server 归档可与 T02/T03/T04 并行，最终 QA 回归在 T04 完成后统一执行。
