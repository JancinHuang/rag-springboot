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
