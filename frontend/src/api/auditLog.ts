import request from './request'

import type { AuditLogResponse, PageResponse } from '@/types/api'

export interface AuditLogQuery {
  page?: number
  size?: number
  bizType?: string
  operation?: string
}

/** Paginated business mutation audit trail (newest first), optionally filtered. */
export async function list(params: AuditLogQuery = {}): Promise<PageResponse<AuditLogResponse>> {
  const response = await request.get<PageResponse<AuditLogResponse>>('/api/v1/audit-logs', {
    params: {
      page: params.page,
      size: params.size,
      bizType: params.bizType || undefined,
      operation: params.operation || undefined,
    },
  })
  return response.data
}
