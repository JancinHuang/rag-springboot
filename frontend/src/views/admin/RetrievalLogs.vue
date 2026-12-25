<script setup lang="ts">
import { RefreshIcon, SearchIcon } from 'tdesign-icons-vue-next'
import {
  Button,
  Drawer,
  Empty,
  Input,
  MessagePlugin,
  Pagination,
  Select,
  Skeleton,
  Table,
  Tag,
  Tooltip,
} from 'tdesign-vue-next'
import type { PrimaryTableCol } from 'tdesign-vue-next'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'

import * as retrievalLogApi from '@/api/retrievalLog'
import { toErrorMessage, useKbStore } from '@/stores/kb'
import type { RetrievalLogDetail, RetrievalLogItem, RetrievalLogSummary } from '@/types/api'
import { formatDateTime } from '@/utils/datetime'

const router = useRouter()
const kbStore = useKbStore()

const MODE_OPTIONS = [
  { label: '全部模式', value: '' },
  { label: 'VECTOR', value: 'VECTOR' },
  { label: 'BM25', value: 'BM25' },
  { label: 'HYBRID_RRF', value: 'HYBRID_RRF' },
  { label: 'HYBRID_RRF_RERANK', value: 'HYBRID_RRF_RERANK' },
]

const columns: PrimaryTableCol[] = [
  { colKey: 'id', title: 'ID', width: 64 },
  { colKey: 'createdAt', title: '时间', width: 158, cell: 'createdAtCell' },
  { colKey: 'kbName', title: '知识库', width: 104, cell: 'kbNameCell' },
  { colKey: 'mode', title: '模式', width: 158, cell: 'modeCell' },
  { colKey: 'queryText', title: '查询', minWidth: 90, cell: 'queryCell' },
  { colKey: 'resultCount', title: '结果数', width: 60, align: 'right' },
  { colKey: 'recallMs', title: 'recall', width: 80, align: 'right', cell: 'recallCell' },
  { colKey: 'rerankMs', title: 'rerank', width: 80, align: 'right', cell: 'rerankCell' },
  { colKey: 'ttftMs', title: 'ttft', width: 80, align: 'right', cell: 'ttftCell' },
  { colKey: 'totalMs', title: 'total', width: 80, align: 'right', cell: 'totalCell' },
  { colKey: 'source', title: '来源', width: 82, cell: 'sourceCell' },
  { colKey: 'operations', title: '操作', width: 74, cell: 'operationsCell' },
]

const itemColumns: PrimaryTableCol[] = [
  { colKey: 'rank', title: 'rank', width: 58, align: 'right' },
  { colKey: 'filename', title: '文档', minWidth: 130, cell: 'filenameCell' },
  { colKey: 'parentIndex', title: '段落', width: 78, cell: 'parentIndexCell' },
  { colKey: 'chunkIndex', title: 'chunk', width: 72, align: 'right' },
  { colKey: 'score', title: 'score', width: 84, align: 'right', cell: 'scoreCell' },
  { colKey: 'content', title: 'content', minWidth: 200, cell: 'contentCell' },
]

const filters = reactive({ mode: '', kbId: '', keyword: '' })
const items = ref<RetrievalLogSummary[]>([])
const page = ref(1)
const size = ref(20)
const total = ref(0)
const loading = ref(false)
const error = ref<string | null>(null)

const kbOptions = computed(() => [
  { label: '全部知识库', value: '' },
  ...kbStore.items.map((kb) => ({ label: kb.name, value: kb.id })),
])

const stats = computed(() => {
  const count = items.value.length
  if (count === 0) {
    return null
  }
  const avg = (pick: (row: RetrievalLogSummary) => number): number =>
    Math.round(items.value.reduce((sum, row) => sum + pick(row), 0) / count)
  return {
    count,
    avgRecall: avg((row) => row.recallMs),
    avgRerank: avg((row) => row.rerankMs),
    avgTtft: avg((row) => row.ttftMs),
    avgTotal: avg((row) => row.totalMs),
  }
})

type TagTheme = 'default' | 'primary' | 'warning' | 'success'

function modeTheme(mode: string): TagTheme {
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

function formatMs(value: number): string {
  return `${value.toLocaleString('zh-CN')} ms`
}

function formatScore(score: number): string {
  return score.toFixed(4)
}

function docLabel(item: RetrievalLogItem): string {
  return item.filename || `文档 ${item.docId.slice(0, 8)}`
}

const CONTENT_PREVIEW_LENGTH = 80

function previewContent(content: string | null): string {
  if (!content) {
    return ''
  }
  const chars = Array.from(content)
  if (chars.length <= CONTENT_PREVIEW_LENGTH) {
    return chars.join('')
  }
  return `${chars.slice(0, CONTENT_PREVIEW_LENGTH).join('')}…`
}

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    const data = await retrievalLogApi.list({
      page: page.value,
      size: size.value,
      mode: filters.mode || undefined,
      kbId: filters.kbId || undefined,
      keyword: filters.keyword.trim() || undefined,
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

function search(): void {
  page.value = 1
  void load()
}

function resetFilters(): void {
  filters.mode = ''
  filters.kbId = ''
  filters.keyword = ''
  page.value = 1
  void load()
}

function handlePageChange(pageInfo: { current: number; pageSize: number }): void {
  const sizeChanged = pageInfo.pageSize !== size.value
  page.value = sizeChanged ? 1 : pageInfo.current
  size.value = pageInfo.pageSize
  void load()
}

// --- detail drawer -----------------------------------------------------------

const drawerVisible = ref(false)
const detailLoading = ref(false)
const detailError = ref<string | null>(null)
const detail = ref<RetrievalLogDetail | null>(null)
const activeId = ref<number | null>(null)

const detailBars = computed(() => {
  const d = detail.value
  if (!d) {
    return []
  }
  const base = Math.max(d.totalMs, 1)
  const pct = (value: number): number => Math.min(100, Math.round((value / base) * 100))
  return [
    {
      key: 'recall',
      label: '召回 recall_ms',
      value: d.recallMs,
      percent: pct(d.recallMs),
      note: '向量 + BM25 + RRF 融合（含查询向量化）',
    },
    {
      key: 'rerank',
      label: '精排 rerank_ms',
      value: d.rerankMs,
      percent: pct(d.rerankMs),
      note: 'Cross-encoder 精排（非 RERANK 模式为 0）',
    },
    {
      key: 'ttft',
      label: '首字 ttft_ms',
      value: d.ttftMs,
      percent: pct(d.ttftMs),
      note: '从请求到首个 delta（含召回与模型首包；检索调试接口恒为 0）',
    },
    {
      key: 'total',
      label: '总耗时 total_ms',
      value: d.totalMs,
      percent: 100,
      note: '整次请求耗时（含推荐追问生成）',
    },
  ]
})

async function fetchDetail(id: number): Promise<void> {
  detailLoading.value = true
  detailError.value = null
  try {
    detail.value = await retrievalLogApi.detail(id)
  } catch (err) {
    detailError.value = toErrorMessage(err)
  } finally {
    detailLoading.value = false
  }
}

function openDetail(row: RetrievalLogSummary): void {
  activeId.value = row.id
  detail.value = null
  detailError.value = null
  drawerVisible.value = true
  void fetchDetail(row.id)
}

function retryDetail(): void {
  if (activeId.value !== null) {
    void fetchDetail(activeId.value)
  }
}

function goSession(sessionId: string): void {
  void router.push(`/chat/${encodeURIComponent(sessionId)}`)
}

onMounted(async () => {
  if (kbStore.items.length === 0) {
    try {
      await kbStore.load()
    } catch {
      // The KB filter simply stays as 全部知识库 when the list cannot be loaded.
    }
  }
  await load()
})
</script>

<template>
  <section class="page logs-page">
    <header class="logs-page__header">
      <div>
        <h1 class="page__title">检索日志</h1>
        <p class="page__desc">
          查看每次检索与问答调用的查询、telemetry 耗时和命中结果（数据来自 retrieval_log）。
        </p>
      </div>
      <Button variant="outline" :loading="loading" @click="load">
        <template #icon><RefreshIcon /></template>
        刷新
      </Button>
    </header>

    <div class="logs-filters">
      <Input
        v-model="filters.keyword"
        class="logs-filters__keyword"
        placeholder="搜索查询内容"
        aria-label="搜索查询内容"
        clearable
        @enter="search"
      >
        <template #prefix-icon><SearchIcon /></template>
      </Input>
      <Select v-model="filters.mode" :options="MODE_OPTIONS" class="logs-filters__mode" />
      <Select v-model="filters.kbId" :options="kbOptions" class="logs-filters__kb" />
      <Button theme="primary" :loading="loading" @click="search">查询</Button>
      <Button variant="outline" @click="resetFilters">重置</Button>
    </div>

    <div v-if="stats" class="logs-stats">
      <span class="logs-stats__label">当前页统计</span>
      <span>共 <strong>{{ stats.count }}</strong> 条</span>
      <span>平均 recall <strong>{{ stats.avgRecall }}</strong> ms</span>
      <span>平均 rerank <strong>{{ stats.avgRerank }}</strong> ms</span>
      <span>平均 ttft <strong>{{ stats.avgTtft }}</strong> ms</span>
      <span>平均 total <strong>{{ stats.avgTotal }}</strong> ms</span>
    </div>

    <div class="logs-table-card">
      <Table
        row-key="id"
        :data="items"
        :columns="columns"
        :loading="loading"
        hover
        class="logs-table"
      >
        <template #createdAtCell="{ row }">
          <span class="logs-mono">{{ formatDateTime(row.createdAt) }}</span>
        </template>
        <template #kbNameCell="{ row }">
          <span>{{ row.kbName || '—' }}</span>
        </template>
        <template #modeCell="{ row }">
          <Tag size="small" variant="light" :theme="modeTheme(row.mode)">{{ row.mode }}</Tag>
        </template>
        <template #queryCell="{ row }">
          <Tooltip :content="row.queryText" placement="top">
            <span class="logs-query">{{ row.queryText }}</span>
          </Tooltip>
        </template>
        <template #recallCell="{ row }">{{ row.recallMs }}</template>
        <template #rerankCell="{ row }">{{ row.rerankMs }}</template>
        <template #ttftCell="{ row }">{{ row.ttftMs }}</template>
        <template #totalCell="{ row }">{{ row.totalMs }}</template>
        <template #sourceCell="{ row }">
          <Tag v-if="row.messageId" size="small" variant="light" theme="primary">对话</Tag>
          <Tag v-else size="small" variant="light">检索调试</Tag>
        </template>
        <template #operationsCell="{ row }">
          <Button variant="text" size="small" theme="primary" @click="openDetail(row)">
            查看详情
          </Button>
        </template>
        <template #empty>
          <Empty
            v-if="error"
            title="加载检索日志失败"
            :description="error"
            class="logs-empty"
          >
            <template #action>
              <Button theme="primary" variant="outline" @click="load">重试</Button>
            </template>
          </Empty>
          <Empty
            v-else
            title="暂无检索日志"
            description="在检索调试页发起检索或在对话端提问后，调用记录会出现在这里。"
            class="logs-empty"
          />
        </template>
      </Table>
    </div>

    <div v-if="total > 0" class="logs-page__pagination">
      <Pagination
        :current="page"
        :page-size="size"
        :total="total"
        :page-size-options="[10, 20, 50]"
        show-page-size
        @change="handlePageChange"
      />
    </div>

    <Drawer
      v-model:visible="drawerVisible"
      header="检索日志详情"
      size="760px"
      placement="right"
      :footer="false"
      :close-btn="true"
      :close-on-overlay-click="true"
      :close-on-esc-keydown="true"
    >
      <div class="log-detail">
        <div v-if="detailLoading" class="log-detail__skeleton">
          <Skeleton theme="paragraph" :row-col="[{ width: '40%', height: '20px' }]" />
          <Skeleton theme="paragraph" :row-col="[{ width: '100%', height: '72px' }]" />
          <Skeleton theme="paragraph" :row-col="[{ width: '100%', height: '160px' }]" />
        </div>

        <div v-else-if="detailError" class="log-detail__state">
          <Empty title="加载日志详情失败" :description="detailError">
            <template #action>
              <Button theme="primary" variant="outline" @click="retryDetail">重试</Button>
            </template>
          </Empty>
        </div>

        <template v-else-if="detail">
          <div class="log-detail__head">
            <p class="log-detail__query">{{ detail.queryText }}</p>
            <div class="log-detail__meta">
              <Tag size="small" variant="light">#{{ detail.id }}</Tag>
              <Tag size="small" variant="light" :theme="modeTheme(detail.mode)">
                {{ detail.mode }}
              </Tag>
              <Tag v-if="detail.messageId" size="small" variant="light" theme="primary">对话</Tag>
              <Tag v-else size="small" variant="light">检索调试</Tag>
              <span>{{ detail.kbName || '—' }}</span>
              <span class="logs-mono">{{ formatDateTime(detail.createdAt) }}</span>
              <Button
                v-if="detail.sessionId"
                variant="text"
                size="small"
                theme="primary"
                @click="goSession(detail.sessionId)"
              >
                查看会话
              </Button>
            </div>
          </div>

          <section class="log-detail__section">
            <h3>阶段耗时（telemetry）</h3>
            <div class="trace-bars">
              <div v-for="bar in detailBars" :key="bar.key" class="trace-bar">
                <div class="trace-bar__head">
                  <span class="trace-bar__label">{{ bar.label }}</span>
                  <span class="trace-bar__value">{{ formatMs(bar.value) }}</span>
                </div>
                <div class="trace-bar__track">
                  <div class="trace-bar__fill" :style="{ width: `${bar.percent}%` }" />
                </div>
                <p class="trace-bar__note">{{ bar.note }}</p>
              </div>
            </div>
          </section>

          <section class="log-detail__section">
            <h3>命中结果（{{ detail.items.length }} 条）</h3>
            <Table
              row-key="rank"
              :data="detail.items"
              :columns="itemColumns"
              size="small"
              hover
              class="log-items-table"
            >
              <template #filenameCell="{ row }">
                <span class="log-item__doc">{{ docLabel(row) }}</span>
              </template>
              <template #parentIndexCell="{ row }">
                <span>{{ row.parentIndex === null ? '—' : `#${row.parentIndex}` }}</span>
              </template>
              <template #scoreCell="{ row }">{{ formatScore(row.score) }}</template>
              <template #contentCell="{ row }">
                <span v-if="!row.content" class="log-item__missing">（分块内容已不存在）</span>
                <Tooltip
                  v-else
                  :content="row.content"
                  placement="top"
                  :overlay-inner-style="{
                    maxWidth: '520px',
                    maxHeight: '320px',
                    overflowY: 'auto',
                    whiteSpace: 'pre-wrap',
                    wordBreak: 'break-word',
                  }"
                >
                  <span class="log-item__content">{{ previewContent(row.content) }}</span>
                </Tooltip>
              </template>
              <template #empty>
                <Empty title="没有命中结果" description="该次检索未返回任何分块。" />
              </template>
            </Table>
          </section>
        </template>
      </div>
    </Drawer>
  </section>
</template>

<style scoped>
.logs-page__header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.logs-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
  padding: 14px 16px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.logs-filters__keyword {
  flex: 0 1 280px;
  min-width: 180px;
}

.logs-filters__mode {
  flex: 0 0 200px;
}

.logs-filters__kb {
  flex: 0 0 190px;
}

.logs-stats {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 18px;
  margin-bottom: 12px;
  color: var(--td-text-color-secondary);
  font-size: 13px;
}

.logs-stats__label {
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.logs-stats strong {
  color: var(--td-text-color-primary);
  font-weight: 600;
}

.logs-table-card {
  padding: 4px 0 0;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
  overflow: hidden;
}

.logs-table :deep(.t-table__content) {
  overflow-x: auto;
}

.logs-mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}

.logs-query {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: default;
}

.logs-empty {
  padding: 32px 0;
}

.logs-page__pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

.log-detail {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.log-detail__skeleton {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.log-detail__state {
  padding: 48px 0;
}

.log-detail__head {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.log-detail__query {
  margin: 0;
  color: var(--td-text-color-primary);
  font-size: 16px;
  font-weight: 600;
  line-height: 24px;
  word-break: break-word;
}

.log-detail__meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.log-detail__section h3 {
  margin: 0 0 10px;
  color: var(--td-text-color-primary);
  font-size: 14px;
  font-weight: 600;
  line-height: 22px;
}

.trace-bars {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px 16px;
  border-radius: 8px;
  background-color: var(--td-bg-color-secondarycontainer);
}

.trace-bar__head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 4px;
}

.trace-bar__label {
  color: var(--td-text-color-primary);
  font-size: 13px;
}

.trace-bar__value {
  color: var(--td-text-color-primary);
  font-size: 13px;
  font-weight: 600;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}

.trace-bar__track {
  height: 8px;
  border-radius: 4px;
  background-color: var(--td-bg-color-container);
  overflow: hidden;
}

.trace-bar__fill {
  height: 100%;
  border-radius: 4px;
  background-color: var(--td-brand-color);
  transition: width 0.25s ease;
}

.trace-bar__note {
  margin: 4px 0 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  line-height: 18px;
}

.log-items-table {
  border-radius: 8px;
  overflow: hidden;
}

.log-item__doc {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.log-item__content {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: default;
}

.log-item__missing {
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}
</style>
