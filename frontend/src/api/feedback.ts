import request from './request'

import type { FeedbackRecordResponse, PageResponse } from '@/types/api'

export interface FeedbackQuery {
  page?: number
  size?: number
  rating?: 'UP' | 'DOWN' | ''
}

/** Admin feedback review: paginated UP/DOWN records with question/answer context. */
export async function list(params: FeedbackQuery = {}): Promise<PageResponse<FeedbackRecordResponse>> {
  const response = await request.get<PageResponse<FeedbackRecordResponse>>('/api/v1/feedback', {
    params: {
      page: params.page,
      size: params.size,
      rating: params.rating || undefined,
    },
  })
  return response.data
}
