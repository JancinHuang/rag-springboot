<script setup lang="ts">
import { FileIcon, FilePdfIcon } from 'tdesign-icons-vue-next'
import { Button, Dialog, Empty, MessagePlugin, Skeleton, Tooltip } from 'tdesign-vue-next'
import { computed, onBeforeUnmount, ref, watch } from 'vue'

import * as documentApi from '@/api/document'
import { toErrorMessage } from '@/stores/kb'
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
const loadError = ref<string | null>(null)
/** Object URL of the currently previewed PDF blob (created from an authenticated fetch). */
const previewUrl = ref('')
const objectUrls = new Set<string>()
let newTabRevokeTimer: number | null = null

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

function trackUrl(url: string): string {
  objectUrls.add(url)
  return url
}

function revokeUrl(url: string | null | undefined): void {
  if (url && objectUrls.delete(url)) {
    URL.revokeObjectURL(url)
  }
}

function revokePreview(): void {
  if (previewUrl.value) {
    revokeUrl(previewUrl.value)
    previewUrl.value = ''
  }
}

function clearNewTabTimer(): void {
  if (newTabRevokeTimer !== null) {
    window.clearTimeout(newTabRevokeTimer)
    newTabRevokeTimer = null
  }
}

watch(visible, (open) => {
  if (!open) {
    revokePreview()
    loadError.value = null
  }
})

onBeforeUnmount(() => {
  clearNewTabTimer()
  revokePreview()
  for (const url of Array.from(objectUrls)) {
    URL.revokeObjectURL(url)
  }
  objectUrls.clear()
})

function citationTooltip(docId: string): string {
  return `来源：${documentName(docId)} · 点击查看原文`
}

function docIcon(docId: string) {
  const isDocx =
    documentMime(docId) ===
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
  return isDocx ? FileIcon : FilePdfIcon
}

/**
 * Opens the cited document's original file (whole PDF) in the preview dialog.
 * The file endpoint requires Authorization, so the PDF is fetched as a Blob and
 * displayed through an object URL; DOCX (no inline preview) is fetched on download only.
 */
async function openCitation(docId: string): Promise<void> {
  if (activeDocId.value !== docId) {
    revokePreview()
  }
  activeDocId.value = docId
  visible.value = true
  loading.value = true
  loadError.value = null
  try {
    await ensureDocumentInfo(docId, props.kbId)
    if (activeDocId.value !== docId) {
      return
    }
    if (documentMime(docId) !== 'application/pdf') {
      return
    }
    const blob = await documentApi.fetchFile(docId)
    if (activeDocId.value !== docId) {
      return
    }
    revokePreview()
    previewUrl.value = trackUrl(URL.createObjectURL(blob))
  } catch (error) {
    if (activeDocId.value === docId) {
      loadError.value = toErrorMessage(error)
    }
  } finally {
    if (activeDocId.value === docId) {
      loading.value = false
    }
  }
}

function openInNewTab(): void {
  if (!previewUrl.value) {
    return
  }
  const url = previewUrl.value
  window.open(url, '_blank', 'noopener,noreferrer')
  // Do not revoke immediately: the new tab still needs the blob URL to render.
  // Revoke after a grace period (or on dialog close / unmount).
  clearNewTabTimer()
  newTabRevokeTimer = window.setTimeout(() => {
    newTabRevokeTimer = null
    if (previewUrl.value !== url) {
      revokeUrl(url)
    }
  }, 60000)
}

async function downloadOriginal(): Promise<void> {
  if (!activeDocId.value) {
    return
  }
  const docId = activeDocId.value
  try {
    const blob = await documentApi.fetchFile(docId, true)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = documentName(docId)
    link.rel = 'noopener'
    document.body.appendChild(link)
    link.click()
    link.remove()
    // Revoke shortly after the click so the browser has time to start the download.
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (error) {
    MessagePlugin.error(toErrorMessage(error))
  }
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
          <Button size="small" variant="outline" :disabled="!previewUrl" @click="openInNewTab">
            新标签页打开
          </Button>
          <Button size="small" variant="outline" @click="downloadOriginal">下载原文</Button>
        </div>
      </div>

      <div v-if="loading" class="citation-dialog__state">
        <Skeleton theme="paragraph" :row-col="[{ width: '100%', height: '16px' }]" />
        <Skeleton theme="paragraph" :row-col="[{ width: '100%', height: '16px' }]" />
        <Skeleton theme="paragraph" :row-col="[{ width: '70%', height: '16px' }]" />
      </div>
      <div v-else-if="loadError" class="citation-dialog__state">
        <Empty title="无法加载原文" :description="loadError">
          <template #action>
            <Button theme="primary" variant="outline" @click="downloadOriginal">下载原文</Button>
          </template>
        </Empty>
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
        v-else-if="activeIsPdf && previewUrl"
        class="citation-pdf"
        :src="previewUrl"
        :title="`${documentName(activeDocId)} 原文`"
      />
      <div v-else-if="activeIsPdf" class="citation-dialog__state">
        <Empty title="无法预览原文" description="原文尚未加载完成，可尝试下载原文。">
          <template #action>
            <Button theme="primary" variant="outline" @click="downloadOriginal">下载原文</Button>
          </template>
        </Empty>
      </div>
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
