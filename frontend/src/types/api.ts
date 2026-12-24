/**
 * API response types mirroring docs/api-contract.md and the backend DTOs.
 *
 * Timestamps are ISO-8601 strings produced by Jackson from LocalDateTime, so they
 * carry no timezone offset (e.g. "2026-12-25T01:47:52.782"). They are wall-clock
 * values in the application's local time; `baseUrl` in src/utils/datetime.ts
 * handles the "no offset" case.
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
