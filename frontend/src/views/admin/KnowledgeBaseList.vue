<script setup lang="ts">
import { AddIcon, DeleteIcon, Edit1Icon, FolderIcon } from 'tdesign-icons-vue-next'
import {
  Button,
  Dialog,
  Empty,
  Form,
  FormItem,
  Input,
  MessagePlugin,
  Popconfirm,
  Skeleton,
  Textarea,
  Tooltip,
} from 'tdesign-vue-next'
import type { FormInstanceFunctions, FormRules } from 'tdesign-vue-next'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'

import { fromNow, formatDateTime } from '@/utils/datetime'
import { toErrorMessage, useKbStore } from '@/stores/kb'
import type { KnowledgeBaseResponse } from '@/types/api'

const NAME_MAX = 128
const DESCRIPTION_MAX = 1024

const router = useRouter()
const kbStore = useKbStore()

/** Skeleton cards shown while the first list request is in flight. */
const showSkeleton = computed(() => kbStore.loading && kbStore.items.length === 0)

// --- create / edit dialog -------------------------------------------------

const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const isEditing = computed(() => editingId.value !== null)
const formRef = ref<FormInstanceFunctions | null>(null)
const formData = reactive({ name: '', description: '' })

const rules: FormRules<typeof formData> = {
  name: [
    { required: true, message: '请输入知识库名称', trigger: 'blur' },
    { max: NAME_MAX, message: `名称不能超过 ${NAME_MAX} 个字符`, trigger: 'blur' },
  ],
  description: [
    { max: DESCRIPTION_MAX, message: `描述不能超过 ${DESCRIPTION_MAX} 个字符`, trigger: 'blur' },
  ],
}

function resetForm(): void {
  formData.name = ''
  formData.description = ''
  formRef.value?.clearValidate()
}

function openCreate(): void {
  editingId.value = null
  resetForm()
  dialogVisible.value = true
}

function openEdit(kb: KnowledgeBaseResponse): void {
  editingId.value = kb.id
  formData.name = kb.name
  formData.description = kb.description ?? ''
  formRef.value?.clearValidate()
  dialogVisible.value = true
}

function closeDialog(): void {
  dialogVisible.value = false
  resetForm()
}

async function submit(): Promise<void> {
  const result = await formRef.value?.validate()
  if (result !== true) {
    return
  }
  const name = formData.name.trim()
  const description = formData.description.trim()
  try {
    if (isEditing.value && editingId.value) {
      await kbStore.update(editingId.value, {
        name,
        // The backend treats null as "leave unchanged"; an empty string clears it.
        description,
      })
      MessagePlugin.success('知识库已更新')
    } else {
      await kbStore.create({ name, description })
      MessagePlugin.success('知识库已创建')
    }
    closeDialog()
  } catch (error) {
    // 409 (duplicate name) / 400 (validation) / network: show the backend message.
    MessagePlugin.error(toErrorMessage(error))
  }
}

// --- delete ---------------------------------------------------------------

async function confirmRemove(kb: KnowledgeBaseResponse): Promise<void> {
  try {
    await kbStore.remove(kb.id)
    MessagePlugin.success('知识库已删除')
  } catch (error) {
    MessagePlugin.error(toErrorMessage(error))
  }
}

// --- navigation -----------------------------------------------------------

function openDocuments(kb: KnowledgeBaseResponse): void {
  void router.push(`/admin/knowledge-bases/${encodeURIComponent(kb.id)}/documents`)
}

// --- lifecycle ------------------------------------------------------------

onMounted(async () => {
  try {
    await kbStore.load()
  } catch (error) {
    MessagePlugin.error(toErrorMessage(error))
  }
})
</script>

<template>
  <section class="page kb-page">
    <header class="kb-page__header">
      <div>
        <h1 class="page__title">知识库</h1>
        <p class="page__desc">管理知识库及其下的文档与分块。</p>
      </div>
      <Button theme="primary" @click="openCreate">
        <template #icon><AddIcon /></template>
        新建知识库
      </Button>
    </header>

    <div v-if="showSkeleton" class="kb-grid">
      <Skeleton v-for="n in 3" :key="n" theme="text" :row-col="[{ width: '60%', height: '20px' }]" />
    </div>

    <div v-else-if="kbStore.isEmpty" class="kb-empty">
      <Empty title="还没有知识库" description="点击右上角「新建知识库」开始创建。" />
    </div>

    <div v-else class="kb-grid">
      <article
        v-for="kb in kbStore.items"
        :key="kb.id"
        class="kb-card"
        role="link"
        tabindex="0"
        @click="openDocuments(kb)"
        @keydown.enter="openDocuments(kb)"
      >
        <div class="kb-card__top">
          <span class="kb-card__icon"><FolderIcon /></span>
          <div class="kb-card__actions" @click.stop>
            <Popconfirm
              theme="danger"
              content="将同时删除该知识库下的所有文档和分块，此操作不可恢复。确定删除吗？"
              :confirm-btn="{ content: '删除', theme: 'danger' }"
              @confirm="confirmRemove(kb)"
            >
              <Tooltip content="删除">
                <Button
                  shape="circle"
                  variant="text"
                  theme="danger"
                  size="small"
                  :loading="kbStore.removing === kb.id"
                  aria-label="删除知识库"
                >
                  <template #icon><DeleteIcon /></template>
                </Button>
              </Tooltip>
            </Popconfirm>
            <Tooltip content="编辑">
              <Button
                shape="circle"
                variant="text"
                size="small"
                aria-label="编辑知识库"
                @click="openEdit(kb)"
              >
                <template #icon><Edit1Icon /></template>
              </Button>
            </Tooltip>
          </div>
        </div>

        <h2 class="kb-card__name" :title="kb.name">{{ kb.name }}</h2>
        <p class="kb-card__desc" :title="kb.description ?? ''">
          {{ kb.description || '暂无描述' }}
        </p>

        <footer class="kb-card__meta">
          <span class="kb-card__count">{{ kb.documentCount }} 个文档</span>
          <Tooltip :content="formatDateTime(kb.updatedAt)">
            <span class="kb-card__time">{{ fromNow(kb.updatedAt) }}更新</span>
          </Tooltip>
        </footer>
      </article>
    </div>

    <Dialog
      v-model:visible="dialogVisible"
      :header="isEditing ? '编辑知识库' : '新建知识库'"
      width="520px"
      :confirm-btn="{ content: isEditing ? '保存' : '创建', loading: kbStore.saving }"
      @confirm="submit"
      @close="closeDialog"
    >
      <Form ref="formRef" :data="formData" :rules="rules" label-align="top" @submit="submit">
        <FormItem label="名称" name="name">
          <Input
            v-model="formData.name"
            :maxlength="NAME_MAX"
            placeholder="例如：ESP32 技术手册"
            clearable
          />
        </FormItem>
        <FormItem label="描述" name="description">
          <Textarea
            v-model="formData.description"
            :maxlength="DESCRIPTION_MAX"
            :autosize="{ minRows: 3, maxRows: 6 }"
            placeholder="可选，简要说明这个知识库的内容"
          />
        </FormItem>
      </Form>
    </Dialog>
  </section>
</template>

<style scoped>
.kb-page__header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
}

.kb-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 1100px) {
  .kb-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 720px) {
  .kb-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

.kb-empty {
  padding: 64px 0;
}

.kb-card {
  display: flex;
  flex-direction: column;
  padding: 18px 18px 14px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
  cursor: pointer;
  transition:
    border-color 0.2s,
    box-shadow 0.2s,
    transform 0.2s;
}

.kb-card:hover,
.kb-card:focus-visible {
  border-color: var(--td-brand-color);
  box-shadow: var(--td-shadow-2);
  outline: none;
}

.kb-card__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.kb-card__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border-radius: 8px;
  background-color: var(--td-brand-color-light);
  color: var(--td-brand-color);
  font-size: 18px;
}

/* Actions stay hidden until the card is hovered or focused (keyboard access). */
.kb-card__actions {
  display: flex;
  gap: 2px;
  opacity: 0;
  transition: opacity 0.2s;
}

.kb-card:hover .kb-card__actions,
.kb-card:focus-within .kb-card__actions {
  opacity: 1;
}

@media (hover: none) {
  /* Touch devices have no hover: keep the actions visible. */
  .kb-card__actions {
    opacity: 1;
  }
}

.kb-card__name {
  margin: 12px 0 6px;
  font-size: 16px;
  font-weight: 600;
  line-height: 24px;
  color: var(--td-text-color-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.kb-card__desc {
  flex: 1;
  margin: 0 0 14px;
  min-height: 44px;
  color: var(--td-text-color-secondary);
  line-height: 22px;
  /* Clamp to two lines with an ellipsis instead of a hard cut. */
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}

.kb-card__meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-top: 12px;
  border-top: 1px solid var(--td-component-stroke);
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.kb-card__count {
  color: var(--td-text-color-secondary);
}
</style>
