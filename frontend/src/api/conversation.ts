import request from './request'

import type { ConversationResponse, MessageResponse, PageResponse } from '@/types/api'

/**
 * Conversation endpoints (docs/api-contract.md). The axios response interceptor
 * unwraps the { code, message, data } envelope, so each helper returns data.
 */

export async function list(page: number, size: number): Promise<PageResponse<ConversationResponse>> {
  const response = await request.get<PageResponse<ConversationResponse>>('/api/v1/conversations', {
    params: { page, size },
  })
  return response.data
}

export async function messages(sessionId: string): Promise<MessageResponse[]> {
  const response = await request.get<MessageResponse[]>(
    `/api/v1/conversations/${encodeURIComponent(sessionId)}/messages`,
  )
  return response.data
}

export async function remove(sessionId: string): Promise<void> {
  await request.delete(`/api/v1/conversations/${encodeURIComponent(sessionId)}`)
}

export async function rename(sessionId: string, title: string): Promise<void> {
  await request.put(`/api/v1/conversations/${encodeURIComponent(sessionId)}`, { title })
}
