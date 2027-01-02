# 智能知识库系统（基于 Spring Boot 与 RAG 架构）

一个面向毕业设计的本地 RAG 知识库问答系统：支持 JWT 登录/注册与 USER/ADMIN 两层角色（管理端用户管理、按登录用户隔离会话、用户管理与业务变更审计）、PDF/DOCX 文档上传与解析、父子分块与向量化、BM25 / 向量 / RRF 混合检索 / Cross-encoder 精排四种检索模式、SSE 流式问答（失败对话不留记录）、按 PDF 聚合的参考来源与原文预览、会话管理、回答反馈、推荐追问，以及管理端运行概览（含用户统计）、检索日志、检索调试、示例问题、回答反馈、审计日志和系统设置页面。

## 功能概览

### 管理端（`/admin/*`）

| 页面 | 路径 | 说明 |
|---|---|---|
| 运行概览 | `/admin/dashboard` | 知识库/文档/会话/消息/反馈/检索调用统计、近 7 天趋势、检索模式分布、检索性能、用户统计（用户总数、近 7 天活跃、角色分布、近 7 天新增用户趋势；仅聚合数字，不含任何会话标题/ID） |
| 知识库 | `/admin/knowledge-bases` | 知识库 CRUD、名称搜索 |
| 用户管理 | `/admin/users` | 用户列表（keyword/role/enabled 筛选、分页）、新建用户、修改角色/启用状态、重置密码；不能禁用自己或禁用/降级最后一个启用 ADMIN；不提供查看用户会话入口 |
| 文档管理 | `/admin/knowledge-bases/:kbId/documents` | 拖拽上传、解析/分块/向量化状态轮询、文件名搜索 + 状态筛选、分块查看、删除 |
| 检索日志 | `/admin/retrieval-logs` | `retrieval_log` 分页查询（模式/知识库/关键词筛选）、阶段耗时、命中结果详情、跳转会话 |
| 检索调试 | `/admin/retrieval` | 四种检索模式调试、telemetry 展示、content 预览与全文 Tooltip |
| 示例问题 | `/admin/sample-questions` | 按知识库配置对话端欢迎页示例问题（新增/编辑/删除、排序、知识库筛选） |
| 回答反馈 | `/admin/feedback` | 查看用户对回答的点赞/点踩记录（筛选、详情弹窗、查看会话、Markdown 回答全文），用于人工评估与低质量回答复盘 |
| 审计日志 | `/admin/audit-logs` | 业务变更审计（含用户管理 `USER` 审计）：按业务类型/操作筛选，`operator` 为当前登录用户（无认证上下文/系统路径为 `system`），详情展示字段级变更前后对比与原始 JSON 快照（快照不含密码/哈希/token） |
| 系统设置 | `/admin/settings` | 当前进程配置只读视图（架构、检索管线与开关、对话配置、模型服务、存储与数据源状态；不展示密钥） |

### 对话端（`/chat/*`）

- 登录/注册页（`/login`，JWT 无状态认证）：ADMIN 登录后进入管理端，USER 仅可使用对话端与知识库/文档只读内容；所有会话与消息反馈按当前登录用户隔离（ADMIN 也只能看自己的会话）
- 知识库选择（会话开始后锁定）、SSE 流式回答、停止生成、Enter 发送 / Shift+Enter 换行
- 失败对话不留记录：LLM 未配置、调用异常、空回答/流式解析失败或检索异常时，后端不写 assistant 消息、删除本次请求落库的 user 消息，若本次新建会话则删除该会话（级联清理消息与引用）；已流出的部分 `delta` 也一并丢弃，前端回滚乐观 user 消息、把问题恢复到输入框并提示重试。用户主动「停止生成」/断开连接不算失败，保留已生成的部分回答
- 欢迎页按当前知识库展示管理端配置的示例问题（未配置则不显示），点击填入输入框
- 会话历史：搜索、重命名、删除、按时间显示、侧边栏折叠
- 参考来源按文档聚合（每份 PDF 一个来源标签），仅展示回答实际使用到的文档（回答完成后由 LLM 做一次引用核对，失败回退排名第一的文档），点击弹窗直接查看原始 PDF / 下载原文，支持多文档分别引用
- 回答反馈（👍/👎，刷新后从消息接口恢复；管理端「回答反馈」页可查看问题/回答详情并跳转会话复盘）、推荐追问（`done` 事件下发并落库，可点击直接追问）、检索过程折叠面板
- Markdown 渲染（markdown-it，禁用原始 HTML，自动隐藏正文行内 `[n]` 编号）
- 浅色/深色主题、响应式布局

## 技术栈

- **后端**：Spring Boot 3.4.4 / Java 17 / Maven 3.9；MySQL 单表仓储使用 MyBatis-Plus 3.5.7（BaseMapper/Wrapper + 注解 SQL，单一 MySQL `SqlSessionFactory` + 分页插件，无 XML mapper），PostgreSQL/pgvector、看板、检索日志与反馈审核仍用 JdbcTemplate；Spring Security 6（`SecurityFilterChain`，无状态 JWT）+ JJWT 0.13（HS256）+ BCrypt
- **存储**：MySQL 8.0（`rag_meta` 元数据、会话、反馈、检索日志）+ PostgreSQL + pgvector（`rag_kb` 父子分块与 1024 维向量）+ 本地 Lucene BM25 索引
- **外部模型**：OpenAI 兼容 Chat LLM（如 DashScope）、Embedding（`placeholder` / `openai` / `ollama`，默认本地 Ollama `bge-m3`，可切云端兼容 API）、Cross-encoder Reranker（`local` 本地 tiebreak / `dashscope` 通义 qwen3-rerank / `openai` 兼容端点，按 `RERANKER_PROVIDER` 切换；失败自动降级为 `HYBRID_RRF`）
- **前端**：Vue 3 + TypeScript + Vite 7 + TDesign Vue Next + Pinia + Vue Router + Axios + markdown-it

## 文档

- [`docs/architecture.md`](docs/architecture.md)：总体架构、数据流、跨库删除顺序、降级策略与可观测性设计
- [`docs/api-contract.md`](docs/api-contract.md)：全部 REST/SSE 接口契约
- [`docs/db-schema.sql`](docs/db-schema.sql)：MySQL 与 PostgreSQL 建表脚本
- [`docs/eval-spec.md`](docs/eval-spec.md)：检索评测配置与指标定义
- [`docs/testing.md`](docs/testing.md)：测试策略、218 个后端单元测试、接口/UI 冒烟与评测结果记录
- [`docs/migrations/`](docs/migrations/)：已有数据库的增量迁移脚本

## 目录结构

```
backend/    Spring Boot 后端（controller / service / retrieval / repository / mapper / entity / ingest / chat / security；含 Dockerfile）
frontend/   Vue 3 前端（管理端 + 对话端；含 Dockerfile、nginx.conf）
eval/       检索评测脚本、数据集与结果（eval/results/<run-id>/）
e2e/        Headless Chrome 冒烟测试（smoke.mjs）
scripts/    本地开发脚本（run-backend.ps1：加载 .env 并启动后端；start-demo.ps1 / start-demo.bat：启动依赖与前后端）
docs/       契约与设计文档（含 db-schema-mysql.sql / db-schema-pg.sql 拆分初始化脚本与 migrations/）
docker-compose.yml  Docker + Nginx 完整部署栈（mysql / postgres / backend / frontend）
```

## Docker + Nginx 部署（无 GPU 服务器）

服务器没有 GPU 时，使用 Docker Compose 一键部署：服务端把 Embedding、Reranker、Chat LLM 全部切到第三方云端 API（默认 DashScope 兼容接口），本地开发脚本（`scripts/*.ps1`）和 Ollama / tiebreak 均不需要安装。

### 1. 架构与端口

| 服务 | 镜像 / 构建 | 容器名 | 宿主机端口 | 说明 |
|---|---|---|---|---|
| `mysql` | `mysql:8.0` | `rag-mysql` | 不暴露 | `rag_meta`，`TZ=Asia/Shanghai` + `--default-time-zone=+08:00` |
| `postgres` | `pgvector/pgvector:pg17` | `rag-pgvector` | 不暴露 | `rag_kb`，`TZ=Asia/Shanghai` |
| `backend` | `build: ./backend`（Maven → Temurin 17 JRE） | `rag-backend` | 不暴露 | `TZ=Asia/Shanghai`，云端 provider 环境变量 |
| `frontend` | `build: ./frontend`（Node 22 → nginx 1.27） | `rag-frontend` | `${HTTP_PORT:-80}:80` | 静态资源 + `/api` 反向代理 |

- 只有前端 80 端口发布到宿主机；浏览器所有请求走同源 `http://<服务器>/api/...`，由 nginx 反代到 `backend:8080`（后端没有 CORS 头，同源访问无需额外配置）。
- nginx 对 `/api/v1/chat/stream` 关闭 `proxy_buffering`（`proxy_cache off`、`gzip off`，读超时 300s）保证 SSE 实时下发；`client_max_body_size 120m` 匹配文档上传上限；`/` 走 SPA history fallback。
- 命名卷：`mysql_data`（MySQL 数据）、`pg_data`（PostgreSQL 数据）、`backend_data`（上传文件 `data/uploads` + 本地 Lucene BM25 索引 `data/bm25-index`，挂载到容器 `/app/data`）。

### 2. 配置 `.env`（服务器根目录，gitignored）

```dotenv
# 数据库（compose 创建库与账号；DB_HOST/MYSQL_HOST 由 compose 固定为服务名）
DB_NAME=rag_kb
DB_USER=postgres
DB_PASSWORD=<强密码>
MYSQL_DB=rag_meta
MYSQL_USER=root
MYSQL_PASSWORD=<强密码>

# 鉴权（必填；JWT_SECRET 为 base64 且解码后至少 32 字节，可用 `openssl rand -base64 48` 生成）
JWT_SECRET=<随机 base64 密钥>
JWT_EXPIRATION=30m
# 初始 ADMIN（首次启动且用户名不存在时创建；ADMIN_PASSWORD 为空跳过并告警，弱密码启动失败）
ADMIN_USERNAME=admin
ADMIN_PASSWORD=<管理员初始密码>

# Chat LLM（OpenAI 兼容，DashScope；enable_thinking 由 application.yml 的 app.llm.enable-thinking 控制，
# 默认 false；若模型只接受思考模式，如 glm-5.4，需在 application.yml 改为 true 后重建后端）
LLM_MODEL=qwen-max
LLM_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
LLM_API_KEY=<DashScope API Key>

# Embedding：OpenAI 兼容端点（text-embedding-v3 默认 1024 维，与 vector(1024) 一致）
EMBEDDING_PROVIDER=openai
EMBEDDING_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
EMBEDDING_MODEL=text-embedding-v3
EMBEDDING_API_KEY=<DashScope API Key>

# Reranker：DashScope 原生 qwen3-rerank 协议
RERANKER_PROVIDER=dashscope
RERANKER_URL=https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank
RERANKER_MODEL=qwen3-rerank
RERANKER_API_KEY=            # 可空，回退 EMBEDDING_API_KEY
```

说明：
- `EMBEDDING_PROVIDER` / `RERANKER_PROVIDER` 在 compose 中默认就是 `openai` / `dashscope`，不写也会用云端；真实 API Key 必须填。
- 鉴权变量会透传给 `backend` 容器：`JWT_SECRET` 必填（缺失/非法时后端启动失败），`ADMIN_PASSWORD` 为空时跳过初始管理员创建并告警。`eval/run_eval.py` 与 `e2e/smoke.mjs` 也读取 `.env` 中的 `ADMIN_USERNAME`/`ADMIN_PASSWORD` 以管理员身份登录。
- `enable_thinking` 不是 `.env` 变量：由 `application.yml` 的 `app.llm.enable-thinking`（默认 `false`）统一控制流式回答与辅助非流式调用（查询改写、引用核对、推荐追问）；`deepseek-v4.1-flash-1214` 等默认即可用，`glm-5.4` 等只接受思考模式的模型需改为 `true` 并重启/重建后端。
- `DB_HOST` / `MYSQL_HOST` 在 compose 中被固定为 `postgres` / `mysql`（`.env` 里的 `127.0.0.1` 仅本地脚本使用，容器忽略）。不要给 mysql 容器设置 `MYSQL_USER=root`（官方镜像会拒绝），后端以 `root` + `MYSQL_PASSWORD` 连接。
- 云端 Reranker 在 `/api/v1/health` 中返回 `CONFIGURED`（不做 TCP 探测），`/admin/settings` 可看到 provider / model / API Key 状态。
- **切换 Embedding 模型需要重新向量化已有文档**：新服务器是空库，首次部署后直接上传文档即可；若复用旧本地库数据，旧向量（bge-m3）与云端模型不兼容，需重新上传。
- 如需在宿主机运行 `eval/run_eval.py`，可在 `docker-compose.yml` 给 `backend` 临时加 `ports: ["127.0.0.1:8080:8080"]`。

### 3. 启动与首次初始化

```bash
git clone <repo> && cd rag-springboot
git checkout main                      # main 已包含鉴权、MyBatis-Plus 与云端 provider 适配
cp .env.example .env                    # 按上节填写密钥
docker compose up -d --build
docker compose ps
```

- 首次启动空卷时数据库自动初始化：`docs/db-schema-mysql.sql` 挂载到 mysql 的 `/docker-entrypoint-initdb.d/01-schema.sql`（建表于 `MYSQL_DATABASE`），`docs/db-schema-pg.sql` 挂载到 postgres 的 `/docker-entrypoint-initdb.d/01-schema.sql`（`CREATE EXTENSION vector` + 建表）。`docs/db-schema.sql` 仍是权威源，两份拆分文件需与其同步维护。
- `backend` 在 mysql/postgres 健康检查通过后启动，`frontend` 在 backend `/api/v1/health` 为 `UP` 后启动。
- 打开 `http://<服务器>/login`，用 `.env` 中的 `ADMIN_USERNAME`/`ADMIN_PASSWORD` 登录（初始管理员由后端 `AdminBootstrapRunner` 在用户名不存在时自动创建），ADMIN 自动进入 `/admin/dashboard`，上传文档即可使用。普通用户可在 `/login` 自助注册（固定 `USER` 角色），登录后只能使用 `/chat` 与知识库/文档只读内容；`/admin/*` 仅 ADMIN 可访问，所有会话与消息反馈按当前登录用户隔离（ADMIN 也只能看自己的会话）。
- 常用命令：

```bash
docker compose logs -f backend          # 查看后端日志
curl http://127.0.0.1/api/v1/health     # 经 nginx 反代检查健康状态
docker compose down                     # 停止（保留数据卷）
docker compose down -v                  # 停止并删除数据卷（重新初始化会重新执行 schema）
docker compose up -d --build backend frontend   # 只重建应用镜像
```

- 已有数据库升级结构时才需要手工执行 `docs/migrations/`（当前最新为 `005_add_user_and_session_owner.sql`，新增 `user` 表与 `chat_session.user_id`；`USER` 审计沿用 `audit_log` 表）；全新部署的 schema 已包含全部列与表。

## 本地运行（Windows，无需 Docker）

### 1. 环境依赖

- JDK 17、Maven 3.9、Node.js 20+
- MySQL 8.0（本机服务，端口默认 3306）
- PostgreSQL 16+ 并安装 `pgvector` 扩展（端口默认 5432）。本机 PostgreSQL 17 未注册为 Windows 服务，重启机器后需先手动启动（见「4. 启动依赖服务」），否则 `/api/v1/health` 会显示 `postgres: DOWN`、顶层 `status` 为 `DEGRADED`，向量/混合检索与评测不可用
- 本地 Ollama（端口 11434，拉取 `bge-m3`）——仅 `EMBEDDING_PROVIDER=ollama`（默认本地模式）时需要；改用云端 Embedding 时可跳过
- 本地 Reranker 服务（端口 11435，OpenAI 兼容 `/v1/rerank`）——仅 `RERANKER_PROVIDER=local`（默认）时需要，可选，未配置/不可达时自动降级；改用云端 Reranker 时可跳过
- 可用的 Chat LLM API（DashScope 等 OpenAI 兼容接口）

### 2. 配置 `.env`

```powershell
Copy-Item .env.example .env
```

按 `.env.example` 填写：`DB_*`（PostgreSQL）、`MYSQL_*`（MySQL）、`LLM_*`、`EMBEDDING_*`、`RERANKER_PROVIDER`、`RERANKER_URL`、`RERANKER_API_KEY`、`RERANKER_MODEL`，以及鉴权变量 `JWT_SECRET`（必填，base64 ≥32 字节，如 `openssl rand -base64 48`）、`JWT_EXPIRATION`（默认 `30m`）、`ADMIN_USERNAME`（默认 `admin`）、`ADMIN_PASSWORD`（初始管理员密码，为空则跳过创建并告警）。`.env` 已在 `.gitignore` 中，不要提交。

> 已有数据库升级到鉴权版本需要执行 `docs/migrations/005_add_user_and_session_owner.sql`（新增 `user` 表与 `chat_session.user_id`）；全新数据库直接执行最新 `docs/db-schema.sql` 即可。

#### 服务器无 GPU：切换云端 API（可选）

本地默认模式使用本地 Ollama `bge-m3`（Embedding）+ 本地 tiebreak（Reranker）。服务器没有 GPU 时，两者都可以切到第三方云端 API，本地模式配置保持不变：

```dotenv
# Embedding：OpenAI 兼容端点（DashScope 兼容模式；text-embedding-v3 默认 1024 维，与 vector(1024) 一致）
EMBEDDING_PROVIDER=openai
EMBEDDING_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
EMBEDDING_MODEL=text-embedding-v3
EMBEDDING_API_KEY=<DashScope API Key>

# Reranker：DashScope 原生 qwen3-rerank 协议（也可用 RERANKER_PROVIDER=openai 走扁平兼容协议）
RERANKER_PROVIDER=dashscope
RERANKER_URL=https://dashscope.aliyuncs.com/api/v1/services/rerank/text-rerank/text-rerank
RERANKER_MODEL=qwen3-rerank
# 留空时回退使用 EMBEDDING_API_KEY
RERANKER_API_KEY=<DashScope API Key>
```

> **重要**：切换 Embedding 模型后，已有文档的向量由旧模型生成，与新查询向量不在同一语义空间。需要对已有文档重新向量化（重新上传文档，或清空后重建 `child_chunk.embedding`）后，向量检索 / 混合检索结果才有意义；BM25 与 Reranker 不受影响。Reranker 切换不需要重建任何数据。

### 3. 初始化数据库

1. 创建 MySQL 数据库 `rag_meta` 与 PostgreSQL 数据库 `rag_kb`（名称按 `.env` 为准）。
2. 执行 `docs/db-schema.sql`：MySQL 部分在 `rag_meta` 执行，PostgreSQL 部分在 `rag_kb` 执行（确保 `CREATE EXTENSION vector` 可用）。
3. 若数据库是在 `chat_message.feedback` / `suggested_questions` 列加入之前创建的，额外执行对应迁移：

```sql
-- docs/migrations/001_add_chat_message_feedback.sql
ALTER TABLE chat_message ADD COLUMN feedback VARCHAR(8) DEFAULT NULL AFTER mode;
-- docs/migrations/002_add_chat_message_suggested_questions.sql
ALTER TABLE chat_message ADD COLUMN suggested_questions TEXT DEFAULT NULL AFTER feedback;
-- docs/migrations/003_add_sample_question.sql（新建 sample_question 表，见文件内容）
-- docs/migrations/004_add_audit_log.sql（新建 audit_log 表，见文件内容）
-- docs/migrations/005_add_user_and_session_owner.sql（新建 user 表并给 chat_session 加 user_id，见文件内容）
```

### 4. 启动依赖服务

- 启动 MySQL、PostgreSQL。MySQL 为本机 Windows 服务；**PostgreSQL 17 未注册为 Windows 服务，重启机器后需先手动启动**（否则 `/api/v1/health` 会变为 `DEGRADED`）：

```powershell
& 'D:\Program Files\PostgreSQL\17\bin\pg_ctl.exe' start -D 'D:\Program Files\PostgreSQL\17\data'
# 可选：确认 5432 就绪
& 'D:\Program Files\PostgreSQL\17\bin\pg_isready.exe' -h 127.0.0.1 -p 5432
```

- 启动 Ollama 并准备 Embedding 模型（示例）：

```powershell
ollama serve
ollama pull bge-m3
```

- 启动本地 Reranker（端口 11435，模型名取 `RERANKER_MODEL`，为空时本地默认 `qllama/bge-reranker-v2-m3`，与 `scripts/start-demo.ps1` 的 `-RerankerModel` 一致）。
- 若使用云端 Embedding（`EMBEDDING_PROVIDER=openai`）可不启动 Ollama；若使用云端 Reranker（`RERANKER_PROVIDER=dashscope` / `openai`）可不启动本地 Reranker（`scripts/start-demo.ps1` 会自动跳过对应步骤）。

### 5. 启动后端

```powershell
powershell -ExecutionPolicy Bypass -File scripts/run-backend.ps1
```

脚本会读取 `.env` 注入环境变量（不会打印值）并执行 `mvn spring-boot:run`，默认监听 `http://127.0.0.1:8080`。

健康检查（数据库状态 + LLM 配置 + Embedding 配置/本地可达性 + Reranker 配置/本地可达性 + warnings；云端 Reranker 返回 `CONFIGURED` 且不发起 TCP 探测）：

```powershell
curl.exe --noproxy "*" http://127.0.0.1:8080/api/v1/health
```

> 顶层 `status` 仍表示两个数据库是否可用（`UP`/`DEGRADED`），与评测脚本兼容；`llm` / `embedding` / `reranker`（含 `provider` / `apiKeyConfigured`）与 `warnings` 单独给出依赖提示。`/api/v1/health` 保持公开（无需 token），其余接口均需 `Authorization: Bearer <token>`。

登录示例（管理员账号由 `ADMIN_USERNAME`/`ADMIN_PASSWORD` 在启动时创建）：

```powershell
curl.exe --noproxy "*" -X POST http://127.0.0.1:8080/api/v1/auth/login `
  -H "Content-Type: application/json" `
  -d '{"username":"admin","password":"<ADMIN_PASSWORD>"}'
# 返回 { code: 0, data: { token, tokenType: "Bearer", expiresIn, user: { id, username, role } } }
# 后续请求携带：Authorization: Bearer <token>
```

普通用户可通过 `POST /api/v1/auth/register` 自助注册（固定 `USER` 角色）；`POST /api/v1/retrieval/search`、管理端接口与知识库/文档/示例问题写操作仅 ADMIN 可访问。

### 6. 启动前端

```powershell
cd frontend
npm install
npm run dev
```

访问 `http://127.0.0.1:5173`（Vite 已将 `/api` 代理到 `http://127.0.0.1:8080`）。生产构建：`npm run build`。

## 应用配置（`backend/src/main/resources/application.yml`）

常用应用属性（非环境变量）：

- `app.chat.sse-timeout-ms`（默认 120000）、`app.chat.history-messages`（默认 6）
- `app.auth.jwt.secret`（来自 `JWT_SECRET`，缺失/非法启动失败）、`app.auth.jwt.expiration`（来自 `JWT_EXPIRATION`，默认 `30m`）；`app.auth.admin.username` / `app.auth.admin.password`（来自 `ADMIN_USERNAME` / `ADMIN_PASSWORD`）、`app.auth.admin.bootstrap-retry-attempts`（默认 3）、`bootstrap-retry-delay-ms`（默认 5000，Docker 首次启动等待 MySQL 就绪，重试耗尽则启动失败）
- `app.chat.query-rewrite-enabled`（默认 `false`）：开启后检索前用 LLM 改写问题；失败自动回退原问题；原始问题仍用于回答提示词、标题、消息与检索日志
- `app.llm.*`（超时、重试 `max-retries`/`retry-backoff-ms`、温度、`enable-thinking` 默认 `false`）、`app.embedding.*`：超时与批大小参数；`enable-thinking` 会作为流式回答与辅助非流式调用（查询改写、引用核对、推荐追问）请求中的 `enable_thinking` 字段，按所选 LLM 模型在 `application.yml` 中调整（`deepseek-v4.1-flash-1214` 等保持 `false`，`glm-5.4` 等只接受思考模式的模型改为 `true`），不是 `.env` 变量
- `app.reranker.provider` / `app.reranker.model`：分别由 `RERANKER_PROVIDER` / `RERANKER_MODEL` 映射（默认 `local` / 按 provider 给默认值）；`app.reranker.connect-timeout-ms`、`read-timeout-ms` 为超时参数
- `app.rrf.k`（默认 60）、`app.bm25.index-path`、`app.storage.root`

## 测试与评测

一键启动全部依赖与前后端（Ollama → tiebreak Reranker → 后端 → 前端，并轮询 `/api/v1/health` 直到就绪）：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/start-demo.ps1
```

Windows 下也可以直接双击项目根目录的 `start-demo.bat`（内部调用同一脚本，启动成功后自动打开管理端页面；前提是 MySQL/PostgreSQL 服务已启动、`.env` 已配置）。

```powershell
# 后端单元测试（JUnit 5 + Mockito）
cd backend
mvn test

# 前端类型检查 + 生产构建
cd ../frontend
npm run build

# UI 冒烟测试（需要后端 8080 + 前端 5173 运行中，headless Chrome；先通过 /login 页面登录管理员，
# 管理员凭据读取 .env 的 ADMIN_USERNAME / ADMIN_PASSWORD）
cd ..
node e2e/smoke.mjs
```

检索评测（要求评测知识库只包含数据集对应语料，例如 `esp32_qa.jsonl` 只对应 `esp32_datasheet_cn.pdf`，不要混入其他 PDF；`/api/v1/retrieval/search` 仅 ADMIN 可调用，脚本会先用 `.env` 中的 `ADMIN_USERNAME`/`ADMIN_PASSWORD` 登录再携带 Bearer token）：

```powershell
python eval/run_eval.py --kb-id <评测知识库ID> --dataset eval/datasets/esp32_qa.jsonl
```

结果写入 `eval/results/<run-id>/`（`config.json` + 指标），评测前请确认 `/api/v1/health` 正常且 Embedding/Reranker 可用。已提交的评测结果见 `eval/results/2027-01-02-011607/`（鉴权后复跑，`verified=true`）与 `eval/results/2026-12-25-003/`。

## 已知限制

- 鉴权采用无状态 JWT（HS256，默认 30 分钟，`JWT_EXPIRATION` 可配）：`JwtAuthenticationFilter` 不查数据库，**禁用账号、修改角色、重置密码均在下次登录生效**，已签发 token 在过期前仍按原角色有效；无 refresh token 与服务端登出/吊销（`jti` 与 `user.token_version` 已预留，后续可接 Redis 黑名单）；token 存于 `localStorage`（XSS 可读）。开放注册暂无限流/验证码（后续独立切片）。
- 历史会话 `chat_session.user_id IS NULL` 保留在数据库中，但对所有用户（含 ADMIN）不可见；需要时可用一次性 SQL 归属给管理员。管理端「回答反馈」「检索日志」保留（仅展示治理所需的最小内容），不提供按用户浏览全部会话的入口；ADMIN 在 `/conversations` 下也只能看自己的会话。
- 文档原文接口需要 `Authorization` 头，前端改为带 token 拉取 Blob 后以 object URL 预览/下载（不再利用浏览器内 Range 分段加载；整本 PDF 仍完整加载到浏览器用于预览）；DOCX 暂不支持在线预览，仅支持下载。
- 管理端系统设置仍为只读配置视图（不展示 `JWT_SECRET`/`ADMIN_PASSWORD` 等密钥）。
- 失败对话不留记录：聊天流失败（LLM 未配置/调用异常、空回答或流式解析失败、检索异常、user 消息落库失败）时不写 assistant 消息、删除本次请求落库的 user 消息，新建会话时删除该会话（级联清理 `chat_message`/`message_citation`）；流式已输出的部分 `delta` 也一并丢弃，前端回滚乐观 user 消息、把问题恢复到输入框并提示“请重试”。`retrieval_log` 仍只在成功路径写入；用户主动「停止生成」/断开连接不算失败，保留已生成的部分回答。历史遗留的 `content=''` 空 assistant 消息已清理。
- LLM 请求参数 `enable_thinking` 由 `application.yml` 的 `app.llm.enable-thinking`（默认 `false`）控制，不新增 `.env` 变量；若模型只接受思考模式（如 `glm-5.4`，DashScope 返回 400 `enable_thinking parameter is restricted to True`），改为 `true` 后重启后端（Docker 需重建 backend 镜像）。若 SSE 返回 `error` 事件（400/401/429 等），请排查 `.env` 中 `LLM_API_KEY` 对应账号是否欠费或免费额度用完、模型名与 `LLM_BASE_URL` 是否正确；失败请求不会留下对话记录。
- 推荐追问在回答完成时同步生成（会纳入 `done.telemetry.total_ms`），生成失败降级为空数组；结果随 assistant 消息落库（`chat_message.suggested_questions`），历史会话也会显示。参考来源只保存/展示回答实际使用的文档（引用核对同样为辅助 LLM 调用、计入 `total_ms`；失败回退排名第一的文档，核对输出为空则不显示来源；检索日志仍记录全部检索候选）。检索日志目前为检索/问答成功调用的 telemetry 与命中结果，失败调用与节点级链路追踪待扩展。
- 反馈提交后可通过消息接口返回的 `feedback` 字段恢复高亮；不支持取消反馈（可重复提交覆盖为另一值）。
- Embedding 与 Reranker 默认是本地外部服务（Ollama / tiebreak），也可按上文切到云端 API；演示前请通过 `/api/v1/health` 确认依赖状态。
- 切换 Embedding 模型（本地 ↔ 云端或更换模型）后需重新向量化已有文档（重新上传或重建 `child_chunk.embedding`），否则新旧向量混用会导致向量/混合检索结果失真；当前未提供一键重建接口。
