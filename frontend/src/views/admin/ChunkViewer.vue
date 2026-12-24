<script setup lang="ts">
import { ChevronDownIcon, ChevronUpIcon } from 'tdesign-icons-vue-next'
import {
  Button,
  Drawer,
  Empty,
  MessagePlugin,
  Pagination,
  Skeleton,
  Tag,
} from 'tdesign-vue-next'
import { computed, nextTick, ref, watch } from 'vue'

import * as documentApi from '@/api/document'
import { toErrorMessage } from '@/stores/kb'
import type { DocumentChunkResponse } from '@/types/api'

const props = defineProps<{
  visible: boolean
  docId?: string | null
  filename?: string
}>()

const emit = defineEmits<{
  (e: 'update:visible', value: boolean): void
}>()

/** Preview length (code points) before the content is collapsed. */
const PREVIEW_CHARS = 100

/** Parent chunks per drawer page. */
const PAGE_SIZE = 10

const chunks = ref<DocumentChunkResponse[]>([])
const page = ref(1)
const loading = ref(false)
const error = ref<string | null>(null)
const expanded = ref<Set<string>>(new Set())
const viewerRef = ref<HTMLElement | null>(null)

const pagedChunks = computed(() => {
  const start = (page.value - 1) * PAGE_SIZE
  return chunks.value.slice(start, start + PAGE_SIZE)
})

function handlePageChange(pageInfo: { current: number }): void {
  page.value = pageInfo.current
  // Bring the drawer body back to the top of the new page.
  nextTick(() => {
    viewerRef.value?.closest('.t-drawer__body')?.scrollTo({ top: 0 })
  })
}

const drawerVisible = computed({
  get: () => props.visible,
  set: (value: boolean) => emit('update:visible', value),
})

const drawerHeader = computed(() =>
  props.filename ? `分块预览 · ${props.filename}` : '分块预览',
)

function preview(content: string): string {
  const chars = Array.from(content ?? '')
  return chars.length > PREVIEW_CHARS ? chars.slice(0, PREVIEW_CHARS).join('') : (content ?? '')
}

function isLong(content: string): boolean {
  return Array.from(content ?? '').length > PREVIEW_CHARS
}

function isExpanded(parentId: string): boolean {
  return expanded.value.has(parentId)
}

function toggleExpand(parentId: string): void {
  const next = new Set(expanded.value)
  if (next.has(parentId)) {
    next.delete(parentId)
  } else {
    next.add(parentId)
  }
  expanded.value = next
}

async function loadChunks(): Promise<void> {
  if (!props.docId) {
    return
  }
  loading.value = true
  error.value = null
  try {
    chunks.value = await documentApi.chunks(props.docId)
    expanded.value = new Set()
    page.value = 1
  } catch (err) {
    error.value = toErrorMessage(err)
    MessagePlugin.error(error.value)
  } finally {
    loading.value = false
  }
}

watch(
  () => [props.visible, props.docId] as const,
  ([visible, docId]) => {
    if (visible && docId) {
      void loadChunks()
    }
  },
  { immediate: true },
)
</script>

<template>
  <Drawer
    v-model:visible="drawerVisible"
    :header="drawerHeader"
    size="720px"
    placement="right"
    :footer="false"
    :close-btn="true"
    :close-on-overlay-click="true"
    :close-on-esc-keydown="true"
  >
    <div ref="viewerRef" class="chunk-viewer">
      <div v-if="loading" class="chunk-viewer__skeleton">
        <Skeleton v-for="n in 4" :key="n" theme="paragraph" :row-col="[{ width: '40%', height: '18px' }]" />
      </div>

      <div v-else-if="error" class="chunk-viewer__state">
        <Empty :title="'加载分块失败'" :description="error">
          <template #action>
            <Button theme="primary" variant="outline" @click="loadChunks">重试</Button>
          </template>
        </Empty>
      </div>

      <div v-else-if="chunks.length === 0" class="chunk-viewer__state">
        <Empty title="暂无分块" description="该文档还没有父级分块。" />
      </div>

      <template v-else>
        <p class="chunk-viewer__summary">共 {{ chunks.length }} 个父级分块</p>
        <div class="chunk-viewer__list">
          <article v-for="chunk in pagedChunks" :key="chunk.parentId" class="chunk-card">
            <header class="chunk-card__header">
              <Tag theme="primary" variant="light" size="small">段落 #{{ chunk.parentIndex }}</Tag>
              <span class="chunk-card__meta">字符 {{ chunk.charStart }}–{{ chunk.charEnd }}</span>
              <span class="chunk-card__meta">子块 {{ chunk.childCount }}</span>
            </header>
            <p class="chunk-card__content">
              {{ isExpanded(chunk.parentId) ? chunk.content : preview(chunk.content) }}
            </p>
            <Button
              v-if="isLong(chunk.content)"
              size="small"
              variant="text"
              class="chunk-card__toggle"
              @click="toggleExpand(chunk.parentId)"
            >
              <template #icon>
                <component :is="isExpanded(chunk.parentId) ? ChevronUpIcon : ChevronDownIcon" />
              </template>
              {{ isExpanded(chunk.parentId) ? '收起' : '展开全文' }}
            </Button>
          </article>
        </div>
        <Pagination
          v-if="chunks.length > PAGE_SIZE"
          class="chunk-viewer__pagination"
          :current="page"
          :page-size="PAGE_SIZE"
          :total="chunks.length"
          :show-page-size="false"
          :total-content="false"
          size="small"
          @change="handlePageChange"
        />
      </template>
    </div>
  </Drawer>
</template>

<style scoped>
.chunk-viewer {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.chunk-viewer__skeleton {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.chunk-viewer__state {
  padding: 32px 0;
}

.chunk-viewer__summary {
  margin: 0;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.chunk-viewer__list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.chunk-card {
  padding: 14px 16px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.chunk-card__header {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
  flex-wrap: wrap;
}

.chunk-card__meta {
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.chunk-card__content {
  margin: 0;
  color: var(--td-text-color-primary);
  font-size: 14px;
  line-height: 24px;
  white-space: pre-wrap;
  word-break: break-word;
}

.chunk-card__toggle {
  margin-top: 4px;
  padding-left: 0;
}

.chunk-viewer__pagination {
  display: flex;
  justify-content: center;
  padding-top: 4px;
}
</style>
