/**
 * API response types mirroring docs/api-contract.md and the backend DTOs.
 *
 * Timestamps are ISO-8601 strings produced by Jackson from LocalDateTime, so they
 * carry no timezone offset (e.g. "2026-12-24T23:17:50.133"). They are wall-clock
 * values in the application's local time; src/utils/datetime.ts documents the
 * offset-less parsing assumption.
 */

/** Application roles carried by the JWT and stored in the `user` table. */
export type UserRole = 'USER' | 'ADMIN'

export interface AuthUser {
  id: string
  username: string
  role: UserRole
}

/** POST /api/v1/auth/login and /api/v1/auth/register response. */
export interface AuthResponse {
  token: string
  tokenType: string
  /** Token lifetime in seconds. */
  expiresIn: number
  user: AuthUser
}

/** Admin user management row; never includes password hashes. */
export interface AdminUserResponse {
  id: string
  username: string
  role: UserRole
  enabled: boolean
  createdAt: string
}

export interface AdminUserCreateRequest {
  username: string
  password: string
  role: UserRole
}

export interface AdminUserUpdateRequest {
  role?: UserRole
  enabled?: boolean
}

export interface KnowledgeBaseResponse {
  id: string
  name: string
  description: string | null
  documentCount: number
  createdAt: string
  updatedAt: string
}

export interface KnowledgeBaseCreateRequest {
  name: string
  description?: string
}

export interface KnowledgeBaseUpdateRequest {
  name?: string
  description?: string
}

/** Document lifecycle statuses from docs/api-contract.md. */
export type DocumentStatus = 'PENDING' | 'PARSING' | 'CHUNKING' | 'EMBEDDING' | 'READY' | 'FAILED'

export interface DocumentResponse {
  id: string
  kbId: string
  filename: string
  mimeType: string
  sizeBytes: number
  status: DocumentStatus
  errorMessage: string | null
  chunkCount: number
  createdAt: string
}

/** Parent chunk with its child chunk count (GET /api/v1/documents/{docId}/chunks). */
export interface DocumentChunkResponse {
  parentId: string
  parentIndex: number
  content: string
  charStart: number
  charEnd: number
  childCount: number
}

/** Paginated payload returned by list endpoints (page is 1-based). */
export interface PageResponse<T> {
  page: number
  size: number
  total: number
  items: T[]
}

export interface ConversationResponse {
  id: string
  kbId: string
  title: string
  createdAt: string
  updatedAt: string
}

/** Citation attached to an assistant message (ordered by rank ASC). */
export interface ChatCitation {
  parentId: string
  chunkIndex: number
  docId: string
  rank: number
  score: number
}

export interface MessageResponse {
  id: string
  sessionId: string
  /** "user" or "assistant". */
  role: string
  content: string
  mode: string | null
  /** "UP", "DOWN" or null/undefined when no feedback was submitted. */
  feedback?: 'UP' | 'DOWN' | null
  /** Follow-up questions stored for an assistant message (empty/undefined when none). */
  suggestedQuestions?: string[]
  createdAt: string
  citations: ChatCitation[]
}

/** Retrieval modes (enum, case-sensitive, never renamed). */
export type RetrievalMode = 'VECTOR' | 'BM25' | 'HYBRID_RRF' | 'HYBRID_RRF_RERANK'

export interface RetrievalSearchRequest {
  kbId: string
  query: string
  mode: RetrievalMode
  topK?: number
  rerankTopN?: number
}

export interface RetrievalResult {
  parentId: string
  chunkIndex: number
  docId: string
  content: string
  score: number
  rank: number
  /** VECTOR | BM25 | HYBRID | RERANK */
  source: string
}

/** Telemetry keys stay snake_case in JSON per docs/api-contract.md. */
export interface RetrievalTelemetry {
  recall_ms: number
  rerank_ms: number
  ttft_ms: number
  total_ms: number
}

export interface RetrievalResponse {
  mode: RetrievalMode
  query: string
  results: RetrievalResult[]
  telemetry: RetrievalTelemetry
}

/** GET /api/v1/retrieval-logs list row. */
export interface RetrievalLogSummary {
  id: number
  kbId: string
  kbName: string | null
  messageId: string | null
  sessionId: string | null
  mode: RetrievalMode | string
  queryText: string
  recallMs: number
  rerankMs: number
  ttftMs: number
  totalMs: number
  resultCount: number
  createdAt: string
}

/** One ranked result item of a retrieval log detail. */
export interface RetrievalLogItem {
  rank: number
  parentId: string
  parentIndex: number | null
  chunkIndex: number
  docId: string
  filename: string | null
  score: number
  content: string | null
}

/** GET /api/v1/retrieval-logs/{id}. */
export interface RetrievalLogDetail extends RetrievalLogSummary {
  items: RetrievalLogItem[]
}

/** GET /api/v1/system/settings (sanitized read-only process configuration). */
export interface SystemSettingsResponse {
  server: {
    port: number
    maxFileSize: string
    maxRequestSize: string
  }
  engine: Record<string, string>
  chat: {
    sseTimeoutMs: number
    historyMessages: number
    queryRewriteEnabled: boolean
  }
  retrieval: {
    defaultTopK: number
    maxTopK: number
    defaultRerankTopN: number
    maxRerankTopN: number
    maxQueryLength: number
    rrfK: number
    modes: string[]
    features: Record<string, boolean>
  }
  llm: {
    configured: boolean
    model: string
    baseUrl: string
    apiKeyConfigured: boolean
    temperature: number
    connectTimeoutMs: number
    responseTimeoutMs: number
    streamTimeoutMs: number
  }
  embedding: {
    provider: string
    configured: boolean
    model: string
    baseUrl: string
    apiKeyConfigured: boolean
    dimension: number
    batchSize: number
    connectTimeoutMs: number
    readTimeoutMs: number
    maxRetries: number
    retryBackoffMs: number
  }
  reranker: {
    configured: boolean
    provider: string
    model: string
    url: string
    apiKeyConfigured: boolean
    connectTimeoutMs: number
    readTimeoutMs: number
  }
  storage: {
    uploadRoot: string
    bm25IndexPath: string
  }
  mysql: {
    host: string
    port: string
    database: string
    status: string
  }
  postgres: {
    host: string
    port: string
    database: string
    status: string
  }
}

export interface DashboardModeCount {
  mode: string
  count: number
}

export interface DashboardDailyCount {
  date: string
  messages: number
  retrievals: number
}

export interface DashboardRoleCount {
  role: string
  count: number
}

export interface DashboardUserDailyCount {
  date: string
  count: number
}

/** GET /api/v1/dashboard/overview. Aggregates only; no conversation titles/content. */
export interface DashboardOverviewResponse {
  knowledgeBases: number
  documents: number
  documentsReady: number
  documentsProcessing: number
  documentsFailed: number
  conversations: number
  messages: number
  assistantMessages: number
  feedbackUp: number
  feedbackDown: number
  retrievalLogs: number
  chatRetrievalLogs: number
  avgRecallMs: number
  avgRerankMs: number
  avgTtftMs: number
  avgTotalMs: number
  p95TotalMs: number
  usersTotal: number
  activeUsers7d: number
  modeDistribution: DashboardModeCount[]
  dailyTrend: DashboardDailyCount[]
  roleDistribution: DashboardRoleCount[]
  newUsersTrend: DashboardUserDailyCount[]
}

/** Configured chat welcome-screen example question (per knowledge base). */
export interface SampleQuestionResponse {
  id: string
  kbId: string
  kbName: string | null
  question: string
  sortOrder: number
  createdAt: string
  updatedAt: string
}

export interface SampleQuestionRequest {
  kbId?: string
  question?: string
  sortOrder?: number
}

/** One audit log entry (GET /api/v1/audit-logs). */
export interface AuditLogResponse {
  id: number
  bizType: string
  bizId: string
  bizName: string | null
  operation: string
  operator: string
  before: Record<string, unknown> | null
  after: Record<string, unknown> | null
  createdAt: string
}

/** One assistant answer with UP/DOWN feedback, enriched for admin review (GET /api/v1/feedback). */
export interface FeedbackRecordResponse {
  messageId: string
  sessionId: string
  sessionTitle: string | null
  kbId: string
  kbName: string | null
  question: string | null
  answer: string
  mode: string | null
  rating: 'UP' | 'DOWN' | string
  createdAt: string
}
