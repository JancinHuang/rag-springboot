# 系统测试说明（Testing）

本文档记录本项目的测试策略、已执行的用例与结果，可直接作为论文「系统测试」章节的素材。所有命令均在 Windows 本地环境执行（无需 Docker）。

## 1. 测试环境

| 组件 | 版本 / 说明 |
|---|---|
| JDK / Maven | Java 17 / Maven 3.9 |
| 后端 | Spring Boot 3.4.4，端口 `8080` |
| 前端 | Vue 3 + TypeScript + Vite 7，端口 `5173`（`/api` 代理到 8080） |
| 数据库 | MySQL 8.0（`rag_meta`）+ PostgreSQL 17 + pgvector（`rag_kb`） |
| 模型服务 | DashScope 兼容 LLM；本地 Ollama `bge-m3`（11434）；本地 tiebreak Reranker `qllama/bge-reranker-v2-m3`（11435）；也支持切云端：Embedding `EMBEDDING_PROVIDER=openai`（DashScope 兼容 `text-embedding-v3`），Reranker `RERANKER_PROVIDER=dashscope`（`qwen3-rerank`） |
| 浏览器 | Headless Chrome（DevTools Protocol，`C:/Program Files/Google/Chrome/Application/chrome.exe`） |

一键启动全部服务并自检：`powershell -ExecutionPolicy Bypass -File scripts/start-demo.ps1`（等待 `/api/v1/health` 中数据库与本地依赖均为 UP）。

## 2. 后端单元测试（JUnit 5 + Mockito）

执行命令：

```powershell
cd backend
mvn test
```

最近一次结果：**30 个测试类、218 个用例，0 failures / 0 errors**（2027-01-02，`mvn test`）。

| 测试类 | 用例数 | 覆盖点 |
|---|---|---|
| `ConversationServiceTest` | 11 | 按当前用户分页/计数、跨用户或未知会话 404、重命名 trim/空标题/超长、反馈 UP/DOWN、非法 rating 400、跨用户消息反馈 404、空 userId 校验 |
| `RetrievalLogServiceTest` | 4 | 分页/模式参数校验、过滤归一化、非数字/未知 ID、从 PostgreSQL 补齐 parentIndex/content |
| `DocumentServiceFileTest` | 4 | 原文文件解析、未知文档 404、文件缺失 404、路径穿越拦截 |
| `KnowledgeBaseServiceTest` | 2 | 知识库删除固定顺序（PG → BM25 → MySQL）、上传文件与空目录清理、未知 KB 无副作用 |
| `SystemSettingsServiceTest` | 4 | 配置聚合、URL 去凭据/参数、API Key 不泄露、数据源 DOWN 降级、云端 Reranker provider/model 与回退 Key、缺 Key 时未配置 |
| `HealthControllerTest` | 4 | 数据库与依赖状态字段、告警信息、DEGRADED 判定、URL 脱敏、云端 Reranker CONFIGURED 不 TCP 探测、缺 Key/Model 时 SKIPPED 并告警 |
| `SampleQuestionServiceTest` | 5 | 示例问题 trim/默认排序、空/超长/非法 KB/非法排序校验、更新保留字段、404、按 KB 列表校验 |
| `FeedbackServiceTest` | 3 | 反馈审核分页/rating 筛选校验与参数归一化 |
| `AuditLogServiceTest` | 8 | 认证用户名作为 operator、无认证回退 `system`、`recordAs` 显式 operator、数据库异常吞掉、分页与 bizType/operation 筛选校验、`USER` 业务类型 |
| `CitationSelectorTest` | 4 | 单文档直通、多文档按 LLM 选择过滤、显式空选不展示来源、LLM 失败回退排名第一文档 |
| `LlmClientRetryTest` | 6 | 流式/非流式请求首次连接被重置后自动重试成功；重试耗尽返回 502；`enable_thinking` 默认 false、配置为 true 时流式/非流式请求体均按配置发送 |
| `RerankerClientTest` | 7 | tiebreak 扁平协议请求与排序、空 model 省略与 API Key、openai 需 key+model、DashScope 嵌套请求与 `output.results` 解析、DashScope 需 model+key、DashScope 拒绝扁平响应与非 2xx、provider/model 默认值与 API Key 回退 |
| `JwtPropertiesTest` | 6 | 合法 base64 ≥32 字节通过、空白/非 base64/过短密钥/非正有效期拒绝、默认 30m |
| `JwtServiceTest` | 10 | 签发含 iss/sub/username/role/jti/iat/exp、校验返回 principal、过期/篡改/换密钥/缺 jti/非法 role/非 UUID sub/缺或异 issuer 拒绝 |
| `JwtAuthenticationFilterTest` | 7 | 有效 token 设置 principal 与 `ROLE_USER`/`ROLE_ADMIN`、无效/空 Bearer 清除上下文并标记、无 header 放行、公开路径跳过、Bearer 大小写不敏感 |
| `SecurityHandlersTest` | 3 | 401 信封 + `WWW-Authenticate: Bearer` / `invalid_token`、403 信封 |
| `SecurityAccessTest` | 9 | 真实 `SecurityFilterChain` 切片：无 token 401 / 有效 token 200、USER 访问 ADMIN 接口 403、公开接口带垃圾 token 200、伪造 `X-User-Id` 无效、文档删除/示例问题/检索调试的角色限制 |
| `AdminBootstrapRunnerTest` | 8 | 创建 BCrypt ADMIN、空密码跳过、已存在不覆盖、弱密码/非法用户名失败、DB 失败重试后成功、重试耗尽启动失败、并发重复键视为已存在 |
| `AuthServiceTest` | 7 | 注册固定 USER + BCrypt + 返回 token、重复用户名 409、非法用户名/密码 400、登录成功、未知用户与错密码同 401 消息、禁用账号 403、空白/超长密码校验 |
| `AdminUserServiceTest` | 11 | 分页/筛选校验与归一化、创建并写 `USER/CREATE` 审计（无密码/哈希）、非法角色/重复用户名、更新 role/enabled 并写 `USER/UPDATE` 审计、不能禁用自己、不能禁用或降级最后一个启用 ADMIN、存在其他 ADMIN 时允许降级、缺少 actor 401、未知用户 404、重置密码并写审计（不含密码/哈希） |
| `AuthControllerTest` | 7 | 注册 201/400/409、登录 200/401（无 `WWW-Authenticate`）/403、畸形 JSON 400、响应无 `passwordHash` |
| `AdminUserControllerTest` | 8 | 列表分页信封、创建 201/409、更新传递认证 actor 与 409/404、重置密码 200/400、响应无 `passwordHash` |
| `ChatServiceOwnershipTest` | 4 | 他人/未知会话同步 404、kb 不匹配 404、新会话按传入 userId 落库（不读取 SecurityContext）、空 userId 拒绝 |
| `ChatServiceFailureTest` | 8 | 失败不留记录：LLM 未配置（新会话删除会话、既有会话删除 user 消息）、部分 delta 后 LLM 失败（不写 assistant、不保留半截回答）、空流/解析失败按失败清理、检索异常清理、user 消息落库失败删除新建会话、touch 失败删除已落库 user 消息；成功路径仍写 assistant+引用+retrieval_log 且不清理 |
| `DashboardUserStatsTest` | 1 | 用户总数/近 7 天活跃/角色分布补零/近 7 天新增趋势补零、响应不含 `recentConversations` 与会话 ID |
| `TextChunkerTest` | 9 | 空/null 输入；短文本单父单子；parent 每 1000 code point 连续无重叠；child 300/50 重叠与边界（300/301/550/551）；每个 parent 内 chunk_index 从 0 重开；emoji 代理对按 code point 计偏移且不拆代理对；parent 按 code point 定长硬切（不按词/句）；charStart/charEnd 与原文字符切片一致 |
| `RrfFuserTest` | 9 | k=60 与自定义 k/0 的 `1/(k+rank)`；融合键 `(parentId, chunkIndex)`；双列表分数累加；同分按 parentId 升序（null 最后）→ chunkIndex 升序；topK 截断（含 0）；`k<0` 抛 `IllegalStateException`；null/空列表；null 候选占 rank 位置（TODO 标注，固定当前行为） |
| `RetrievalServiceTest` | 20 | 参数校验与默认 topK=20/rerankTopN=5（rerankTopN 对所有 mode 校验 1..20）；未知 KB 404；VECTOR/BM25 单路；HYBRID 仅 embed 一次且每路至少召回 20；rerank 使用 childContent、映射 index、跳过无效/重复、截断 rerankTopN；未配置/异常/无有效 index 回退完整 RRF（source=HYBRID，rerank_ms 记录/未配置为 0）；空候选跳过 rerank；`/retrieval/search` 落库 best-effort（写失败不影响响应）、`searchRetrievalOnly` 不落库；telemetry 字段与落库一致 |
| `DocumentIngestServiceTest` | 23 | 状态机顺序 PENDING→PARSING→CHUNKING→EMBEDDING→READY；每 50 个 parent 分批写入；PDF/DOCX 解析器选择（扩展名大小写不敏感）；解析 warning 不失败；记录不存在/并发状态迁移返回 0（PARSING/CHUNKING 静默返回，CHUNKING→EMBEDDING 只删 PG，EMBEDDING→READY 删 PG+BM25，不调用 failAndCleanup）；文件缺失/路径穿越/不支持类型/空文本/空分块/解析异常/embedding 数量与维度不匹配/embedding 异常/校验失败/BM25 行数不匹配触发 failAndCleanup；batchSize 最小为 1 |
| `DocumentCleanupServiceTest` | 6 | 清理顺序 PG→BM25→markFailed；空/空白消息默认 `Ingest failed` 并 trim；消息截断 1024；PG/BM25 清理失败仍继续并在 error_message 追加说明；markFailed 失败被吞掉 |

## 3. 接口验证（curl / Python urllib）

鉴权改造验收（2027-01-02，真实后端 + 本地 MySQL/PostgreSQL/Ollama/tiebreak，管理员凭据从 `.env` 读取，不输出密码/token）：

| 接口 / 场景 | 验证内容 | 结果 |
|---|---|---|
| `GET /api/v1/health`（公开） | 无 token 返回 200；`status=UP`，MySQL/PostgreSQL/Ollama/Reranker 均 UP | 通过 |
| 受保护接口无 token / 无效 token | 401 信封 `{code:401,message,data:null}`；`WWW-Authenticate: Bearer`；无效 token 时为 `Bearer error="invalid_token"` | 通过 |
| `POST /api/v1/auth/login`（admin） | 200 返回 `AuthResponse`（`expiresIn=1800`、`user.role=ADMIN`），响应不含密码/哈希 | 通过 |
| `POST /api/v1/auth/register`（userA / userB） | 201，固定 `role=USER`，注册即返回 token | 通过 |
| `GET /api/v1/admin/users` | ADMIN 200（列表含 admin，无 `passwordHash`）；USER 403 | 通过 |
| `POST /api/v1/retrieval/search` | USER 403；eval 脚本以 admin 登录后调用成功 | 通过 |
| 会话/消息归属 | userA 创建会话并改名/反馈成功；userB 访问 userA 会话的 messages / rename / delete 及消息 feedback 均 404；userB 与 ADMIN 的 `/conversations` 均不包含 userA 会话 | 通过 |
| 管理员保护规则 | admin 禁用自己 → 409 `You cannot disable your own account`；admin 降级自己（最后一个启用 ADMIN）→ 409 `Cannot disable or demote the last administrator` | 通过 |
| 用户管理 + USER 审计 | admin 创建/修改 role+enabled/重置密码 userC 均 201/200；`GET /api/v1/audit-logs?bizType=USER` 含 CREATE + 2 条 UPDATE，`operator=admin`，快照无密码/哈希/token；userA 的会话改名与消息反馈审计 `operator=verify_a_*` | 通过 |

以下为既有接口验证记录：

| 接口 | 验证内容 | 结果 |
|---|---|---|
| `GET /api/v1/health` | 数据库 UP；LLM/embedding/reranker 依赖状态与 warnings；Reranker 未启动时报告 `reranker: DOWN` 与 warning | 通过 |
| `GET /api/v1/system/settings` | 返回进程配置；响应不含 `.env` 中任何密码/API Key 值（脚本比对）；URL 已脱敏 | 通过 |
| `GET /api/v1/dashboard/overview` | 统计字段聚合（KB/文档/会话/消息/反馈/检索次数、平均与 P95 耗时、模式分布、7 天趋势、用户统计 `usersTotal`/`activeUsers7d`/`roleDistribution`/`newUsersTrend`；不返回 `recentConversations` 与会话标题/ID） | 通过 |
| `GET /api/v1/retrieval-logs` | 分页、`mode`/`kbId`/`keyword` 过滤；非法 mode/page/size → 400 | 通过 |
| `GET /api/v1/retrieval-logs/{id}` | 详情含文件名、parentIndex、父分块全文；非数字 id → 400；未知 id → 404 | 通过 |
| `GET /api/v1/documents/{docId}/file` | 完整请求 → 200 `application/pdf`；`Range: bytes=0-99` → 206 + `Content-Range` + 100 字节；开区间 Range → 206；越界 → 416；`?download=true` → attachment（鉴权改造后需携带 `Authorization: Bearer`） | 通过 |
| `POST/DELETE /api/v1/conversations/*`、`PUT /api/v1/conversations/{id}` | 重命名 trim/空 400/未知 404；删除会话；消息与引用级联删除 | 通过 |
| `POST /api/v1/messages/{id}/feedback` | UP/DOWN 覆盖写入；非法 rating/缺失 → 400；未知消息 → 404；`GET messages` 返回 `feedback` 用于前端恢复 | 通过 |
| `GET /api/v1/feedback` | 列表含知识库、会话、用户问题、回答全文、模式、rating、时间；`rating=UP/DOWN` 过滤；非法 rating → 400 | 通过 |
| `GET /api/v1/audit-logs` | 知识库新增/修改/删除、示例问题新增/修改/删除产生 6 条记录（含 before/after 快照）；`bizType`/`operation` 组合过滤；非法过滤值 → 400 | 通过 |
| `POST /api/v1/chat/stream` | SSE 顺序 `citations → delta* → done`；`done` 含 `suggestedQuestions` 与 `usedDocIds`；引用核对仅把回答实际使用的文档写入 `message_citation`；推荐追问与 assistant 消息落库；历史消息接口返回 `suggestedQuestions`；prompt 不再要求行内 `[n]` 编号 | 通过 |
| `sample-questions` CRUD | 创建 trim/默认 sortOrder；按 KB 排序列表；更新/删除；空问题 400；超长 400；未知 KB 404；非法排序 400 | 通过 |
| 问题重写（`app.chat.query-rewrite-enabled=true`） | 改写成功时日志记录 original → rewritten，聊天 citations 与用改写 query 检索结果一致；LLM 超时时自动回退原问题，检索仍继续 | 通过 |

## 4. 前端构建与 UI 冒烟测试

```powershell
cd frontend
npm run build        # vue-tsc --noEmit + vite build，零类型错误
cd ..
node e2e/smoke.mjs   # headless Chrome 访问各页面检查关键元素与运行时异常
```

`e2e/smoke.mjs` 最近一次结果（2027-01-02，鉴权改造后，全部 PASS，无运行时异常；脚本先从 `.env` 读取管理员凭据并清空 Chrome 测试 profile）：

- `/login` → UI 登录 → `/admin/dashboard`（登录页用例不可跳过）
- `/` → `/admin/dashboard`（KPI 卡片渲染）
- `/admin/knowledge-bases`
- `/admin/users`（用户管理页渲染）
- `/admin/retrieval-logs`
- `/admin/retrieval`
- `/admin/sample-questions`
- `/admin/feedback`
- `/admin/audit-logs`
- `/admin/settings`（5 个配置分区）
- `/admin/conversations` → 重定向到 `/admin/knowledge-bases`
- `/chat`（侧边栏 + 输入卡片 + 空状态/消息区）
- `/chat` 发送一条消息（管理员）：断言 SSE 流式返回助手回答、停留在 `/chat/<sessionId>`、未跳转 `/login`（回归：`chatStream.ts` 原生 fetch 必须携带 Bearer token；后端需放行 ASYNC/ERROR 分派）

## 5. 浏览器功能验收记录（Headless Chrome + CDP）

以下交互流程已在开发过程中通过 CDP 脚本验收（脚本/截图位于 `backend/target/`，`mvn clean` 后重新生成；关键脚本已保留在 `e2e/` 与本次提交记录中）：

| 模块 | 验收要点 |
|---|---|
| 管理端布局 | 侧边栏 248px、顶栏 56px、品牌区、面包屑跳转（管理后台→运行概览、知识库→知识库列表、对话端→新对话）、折叠/展开与 localStorage 持久化、两端布局一致 |
| 知识库/文档 | 新建/编辑/删除、搜索、上传轮询 `PENDING→READY`、文件名搜索 + 状态筛选、分块抽屉分页、删除清理原文件 |
| 检索调试 | 四种模式检索、telemetry 展示、content 列 80 字截断 + 全文 Tooltip、content 可滚动 |
| 检索日志 | 分页/模式/知识库/关键词筛选、当前页统计、详情抽屉耗时条与命中结果、查看会话 |
| 系统设置 | 5 个分区、模型/数据源状态、无密钥泄露 |
| 运行概览 | KPI、近 7 天双柱趋势、模式分布、检索性能、用户统计（用户总数/近 7 天活跃/角色分布/近 7 天新增用户）、快捷入口（无最近会话） |
| 示例问题 | 管理端 CRUD/筛选/排序；对话端欢迎页按 KB 加载、未配置不显示、点击填入输入框 |
| 回答反馈 | 对话端点赞/点踩高亮与刷新恢复；管理端反馈列表、好评/差评筛选、详情弹窗 Markdown 回答、查看会话；Dashboard 好评率 |
| 审计日志 | 管理端业务类型/操作类型筛选（知识库+修改 → 1 条）、详情字段级 diff（id 未变更不高亮，name/description 高亮）、原始快照 JSON |
| 对话端 | SSE 流式、停止生成、Enter/Shift+Enter、自动滚动策略、复制、推荐追问点击发送并能落库回显、参考来源按 PDF 聚合并仅展示回答实际使用的文档、PDF 原文预览（带 token 拉取 Blob 后以 object URL 预览）、多文档分别引用、行内 `[n]` 编号清理、Markdown 渲染（代码块内 `arr[1]` 保留）、深色模式 |

## 6. 检索评测

执行命令：

```powershell
python eval/run_eval.py --kb-id e216f7d7-ff0a-4c84-85ca-2c21324537e5 --dataset eval/datasets/esp32_qa.jsonl
```

评测知识库 `Slice6 Eval KB` 仅包含 `esp32_datasheet_cn.pdf`（71 parent / 282 child chunks），数据集 `esp32_qa.jsonl`（20 题，sha256 `57d4b548…`），配置 `topK=20`、`rerankTopN=5`、`rrfK=60`、`seed=42`，Embedding `ollama/bge-m3`（1024 维），Reranker `qllama/bge-reranker-v2-m3`。

提交结果 `eval/results/2026-12-25-003/`，清理测试数据后使用同一配置复跑一次（`2026-12-26`）结果完全一致。

鉴权改造后复跑（2027-01-02，新 run `eval/results/2027-01-02-011607/`）：脚本先以 `.env` 中的管理员凭据调用 `POST /api/v1/auth/login`（`auth: {"mode":"bearer","user":"admin"}`），再携带 Bearer token 调用 `/api/v1/retrieval/search`；评测 KB `Slice6 Eval KB`（`e216f7d7-ff0a-4c84-85ca-2c21324537e5`）仅含 `esp32_datasheet_cn.pdf`（1 个文档、READY、282 child chunks），配置同上（`topK=20`、`rerankTopN=5`、`rrfK=60`、`seed=42`、Ollama `bge-m3` 1024 维、本地 `qllama/bge-reranker-v2-m3`）。结果：`verified=true`，`HYBRID_RRF_RERANK` 的 `rerankAppliedQueries=20/20`、`rerankDegraded=false`；四种模式指标与下表一致（VECTOR 0.8500/0.9000/0.6937；BM25 0.9500/1.0000/0.8014；HYBRID_RRF 0.9000/1.0000/0.8151；HYBRID_RRF_RERANK 0.9500/0.9500/0.9250），本次 mean total_ms：VECTOR 323.80、BM25 6.70、HYBRID_RRF 27.95、HYBRID_RRF_RERANK 9906.20。

| 模式 | HitRate@5 | HitRate@20 | MRR | mean total_ms（run 003） |
|---|---|---|---|---|
| VECTOR | 0.8500 | 0.9000 | 0.6937 | 50.25 |
| BM25 | 0.9500 | 1.0000 | 0.8014 | 11.35 |
| HYBRID_RRF | 0.9000 | 1.0000 | 0.8151 | 27.10 |
| HYBRID_RRF_RERANK | 0.9500 | 0.9500 | 0.9250（20/20 应用精排，verified=true） | 10835.10 |

四种模式的指标均满足 `verified=true`；相对纯向量检索，`HYBRID_RRF_RERANK` 的 MRR 从 0.6937 提升到 0.9250，HitRate@5 从 0.85 提升到 0.95。

## 7. 未覆盖/限制

- 前端没有组件单元测试，UI 依赖 `e2e/smoke.mjs` 与人工/CDP 验收；
- 鉴权改造后，e2e 冒烟测试先通过 `/login` 页面以管理员登录（凭据读取 `.env` 的 `ADMIN_USERNAME`/`ADMIN_PASSWORD`），再访问各管理页面；登录页用例不可跳过；
- 开放注册/登录限流、refresh token/服务端登出、每请求 token 吊销（`token_version`/Redis 黑名单）未实现，属于后续独立切片；
- 未做并发/压力测试与安全渗透测试（项目为本地演示）；
- LLM 上游偶发网络抖动（如 `Connection reset`）由 `LlmClient` 自动重试（默认 `app.llm.max-retries=2`、指数退避 500 ms，流式仅在尚未输出任何 `delta` 时重试）；重试耗尽后才通过 SSE `error` 事件提示，属于外部依赖问题，评测的检索接口不受影响；
- 测试数据已清空：仅保留 `Slice6 Eval KB`（ESP32 PDF），新增测试时请使用独立知识库并在结束后清理。
