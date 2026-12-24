/**
 * API response types mirroring docs/api-contract.md and the backend DTOs.
 *
 * Timestamps are ISO-8601 strings produced by Jackson from LocalDateTime, so they
 * carry no timezone offset (e.g. "2026-12-24T23:17:50.133"). They are wall-clock
 * values in the application's local time; src/utils/datetime.ts documents the
 * offset-less parsing assumption.
 */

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
