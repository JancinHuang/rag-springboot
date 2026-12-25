import request from './request'

import type { DashboardOverviewResponse } from '@/types/api'

/** Aggregated dashboard metrics (counts, retrieval latency, mode distribution, 7-day trend). */
export async function getOverview(): Promise<DashboardOverviewResponse> {
  const response = await request.get<DashboardOverviewResponse>('/api/v1/dashboard/overview')
  return response.data
}
