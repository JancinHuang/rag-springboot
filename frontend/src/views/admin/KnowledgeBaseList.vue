<script setup lang="ts">
import { AddIcon, DeleteIcon, Edit1Icon, SearchIcon } from 'tdesign-icons-vue-next'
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

import KnowledgeBaseCard from '@/components/KnowledgeBaseCard.vue'
import { toErrorMessage, useKbStore } from '@/stores/kb'
import type { KnowledgeBaseResponse } from '@/types/api'

const NAME_MAX = 128
const DESCRIPTION_MAX = 1024

const router = useRouter()
const kbStore = useKbStore()

/** Skeleton cards shown while the first list request is in flight. */
const showSkeleton = computed(() => kbStore.loading && kbStore.items.length === 0)

// Client-side name filter (case-insensitive).
const keyword = ref('')
const filteredKbs = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) {
    return kbStore.items
  }
  return kbStore.items.filter((kb) => kb.name.toLowerCase().includes(kw))
})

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

    <div class="kb-toolbar">
      <Input
        v-model="keyword"
        class="kb-toolbar__search"
        placeholder="搜索知识库名称"
        aria-label="搜索知识库名称"
        clearable
      >
        <template #prefix-icon><SearchIcon /></template>
      </Input>
    </div>

    <div v-if="showSkeleton" class="kb-grid">
      <Skeleton v-for="n in 3" :key="n" theme="text" :row-col="[{ width: '60%', height: '20px' }]" />
    </div>

    <div v-else-if="kbStore.isEmpty" class="kb-empty">
      <Empty title="还没有知识库" description="点击右上角「新建知识库」开始创建。" />
    </div>

    <div v-else-if="filteredKbs.length === 0" class="kb-empty">
      <Empty title="未找到匹配的知识库" description="换个关键词试试。" />
    </div>

    <div v-else class="kb-grid">
      <KnowledgeBaseCard
        v-for="kb in filteredKbs"
        :key="kb.id"
        :kb="kb"
        @select="openDocuments(kb)"
      >
        <template #actions>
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
        </template>
      </KnowledgeBaseCard>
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

.kb-empty {
  padding: 64px 0;
}

.kb-toolbar {
  margin-bottom: 16px;
}

.kb-toolbar__search {
  max-width: 320px;
}
</style>
