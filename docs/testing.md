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

最近一次结果：**11 个测试类、39 个用例，0 failures / 0 errors**。

| 测试类 | 用例数 | 覆盖点 |
|---|---|---|
| `ConversationServiceTest` | 6 | 会话重命名 trim / 404 / 空标题 / 超长；反馈 UP/DOWN、非法 rating 400、未知消息 404 |
| `RetrievalLogServiceTest` | 4 | 分页/模式参数校验、过滤归一化、非数字/未知 ID、从 PostgreSQL 补齐 parentIndex/content |
| `DocumentServiceFileTest` | 4 | 原文文件解析、未知文档 404、文件缺失 404、路径穿越拦截 |
| `KnowledgeBaseServiceTest` | 2 | 知识库删除固定顺序（PG → BM25 → MySQL）、上传文件与空目录清理、未知 KB 无副作用 |
| `SystemSettingsServiceTest` | 2 | 配置聚合、URL 去凭据/参数、API Key 不泄露、数据源 DOWN 降级 |
| `HealthControllerTest` | 2 | 数据库与依赖状态字段、告警信息、DEGRADED 判定、URL 脱敏 |
| `SampleQuestionServiceTest` | 5 | 示例问题 trim/默认排序、空/超长/非法 KB/非法排序校验、更新保留字段、404、按 KB 列表校验 |
| `FeedbackServiceTest` | 3 | 反馈审核分页/rating 筛选校验与参数归一化 |
| `AuditLogServiceTest` | 4 | 审计快照序列化写入、数据库异常吞掉不破坏业务、分页与 bizType/operation 筛选校验 |
| `CitationSelectorTest` | 4 | 单文档直通、多文档按 LLM 选择过滤、显式空选不展示来源、LLM 失败回退排名第一文档 |
| `LlmClientRetryTest` | 3 | 流式/非流式请求首次连接被重置后自动重试成功；重试耗尽返回 502 |

## 3. 接口验证（curl / Python urllib）

| 接口 | 验证内容 | 结果 |
|---|---|---|
| `GET /api/v1/health` | 数据库 UP；LLM/embedding/reranker 依赖状态与 warnings；Reranker 未启动时报告 `reranker: DOWN` 与 warning | 通过 |
| `GET /api/v1/system/settings` | 返回进程配置；响应不含 `.env` 中任何密码/API Key 值（脚本比对）；URL 已脱敏 | 通过 |
| `GET /api/v1/dashboard/overview` | 统计字段聚合（KB/文档/会话/消息/反馈/检索次数、平均与 P95 耗时、模式分布、7 天趋势、最近会话） | 通过 |
| `GET /api/v1/retrieval-logs` | 分页、`mode`/`kbId`/`keyword` 过滤；非法 mode/page/size → 400 | 通过 |
| `GET /api/v1/retrieval-logs/{id}` | 详情含文件名、parentIndex、父分块全文；非数字 id → 400；未知 id → 404 | 通过 |
| `GET /api/v1/documents/{docId}/file` | 完整请求 → 200 `application/pdf`；`Range: bytes=0-99` → 206 + `Content-Range` + 100 字节；开区间 Range → 206；越界 → 416；`?download=true` → attachment | 通过 |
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

`e2e/smoke.mjs` 最近一次结果（全部 PASS，无运行时异常）：

- `/` → `/admin/dashboard`（KPI 卡片渲染）
- `/admin/knowledge-bases`
- `/admin/retrieval-logs`
- `/admin/retrieval`
- `/admin/sample-questions`
- `/admin/feedback`
- `/admin/audit-logs`
- `/admin/settings`（5 个配置分区）
- `/admin/conversations` → 重定向到 `/admin/knowledge-bases`
- `/chat`（侧边栏 + 输入卡片 + 空状态/消息区）

## 5. 浏览器功能验收记录（Headless Chrome + CDP）

以下交互流程已在开发过程中通过 CDP 脚本验收（脚本/截图位于 `backend/target/`，`mvn clean` 后重新生成；关键脚本已保留在 `e2e/` 与本次提交记录中）：

| 模块 | 验收要点 |
|---|---|
| 管理端布局 | 侧边栏 248px、顶栏 56px、品牌区、面包屑跳转（管理后台→运行概览、知识库→知识库列表、对话端→新对话）、折叠/展开与 localStorage 持久化、两端布局一致 |
| 知识库/文档 | 新建/编辑/删除、搜索、上传轮询 `PENDING→READY`、文件名搜索 + 状态筛选、分块抽屉分页、删除清理原文件 |
| 检索调试 | 四种模式检索、telemetry 展示、content 列 80 字截断 + 全文 Tooltip、content 可滚动 |
| 检索日志 | 分页/模式/知识库/关键词筛选、当前页统计、详情抽屉耗时条与命中结果、查看会话 |
| 系统设置 | 5 个分区、模型/数据源状态、无密钥泄露 |
| 运行概览 | KPI、近 7 天双柱趋势、模式分布、检索性能、最近会话、快捷入口 |
| 示例问题 | 管理端 CRUD/筛选/排序；对话端欢迎页按 KB 加载、未配置不显示、点击填入输入框 |
| 回答反馈 | 对话端点赞/点踩高亮与刷新恢复；管理端反馈列表、好评/差评筛选、详情弹窗 Markdown 回答、查看会话；Dashboard 好评率 |
| 审计日志 | 管理端业务类型/操作类型筛选（知识库+修改 → 1 条）、详情字段级 diff（id 未变更不高亮，name/description 高亮）、原始快照 JSON |
| 对话端 | SSE 流式、停止生成、Enter/Shift+Enter、自动滚动策略、复制、推荐追问点击发送并能落库回显、参考来源按 PDF 聚合并仅展示回答实际使用的文档、PDF 原文预览（Range）、多文档分别引用、行内 `[n]` 编号清理、Markdown 渲染（代码块内 `arr[1]` 保留）、深色模式 |

## 6. 检索评测

执行命令：

```powershell
python eval/run_eval.py --kb-id e216f7d7-ff0a-4c84-85ca-2c21324537e5 --dataset eval/datasets/esp32_qa.jsonl
```

评测知识库 `Slice6 Eval KB` 仅包含 `esp32_datasheet_cn.pdf`（71 parent / 282 child chunks），数据集 `esp32_qa.jsonl`（20 题，sha256 `57d4b548…`），配置 `topK=20`、`rerankTopN=5`、`rrfK=60`、`seed=42`，Embedding `ollama/bge-m3`（1024 维），Reranker `qllama/bge-reranker-v2-m3`。

提交结果 `eval/results/2026-12-25-003/`，清理测试数据后使用同一配置复跑一次（`2026-12-26`）结果完全一致：

| 模式 | HitRate@5 | HitRate@20 | MRR | mean total_ms（run 003） |
|---|---|---|---|---|
| VECTOR | 0.8500 | 0.9000 | 0.6937 | 50.25 |
| BM25 | 0.9500 | 1.0000 | 0.8014 | 11.35 |
| HYBRID_RRF | 0.9000 | 1.0000 | 0.8151 | 27.10 |
| HYBRID_RRF_RERANK | 0.9500 | 0.9500 | 0.9250（20/20 应用精排，verified=true） | 10835.10 |

四种模式的指标均满足 `verified=true`；相对纯向量检索，`HYBRID_RRF_RERANK` 的 MRR 从 0.6937 提升到 0.9250，HitRate@5 从 0.85 提升到 0.95。

## 7. 未覆盖/限制

- 前端没有组件单元测试，UI 依赖 `e2e/smoke.mjs` 与人工/CDP 验收；
- 未做并发/压力测试与安全渗透测试（项目为本地演示，未启用登录鉴权）；
- LLM 上游偶发网络抖动（如 `Connection reset`）由 `LlmClient` 自动重试（默认 `app.llm.max-retries=2`、指数退避 500 ms，流式仅在尚未输出任何 `delta` 时重试）；重试耗尽后才通过 SSE `error` 事件提示，属于外部依赖问题，评测的检索接口不受影响；
- 测试数据已清空：仅保留 `Slice6 Eval KB`（ESP32 PDF），新增测试时请使用独立知识库并在结束后清理。
