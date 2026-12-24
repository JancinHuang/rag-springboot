import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import * as documentApi from '@/api/document'
import { toErrorMessage } from '@/stores/kb'
import type { DocumentResponse, DocumentStatus } from '@/types/api'

/** Statuses after which the document will not change again (no more polling). */
const TERMINAL_STATUSES: ReadonlySet<DocumentStatus> = new Set<DocumentStatus>(['READY', 'FAILED'])

export const POLL_INTERVAL_MS = 3000

export function isTerminalStatus(status: DocumentStatus): boolean {
  return TERMINAL_STATUSES.has(status)
}

/**
 * Documents of the currently opened knowledge base plus the status-polling loop.
 *
 * Polling rule (docs/api-contract.md + slice design): every non-terminal document
 * (PENDING/PARSING/CHUNKING/EMBEDDING) is re-fetched with GET /api/v1/documents/{docId}
 * every 3 seconds; once every document on the page is READY/FAILED the timer stops.
 * The view calls stopPolling() on unmount so a timer can never outlive the page.
 */
export const useDocumentStore = defineStore('document', () => {
  const kbId = ref('')
  const items = ref<DocumentResponse[]>([])
  const page = ref(1)
  const size = ref(20)
  const total = ref(0)
  const loading = ref(false)
  const uploading = ref(false)
  const removing = ref<string | null>(null)
  const error = ref<string | null>(null)
  const polling = ref(false)

  const hasPending = computed(() => items.value.some((doc) => !isTerminalStatus(doc.status)))
  const isEmpty = computed(() => !loading.value && items.value.length === 0)

  // Timer and in-flight flag live in the store closure (one store instance per app).
  let pollTimer: ReturnType<typeof setInterval> | null = null
  let pollBusy = false

  function stopPolling(): void {
    if (pollTimer !== null) {
      clearInterval(pollTimer)
      pollTimer = null
    }
    polling.value = false
  }

  function startPolling(): void {
    if (pollTimer !== null) {
      return
    }
    pollTimer = setInterval(() => {
      void pollOnce()
    }, POLL_INTERVAL_MS)
    polling.value = true
  }

  /** Start polling only when needed; stop as soon as nothing is pending. */
  function syncPolling(): void {
    if (hasPending.value) {
      startPolling()
    } else {
      stopPolling()
    }
  }

  async function pollOnce(): Promise<void> {
    if (pollBusy) {
      return
    }
    const pending = items.value.filter((doc) => !isTerminalStatus(doc.status))
    if (pending.length === 0) {
      stopPolling()
      return
    }
    pollBusy = true
    try {
      const results = await Promise.all(
        pending.map(async (doc) => {
          try {
            return await documentApi.get(doc.id)
          } catch {
            // A single poll failure is transient (backend restart, network blip):
            // keep the current status and retry on the next tick.
            return null
          }
        }),
      )
      for (const updated of results) {
        if (!updated) {
          continue
        }
        const index = items.value.findIndex((doc) => doc.id === updated.id)
        if (index >= 0) {
          items.value[index] = updated
        }
      }
    } finally {
      pollBusy = false
    }
    if (!items.value.some((doc) => !isTerminalStatus(doc.status))) {
      stopPolling()
    }
  }

  async function load(
    options: { kbId?: string; page?: number; size?: number } = {},
  ): Promise<void> {
    if (options.kbId !== undefined) {
      kbId.value = options.kbId
    }
    if (options.page !== undefined) {
      page.value = options.page
    }
    if (options.size !== undefined) {
      size.value = options.size
    }
    if (!kbId.value) {
      return
    }
    const requestedKbId = kbId.value
    loading.value = true
    error.value = null
    try {
      const data = await documentApi.list(requestedKbId, page.value, size.value)
      // Ignore a slow response that belongs to a knowledge base we already left.
      if (kbId.value !== requestedKbId) {
        return
      }
      items.value = data.items
      total.value = data.total
      page.value = data.page
      size.value = data.size
      syncPolling()
    } catch (err) {
      error.value = toErrorMessage(err)
      throw err
    } finally {
      loading.value = false
    }
  }

  async function upload(file: File): Promise<DocumentResponse> {
    if (!kbId.value) {
      throw new Error('请先打开一个知识库')
    }
    uploading.value = true
    try {
      const created = await documentApi.upload(kbId.value, file)
      // Documents are ordered newest first, so jump to page 1 to show the upload
      // and let polling pick up its PENDING -> READY transitions.
      await load({ page: 1 })
      return created
    } finally {
      uploading.value = false
    }
  }

  async function remove(docId: string): Promise<void> {
    removing.value = docId
    try {
      await documentApi.remove(docId)
      // Deleting the last row of a later page would leave an empty page behind.
      const nextPage = items.value.length <= 1 && page.value > 1 ? page.value - 1 : page.value
      await load({ page: nextPage })
    } finally {
      removing.value = null
    }
  }

  /** Clears list state when switching knowledge bases. */
  function reset(): void {
    stopPolling()
    kbId.value = ''
    items.value = []
    page.value = 1
    size.value = 20
    total.value = 0
    error.value = null
  }

  return {
    kbId,
    items,
    page,
    size,
    total,
    loading,
    uploading,
    removing,
    error,
    polling,
    hasPending,
    isEmpty,
    load,
    upload,
    remove,
    reset,
    startPolling,
    stopPolling,
  }
})
