import axios, { type AxiosInstance, type AxiosResponse } from 'axios'

/**
 * Response envelope returned by every backend endpoint (docs/api-contract.md):
 * { code: number, message: string, data: T }. code === 0 means success.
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

// Request interceptor: token injection hook.
// Auth is not implemented yet; once src/stores/auth.ts holds a token, add:
//   const auth = useAuthStore()
//   if (auth.token) config.headers.Authorization = `Bearer ${auth.token}`
// Keep this as a plain function (no store import) so the store module stays free
// of a circular dependency with the axios instance.
request.interceptors.request.use((config) => {
  return config
})

// Response interceptor: unwrap the { code, message, data } envelope so callers
// receive `data` directly, and turn non-zero codes into ApiError.
request.interceptors.response.use(
  (response: AxiosResponse<ApiResponse<unknown>>) => {
    const envelope = response.data
    // Streaming (SSE) and file downloads do not use the envelope.
    if (envelope === undefined || envelope === null || typeof envelope !== 'object' || !('code' in envelope)) {
      return response
    }
    if (envelope.code !== 0) {
      return Promise.reject(new ApiError(envelope.code, envelope.message))
    }
    response.data = envelope.data as never
    return response
  },
  (error) => {
    // 401 handling hook: clear the token and redirect to the login route once
    // authentication exists. Backend auth is not implemented yet, so this only
    // normalises the error into ApiError with the HTTP status as the code.
    const status: number | undefined = error.response?.status
    const message: string =
      error.response?.data?.message ?? error.message ?? 'Network error'
    return Promise.reject(new ApiError(status ?? -1, message))
  },
)

export default request
