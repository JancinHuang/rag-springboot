<script setup lang="ts">
import { RefreshIcon } from 'tdesign-icons-vue-next'
import {
  Button,
  Dialog,
  Empty,
  MessagePlugin,
  Pagination,
  Select,
  Table,
  Tag,
  Tooltip,
} from 'tdesign-vue-next'
import type { PrimaryTableCol } from 'tdesign-vue-next'
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'

import * as feedbackApi from '@/api/feedback'
import { toErrorMessage } from '@/stores/kb'
import type { FeedbackRecordResponse } from '@/types/api'
import { formatDateTime } from '@/utils/datetime'
import { renderMarkdown, stripCitationMarkers } from '@/utils/markdown'

const router = useRouter()

const RATING_OPTIONS = [
  { label: '全部评价', value: '' },
  { label: '好评（UP）', value: 'UP' },
  { label: '差评（DOWN）', value: 'DOWN' },
]

const columns: PrimaryTableCol[] = [
  { colKey: 'rating', title: '评价', width: 96, cell: 'ratingCell' },
  { colKey: 'kbName', title: '知识库', width: 136, cell: 'kbNameCell' },
  { colKey: 'question', title: '用户问题', minWidth: 200, cell: 'questionCell' },
  { colKey: 'answer', title: '回答摘要', minWidth: 240, cell: 'answerCell' },
  { colKey: 'mode', title: '模式', width: 146, cell: 'modeCell' },
  { colKey: 'createdAt', title: '时间', width: 162, cell: 'createdAtCell' },
  { colKey: 'operations', title: '操作', width: 150, cell: 'operationsCell' },
]

const ratingFilter = ref<'' | 'UP' | 'DOWN'>('')
const items = ref<FeedbackRecordResponse[]>([])
const page = ref(1)
const size = ref(20)
const total = ref(0)
const loading = ref(false)
const error = ref<string | null>(null)

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    const data = await feedbackApi.list({
      page: page.value,
      size: size.value,
      rating: ratingFilter.value,
    })
    items.value = data.items
    page.value = data.page
    size.value = data.size
    total.value = data.total
  } catch (err) {
    error.value = toErrorMessage(err)
    MessagePlugin.error(error.value)
  } finally {
    loading.value = false
  }
}

watch(ratingFilter, () => {
  page.value = 1
  void load()
})

function handlePageChange(pageInfo: { current: number; pageSize: number }): void {
  const sizeChanged = pageInfo.pageSize !== size.value
  page.value = sizeChanged ? 1 : pageInfo.current
  size.value = pageInfo.pageSize
  void load()
}

function answerExcerpt(answer: string): string {
  const text = stripCitationMarkers(answer ?? '')
    .replace(/[#>*`_~\-]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
  return text.length > 80 ? `${text.slice(0, 80)}…` : text
}

function ratingLabel(rating: string): string {
  return rating === 'UP' ? '好评' : rating === 'DOWN' ? '差评' : rating
}

function ratingTheme(rating: string): 'success' | 'danger' | 'default' {
  return rating === 'UP' ? 'success' : rating === 'DOWN' ? 'danger' : 'default'
}

function modeTheme(mode: string | null): 'default' | 'primary' | 'warning' | 'success' {
  switch (mode) {
    case 'VECTOR':
      return 'primary'
    case 'BM25':
      return 'default'
    case 'HYBRID_RRF':
      return 'warning'
    case 'HYBRID_RRF_RERANK':
      return 'success'
    default:
      return 'default'
  }
}

// --- detail dialog -----------------------------------------------------------

const detailVisible = ref(false)
const detail = ref<FeedbackRecordResponse | null>(null)

const detailMarkdown = computed(() => renderMarkdown(detail.value?.answer))

function openDetail(row: FeedbackRecordResponse): void {
  detail.value = row
  detailVisible.value = true
}

function goSession(sessionId: string): void {
  void router.push(`/chat/${encodeURIComponent(sessionId)}`)
}

onMounted(load)
</script>

<template>
  <section class="page fb-page">
    <header class="fb-header">
      <div>
        <h1 class="page__title">回答反馈</h1>
        <p class="page__desc">
          查看用户对回答的点赞 / 点踩记录，定位低质量回答并跳转会话复盘，用于人工评估与后续优化。
        </p>
      </div>
      <Button variant="outline" :loading="loading" @click="load">
        <template #icon><RefreshIcon /></template>
        刷新
      </Button>
    </header>

    <div class="fb-filters">
      <span class="fb-filters__label">评价筛选</span>
      <Select v-model="ratingFilter" :options="RATING_OPTIONS" class="fb-filters__select" />
      <span class="fb-filters__meta">共 {{ total }} 条反馈</span>
    </div>

    <div class="fb-table-card">
      <Table row-key="messageId" :data="items" :columns="columns" :loading="loading" hover>
        <template #ratingCell="{ row }">
          <Tag size="small" variant="light" :theme="ratingTheme(row.rating)">
            {{ ratingLabel(row.rating) }}
          </Tag>
        </template>
        <template #kbNameCell="{ row }">
          <span>{{ row.kbName || row.kbId?.slice(0, 8) || '—' }}</span>
        </template>
        <template #questionCell="{ row }">
          <Tooltip v-if="row.question" :content="row.question" placement="top">
            <span class="fb-ellipsis">{{ row.question }}</span>
          </Tooltip>
          <span v-else class="fb-muted">—</span>
        </template>
        <template #answerCell="{ row }">
          <Tooltip
            :content="stripCitationMarkers(row.answer)"
            placement="top"
            :overlay-inner-style="{
              maxWidth: '520px',
              maxHeight: '320px',
              overflowY: 'auto',
              whiteSpace: 'pre-wrap',
              wordBreak: 'break-word',
            }"
          >
            <span class="fb-ellipsis">{{ answerExcerpt(row.answer) }}</span>
          </Tooltip>
        </template>
        <template #modeCell="{ row }">
          <Tag v-if="row.mode" size="small" variant="light" :theme="modeTheme(row.mode)">
            {{ row.mode }}
          </Tag>
          <span v-else class="fb-muted">—</span>
        </template>
        <template #createdAtCell="{ row }">
          <span class="fb-mono">{{ formatDateTime(row.createdAt) }}</span>
        </template>
        <template #operationsCell="{ row }">
          <div class="fb-actions">
            <Button variant="text" size="small" theme="primary" @click="openDetail(row)">
              查看详情
            </Button>
            <Button variant="text" size="small" @click="goSession(row.sessionId)">查看会话</Button>
          </div>
        </template>
        <template #empty>
          <Empty v-if="error" title="加载反馈记录失败" :description="error" class="fb-empty">
            <template #action>
              <Button theme="primary" variant="outline" @click="load">重试</Button>
            </template>
          </Empty>
          <Empty
            v-else
            title="暂无反馈记录"
            description="在对话端对回答点赞或点踩后，记录会出现在这里。"
            class="fb-empty"
          />
        </template>
      </Table>
    </div>

    <div v-if="total > 0" class="fb-pagination">
      <Pagination
        :current="page"
        :page-size="size"
        :total="total"
        :page-size-options="[10, 20, 50]"
        show-page-size
        @change="handlePageChange"
      />
    </div>

    <Dialog
      v-model:visible="detailVisible"
      header="反馈详情"
      width="760px"
      :footer="false"
      :close-btn="true"
      :close-on-overlay-click="true"
      :close-on-esc-keydown="true"
    >
      <div v-if="detail" class="fb-detail">
        <div class="fb-detail__meta">
          <Tag size="small" variant="light" :theme="ratingTheme(detail.rating)">
            {{ ratingLabel(detail.rating) }}
          </Tag>
          <Tag v-if="detail.mode" size="small" variant="light" :theme="modeTheme(detail.mode)">
            {{ detail.mode }}
          </Tag>
          <span>{{ detail.kbName || '—' }}</span>
          <span class="fb-mono">{{ formatDateTime(detail.createdAt) }}</span>
          <Button variant="text" size="small" theme="primary" @click="goSession(detail.sessionId)">
            查看会话
          </Button>
        </div>
        <p class="fb-detail__session">{{ detail.sessionTitle || '未命名会话' }}</p>

        <section class="fb-detail__section">
          <h3>用户问题</h3>
          <p class="fb-detail__question">{{ detail.question || '—' }}</p>
        </section>
        <section class="fb-detail__section">
          <h3>回答内容</h3>
          <div class="fb-detail__answer markdown-body" v-html="detailMarkdown"></div>
        </section>
      </div>
    </Dialog>
  </section>
</template>

<style scoped>
.fb-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.fb-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
  padding: 14px 16px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.fb-filters__label {
  color: var(--td-text-color-secondary);
  font-size: 13px;
  white-space: nowrap;
}

.fb-filters__select {
  width: 180px;
}

.fb-filters__meta {
  margin-left: auto;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.fb-table-card {
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
  overflow: hidden;
}

.fb-ellipsis {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: default;
}

.fb-muted {
  color: var(--td-text-color-placeholder);
}

.fb-mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}

.fb-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.fb-empty {
  padding: 32px 0;
}

.fb-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

.fb-detail {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.fb-detail__meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.fb-detail__session {
  margin: 0;
  color: var(--td-text-color-primary);
  font-size: 15px;
  font-weight: 600;
  line-height: 22px;
  word-break: break-word;
}

.fb-detail__section h3 {
  margin: 0 0 6px;
  color: var(--td-text-color-primary);
  font-size: 13px;
  font-weight: 600;
}

.fb-detail__question {
  margin: 0;
  padding: 10px 12px;
  border-radius: 8px;
  background-color: var(--td-bg-color-secondarycontainer);
  color: var(--td-text-color-primary);
  font-size: 14px;
  line-height: 22px;
  white-space: pre-wrap;
  word-break: break-word;
}

.fb-detail__answer {
  max-height: 45vh;
  overflow-y: auto;
  padding: 12px 14px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}
</style>
