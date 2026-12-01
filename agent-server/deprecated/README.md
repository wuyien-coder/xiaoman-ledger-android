# 3.x 网关与账号代码归档（只读）

本目录保存 4.0.0 之前的小满记账 agent-server 源码，**不参与任何构建、测试或运行时**。
4.0.0 起 Android App 直连模型端点，账号体系全部删除，升级时旧账号数据由客户端幂等清理。

- `routes_auth.py` / `routes_account.py` / `schemas_account.py` / `security.py` / `crypto.py` /
  `deps.py` / `models.py` / `services.py` / `config.py`：账号与鉴权链路。
- `llm.py` / `responses.py` / `schemas.py` / `database.py` / `graph/` / `migrations/`：网关中继与图编排。
- `tests/`：历史测试，已改名为 `*.archived`，不会被 pytest 收集。
- `data/cli_roundtrip.db`：历史演示数据库。

请勿从本目录恢复代码或回填真实密钥；所有敏感值在归档中均不应存在。
