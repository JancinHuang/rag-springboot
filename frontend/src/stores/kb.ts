import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import * as knowledgeBaseApi from '@/api/knowledgeBase'
import { ApiError } from '@/api/request'
import type {
  KnowledgeBaseCreateRequest,
  KnowledgeBaseResponse,
  KnowledgeBaseUpdateRequest,
} from '@/types/api'

/** Turns any thrown value into a message suitable for MessagePlugin. */
export function toErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    return error.message
  }
  if (error instanceof Error) {
    return error.message
  }
  return '请求失败，请稍后重试'
}

export const useKbStore = defineStore('kb', () => {
  const items = ref<KnowledgeBaseResponse[]>([])
  const loading = ref(false)
  const saving = ref(false)
  const removing = ref<string | null>(null)
  const error = ref<string | null>(null)

  const isEmpty = computed(() => !loading.value && items.value.length === 0)
  const count = computed(() => items.value.length)

  async function load(): Promise<void> {
    loading.value = true
    error.value = null
    try {
      items.value = await knowledgeBaseApi.list()
    } catch (err) {
      // Keep the previous list: a failed refresh must not wipe loaded data.
      error.value = toErrorMessage(err)
      throw err
    } finally {
      loading.value = false
    }
  }

  async function create(body: KnowledgeBaseCreateRequest): Promise<KnowledgeBaseResponse> {
    saving.value = true
    try {
      const created = await knowledgeBaseApi.create(body)
      // Reload so documentCount/updatedAt come from the server rather than guesses.
      await load()
      return created
    } finally {
      saving.value = false
    }
  }

  async function update(
    id: string,
    body: KnowledgeBaseUpdateRequest,
  ): Promise<KnowledgeBaseResponse> {
    saving.value = true
    try {
      const updated = await knowledgeBaseApi.update(id, body)
      await load()
      return updated
    } finally {
      saving.value = false
    }
  }

  async function remove(id: string): Promise<void> {
    removing.value = id
    try {
      await knowledgeBaseApi.remove(id)
      await load()
    } finally {
      removing.value = null
    }
  }

  return { items, loading, saving, removing, error, isEmpty, count, load, create, update, remove }
})
