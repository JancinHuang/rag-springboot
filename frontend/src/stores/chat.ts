import { defineStore } from 'pinia'
import { ref } from 'vue'

import { chatStream } from '@/api/chatStream'
import { ApiError } from '@/api/request'
import { useConversationStore } from '@/stores/conversation'
import { toErrorMessage } from '@/stores/kb'
import type { ChatCitation, MessageResponse, RetrievalMode, RetrievalTelemetry } from '@/types/api'

let localIdCounter = 0

function localId(prefix: string): string {
  localIdCounter += 1
  return `local-${prefix}-${Date.now()}-${localIdCounter}`
}

/**
 * Chat conversation state shared by ChatLayout (KB selector / sidebar) and ChatView.
 *
 * New-session flow: the first message sends sessionId=null, the backend creates a
 * session and returns its id in the citations/done events; the id is kept here and
 * reused by later messages. Historical sessions are opened via openSession(), which
 * reuses the conversation store's message loader.
 */
export const useChatStore = defineStore('chat', () => {
  /** KB selected in the chat header; shared with ChatView for sending. */
  const selectedKbId = ref('')
  /** KB bound to the current conversation; once set, sends always use it. */
  const sessionKbId = ref<string | null>(null)
  /** Current backend session id (null until the first message starts a session). */
  const sessionId = ref<string | null>(null)
  /** Messages of the current chat (optimistic user + completed assistant turns). */
  const messages = ref<MessageResponse[]>([])
  const streaming = ref(false)
  /** True while a historical session's messages are being fetched. */
  const loadingSession = ref(false)
  /** Content accumulated from `delta` events for the assistant message being streamed. */
  const streamingContent = ref('')
  /** Citations received for the in-flight assistant message (shown before `done`). */
  const streamingCitations = ref<ChatCitation[]>([])
  const error = ref<string | null>(null)
  const lastTelemetry = ref<RetrievalTelemetry | null>(null)
  const lastAssistantMessageId = ref<string | null>(null)
  /** Follow-up questions suggested by the backend's "done" event for the latest answer. */
  const lastSuggestedQuestions = ref<string[]>([])

  /** Controller of the in-flight chat stream, aborted by stopStreaming(). */
  let activeController: AbortController | null = null
  let stopRequested = false

  /** Stops the in-flight answer but keeps whatever content has already streamed. */
  function stopStreaming(): void {
    if (!streaming.value || !activeController) {
      return
    }
    stopRequested = true
    activeController.abort()
  }

  /** Clears the current conversation so the next message starts a fresh session. */
  function startNewChat(): void {
    if (streaming.value) {
      return
    }
    sessionId.value = null
    sessionKbId.value = null
    messages.value = []
    streamingContent.value = ''
    streamingCitations.value = []
    error.value = null
    lastTelemetry.value = null
    lastAssistantMessageId.value = null
    lastSuggestedQuestions.value = []
  }

  /**
   * Opens a historical conversation: reuses conversationStore.select() to fetch its
   * messages, copies them into this store and adopts the conversation's KB.
   */
  async function openSession(id: string): Promise<void> {
    if (streaming.value) {
      return
    }
    const conversationStore = useConversationStore()
    loadingSession.value = true
    error.value = null
    try {
      await conversationStore.select(id)
      sessionId.value = id
      messages.value = conversationStore.orderedMessages.map((message) => ({ ...message }))
      streamingContent.value = ''
      streamingCitations.value = []
      lastTelemetry.value = null
      lastAssistantMessageId.value = null
      lastSuggestedQuestions.value = []
      const conversation = conversationStore.selected
      if (conversation?.kbId) {
        selectedKbId.value = conversation.kbId
        sessionKbId.value = conversation.kbId
      } else {
        sessionKbId.value = null
      }
    } finally {
      loadingSession.value = false
    }
  }

  async function sendMessage(
    kbId: string,
    question: string,
    mode: RetrievalMode,
    requestSessionId: string | null = sessionId.value,
  ): Promise<void> {
    const trimmed = question.trim()
    if (streaming.value) {
      return
    }
    // Once a conversation has started its KB is fixed; never switch mid-session.
    const effectiveKbId = sessionKbId.value ?? kbId
    if (!effectiveKbId) {
      throw new Error('请先选择知识库')
    }
    if (!trimmed) {
      throw new Error('请输入问题')
    }
    sessionKbId.value = effectiveKbId

    const startedNewSession = !requestSessionId
    // Optimistic user turn: shown immediately while the stream is starting.
    const optimisticUserId = localId('user')
    messages.value.push({
      id: optimisticUserId,
      sessionId: sessionId.value ?? '',
      role: 'user',
      content: trimmed,
      mode,
      createdAt: new Date().toISOString(),
      citations: [],
    })
    streaming.value = true
    streamingContent.value = ''
    streamingCitations.value = []
    error.value = null
    lastTelemetry.value = null
    lastSuggestedQuestions.value = []

    const controller = new AbortController()
    activeController = controller
    stopRequested = false
    let doneReceived = false
    let streamError: ApiError | null = null
    try {
      await chatStream(
        { kbId: effectiveKbId, question: trimmed, mode, sessionId: requestSessionId ?? null },
        {
          onCitations: (payload) => {
            if (payload.sessionId) {
              sessionId.value = payload.sessionId
            }
            streamingCitations.value = payload.citations ?? []
          },
          onDelta: (text) => {
            streamingContent.value += text
          },
          onDone: (payload) => {
            doneReceived = true
            if (payload.sessionId) {
              sessionId.value = payload.sessionId
            }
            lastTelemetry.value = payload.telemetry ?? null
            lastSuggestedQuestions.value = payload.suggestedQuestions ?? []
            const assistantId = payload.messageId || localId('assistant')
            lastAssistantMessageId.value = assistantId
            // Show only documents the final answer actually used; the citations event
            // carries all retrieval candidates and is filtered by done.usedDocIds.
            const usedDocIds = new Set(payload.usedDocIds ?? [])
            const usedCitations = streamingCitations.value.filter((citation) =>
              usedDocIds.has(citation.docId),
            )
            messages.value.push({
              id: assistantId,
              sessionId: payload.sessionId ?? sessionId.value ?? '',
              role: 'assistant',
              content: streamingContent.value,
              mode,
              createdAt: new Date().toISOString(),
              citations: usedCitations,
              suggestedQuestions: payload.suggestedQuestions ?? [],
            })
            streamingContent.value = ''
            streamingCitations.value = []
          },
          onError: (code, message) => {
            streamError = new ApiError(code, message)
          },
        },
        { signal: controller.signal },
      )
      if (streamError) {
        throw streamError
      }
      if (!doneReceived && !stopRequested) {
        throw new Error('对话流意外中断')
      }
    } catch (err) {
      if (!stopRequested) {
        error.value = toErrorMessage(err)
        // Failed turns leave no records on the backend: roll back the optimistic user
        // message and, if the request started a new session, forget the server session id
        // (the backend deletes the newly created session on failure).
        messages.value = messages.value.filter((message) => message.id !== optimisticUserId)
        if (startedNewSession) {
          sessionId.value = null
          sessionKbId.value = null
        }
        streamingContent.value = ''
        streamingCitations.value = []
        throw err
      }
      // Aborted by the user: keep the partial answer below instead of failing.
    } finally {
      if (stopRequested && !doneReceived) {
        const partial = streamingContent.value
        if (partial) {
          messages.value.push({
            id: localId('assistant'),
            sessionId: sessionId.value ?? '',
            role: 'assistant',
            content: partial,
            mode,
            createdAt: new Date().toISOString(),
            citations: [],
          })
        }
        streamingContent.value = ''
        streamingCitations.value = []
      }
      streaming.value = false
      activeController = null
      stopRequested = false
    }
  }

  return {
    selectedKbId,
    sessionKbId,
    sessionId,
    messages,
    streaming,
    loadingSession,
    streamingContent,
    streamingCitations,
    error,
    lastTelemetry,
    lastAssistantMessageId,
    lastSuggestedQuestions,
    startNewChat,
    openSession,
    sendMessage,
    stopStreaming,
  }
})
