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

import * as auditLogApi from '@/api/auditLog'
import { toErrorMessage } from '@/stores/kb'
import type { AuditLogResponse } from '@/types/api'
import { formatDateTime } from '@/utils/datetime'

const BIZ_TYPE_OPTIONS = [
  { label: '全部业务', value: '' },
  { label: '知识库', value: 'KNOWLEDGE_BASE' },
  { label: '文档', value: 'DOCUMENT' },
  { label: '会话', value: 'CONVERSATION' },
  { label: '示例问题', value: 'SAMPLE_QUESTION' },
  { label: '回答反馈', value: 'MESSAGE_FEEDBACK' },
]

const OPERATION_OPTIONS = [
  { label: '全部操作', value: '' },
  { label: '新增', value: 'CREATE' },
  { label: '修改', value: 'UPDATE' },
  { label: '删除', value: 'DELETE' },
  { label: '反馈', value: 'FEEDBACK' },
]

const BIZ_TYPE_LABELS: Record<string, string> = {
  KNOWLEDGE_BASE: '知识库',
  DOCUMENT: '文档',
  CONVERSATION: '会话',
  SAMPLE_QUESTION: '示例问题',
  MESSAGE_FEEDBACK: '回答反馈',
}

const OPERATION_LABELS: Record<string, string> = {
  CREATE: '新增',
  UPDATE: '修改',
  DELETE: '删除',
  FEEDBACK: '反馈',
}

const columns: PrimaryTableCol[] = [
  { colKey: 'createdAt', title: '时间', width: 162, cell: 'createdAtCell' },
  { colKey: 'bizType', title: '业务类型', width: 110, cell: 'bizTypeCell' },
  { colKey: 'operation', title: '操作', width: 86, cell: 'operationCell' },
  { colKey: 'bizName', title: '对象', minWidth: 200, cell: 'bizNameCell' },
  { colKey: 'bizId', title: '业务 ID', width: 110, cell: 'bizIdCell' },
  { colKey: 'operator', title: '操作人', width: 86, cell: 'operatorCell' },
  { colKey: 'operations', title: '操作', width: 100, cell: 'operationsCell' },
]

const bizTypeFilter = ref('')
const operationFilter = ref('')
const items = ref<AuditLogResponse[]>([])
const page = ref(1)
const size = ref(20)
const total = ref(0)
const loading = ref(false)
const error = ref<string | null>(null)

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    const data = await auditLogApi.list({
      page: page.value,
      size: size.value,
      bizType: bizTypeFilter.value,
      operation: operationFilter.value,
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

watch([bizTypeFilter, operationFilter], () => {
  page.value = 1
  void load()
})

function handlePageChange(pageInfo: { current: number; pageSize: number }): void {
  const sizeChanged = pageInfo.pageSize !== size.value
  page.value = sizeChanged ? 1 : pageInfo.current
  size.value = pageInfo.pageSize
  void load()
}

function bizTypeLabel(value: string): string {
  return BIZ_TYPE_LABELS[value] ?? value
}

function operationLabel(value: string): string {
  return OPERATION_LABELS[value] ?? value
}

function operationTheme(value: string): 'success' | 'primary' | 'danger' | 'warning' | 'default' {
  switch (value) {
    case 'CREATE':
      return 'success'
    case 'UPDATE':
      return 'primary'
    case 'DELETE':
      return 'danger'
    case 'FEEDBACK':
      return 'warning'
    default:
      return 'default'
  }
}

function shortId(id: string): string {
  return id.length > 8 ? id.slice(0, 8) : id
}

// --- detail dialog with field-level diff ------------------------------------

const detailVisible = ref(false)
const detail = ref<AuditLogResponse | null>(null)

interface DiffRow {
  field: string
  before: string
  after: string
  changed: boolean
}

function formatValue(value: unknown): string {
  if (value === null || value === undefined) {
    return '—'
  }
  if (typeof value === 'object') {
    return JSON.stringify(value, null, 2)
  }
  return String(value)
}

function asRecord(value: Record<string, unknown> | null): Record<string, unknown> {
  return value && typeof value === 'object' ? value : {}
}

const diffRows = computed<DiffRow[]>(() => {
  const row = detail.value
  if (!row) {
    return []
  }
  const before = asRecord(row.before)
  const after = asRecord(row.after)
  const keys = [...new Set([...Object.keys(before), ...Object.keys(after)])]
  return keys.map((field) => ({
    field,
    before: Object.prototype.hasOwnProperty.call(before, field) ? formatValue(before[field]) : '—',
    after: Object.prototype.hasOwnProperty.call(after, field) ? formatValue(after[field]) : '—',
    changed: JSON.stringify(before[field]) !== JSON.stringify(after[field]),
  }))
})

const rawBefore = computed(() =>
  detail.value?.before ? JSON.stringify(detail.value.before, null, 2) : null,
)
const rawAfter = computed(() =>
  detail.value?.after ? JSON.stringify(detail.value.after, null, 2) : null,
)

function openDetail(row: AuditLogResponse): void {
  detail.value = row
  detailVisible.value = true
}

onMounted(load)
</script>

<template>
  <section class="page audit-page">
    <header class="audit-header">
      <div>
        <h1 class="page__title">审计日志</h1>
        <p class="page__desc">
          记录知识库、文档、会话、示例问题与回答反馈的变更操作，支持按业务/操作筛选与变更前后对比。
        </p>
      </div>
      <Button variant="outline" :loading="loading" @click="load">
        <template #icon><RefreshIcon /></template>
        刷新
      </Button>
    </header>

    <div class="audit-filters">
      <span class="audit-filters__label">业务类型</span>
      <Select v-model="bizTypeFilter" :options="BIZ_TYPE_OPTIONS" class="audit-filters__select" />
      <span class="audit-filters__label">操作类型</span>
      <Select
        v-model="operationFilter"
        :options="OPERATION_OPTIONS"
        class="audit-filters__select"
      />
      <span class="audit-filters__meta">共 {{ total }} 条记录</span>
    </div>

    <div class="audit-table-card">
      <Table row-key="id" :data="items" :columns="columns" :loading="loading" hover>
        <template #createdAtCell="{ row }">
          <span class="audit-mono">{{ formatDateTime(row.createdAt) }}</span>
        </template>
        <template #bizTypeCell="{ row }">
          <Tag size="small" variant="light">{{ bizTypeLabel(row.bizType) }}</Tag>
        </template>
        <template #operationCell="{ row }">
          <Tag size="small" variant="light" :theme="operationTheme(row.operation)">
            {{ operationLabel(row.operation) }}
          </Tag>
        </template>
        <template #bizNameCell="{ row }">
          <Tooltip v-if="row.bizName" :content="row.bizName" placement="top">
            <span class="audit-ellipsis">{{ row.bizName }}</span>
          </Tooltip>
          <span v-else class="audit-muted">—</span>
        </template>
        <template #bizIdCell="{ row }">
          <Tooltip :content="row.bizId" placement="top">
            <span class="audit-mono">{{ shortId(row.bizId) }}</span>
          </Tooltip>
        </template>
        <template #operatorCell="{ row }">
          <span>{{ row.operator }}</span>
        </template>
        <template #operationsCell="{ row }">
          <Button variant="text" size="small" theme="primary" @click="openDetail(row)">
            查看详情
          </Button>
        </template>
        <template #empty>
          <Empty v-if="error" title="加载审计日志失败" :description="error" class="audit-empty">
            <template #action>
              <Button theme="primary" variant="outline" @click="load">重试</Button>
            </template>
          </Empty>
          <Empty
            v-else
            title="暂无审计日志"
            description="在管理端新增/修改/删除知识库、文档、示例问题、会话，或在对话端点踩/点赞后，记录会出现在这里。"
            class="audit-empty"
          />
        </template>
      </Table>
    </div>

    <div v-if="total > 0" class="audit-pagination">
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
      header="审计详情"
      width="760px"
      :footer="false"
      :close-btn="true"
      :close-on-overlay-click="true"
      :close-on-esc-keydown="true"
    >
      <div v-if="detail" class="audit-detail">
        <div class="audit-detail__meta">
          <Tag size="small" variant="light" :theme="operationTheme(detail.operation)">
            {{ operationLabel(detail.operation) }}
          </Tag>
          <Tag size="small" variant="light">{{ bizTypeLabel(detail.bizType) }}</Tag>
          <span v-if="detail.bizName" class="audit-detail__name">{{ detail.bizName }}</span>
          <span class="audit-mono">ID {{ detail.bizId }}</span>
        </div>
        <p class="audit-detail__sub">
          操作人 {{ detail.operator }} · {{ formatDateTime(detail.createdAt) }}
        </p>

        <section class="audit-detail__section">
          <h3>字段变更</h3>
          <div v-if="diffRows.length" class="audit-diff-wrap">
            <table class="audit-diff">
              <thead>
                <tr>
                  <th class="audit-diff__field">字段</th>
                  <th>变更前</th>
                  <th>变更后</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="row in diffRows"
                  :key="row.field"
                  :class="{ 'audit-diff__row--changed': row.changed }"
                >
                  <td class="audit-diff__field audit-mono">{{ row.field }}</td>
                  <td><pre class="audit-diff__value">{{ row.before }}</pre></td>
                  <td><pre class="audit-diff__value">{{ row.after }}</pre></td>
                </tr>
              </tbody>
            </table>
          </div>
          <p v-else class="audit-muted">没有字段差异</p>
        </section>

        <section v-if="rawBefore || rawAfter" class="audit-detail__section">
          <details class="audit-raw">
            <summary>原始快照 JSON</summary>
            <div v-if="rawBefore" class="audit-raw__block">
              <span>变更前</span>
              <pre>{{ rawBefore }}</pre>
            </div>
            <div v-if="rawAfter" class="audit-raw__block">
              <span>变更后</span>
              <pre>{{ rawAfter }}</pre>
            </div>
          </details>
        </section>
      </div>
    </Dialog>
  </section>
</template>

<style scoped>
.audit-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.audit-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
  padding: 14px 16px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.audit-filters__label {
  color: var(--td-text-color-secondary);
  font-size: 13px;
  white-space: nowrap;
}

.audit-filters__select {
  width: 170px;
}

.audit-filters__meta {
  margin-left: auto;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.audit-table-card {
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
  overflow: hidden;
}

.audit-ellipsis {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: default;
}

.audit-muted {
  color: var(--td-text-color-placeholder);
}

.audit-mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}

.audit-empty {
  padding: 32px 0;
}

.audit-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}

.audit-detail {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.audit-detail__meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.audit-detail__name {
  color: var(--td-text-color-primary);
  font-size: 15px;
  font-weight: 600;
  word-break: break-word;
}

.audit-detail__sub {
  margin: 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.audit-detail__section h3 {
  margin: 0 0 8px;
  color: var(--td-text-color-primary);
  font-size: 13px;
  font-weight: 600;
}

.audit-diff-wrap {
  max-height: 45vh;
  overflow: auto;
  border: 1px solid var(--td-component-stroke);
  border-radius: 8px;
}

.audit-diff {
  width: 100%;
  border-collapse: collapse;
  table-layout: fixed;
}

.audit-diff th,
.audit-diff td {
  padding: 8px 10px;
  border-bottom: 1px solid var(--td-component-stroke);
  text-align: left;
  vertical-align: top;
}

.audit-diff th {
  position: sticky;
  top: 0;
  background-color: var(--td-bg-color-secondarycontainer);
  color: var(--td-text-color-secondary);
  font-size: 12px;
  font-weight: 600;
}

.audit-diff tbody tr:last-child td {
  border-bottom: none;
}

.audit-diff__field {
  width: 140px;
}

.audit-diff__row--changed {
  background-color: var(--td-brand-color-light);
}

.audit-diff__value {
  margin: 0;
  max-height: 160px;
  overflow: auto;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 18px;
  white-space: pre-wrap;
  word-break: break-word;
}

.audit-raw summary {
  cursor: pointer;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.audit-raw__block {
  margin-top: 8px;
}

.audit-raw__block span {
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.audit-raw__block pre {
  margin: 4px 0 0;
  max-height: 24vh;
  overflow: auto;
  padding: 10px 12px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 8px;
  background-color: var(--td-bg-color-secondarycontainer);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 18px;
  white-space: pre-wrap;
  word-break: break-word;
}

@media (max-width: 767px) {
  /* Labels would be orphaned when the selects wrap; the select placeholders are self-describing. */
  .audit-filters__label {
    display: none;
  }

  .audit-filters__select {
    flex: 1 1 calc(50% - 5px);
    width: auto;
    min-width: 0;
  }

  .audit-filters__meta {
    flex: 1 1 100%;
    margin-left: 0;
    text-align: right;
  }

  /* Keep the three-column diff readable by letting it scroll horizontally. */
  .audit-diff {
    min-width: 520px;
  }
}
</style>
