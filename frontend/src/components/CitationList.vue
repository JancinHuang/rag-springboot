<script setup lang="ts">
import { FileIcon, FilePdfIcon } from 'tdesign-icons-vue-next'
import { Button, Dialog, Empty, Skeleton, Tooltip } from 'tdesign-vue-next'
import { computed, ref, watch } from 'vue'

import * as documentApi from '@/api/document'
import type { ChatCitation } from '@/types/api'
import {
  documentMime,
  documentName,
  ensureCitationMeta,
  ensureDocumentInfo,
} from '@/utils/citationMeta'
import { groupCitationsByDocument } from '@/utils/citations'

const props = defineProps<{
  citations: ChatCitation[]
  /** Knowledge base of the conversation; used to resolve document names from its list. */
  kbId?: string
}>()

const visible = ref(false)
const activeDocId = ref<string | null>(null)
const loading = ref(false)

watch(
  [() => props.kbId, () => props.citations],
  ([kbId, citations]) => {
    if (citations && citations.length) {
      ensureCitationMeta(kbId, citations)
    }
  },
  { immediate: true },
)

// One source chip per cited document (a single PDF -> a single chip; several PDFs -> one each).
const docGroups = computed(() => groupCitationsByDocument(props.citations))

const activeGroup = computed(
  () => docGroups.value.find((group) => group.docId === activeDocId.value) ?? null,
)
const activeMime = computed(() =>
  activeDocId.value ? documentMime(activeDocId.value) : '',
)
const activeIsPdf = computed(() => activeMime.value === 'application/pdf')
const activeFileUrl = computed(() =>
  activeDocId.value ? documentApi.fileUrl(activeDocId.value) : '',
)
const activeDownloadUrl = computed(() =>
  activeDocId.value ? documentApi.fileUrl(activeDocId.value, true) : '',
)

function citationTooltip(docId: string): string {
  return `来源：${documentName(docId)} · 点击查看原文`
}

function docIcon(docId: string) {
  const isDocx =
    documentMime(docId) ===
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
  return isDocx ? FileIcon : FilePdfIcon
}

/** Opens the cited document's original file (whole PDF) in the preview dialog. */
async function openCitation(docId: string): Promise<void> {
  activeDocId.value = docId
  visible.value = true
  loading.value = true
  try {
    await ensureDocumentInfo(docId, props.kbId)
  } finally {
    loading.value = false
  }
}

function openInNewTab(): void {
  if (!activeDocId.value) {
    return
  }
  const link = document.createElement('a')
  link.href = activeFileUrl.value
  link.target = '_blank'
  link.rel = 'noopener noreferrer'
  document.body.appendChild(link)
  link.click()
  link.remove()
}

function downloadOriginal(): void {
  if (!activeDocId.value) {
    return
  }
  const link = document.createElement('a')
  link.href = activeDownloadUrl.value
  link.rel = 'noopener'
  document.body.appendChild(link)
  link.click()
  link.remove()
}
</script>

<template>
  <div v-if="docGroups.length" class="citation-list">
    <span class="citation-list__label">参考来源</span>
    <Tooltip
      v-for="group in docGroups"
      :key="group.docId"
      :content="citationTooltip(group.docId)"
      placement="top"
    >
      <button
        type="button"
        class="citation-tag"
        :aria-label="`查看 ${documentName(group.docId)} 原文`"
        @click="openCitation(group.docId)"
      >
        <component :is="docIcon(group.docId)" class="citation-tag__icon" />
        <span class="citation-tag__name">{{ documentName(group.docId) }}</span>
      </button>
    </Tooltip>
  </div>

  <Dialog
    v-model:visible="visible"
    header="引用来源"
    width="920px"
    :footer="false"
    :close-btn="true"
    :close-on-overlay-click="true"
    :close-on-esc-keydown="true"
  >
    <div v-if="activeDocId" class="citation-dialog">
      <div class="citation-dialog__head">
        <div class="citation-dialog__title">
          <span class="citation-dialog__doc">{{ documentName(activeDocId) }}</span>
          <span v-if="activeGroup" class="citation-dialog__hits">
            命中 {{ activeGroup.citations.length }} 个片段
          </span>
        </div>
        <div class="citation-dialog__actions">
          <Button size="small" variant="outline" @click="openInNewTab">新标签页打开</Button>
          <Button size="small" variant="outline" @click="downloadOriginal">下载原文</Button>
        </div>
      </div>

      <div v-if="loading" class="citation-dialog__state">
        <Skeleton theme="paragraph" :row-col="[{ width: '100%', height: '16px' }]" />
        <Skeleton theme="paragraph" :row-col="[{ width: '100%', height: '16px' }]" />
        <Skeleton theme="paragraph" :row-col="[{ width: '70%', height: '16px' }]" />
      </div>
      <div v-else-if="!activeMime" class="citation-dialog__state">
        <Empty
          title="无法预览原文"
          description="文档可能已删除，或暂不支持在线预览；可尝试下载原文。"
        >
          <template #action>
            <Button theme="primary" variant="outline" @click="downloadOriginal">下载原文</Button>
          </template>
        </Empty>
      </div>
      <iframe
        v-else-if="activeIsPdf"
        class="citation-pdf"
        :src="activeFileUrl"
        :title="`${documentName(activeDocId)} 原文`"
      />
      <div v-else class="citation-dialog__state">
        <Empty
          title="暂不支持在线预览该文档"
          description="DOCX 文档请下载后使用本地软件查看。"
        >
          <template #action>
            <Button theme="primary" variant="outline" @click="downloadOriginal">下载原文</Button>
          </template>
        </Empty>
      </div>
    </div>
  </Dialog>
</template>

<style scoped>
.citation-list {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.citation-list__label {
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.citation-tag {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  max-width: 100%;
  padding: 4px 10px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 999px;
  background-color: var(--td-bg-color-container);
  color: var(--td-text-color-secondary);
  font-size: 12px;
  line-height: 18px;
  cursor: pointer;
  transition:
    border-color 0.15s ease,
    color 0.15s ease,
    background-color 0.15s ease,
    box-shadow 0.15s ease;
}

.citation-tag:hover {
  border-color: var(--td-brand-color);
  background-color: var(--td-brand-color-light);
  color: var(--td-brand-color);
  box-shadow: 0 2px 8px rgb(0 82 217 / 8%);
}

.citation-tag:focus-visible {
  outline: 2px solid var(--td-brand-color);
  outline-offset: 1px;
}

.citation-tag__icon {
  flex: none;
  color: var(--td-brand-color);
  font-size: 14px;
}

.citation-tag__name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.citation-dialog {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.citation-dialog__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 12px;
}

.citation-dialog__title {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}

.citation-dialog__doc {
  color: var(--td-text-color-primary);
  font-size: 15px;
  font-weight: 600;
  line-height: 22px;
  word-break: break-word;
}

.citation-dialog__hits {
  flex: none;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.citation-dialog__actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.citation-dialog__state {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 24px 0;
}

.citation-pdf {
  display: block;
  width: 100%;
  height: 72vh;
  border: 1px solid var(--td-component-stroke);
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}
</style>
