# agent-server（ARCHIVED）

> **ARCHIVED — 不是 4.0.0 运行时依赖。** 小满记账 4.0.0 的 App 直接 HTTPS 调用模型端点，
> 无需启动本机后端，也没有账号体系。本目录仅为历史演示保留一个最小 `GET /health`。

## 现状

- `app.py`：仅有 `GET /health` → `{"status":"ok","schema_version":1,"version":"archived"}`。
- `requirements.txt`：仅 `fastapi` / `uvicorn`。
- `deprecated/`：3.x 的网关、账号、图谱、迁移与测试代码归档，不参与 4.0.0 构建、运行或联调；
  归档测试文件已改名为 `*.archived`，不会被 pytest 收集。

## 本地演示（可选）

```bash
cd agent-server
pip install -r requirements.txt
python -m uvicorn app:app --host 127.0.0.1 --port 8000
# GET http://127.0.0.1:8000/health
```

推理、鉴权与账号接口均已移除，也没有任何密钥概念。
不要向归档目录回填真实密钥或账目数据。
