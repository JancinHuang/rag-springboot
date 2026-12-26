import request from './request'

import type { SampleQuestionRequest, SampleQuestionResponse } from '@/types/api'

/** Admin list: all sample questions, optionally filtered by knowledge base. */
export async function list(kbId?: string): Promise<SampleQuestionResponse[]> {
  const response = await request.get<SampleQuestionResponse[]>('/api/v1/sample-questions', {
    params: kbId ? { kbId } : undefined,
  })
  return response.data
}

/** Chat welcome screen: sample questions configured for one knowledge base. */
export async function listForKb(kbId: string): Promise<SampleQuestionResponse[]> {
  const response = await request.get<SampleQuestionResponse[]>(
    `/api/v1/knowledge-bases/${encodeURIComponent(kbId)}/sample-questions`,
  )
  return response.data
}

export async function create(payload: SampleQuestionRequest): Promise<SampleQuestionResponse> {
  const response = await request.post<SampleQuestionResponse>('/api/v1/sample-questions', payload)
  return response.data
}

export async function update(
  id: string,
  payload: SampleQuestionRequest,
): Promise<SampleQuestionResponse> {
  const response = await request.put<SampleQuestionResponse>(
    `/api/v1/sample-questions/${encodeURIComponent(id)}`,
    payload,
  )
  return response.data
}

export async function remove(id: string): Promise<void> {
  await request.delete(`/api/v1/sample-questions/${encodeURIComponent(id)}`)
}
