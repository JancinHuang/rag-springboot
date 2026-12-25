<script setup lang="ts">
import { Button, Dialog, Empty, Skeleton, Tag, Tooltip } from 'tdesign-vue-next'
import { ref } from 'vue'

import * as documentApi from '@/api/document'
import { toErrorMessage } from '@/stores/kb'
import type { ChatCitation, DocumentChunkResponse } from '@/types/api'

const props = defineProps<{
  citations: ChatCitation[]
}>()

const visible = ref(false)
const active = ref<ChatCitation | null>(null)
const chunk = ref<DocumentChunkResponse | null>(null)
const loading = ref(false)
const error = ref<string | null>(null)

// Cache chunks per docId for this list instance: all citations in one message
// usually point at the same document.
let cachedDocId = ''
let cachedChunks: DocumentChunkResponse[] = []

function citationLabel(citation: ChatCitation): string {
  return `[${citation.rank}] ${citation.parentId.slice(0, 8)} · chunk#${citation.chunkIndex}`
}

function citationTooltip(citation: ChatCitation): string {
  return `parentId: ${citation.parentId} · chunkIndex: ${citation.chunkIndex}（点击查看分块全文）`
}

function formatScore(score: number): string {
  return score.toFixed(4)
}

/**
 * Opens the cited parent chunk in a dialog. The citation carries docId +
 * parentId + chunkIndex; GET /api/v1/documents/{docId}/chunks returns the parent
 * chunks of that document, from which the matching parent full text is shown.
 */
async function openCitation(citation: ChatCitation): Promise<void> {
  active.value = citation
  chunk.value = null
  error.value = null
  visible.value = true
  loading.value = true
  try {
    let chunks: DocumentChunkResponse[]
    if (cachedDocId === citation.docId) {
      chunks = cachedChunks
    } else {
      chunks = await documentApi.chunks(citation.docId)
      cachedDocId = citation.docId
      cachedChunks = chunks
    }
    // Ignore a slow response when the user has already clicked another citation.
    if (active.value !== citation) {
      return
    }
    chunk.value = chunks.find((item) => item.parentId === citation.parentId) ?? null
  } catch (err) {
    if (active.value === citation) {
      error.value = toErrorMessage(err)
    }
  } finally {
    if (active.value === citation) {
      loading.value = false
    }
  }
}
</script>

<template>
  <div class="citation-list">
    <Tooltip
      v-for="citation in props.citations"
      :key="`${citation.parentId}#${citation.chunkIndex}-${citation.rank}`"
      :content="citationTooltip(citation)"
    >
      <Tag
        size="small"
        variant="light"
        class="citation-tag"
        role="button"
        tabindex="0"
        :aria-label="`查看引用 ${citationLabel(citation)} 的分块全文`"
        @click="openCitation(citation)"
        @keydown.enter="openCitation(citation)"
      >
        {{ citationLabel(citation) }}
      </Tag>
    </Tooltip>
  </div>

  <Dialog
    v-model:visible="visible"
    header="引用来源"
    width="640px"
    :footer="false"
    :close-btn="true"
    :close-on-overlay-click="true"
    :close-on-esc-keydown="true"
  >
    <div v-if="active" class="citation-dialog">
      <div class="citation-dialog__meta">
        <Tag size="small" variant="light" theme="primary">[{{ active.rank }}]</Tag>
        <template v-if="chunk">
          <Tag size="small" variant="light">段落 #{{ chunk.parentIndex }}</Tag>
          <span>字符 {{ chunk.charStart }}–{{ chunk.charEnd }}</span>
          <span>子块 {{ chunk.childCount }}</span>
        </template>
        <span>chunkIndex {{ active.chunkIndex }}</span>
        <span>score {{ formatScore(active.score) }}</span>
      </div>
      <p class="citation-dialog__ids">
        parentId: {{ active.parentId }}<br />
        docId: {{ active.docId }}
      </p>

      <div v-if="loading" class="citation-dialog__state">
        <Skeleton theme="paragraph" :row-col="[{ width: '100%', height: '16px' }]" />
        <Skeleton theme="paragraph" :row-col="[{ width: '100%', height: '16px' }]" />
        <Skeleton theme="paragraph" :row-col="[{ width: '70%', height: '16px' }]" />
      </div>
      <div v-else-if="error" class="citation-dialog__state">
        <Empty title="加载分块失败" :description="error">
          <template #action>
            <Button theme="primary" variant="outline" @click="openCitation(active)">重试</Button>
          </template>
        </Empty>
      </div>
      <div v-else-if="!chunk" class="citation-dialog__state">
        <Empty
          title="未找到对应的父级分块"
          description="该引用指向的分块可能已随文档删除或重新分块。"
        />
      </div>
      <div v-else class="citation-dialog__content">{{ chunk.content }}</div>
    </div>
  </Dialog>
</template>

<style scoped>
.citation-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.citation-tag {
  cursor: pointer;
  transition: filter 0.15s;
}

.citation-tag:hover {
  filter: brightness(0.95);
}

.citation-tag:focus-visible {
  outline: 2px solid var(--td-brand-color);
  outline-offset: 1px;
}

.citation-dialog {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.citation-dialog__meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.citation-dialog__ids {
  margin: 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  line-height: 18px;
  word-break: break-all;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}

.citation-dialog__state {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 8px 0;
}

.citation-dialog__content {
  max-height: 45vh;
  overflow-y: auto;
  padding: 12px 14px;
  border-radius: 8px;
  background-color: var(--td-bg-color-secondarycontainer);
  color: var(--td-text-color-primary);
  font-size: 14px;
  line-height: 24px;
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
