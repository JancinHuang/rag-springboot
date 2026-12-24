import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import * as conversationApi from '@/api/conversation'
import { toErrorMessage } from '@/stores/kb'
import type { ConversationResponse, MessageResponse } from '@/types/api'

/**
 * Conversation list + the selected session's messages.
 *
 * The list is ordered by updatedAt DESC and paginated by the server. Loading the
 * list auto-selects the first session when nothing (or a removed session) is
 * selected; messages of the selected session are fetched on selection.
 */
export const useConversationStore = defineStore('conversation', () => {
  const items = ref<ConversationResponse[]>([])
  const page = ref(1)
  const size = ref(20)
  const total = ref(0)
  const loading = ref(false)
  const error = ref<string | null>(null)
  const removing = ref<string | null>(null)

  const selectedId = ref<string | null>(null)
  const messages = ref<MessageResponse[]>([])
  const messagesLoading = ref(false)
  const messagesError = ref<string | null>(null)

  const isEmpty = computed(() => !loading.value && items.value.length === 0)
  const selected = computed(
    () => items.value.find((conversation) => conversation.id === selectedId.value) ?? null,
  )
  /** Defensive sort by createdAt ASC (then id ASC); the API already returns that order. */
  const orderedMessages = computed(() =>
    [...messages.value].sort(
      (a, b) => a.createdAt.localeCompare(b.createdAt) || a.id.localeCompare(b.id),
    ),
  )

  async function loadMessages(sessionId: string): Promise<void> {
    messagesLoading.value = true
    messagesError.value = null
    try {
      const rows = await conversationApi.messages(sessionId)
      // Ignore a slow response for a session that is no longer selected.
      if (selectedId.value === sessionId) {
        messages.value = rows
      }
    } catch (err) {
      if (selectedId.value === sessionId) {
        messagesError.value = toErrorMessage(err)
        messages.value = []
      }
      throw err
    } finally {
      if (selectedId.value === sessionId) {
        messagesLoading.value = false
      }
    }
  }

  async function select(sessionId: string): Promise<void> {
    selectedId.value = sessionId
    messages.value = []
    await loadMessages(sessionId)
  }

  async function load(options: { page?: number; size?: number } = {}): Promise<void> {
    if (options.page !== undefined) {
      page.value = options.page
    }
    if (options.size !== undefined) {
      size.value = options.size
    }
    loading.value = true
    error.value = null
    try {
      const data = await conversationApi.list(page.value, size.value)
      items.value = data.items
      total.value = data.total
      page.value = data.page
      size.value = data.size
      if (selectedId.value && items.value.some((c) => c.id === selectedId.value)) {
        return
      }
      const first = items.value[0]
      if (first) {
        await select(first.id)
      } else {
        selectedId.value = null
        messages.value = []
        messagesError.value = null
      }
    } catch (err) {
      error.value = toErrorMessage(err)
      throw err
    } finally {
      loading.value = false
    }
  }

  async function remove(sessionId: string): Promise<void> {
    removing.value = sessionId
    try {
      await conversationApi.remove(sessionId)
      if (selectedId.value === sessionId) {
        selectedId.value = null
        messages.value = []
        messagesError.value = null
      }
      // Deleting the last row of a later page would leave an empty page behind.
      const nextPage = items.value.length <= 1 && page.value > 1 ? page.value - 1 : page.value
      await load({ page: nextPage })
    } finally {
      removing.value = null
    }
  }

  return {
    items,
    page,
    size,
    total,
    loading,
    error,
    removing,
    selectedId,
    selected,
    messages,
    orderedMessages,
    messagesLoading,
    messagesError,
    isEmpty,
    load,
    select,
    loadMessages,
    remove,
  }
})
