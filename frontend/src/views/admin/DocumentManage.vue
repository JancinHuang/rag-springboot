<script setup lang="ts">
import {
  ArrowLeftIcon,
  DeleteIcon,
  SearchIcon,
  UploadIcon,
  ViewListIcon,
} from 'tdesign-icons-vue-next'
import {
  Button,
  Empty,
  Input,
  MessagePlugin,
  Pagination,
  Popconfirm,
  Select,
  Table,
  Tooltip,
  Upload,
} from 'tdesign-vue-next'
import type { PrimaryTableCol, RequestMethodResponse, UploadFile } from 'tdesign-vue-next'
import { computed, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import * as knowledgeBaseApi from '@/api/knowledgeBase'
import StatusTag from '@/components/StatusTag.vue'
import { isTerminalStatus, useDocumentStore } from '@/stores/document'
import { toErrorMessage, useKbStore } from '@/stores/kb'
import type { DocumentResponse } from '@/types/api'
import { formatDateTime } from '@/utils/datetime'
import { formatBytes } from '@/utils/format'
import ChunkViewer from '@/views/admin/ChunkViewer.vue'

const route = useRoute()
const router = useRouter()
const kbStore = useKbStore()
const documentStore = useDocumentStore()

const kbId = computed<string>(() => {
  const raw = route.params.kbId
  return Array.isArray(raw) ? (raw[0] ?? '') : (raw ?? '')
})

const kbName = ref('')

// Statistics for the loaded page: total comes from the server, the two status
// counters are derived from the current page's items (accurate when all docs fit).
const readyCount = computed(
  () => documentStore.items.filter((doc) => doc.status === 'READY').length,
)
const processingCount = computed(
  () => documentStore.items.filter((doc) => !isTerminalStatus(doc.status)).length,
)
const statsScoped = computed(() => documentStore.total > documentStore.items.length)

// Client-side filters over the loaded page: filename keyword + status bucket.
type StatusFilter = 'ALL' | 'READY' | 'FAILED' | 'PROCESSING'
const STATUS_FILTER_OPTIONS: Array<{ label: string; value: StatusFilter }> = [
  { label: '全部', value: 'ALL' },
  { label: 'READY', value: 'READY' },
  { label: 'FAILED', value: 'FAILED' },
  { label: '处理中', value: 'PROCESSING' },
]
const keyword = ref('')
const statusFilter = ref<StatusFilter>('ALL')

const filteredDocuments = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return documentStore.items.filter((doc) => {
    const matchesKeyword = !kw || doc.filename.toLowerCase().includes(kw)
    const matchesStatus =
      statusFilter.value === 'ALL' ||
      (statusFilter.value === 'PROCESSING'
        ? !isTerminalStatus(doc.status)
        : doc.status === statusFilter.value)
    return matchesKeyword && matchesStatus
  })
})

// TDesign's Table types use the default TableRowData generic; the cell slots are
// typed loosely by the component, so no generic argument is needed here.
const columns: PrimaryTableCol[] = [
  { colKey: 'filename', title: '文件名', minWidth: 220, ellipsis: true },
  { colKey: 'status', title: '状态', width: 110 },
  { colKey: 'chunkCount', title: '分块数', width: 100, align: 'right' },
  { colKey: 'sizeBytes', title: '大小', width: 110, align: 'right' },
  { colKey: 'createdAt', title: '上传时间', width: 180 },
  { colKey: 'operations', title: '操作', width: 170 },
]

// --- knowledge base name ----------------------------------------------------

/** Prefer the cached list; fall back to GET when the page was opened directly. */
async function resolveKbName(id: string): Promise<void> {
  const cached = kbStore.items.find((kb) => kb.id === id)
  if (cached) {
    kbName.value = cached.name
    return
  }
  try {
    const kb = await knowledgeBaseApi.get(id)
    kbName.value = kb.name
  } catch (err) {
    kbName.value = ''
    MessagePlugin.error(toErrorMessage(err))
  }
}

// --- document list ----------------------------------------------------------

async function reloadDocuments(
  options: { kbId?: string; page?: number; size?: number } = {},
): Promise<void> {
  try {
    await documentStore.load(options)
  } catch (err) {
    MessagePlugin.error(toErrorMessage(err))
  }
}

function handlePageChange(pageInfo: { current: number; pageSize: number }): void {
  const sizeChanged = pageInfo.pageSize !== documentStore.size
  void reloadDocuments({
    page: sizeChanged ? 1 : pageInfo.current,
    size: pageInfo.pageSize,
  })
}

// --- upload -----------------------------------------------------------------

const uploadFiles = ref<UploadFile[]>([])

async function handleUploadRequest(
  file: UploadFile | UploadFile[],
): Promise<RequestMethodResponse> {
  const single = Array.isArray(file) ? file[0] : file
  const raw = single?.raw
  if (!raw) {
    return { status: 'fail', error: '未读取到文件', response: {} }
  }
  try {
    await documentStore.upload(raw)
    MessagePlugin.success(`已上传 ${raw.name}，正在后台解析`)
    return { status: 'success', response: { url: '', files: [single] } }
  } catch (err) {
    const message = toErrorMessage(err)
    MessagePlugin.error(message)
    return { status: 'fail', error: message, response: {} }
  }
}

function handleUploadSuccess(): void {
  // Clear the internal file list so the same file can be picked again later.
  uploadFiles.value = []
}

// --- delete -----------------------------------------------------------------

async function confirmRemove(doc: DocumentResponse): Promise<void> {
  try {
    await documentStore.remove(doc.id)
    MessagePlugin.success('文档已删除')
  } catch (err) {
    MessagePlugin.error(toErrorMessage(err))
  }
}

// --- chunk viewer -----------------------------------------------------------

const chunkVisible = ref(false)
const chunkDoc = ref<DocumentResponse | null>(null)

function openChunks(doc: DocumentResponse): void {
  chunkDoc.value = doc
  chunkVisible.value = true
}

// --- navigation / lifecycle -------------------------------------------------

function goBack(): void {
  void router.push('/admin/knowledge-bases')
}

watch(
  kbId,
  (id) => {
    if (!id) {
      kbName.value = ''
      documentStore.reset()
      return
    }
    void resolveKbName(id)
    void reloadDocuments({ kbId: id, page: 1 })
  },
  { immediate: true },
)

onUnmounted(() => {
  documentStore.stopPolling()
})
</script>

<template>
  <section class="page doc-page">
    <header class="doc-header">
      <div class="doc-header__top">
        <Button
          shape="circle"
          variant="text"
          class="doc-header__back"
          aria-label="返回知识库列表"
          @click="goBack"
        >
          <template #icon><ArrowLeftIcon /></template>
        </Button>
        <h1 class="doc-header__title">{{ kbName || '加载中…' }}</h1>
      </div>
      <p class="doc-header__desc">
        知识库 / 文档管理 · 支持 PDF / DOCX，上传后自动解析、分块与向量化
      </p>
      <div class="doc-header__stats">
        <span>共 <strong>{{ documentStore.total }}</strong> 个文档</span>
        <span><strong>{{ readyCount }}</strong> 就绪</span>
        <span><strong>{{ processingCount }}</strong> 处理中</span>
        <span v-if="statsScoped" class="doc-header__scope">就绪 / 处理中为本页统计</span>
      </div>
      <div class="doc-header__filters">
        <Input
          v-model="keyword"
          class="doc-header__search"
          placeholder="搜索文件名"
          aria-label="搜索文件名"
          clearable
        >
          <template #prefix-icon><SearchIcon /></template>
        </Input>
        <Select
          v-model="statusFilter"
          :options="STATUS_FILTER_OPTIONS"
          class="doc-header__status"
          aria-label="按状态筛选"
        />
      </div>
    </header>

    <Upload
      v-model:files="uploadFiles"
      theme="custom"
      :draggable="true"
      accept=".pdf,.docx"
      :auto-upload="true"
      :request-method="handleUploadRequest"
      :show-upload-progress="false"
      class="doc-upload"
      @success="handleUploadSuccess"
    >
      <template #dragContent="{ dragActive }">
        <div class="doc-upload__inner" :class="{ 'doc-upload__inner--active': dragActive }">
          <UploadIcon class="doc-upload__icon" />
          <p class="doc-upload__text">
            {{ dragActive ? '松开鼠标上传' : '拖拽 PDF/DOCX 到此或点击上传' }}
          </p>
          <p class="doc-upload__hint">单个文件最大 100MB</p>
        </div>
      </template>
    </Upload>

    <p v-if="documentStore.polling" class="doc-page__polling">
      有文档正在处理中，状态每 3 秒自动刷新。
    </p>

    <Table
      row-key="id"
      :data="filteredDocuments"
      :columns="columns"
      :loading="documentStore.loading"
      hover
      class="doc-table"
    >
      <template #status="{ row }">
        <StatusTag :status="row.status" :error-message="row.errorMessage" />
      </template>
      <template #sizeBytes="{ row }">
        {{ formatBytes(row.sizeBytes) }}
      </template>
      <template #createdAt="{ row }">
        {{ formatDateTime(row.createdAt) }}
      </template>
      <template #operations="{ row }">
        <div class="doc-actions">
          <Tooltip content="查看分块">
            <Button
              variant="text"
              size="small"
              :disabled="row.status !== 'READY'"
              :aria-label="`查看 ${row.filename} 的分块`"
              @click="openChunks(row)"
            >
              <template #icon><ViewListIcon /></template>
              查看分块
            </Button>
          </Tooltip>
          <Popconfirm
            theme="danger"
            content="将同时删除该文档的所有分块及索引，此操作不可恢复。确定删除吗？"
            :confirm-btn="{ content: '删除', theme: 'danger' }"
            @confirm="confirmRemove(row)"
          >
            <Button
              variant="text"
              size="small"
              theme="danger"
              :loading="documentStore.removing === row.id"
              :aria-label="`删除 ${row.filename}`"
            >
              <template #icon><DeleteIcon /></template>
              删除
            </Button>
          </Popconfirm>
        </div>
      </template>
      <template #empty>
        <Empty
          v-if="documentStore.items.length === 0"
          title="还没有文档"
          description="拖拽 PDF 或 DOCX 到上方上传区，或点击上传。"
        />
        <Empty
          v-else
          title="未找到匹配的文档"
          description="调整搜索关键词或状态筛选后再试。"
        />
      </template>
    </Table>

    <div v-if="documentStore.total > 0" class="doc-page__pagination">
      <Pagination
        :current="documentStore.page"
        :page-size="documentStore.size"
        :total="documentStore.total"
        :page-size-options="[10, 20, 50]"
        show-page-size
        @change="handlePageChange"
      />
    </div>

    <ChunkViewer
      v-model:visible="chunkVisible"
      :doc-id="chunkDoc?.id"
      :filename="chunkDoc?.filename"
    />
  </section>
</template>

<style scoped>
.doc-header {
  padding: 16px 20px;
  margin-bottom: 16px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.doc-header__top {
  display: flex;
  align-items: center;
  gap: 4px;
}

.doc-header__back {
  flex: none;
}

.doc-header__title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  line-height: 26px;
  color: var(--td-text-color-primary);
}

.doc-header__desc {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 20px;
  color: var(--td-text-color-secondary);
}

.doc-header__stats {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 24px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--td-component-stroke);
  color: var(--td-text-color-secondary);
  font-size: 13px;
}

.doc-header__stats strong {
  color: var(--td-text-color-primary);
  font-size: 15px;
  font-weight: 600;
}

.doc-header__scope {
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.doc-header__filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 12px;
}

.doc-header__search {
  flex: 0 1 280px;
  min-width: 180px;
}

.doc-header__status {
  flex: 0 0 160px;
}

/* Drag upload: TDesign Upload in custom+draggable mode renders .t-upload__dragger;
   widen it to the content column and drop the fixed 336x144 default. */
.doc-upload {
  display: block;
  margin-bottom: 16px;
}

.doc-upload :deep(.t-upload__dragger) {
  width: 100%;
  height: auto;
  min-height: 96px;
  padding: 16px 12px;
}

.doc-upload__inner {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  text-align: center;
}

.doc-upload__icon {
  font-size: 24px;
  color: var(--td-brand-color);
}

.doc-upload__text {
  margin: 0;
  color: var(--td-text-color-primary);
  font-size: 14px;
}

.doc-upload__inner--active .doc-upload__text {
  color: var(--td-brand-color);
}

.doc-upload__hint {
  margin: 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.doc-page__polling {
  margin: 0 0 12px;
  color: var(--td-brand-color);
  font-size: 12px;
}

.doc-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.doc-page__pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
