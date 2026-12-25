import request from './request'

import type {
  DocumentChunkResponse,
  DocumentResponse,
  PageResponse,
} from '@/types/api'

/**
 * Document endpoints (docs/api-contract.md). The axios response interceptor
 * unwraps the { code, message, data } envelope, so each helper returns data.
 */

export async function list(
  kbId: string,
  page: number,
  size: number,
): Promise<PageResponse<DocumentResponse>> {
  const response = await request.get<PageResponse<DocumentResponse>>(
    `/api/v1/knowledge-bases/${encodeURIComponent(kbId)}/documents`,
    { params: { page, size } },
  )
  return response.data
}

/**
 * Uploads one file as multipart/form-data (field name `file`). No Content-Type
 * is set here: the browser must add the multipart boundary, and request.ts has
 * no default JSON Content-Type for exactly this reason.
 */
export async function upload(kbId: string, file: File): Promise<DocumentResponse> {
  const form = new FormData()
  form.append('file', file)
  // Uploads may be up to 100MB; the shared 30s timeout is too short for that.
  const response = await request.post<DocumentResponse>(
    `/api/v1/knowledge-bases/${encodeURIComponent(kbId)}/documents`,
    form,
    { timeout: 300000 },
  )
  return response.data
}

export async function get(docId: string): Promise<DocumentResponse> {
  const response = await request.get<DocumentResponse>(
    `/api/v1/documents/${encodeURIComponent(docId)}`,
  )
  return response.data
}

export async function remove(docId: string): Promise<void> {
  await request.delete(`/api/v1/documents/${encodeURIComponent(docId)}`)
}

export async function chunks(docId: string): Promise<DocumentChunkResponse[]> {
  const response = await request.get<DocumentChunkResponse[]>(
    `/api/v1/documents/${encodeURIComponent(docId)}/chunks`,
  )
  return response.data
}

/** Direct URL of the stored original file (inline preview by default, attachment when download=true). */
export function fileUrl(docId: string, download = false): string {
  const baseUrl = import.meta.env.VITE_API_BASE_URL ?? ''
  return `${baseUrl}/api/v1/documents/${encodeURIComponent(docId)}/file${download ? '?download=true' : ''}`
}
