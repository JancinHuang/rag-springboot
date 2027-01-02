import axios, { type AxiosInstance, type AxiosResponse } from 'axios'

import { clearAuth, getToken } from '@/utils/authStorage'

/**
 * Response envelope returned by every backend endpoint (docs/api-contract.md):
 * { code: number, message: string, data: T }. code === 0 means success.
 * Security errors (401/403) from the filter chain use the same envelope.
 */
export interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

/** Business error carrying the envelope's code/message, thrown by the interceptor. */
export class ApiError extends Error {
  readonly code: number

  constructor(code: number, message: string) {
    super(message)
    this.name = 'ApiError'
    this.code = code
  }
}

export const request: AxiosInstance = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL,
  timeout: 30000,
  // No default Content-Type on purpose: axios sends application/json for object
  // bodies by itself, and a hard-coded JSON default would make axios serialize
  // FormData uploads into JSON (the browser must set the multipart boundary).
})

/** Injects the JWT for every request; auth endpoints are unaffected (no token stored yet). */
request.interceptors.request.use((config) => {
  const token = getToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

function isAuthEndpoint(url: string | undefined): boolean {
  if (!url) {
    return false
  }
  return url.includes('/api/v1/auth/login') || url.includes('/api/v1/auth/register')
}

/**
 * Extracts { code, message } from an error body. With responseType: 'blob' (document
 * download/preview) the error body is a Blob containing the JSON envelope, so it must be
 * read as text first instead of being treated as a plain object.
 */
async function readErrorEnvelope(data: unknown): Promise<{ code?: number; message?: string }> {
  if (data instanceof Blob) {
    try {
      const text = await data.text()
      const parsed = JSON.parse(text) as { code?: unknown; message?: unknown }
      return {
        code: typeof parsed.code === 'number' ? parsed.code : undefined,
        message: typeof parsed.message === 'string' ? parsed.message : undefined,
      }
    } catch {
      return {}
    }
  }
  if (data && typeof data === 'object') {
    const obj = data as { code?: unknown; message?: unknown }
    return {
      code: typeof obj.code === 'number' ? obj.code : undefined,
      message: typeof obj.message === 'string' ? obj.message : undefined,
    }
  }
  return {}
}

function redirectToLogin(): void {
  clearAuth()
  if (typeof window !== 'undefined' && window.location.pathname !== '/login') {
    const redirect = `${window.location.pathname}${window.location.search}`
    window.location.assign(`/login?redirect=${encodeURIComponent(redirect)}`)
  }
}

// Response interceptor: unwrap the { code, message, data } envelope so callers
// receive `data` directly, and turn non-zero codes into ApiError.
request.interceptors.response.use(
  (response: AxiosResponse<ApiResponse<unknown>>) => {
    const envelope = response.data
    // Streaming (SSE) and binary/blob downloads do not use the envelope.
    if (envelope === undefined || envelope === null || typeof envelope !== 'object' || !('code' in envelope)) {
      return response
    }
    if (envelope.code !== 0) {
      return Promise.reject(new ApiError(envelope.code, envelope.message))
    }
    response.data = envelope.data as never
    return response
  },
  async (error) => {
    const status: number | undefined = error.response?.status
    const requestUrl: string | undefined = error.config?.url
    const envelope = await readErrorEnvelope(error.response?.data)
    const code = envelope.code ?? status ?? -1
    const message: string = envelope.message ?? error.message ?? 'Network error'
    // 401 on any authenticated call: clear the session and send the browser to /login.
    // Login/register 401s (wrong credentials) stay on the page and surface the message.
    if (status === 401 && !isAuthEndpoint(requestUrl)) {
      redirectToLogin()
    }
    return Promise.reject(new ApiError(code, message))
  },
)

export default request
