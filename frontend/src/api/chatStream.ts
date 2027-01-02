import { clearAuth, getToken } from '@/utils/authStorage'
import { ApiError } from './request'

import type { ChatCitation, RetrievalMode, RetrievalTelemetry } from '@/types/api'

function redirectToLogin(): void {
  clearAuth()
  if (typeof window !== 'undefined' && window.location.pathname !== '/login') {
    const redirect = `${window.location.pathname}${window.location.search}`
    window.location.assign(`/login?redirect=${encodeURIComponent(redirect)}`)
  }
}

export interface ChatStreamRequest {
  kbId: string
  question: string
  mode: RetrievalMode
  sessionId: string | null
}

export interface ChatCitationsPayload {
  sessionId: string
  messageId: string
  citations: ChatCitation[]
}

export interface ChatDonePayload {
  sessionId: string
  messageId: string
  telemetry: RetrievalTelemetry | null
  suggestedQuestions: string[]
  /** DocIds the final answer actually used; only these source chips are shown. */
  usedDocIds: string[]
}

export interface ChatStreamHandlers {
  onCitations?: (payload: ChatCitationsPayload) => void
  onDelta?: (text: string) => void
  onDone?: (payload: ChatDonePayload) => void
  onError?: (code: number, message: string) => void
}

export interface ChatStreamOptions {
  /** Aborts the underlying fetch and stream reader (used by "停止生成"). */
  signal?: AbortSignal
}

interface SseEvent {
  event: string
  data: string
}

/**
 * Parses one SSE block (lines separated by \n). Supports multiple `data:` lines
 * joined with \n, ignores comments (: lines) and other fields.
 */
function parseEventBlock(block: string): SseEvent | null {
  let event = 'message'
  const dataLines: string[] = []
  for (const line of block.split('\n')) {
    if (line === '' || line.startsWith(':')) {
      continue
    }
    const colon = line.indexOf(':')
    const field = colon === -1 ? line : line.slice(0, colon)
    let value = colon === -1 ? '' : line.slice(colon + 1)
    if (value.startsWith(' ')) {
      value = value.slice(1)
    }
    if (field === 'event') {
      event = value
    } else if (field === 'data') {
      dataLines.push(value)
    }
  }
  if (dataLines.length === 0) {
    return null
  }
  return { event, data: dataLines.join('\n') }
}

/**
 * POST /api/v1/chat/stream and parse the text/event-stream response with the
 * native fetch ReadableStream reader. Events: citations -> delta* -> done | error.
 * Validation failures (400/404) arrive before the stream starts as a JSON envelope
 * with a non-2xx status and are thrown as ApiError.
 */
export async function chatStream(
  request: ChatStreamRequest,
  handlers: ChatStreamHandlers,
  options: ChatStreamOptions = {},
): Promise<void> {
  const baseUrl = import.meta.env.VITE_API_BASE_URL ?? ''
  // Native fetch bypasses request.ts's Axios interceptor, so the Bearer token must be
  // attached here explicitly (otherwise the backend answers 401 and we bounce to /login).
  const headers: Record<string, string> = {
    'Content-Type': 'application/json; charset=UTF-8',
    Accept: 'text/event-stream',
  }
  const token = getToken()
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }
  const response = await fetch(`${baseUrl}/api/v1/chat/stream`, {
    method: 'POST',
    headers,
    body: JSON.stringify(request),
    signal: options.signal,
  })

  if (!response.ok) {
    let code = response.status
    let message = response.statusText || `Request failed (${response.status})`
    try {
      const body = (await response.json()) as { code?: number; message?: string }
      if (typeof body?.code === 'number') {
        code = body.code
      }
      if (typeof body?.message === 'string' && body.message) {
        message = body.message
      }
    } catch {
      // Non-JSON error body: keep the HTTP status / statusText.
    }
    if (response.status === 401) {
      redirectToLogin()
    }
    throw new ApiError(code, message)
  }

  if (!response.body) {
    throw new ApiError(response.status, 'SSE response has no body')
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  const dispatch = (block: string): void => {
    const parsed = parseEventBlock(block)
    if (!parsed) {
      return
    }
    let payload: unknown = null
    try {
      payload = parsed.data ? JSON.parse(parsed.data) : null
    } catch {
      return // Ignore malformed JSON payloads.
    }
    switch (parsed.event) {
      case 'citations': {
        const p = payload as ChatCitationsPayload
        handlers.onCitations?.({
          sessionId: p.sessionId,
          messageId: p.messageId,
          citations: p.citations ?? [],
        })
        break
      }
      case 'delta':
        handlers.onDelta?.((payload as { text?: string } | null)?.text ?? '')
        break
      case 'done': {
        const p = payload as ChatDonePayload
        handlers.onDone?.({
          sessionId: p.sessionId,
          messageId: p.messageId,
          telemetry: p.telemetry ?? null,
          suggestedQuestions: Array.isArray(p.suggestedQuestions)
            ? p.suggestedQuestions.filter(
                (item): item is string => typeof item === 'string' && item.trim().length > 0,
              )
            : [],
          usedDocIds: Array.isArray(p.usedDocIds)
            ? p.usedDocIds.filter(
                (item): item is string => typeof item === 'string' && item.trim().length > 0,
              )
            : [],
        })
        break
      }
      case 'error': {
        const p = payload as { code?: number; message?: string } | null
        handlers.onError?.(
          typeof p?.code === 'number' ? p.code : 500,
          p?.message || 'Chat stream error',
        )
        break
      }
      default:
        break
    }
  }

  for (;;) {
    const { value, done } = await reader.read()
    if (done) {
      break
    }
    buffer = (buffer + decoder.decode(value, { stream: true })).replace(/\r\n/g, '\n')
    let boundary = buffer.indexOf('\n\n')
    while (boundary !== -1) {
      const block = buffer.slice(0, boundary)
      buffer = buffer.slice(boundary + 2)
      dispatch(block)
      boundary = buffer.indexOf('\n\n')
    }
  }
  buffer = (buffer + decoder.decode()).replace(/\r\n/g, '\n')
  if (buffer.trim()) {
    dispatch(buffer.trim())
  }
}
