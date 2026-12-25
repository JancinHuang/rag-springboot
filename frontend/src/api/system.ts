import request from './request'

import type { SystemSettingsResponse } from '@/types/api'

/** Read-only process configuration (secrets are never returned by the backend). */
export async function getSettings(): Promise<SystemSettingsResponse> {
  const response = await request.get<SystemSettingsResponse>('/api/v1/system/settings')
  return response.data
}
