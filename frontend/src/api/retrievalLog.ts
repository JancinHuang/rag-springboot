import request from './request'

import type { PageResponse, RetrievalLogDetail, RetrievalLogSummary } from '@/types/api'

export interface RetrievalLogQuery {
  page?: number
  size?: number
  mode?: string
  kbId?: string
  keyword?: string
}

/** Paginated retrieval logs (newest first), optionally filtered by mode / KB / query keyword. */
export async function list(params: RetrievalLogQuery = {}): Promise<PageResponse<RetrievalLogSummary>> {
  const response = await request.get<PageResponse<RetrievalLogSummary>>('/api/v1/retrieval-logs', {
    params,
  })
  return response.data
}

/** One retrieval log with its ranked result items (filename + parent chunk content). */
export async function detail(id: number): Promise<RetrievalLogDetail> {
  const response = await request.get<RetrievalLogDetail>(`/api/v1/retrieval-logs/${id}`)
  return response.data
}
