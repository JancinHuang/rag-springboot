<script setup lang="ts">
import { AddIcon, DeleteIcon, Edit1Icon, RefreshIcon } from 'tdesign-icons-vue-next'
import {
  Button,
  Dialog,
  Empty,
  InputNumber,
  MessagePlugin,
  Popconfirm,
  Select,
  Table,
  Textarea,
  Tooltip,
} from 'tdesign-vue-next'
import type { PrimaryTableCol } from 'tdesign-vue-next'
import { computed, onMounted, reactive, ref, watch } from 'vue'

import * as sampleQuestionApi from '@/api/sampleQuestion'
import { toErrorMessage, useKbStore } from '@/stores/kb'
import type { SampleQuestionResponse } from '@/types/api'
import { formatDateTime } from '@/utils/datetime'

const kbStore = useKbStore()

const QUESTION_MAX = 500
const SORT_ORDER_MAX = 9999

const columns: PrimaryTableCol[] = [
  { colKey: 'kbName', title: '知识库', width: 160, cell: 'kbNameCell' },
  { colKey: 'question', title: '示例问题', minWidth: 320, cell: 'questionCell' },
  { colKey: 'sortOrder', title: '排序', width: 86, align: 'right' },
  { colKey: 'updatedAt', title: '更新时间', width: 170, cell: 'updatedAtCell' },
  { colKey: 'operations', title: '操作', width: 160, cell: 'operationsCell' },
]

const kbFilter = ref('')
const items = ref<SampleQuestionResponse[]>([])
const loading = ref(false)
const error = ref<string | null>(null)

const kbOptions = computed(() => [
  { label: '全部知识库', value: '' },
  ...kbStore.items.map((kb) => ({ label: kb.name, value: kb.id })),
])
const formKbOptions = computed(() =>
  kbStore.items.map((kb) => ({ label: kb.name, value: kb.id })),
)
const currentKbName = computed(
  () => kbStore.items.find((kb) => kb.id === kbFilter.value)?.name ?? '全部知识库',
)

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    items.value = await sampleQuestionApi.list(kbFilter.value || undefined)
  } catch (err) {
    error.value = toErrorMessage(err)
    MessagePlugin.error(error.value)
  } finally {
    loading.value = false
  }
}

watch(kbFilter, () => {
  void load()
})

// --- create / edit dialog -------------------------------------------------

const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const saving = ref(false)
const form = reactive({ kbId: '', question: '', sortOrder: 0 })
const isEditing = computed(() => editingId.value !== null)

function resetForm(): void {
  form.kbId = ''
  form.question = ''
  form.sortOrder = 0
}

function openCreate(): void {
  editingId.value = null
  resetForm()
  form.kbId = kbFilter.value || kbStore.items[0]?.id || ''
  dialogVisible.value = true
}

function openEdit(row: SampleQuestionResponse): void {
  editingId.value = row.id
  form.kbId = row.kbId
  form.question = row.question
  form.sortOrder = row.sortOrder
  dialogVisible.value = true
}

function closeDialog(): void {
  if (saving.value) {
    return
  }
  dialogVisible.value = false
  resetForm()
}

async function submit(): Promise<void> {
  if (saving.value) {
    return
  }
  if (!form.kbId) {
    MessagePlugin.warning('请选择知识库')
    return
  }
  const question = form.question.trim()
  if (!question) {
    MessagePlugin.warning('请输入示例问题')
    return
  }
  if (question.length > QUESTION_MAX) {
    MessagePlugin.warning(`示例问题不能超过 ${QUESTION_MAX} 个字符`)
    return
  }
  const sortOrder = Number.isFinite(form.sortOrder) ? Math.trunc(form.sortOrder) : 0
  if (sortOrder < 0 || sortOrder > SORT_ORDER_MAX) {
    MessagePlugin.warning(`排序值需在 0 到 ${SORT_ORDER_MAX} 之间`)
    return
  }
  saving.value = true
  try {
    if (isEditing.value && editingId.value) {
      await sampleQuestionApi.update(editingId.value, { kbId: form.kbId, question, sortOrder })
      MessagePlugin.success('更新成功')
    } else {
      await sampleQuestionApi.create({ kbId: form.kbId, question, sortOrder })
      MessagePlugin.success('创建成功')
    }
    dialogVisible.value = false
    resetForm()
    await load()
  } catch (err) {
    MessagePlugin.error(toErrorMessage(err))
  } finally {
    saving.value = false
  }
}

async function confirmRemove(row: SampleQuestionResponse): Promise<void> {
  try {
    await sampleQuestionApi.remove(row.id)
    MessagePlugin.success('删除成功')
    await load()
  } catch (err) {
    MessagePlugin.error(toErrorMessage(err))
  }
}

onMounted(async () => {
  if (kbStore.items.length === 0) {
    try {
      await kbStore.load()
    } catch {
      // The KB selects simply stay empty; loading the table still works.
    }
  }
  await load()
})
</script>

<template>
  <section class="page sq-page">
    <header class="sq-header">
      <div>
        <h1 class="page__title">示例问题</h1>
        <p class="page__desc">
          按知识库配置对话端欢迎页展示的示例问题；未配置的知识库不展示示例问题。
        </p>
      </div>
      <div class="sq-header__actions">
        <Button variant="outline" :loading="loading" @click="load">
          <template #icon><RefreshIcon /></template>
          刷新
        </Button>
        <Button theme="primary" @click="openCreate">
          <template #icon><AddIcon /></template>
          新增示例问题
        </Button>
      </div>
    </header>

    <div class="sq-filters">
      <span class="sq-filters__label">知识库</span>
      <Select v-model="kbFilter" :options="kbOptions" class="sq-filters__select" />
      <span class="sq-filters__meta">当前：{{ currentKbName }} · 共 {{ items.length }} 条</span>
    </div>

    <div class="sq-table-card">
      <Table row-key="id" :data="items" :columns="columns" :loading="loading" hover>
        <template #kbNameCell="{ row }">
          <span>{{ row.kbName || row.kbId.slice(0, 8) }}</span>
        </template>
        <template #questionCell="{ row }">
          <Tooltip :content="row.question" placement="top">
            <span class="sq-question">{{ row.question }}</span>
          </Tooltip>
        </template>
        <template #updatedAtCell="{ row }">
          <span class="sq-time">{{ formatDateTime(row.updatedAt) }}</span>
        </template>
        <template #operationsCell="{ row }">
          <div class="sq-actions">
            <Button variant="text" size="small" theme="primary" @click="openEdit(row)">
              <template #icon><Edit1Icon /></template>
              编辑
            </Button>
            <Popconfirm
              theme="danger"
              content="删除后该示例问题将不再出现在对话端欢迎页，确定删除吗？"
              :confirm-btn="{ content: '删除', theme: 'danger' }"
              @confirm="confirmRemove(row)"
            >
              <Button variant="text" size="small" theme="danger">
                <template #icon><DeleteIcon /></template>
                删除
              </Button>
            </Popconfirm>
          </div>
        </template>
        <template #empty>
          <Empty
            v-if="error"
            title="加载示例问题失败"
            :description="error"
            class="sq-empty"
          >
            <template #action>
              <Button theme="primary" variant="outline" @click="load">重试</Button>
            </template>
          </Empty>
          <Empty
            v-else
            title="暂无示例问题"
            description="点击右上角「新增示例问题」，为知识库配置对话端欢迎页展示的问题。"
            class="sq-empty"
          />
        </template>
      </Table>
    </div>

    <Dialog
      v-model:visible="dialogVisible"
      :header="isEditing ? '编辑示例问题' : '新增示例问题'"
      width="520px"
      :confirm-btn="{ content: isEditing ? '保存' : '创建', loading: saving }"
      @confirm="submit"
      @close="closeDialog"
    >
      <div class="sq-form">
        <div class="sq-form__field">
          <label class="sq-form__label">知识库 <span class="sq-form__required">*</span></label>
          <Select
            v-model="form.kbId"
            :options="formKbOptions"
            placeholder="请选择知识库"
            class="sq-form__control"
          />
        </div>
        <div class="sq-form__field">
          <label class="sq-form__label">示例问题 <span class="sq-form__required">*</span></label>
          <Textarea
            v-model="form.question"
            :maxlength="QUESTION_MAX"
            :autosize="{ minRows: 2, maxRows: 4 }"
            placeholder="例如：ESP32 有哪些低功耗模式？"
            class="sq-form__control"
          />
          <span class="sq-form__hint">最多 {{ QUESTION_MAX }} 个字符，点击后填入输入框。</span>
        </div>
        <div class="sq-form__field">
          <label class="sq-form__label">排序</label>
          <InputNumber
            v-model="form.sortOrder"
            :min="0"
            :max="SORT_ORDER_MAX"
            :decimal-places="0"
            theme="normal"
          />
          <span class="sq-form__hint">数值越小越靠前。</span>
        </div>
      </div>
    </Dialog>
  </section>
</template>

<style scoped>
.sq-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.sq-header__actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.sq-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
  padding: 14px 16px;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
}

.sq-filters__label {
  color: var(--td-text-color-secondary);
  font-size: 13px;
  white-space: nowrap;
}

.sq-filters__select {
  width: 220px;
}

.sq-filters__meta {
  margin-left: auto;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.sq-table-card {
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
  overflow: hidden;
}

.sq-question {
  display: block;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: default;
}

.sq-time {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}

.sq-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.sq-empty {
  padding: 32px 0;
}

.sq-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.sq-form__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.sq-form__label {
  color: var(--td-text-color-primary);
  font-size: 13px;
  font-weight: 500;
}

.sq-form__required {
  color: var(--td-error-color);
}

.sq-form__hint {
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  line-height: 18px;
}

.sq-form__control {
  width: 100%;
}

@media (max-width: 767px) {
  .sq-header {
    flex-direction: column;
    align-items: stretch;
    gap: 10px;
  }

  .sq-header__actions {
    flex-wrap: wrap;
    justify-content: flex-end;
  }
}
</style>
