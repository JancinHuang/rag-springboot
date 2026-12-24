<script setup lang="ts">
import { CheckCircleFilledIcon, CloseCircleFilledIcon, LoadingIcon } from 'tdesign-icons-vue-next'
import { computed } from 'vue'
import { Tag, Tooltip } from 'tdesign-vue-next'

import type { DocumentStatus } from '@/types/api'

const props = defineProps<{
  status: DocumentStatus
  errorMessage?: string | null
}>()

type TagTheme = 'default' | 'primary' | 'warning' | 'danger' | 'success'

interface StatusMeta {
  label: string
  theme: TagTheme
}

// Colour mapping: PENDING grey, in-progress blue, READY green, FAILED red.
const STATUS_META: Record<DocumentStatus, StatusMeta> = {
  PENDING: { label: '待处理', theme: 'default' },
  PARSING: { label: '解析中', theme: 'primary' },
  CHUNKING: { label: '分块中', theme: 'primary' },
  EMBEDDING: { label: '向量化中', theme: 'primary' },
  READY: { label: '就绪', theme: 'success' },
  FAILED: { label: '失败', theme: 'danger' },
}

const meta = computed<StatusMeta>(() => STATUS_META[props.status] ?? { label: props.status, theme: 'default' })
const failureDetail = computed(() => (props.errorMessage ?? '').trim())
const showFailureTip = computed(() => props.status === 'FAILED' && failureDetail.value.length > 0)
/** Every non-terminal status is still being processed → spinner. */
const isProcessing = computed(() => props.status !== 'READY' && props.status !== 'FAILED')
</script>

<template>
  <Tooltip v-if="showFailureTip" :content="failureDetail" placement="top">
    <Tag :theme="meta.theme" variant="light" class="status-tag status-tag--failed">
      <template #icon><CloseCircleFilledIcon /></template>
      {{ meta.label }}
    </Tag>
  </Tooltip>
  <Tag v-else :theme="meta.theme" variant="light" class="status-tag">
    <template #icon>
      <!-- t-icon-loading is TDesign's built-in spin animation. -->
      <LoadingIcon v-if="isProcessing" class="t-icon-loading" />
      <CheckCircleFilledIcon v-else-if="status === 'READY'" />
    </template>
    {{ meta.label }}
  </Tag>
</template>

<style scoped>
.status-tag {
  white-space: nowrap;
}

.status-tag--failed {
  cursor: help;
}
</style>
