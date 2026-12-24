import request from './request'

import type {
  KnowledgeBaseCreateRequest,
  KnowledgeBaseResponse,
  KnowledgeBaseUpdateRequest,
} from '@/types/api'

/**
 * Knowledge base endpoints (docs/api-contract.md). The axios response interceptor
 * already unwraps the { code, message, data } envelope, so every call resolves to
 * the payload itself.
 */

export async function list(): Promise<KnowledgeBaseResponse[]> {
  const response = await request.get<KnowledgeBaseResponse[]>('/api/v1/knowledge-bases')
  return response.data
}

export async function get(id: string): Promise<KnowledgeBaseResponse> {
  const response = await request.get<KnowledgeBaseResponse>(
    `/api/v1/knowledge-bases/${encodeURIComponent(id)}`,
  )
  return response.data
}

export async function create(body: KnowledgeBaseCreateRequest): Promise<KnowledgeBaseResponse> {
  const response = await request.post<KnowledgeBaseResponse>('/api/v1/knowledge-bases', body)
  return response.data
}

export async function update(
  id: string,
  body: KnowledgeBaseUpdateRequest,
): Promise<KnowledgeBaseResponse> {
  const response = await request.put<KnowledgeBaseResponse>(
    `/api/v1/knowledge-bases/${encodeURIComponent(id)}`,
    body,
  )
  return response.data
}

export async function remove(id: string): Promise<void> {
  await request.delete(`/api/v1/knowledge-bases/${encodeURIComponent(id)}`)
}
