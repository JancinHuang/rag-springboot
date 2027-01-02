import request from './request'

import type {
  AdminUserCreateRequest,
  AdminUserResponse,
  AdminUserUpdateRequest,
  PageResponse,
  UserRole,
} from '@/types/api'

export interface AdminUserQuery {
  page?: number
  size?: number
  keyword?: string
  role?: UserRole | ''
  enabled?: boolean | ''
}

/** Admin user list: paginated with keyword/role/enabled filters. */
export async function list(params: AdminUserQuery = {}): Promise<PageResponse<AdminUserResponse>> {
  const response = await request.get<PageResponse<AdminUserResponse>>('/api/v1/admin/users', {
    params: {
      page: params.page,
      size: params.size,
      keyword: params.keyword || undefined,
      role: params.role || undefined,
      enabled: params.enabled === '' || params.enabled === undefined ? undefined : params.enabled,
    },
  })
  return response.data
}

export async function create(body: AdminUserCreateRequest): Promise<AdminUserResponse> {
  const response = await request.post<AdminUserResponse>('/api/v1/admin/users', body)
  return response.data
}

export async function update(id: string, body: AdminUserUpdateRequest): Promise<AdminUserResponse> {
  const response = await request.put<AdminUserResponse>(
    `/api/v1/admin/users/${encodeURIComponent(id)}`,
    body,
  )
  return response.data
}

export async function resetPassword(id: string, password: string): Promise<void> {
  await request.put(`/api/v1/admin/users/${encodeURIComponent(id)}/password`, { password })
}
