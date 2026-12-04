# 小满记账 · Mastra 云沙箱智能体可行性评估

## 结论

技术上可行，但必须明确三件事的分工：

1. **模型 API 负责推理**：DeepSeek、通义千问等 OpenAI 兼容接口接收消息并返回文本/工具调用，它是"大脑"。
2. **Mastra 负责智能体编排**：Agent、Workflow、Memory、Tool、MCP、可观测性都在 Mastra 框架内，Server 自动把它们暴露为 REST 端点。
3. **云沙箱只是运行 Mastra Server 的临时计算环境**：E2B / Daytona / Vercel Sandbox 提供公网 URL、可设置超时、会过期。**它不是正式后端**。

因此准确说法是：把智能体部署在 Mastra 云沙箱里做预览/验证，推理仍然走模型 API；正式使用应换成 Mastra Cloud 托管或自托管 Node 服务。

## 1. 能力边界

| 组件 | 提供什么 | 不提供什么 |
| --- | --- | --- |
| Mastra 框架（`@mastra/core`） | Agent、Workflow、Memory、Tool、MCP、模型路由、Traces/Metrics/Evals | 不自带大模型，必须配置模型服务商 |
| Mastra Server | 自动 REST API、OpenAPI/Swagger、流式响应、默认脱敏系统提示词与密钥 | 不负责长期托管（除非用 Cloud） |
| 云沙箱（E2B/Daytona/Vercel） | 临时运行整个 Server + Studio，返回公网 URL，重复部署复用沙箱 | 生命周期有限，到期销毁，无持久业务数据保证 |
| 模型 API（DeepSeek/Qwen/OpenAI 兼容） | 语言理解、推理、Function Calling | 不知道小满记账的账本长什么样，工具由应用侧定义 |

## 2. 推荐架构

- **客户端**（Android / Web 原型）通过 HTTPS 调用 Mastra Server 的 `/api/agents/<id>/generate|stream`。
- **云端 Mastra Agent** 读取提示词、会话记忆、决定调用哪个工具，把对话发给模型 API 做推理。
- **账本数据**默认留在设备端：用 Mastra 的 `clientTools` 在客户端执行只读工具，只把工具结果回传云端，避免整本账本上云。
- **模型密钥**放在服务端环境变量，客户端不再持有 API Key。

这条路径同时解决当前 README 里记录的两个痛点：网页原型无法安全接模型、Android 客户端不适合公开分发密钥。

## 3. 与现状的映射

| 小满记账现状 | 迁移到 Mastra 后 |
| --- | --- |
| 11 个本地 Function Calling 工具（月度汇总、分类、检索、趋势、预算等） | 定义为 Mastra `createTool`，可先作为 `clientTools` 在设备端执行 |
| 最近 20 条会话、长期偏好记忆 | Mastra Memory 的 `thread` / `resource`，可设置保留策略 |
| API Key 存在 Android Keystore | 上移到服务端 env，客户端只持有自己的用户身份 |
| 服务商切换（DeepSeek / 通义 / 自定义） | Mastra 模型路由，按请求上下文动态选模型 |
| 图表指标本地计算 | 保持不变，工具返回结构化数据，模型只做解读 |

## 4. 两种数据方案

**方案 A：客户端工具（推荐，符合当前隐私承诺）**

账本留在 Android SQLite 或浏览器 localStorage，工具在设备端执行，云端只看到脱敏后的聚合结果。缺点是 Android 端要实现 Mastra 的客户端工具协议，比现在的 OkHttp 直连复杂。

**方案 B：云端账本库**

账本同步到云数据库，工具在服务端执行。开发简单、可做多端同步，但会改变"正式账本默认保存在本机"的承诺，需要用户明确授权、端到端加密和合规审查，不建议一步到位。

## 5. 落地步骤

1. 建最小 Mastra 项目：`npm install @mastra/core @mastra/deployer-sandbox @mastra/e2b`，配置 `SandboxDeployer` + `E2BSandbox`，`mastra build` 拿到预览 URL。
2. 把一个只读工具（如 `get_month_summary`）迁成 Mastra tool，用 Studio 验证工具调用链路。
3. Web 原型先接：用 `@mastra/client-js` 调 `/api/agents/.../stream`，验证 `clientTools`。
4. Android 端改为调用自己的后端地址，去掉 Keystore 里的模型密钥逻辑。
5. 正式环境切到 `mastra deploy`（Mastra Cloud）或 Docker 自托管，沙箱只保留给 CI 冒烟测试和 PR 预览。

## 6. 风险与注意事项

- **沙箱会过期**：部署结果含 `expiresAt`，Vercel Pro 最长 45 分钟，E2B/Daytona 按配置超时。不要把它当用户数据或会话的唯一存储。
- **`mastra build` 不自动加载 `.env`**：需要用 `dotenv-cli` 启动，例如 `dotenv -e .env -- mastra build`，否则沙箱凭证读不到会鉴权失败。
- **端口要显式声明**：Vercel Sandbox 只暴露创建时声明的端口（如 4111），E2B/Daytona 更宽松。
- **版本要求**：沙箱部署需要 `@mastra/core >= 1.52.0`。
- **成本**：Mastra Cloud 有免费额度（公开资料显示 Starter 每月约 1 万次 agent 调用），沙箱按 provider 计费，规模化前要算账。
- **数据出境**：通义千问默认百炼新加坡 Base URL，账本摘要发过去前要确认用户同意与地域合规。
- **Google Play / 隐私政策**：从"客户端直连"改为"经自己的服务端"需要在隐私政策里更新数据流向说明。

## 7. 最小可用配置示例

```ts
// src/mastra/index.ts
import { Mastra } from '@mastra/core/mastra'
import { SandboxDeployer } from '@mastra/deployer-sandbox'
import { E2BSandbox } from '@mastra/e2b'

export const mastra = new Mastra({
  deployer: new SandboxDeployer({
    sandbox: new E2BSandbox({
      id: 'xiaoman-preview',
      template: 'base',
      timeout: 3_600_000,
    }),
  }),
})
```

```json
{
  "scripts": {
    "deploy": "dotenv -e .env -- mastra build"
  }
}
```

调用示例：

```bash
curl -s -X POST https://<sandbox-url>/api/agents/xiaomanAgent/generate \
  -H "Content-Type: application/json" \
  -d '{"messages":[{"role":"user","content":"这个月餐饮花了多少"}]}'
```

## 8. 实测验证记录（2026-12-03）

在 `mastra-poc/` 目录建立了最小原型，实测结果如下：

| 验证项 | 命令 | 结果 |
| --- | --- | --- |
| Agent → 模型 → Function Calling → 工具执行 → 最终回复 | `npm run verify` | 通过。工具执行 2 次，模型端点被调用 4 次，工具结果成功进入第二轮模型请求 |
| TypeScript 类型检查 | `npm run typecheck` | 通过 |
| 沙箱部署配置 | `npm run check:sandbox` | 5/5 通过（E2BSandbox / SandboxDeployer 可实例化、deployOnBuild=true、默认端口 4111） |
| 生产构建 | `npm run build` | 成功，产物在 `.mastra/output/`，可直接 `node .mastra/output/index.mjs` 启动 |
| 真实模型 API 调用 | `npm run verify:real` | 通过。DeepSeek `deepseek/deepseek-flash`，Agent 主动调用 `get_month_summary`，回复数值与工具返回一致，耗时约 2.4 秒 |

验证用的是本地 OpenAI 兼容模拟端点，因此**不消耗真实 API 额度**，但完整走过一遍 Function Calling 协议，证明小满记账现有的工具调用模式可以直接迁移到 Mastra。

实测发现的三个细节（已修正）：
- `@mastra/core@1.87.0` 的自定义模型 ID 必须是 `provider/model` 模板字面量类型，如 `openai/gpt-4o-mini`，字符串变量需要断言。
- `src/mastra/index.ts` 中不要声明名为 `deployer` 的局部变量，构建注入会与之重名导致 esbuild 报 "symbol has already been declared"。
- **构建最后一步会在 `.mastra/output/` 里执行 `npm install`**（会把项目的 `.npmrc` 复制进去）。默认走 `registry.npmjs.org`，国内经常卡住（表现为 `Updating dependency lockfile and installing dependencies` 一挂二十分钟）。在项目根放 `.npmrc` 指向镜像即可：`registry=https://registry.npmmirror.com`，304 个包约 3 分钟装完，整个构建 4 分钟内完成。

DeepSeek 在 Mastra 模型路由中的 ID 是 `deepseek/deepseek-flash`，自定义 Base URL 用 `https://api.deepseek.com`（不带 `/v1`）。

## 参考

- Mastra Sandbox 官方文档：https://mastra.ai/docs/deployment/sandbox
- 沙箱发布公告：https://mastra.ai/blog/introducing-ephemeral-sandbox-deploys
- Mastra Agents API：https://mastra.ai/reference/client-js/agents
