import request from './request'

import type { RetrievalResponse, RetrievalSearchRequest } from '@/types/api'

/**
 * Retrieval endpoints (docs/api-contract.md). The axios response interceptor
 * unwraps the { code, message, data } envelope, so this resolves to the payload.
 */
export async function search(body: RetrievalSearchRequest): Promise<RetrievalResponse> {
  const response = await request.post<RetrievalResponse>('/api/v1/retrieval/search', body)
  return response.data
}
