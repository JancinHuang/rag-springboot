<script setup lang="ts">
import { FolderIcon } from 'tdesign-icons-vue-next'
import { Tooltip } from 'tdesign-vue-next'

import type { KnowledgeBaseResponse } from '@/types/api'
import { formatDateTime, fromNow } from '@/utils/datetime'

defineProps<{
  kb: KnowledgeBaseResponse
}>()

const emit = defineEmits<{
  (e: 'select'): void
}>()

function select(): void {
  emit('select')
}
</script>

<template>
  <article class="kb-card" role="link" tabindex="0" @click="select" @keydown.enter="select">
    <div class="kb-card__top">
      <span class="kb-card__icon"><FolderIcon /></span>
      <div v-if="$slots.actions" class="kb-card__actions" @click.stop @keydown.stop>
        <slot name="actions" />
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
</template>

<style scoped>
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
