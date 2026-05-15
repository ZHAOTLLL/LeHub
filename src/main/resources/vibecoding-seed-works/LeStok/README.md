# LeStok

一个面向股票研究与短期交易规划辅助的多 Agent 全栈 demo。

## 技术栈

- 后端：`Python + FastAPI + LangGraph + LangChain`
- 前端：`React + Vite + TypeScript + Tailwind`
- 数据层：SQLite 默认本地运行，预留 PostgreSQL / pgvector 接入

## 当前能力

- 研究问答与结构化报告
- 行业路由与样例知识检索
- 股票筛选
- 持仓管理
- 短期交易规划模板输出
- 系统状态与降级模式展示

## 本地启动

前端要求 `Node.js >= 18`，推荐直接使用根目录的 `.nvmrc`：

```bash
cd .
nvm use || nvm install
```

### 1. 后端

```bash
cd backend
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
uvicorn app.main:app --reload --port 8000
```

### 构建知识库

```bash
cd backend
source .venv/bin/activate
python scripts/build_knowledge_base.py
```

### 2. 前端

```bash
cd frontend
npm install
npm run dev
```

前端默认访问 `http://localhost:8000`。

## Docker Compose

```bash
cd infra
docker compose up --build
```

## 目录说明

- `docs/system-design.md`：完整设计文档
- `docs/system-manual.md`：系统手册、知识库说明与 Agent 能力边界
- `docs/README.md`：文档导航
- `docs/01-overview.md`：系统总览
- `docs/02-backend-modules.md`：后端模块实现说明
- `docs/03-frontend-modules.md`：前端模块实现说明
- `docs/04-rag-and-data-pipeline.md`：RAG 与数据链路说明
- `docs/05-operation-flows.md`：操作流程与实现方案
- `docs/06-agent-capabilities.md`：Agent 能力边界说明
- `backend/`：FastAPI、LangGraph、Provider 和数据模型
- `frontend/`：React 界面
- `infra/`：Docker 与部署骨架

## 声明

所有内容仅为数据参考与逻辑演示，不构成任何投资建议、买卖依据或投资咨询意见。市场有风险，投资需谨慎。
