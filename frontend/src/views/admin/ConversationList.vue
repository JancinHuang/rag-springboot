<script setup lang="ts">
import { ChatIcon, DeleteIcon, UserIcon } from 'tdesign-icons-vue-next'
import {
  Button,
  Empty,
  MessagePlugin,
  Pagination,
  Popconfirm,
  Skeleton,
  Tag,
  Tooltip,
} from 'tdesign-vue-next'
import { computed, onMounted } from 'vue'

import { useConversationStore } from '@/stores/conversation'
import { toErrorMessage, useKbStore } from '@/stores/kb'
import type { ChatCitation, MessageResponse } from '@/types/api'
import { formatDateTime, formatTime, fromNow } from '@/utils/datetime'

const conversationStore = useConversationStore()
const kbStore = useKbStore()

const showSkeleton = computed(
  () => conversationStore.loading && conversationStore.items.length === 0,
)

function reportError(error: unknown): void {
  MessagePlugin.error(toErrorMessage(error))
}

/** KB name resolved from the kb store; falls back to a short id when not loaded. */
function kbName(kbId: string): string {
  const kb = kbStore.items.find((item) => item.id === kbId)
  return kb ? kb.name : `${kbId.slice(0, 8)}…`
}

function selectConversation(sessionId: string): void {
  if (conversationStore.selectedId === sessionId) {
    return
  }
  void conversationStore.select(sessionId).catch(reportError)
}

function handlePageChange(pageInfo: { current: number }): void {
  void conversationStore.load({ page: pageInfo.current }).catch(reportError)
}

async function confirmRemove(sessionId: string): Promise<void> {
  try {
    await conversationStore.remove(sessionId)
    MessagePlugin.success('会话已删除')
  } catch (error) {
    reportError(error)
  }
}

function citationLabel(citation: ChatCitation): string {
  return `[${citation.rank}] ${citation.parentId.slice(0, 8)} · chunk#${citation.chunkIndex}`
}

function citationTooltip(citation: ChatCitation): string {
  return `parentId: ${citation.parentId} · chunkIndex: ${citation.chunkIndex}`
}

/**
 * Minimal plain-text cleanup for assistant output (no markdown dependency):
 * strip `**` bold markers and turn "- " line bullets into "• ".
 */
function messageText(message: MessageResponse): string {
  if (message.role === 'user') {
    return message.content
  }
  return message.content
    .replace(/\*\*([^*]+)\*\*/g, '$1')
    .replace(/^(\s*)-\s+/gm, '$1• ')
}

onMounted(async () => {
  // KB names come from the kb store; load it for direct visits to this page.
  if (kbStore.items.length === 0) {
    try {
      await kbStore.load()
    } catch {
      // Non-fatal: kbName() falls back to a short id.
    }
  }
  try {
    await conversationStore.load()
  } catch (error) {
    reportError(error)
  }
})
</script>

<template>
  <section class="page conv-page">
    <header class="conv-page__header">
      <h1 class="page__title">会话记录</h1>
      <p class="page__desc">查看历史问答与回答所引用的分块来源。</p>
    </header>

    <div class="conv-layout">
      <aside class="conv-list">
        <div v-if="showSkeleton" class="conv-list__skeleton">
          <Skeleton
            v-for="n in 4"
            :key="n"
            theme="text"
            :row-col="[{ width: '70%', height: '16px' }]"
          />
        </div>

        <div v-else-if="conversationStore.isEmpty" class="conv-list__empty">
          <Empty title="还没有会话" description="发起一次问答后，会话会出现在这里。" />
        </div>

        <template v-else>
          <ul class="conv-items">
            <li
              v-for="conversation in conversationStore.items"
              :key="conversation.id"
              class="conv-item"
              :class="{ 'conv-item--active': conversation.id === conversationStore.selectedId }"
              role="button"
              tabindex="0"
              @click="selectConversation(conversation.id)"
              @keydown.enter="selectConversation(conversation.id)"
            >
              <div class="conv-item__main">
                <p class="conv-item__title" :title="conversation.title">
                  {{ conversation.title }}
                </p>
                <p class="conv-item__meta">
                  <span class="conv-item__kb">{{ kbName(conversation.kbId) }}</span>
                  <Tooltip :content="formatDateTime(conversation.updatedAt)">
                    <span>{{ fromNow(conversation.updatedAt) }}</span>
                  </Tooltip>
                </p>
              </div>
              <div class="conv-item__delete" @click.stop @keydown.stop>
                <Popconfirm
                  theme="danger"
                  content="删除会话及其消息（检索日志保留）"
                  :confirm-btn="{ content: '删除', theme: 'danger' }"
                  @confirm="confirmRemove(conversation.id)"
                >
                  <Tooltip content="删除会话">
                    <Button
                      shape="circle"
                      variant="text"
                      size="small"
                      theme="danger"
                      :loading="conversationStore.removing === conversation.id"
                      :aria-label="`删除会话 ${conversation.title}`"
                    >
                      <template #icon><DeleteIcon /></template>
                    </Button>
                  </Tooltip>
                </Popconfirm>
              </div>
            </li>
          </ul>

          <div v-if="conversationStore.total > conversationStore.size" class="conv-list__pagination">
            <Pagination
              size="small"
              :current="conversationStore.page"
              :page-size="conversationStore.size"
              :total="conversationStore.total"
              :show-page-size="false"
              :total-content="false"
              @change="handlePageChange"
            />
          </div>
        </template>
      </aside>

      <main class="conv-stream">
        <div v-if="!conversationStore.selectedId" class="conv-stream__state">
          <Empty title="选择左侧会话查看消息" />
        </div>

        <template v-else>
          <header class="conv-stream__header">
            <p class="conv-stream__meta">
              {{ conversationStore.selected ? kbName(conversationStore.selected.kbId) : '' }} ·
              {{ conversationStore.orderedMessages.length }} 条消息
            </p>
          </header>

          <div v-if="conversationStore.messagesLoading" class="conv-stream__loading">
            <Skeleton v-for="n in 3" :key="n" theme="paragraph" />
          </div>

          <div v-else-if="conversationStore.messagesError" class="conv-stream__state">
            <Empty title="加载消息失败" :description="conversationStore.messagesError" />
          </div>

          <div v-else-if="conversationStore.orderedMessages.length === 0" class="conv-stream__state">
            <Empty title="暂无消息" />
          </div>

          <div v-else class="conv-messages">
            <div
              v-for="message in conversationStore.orderedMessages"
              :key="message.id"
              class="conv-msg-row"
              :class="message.role === 'user' ? 'conv-msg-row--user' : 'conv-msg-row--assistant'"
            >
              <span class="conv-msg__avatar">
                <component :is="message.role === 'user' ? UserIcon : ChatIcon" />
              </span>
              <div class="conv-msg">
                <div class="conv-msg__bubble">
                  <p class="conv-msg__content">{{ messageText(message) }}</p>
                </div>
                <div class="conv-msg__meta">
                  <Tooltip :content="formatDateTime(message.createdAt)">
                    <span>{{ formatTime(message.createdAt) }}</span>
                  </Tooltip>
                  <Tag v-if="message.role !== 'user' && message.mode" size="small" variant="light">
                    {{ message.mode }}
                  </Tag>
                </div>
                <div
                  v-if="message.role !== 'user' && message.citations && message.citations.length"
                  class="conv-msg__citations"
                >
                  <Tooltip
                    v-for="citation in message.citations"
                    :key="`${citation.parentId}#${citation.chunkIndex}-${citation.rank}`"
                    :content="citationTooltip(citation)"
                  >
                    <Tag size="small" variant="light">{{ citationLabel(citation) }}</Tag>
                  </Tooltip>
                </div>
              </div>
            </div>
          </div>
        </template>
      </main>
    </div>
  </section>
</template>

<style scoped>
/* One white card split into two columns (list + message stream). */
.conv-layout {
  display: flex;
  align-items: stretch;
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
  overflow: hidden;
}

.conv-list {
  flex: 0 0 320px;
  width: 320px;
  padding: 8px;
  border-right: 1px solid var(--td-component-stroke);
}

.conv-list__skeleton {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 12px 8px;
}

.conv-list__empty {
  padding: 32px 0;
}

.conv-items {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.conv-item {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 10px;
  border-radius: 6px;
  cursor: pointer;
  transition: background-color 0.15s;
}

.conv-item:hover {
  background-color: var(--td-bg-color-container-hover);
}

.conv-item:focus-visible {
  outline: 2px solid var(--td-brand-color);
  outline-offset: -2px;
}

.conv-item--active,
.conv-item--active:hover {
  background-color: var(--td-brand-color-light);
}

.conv-item__main {
  flex: 1;
  min-width: 0;
}

.conv-item__title {
  margin: 0;
  font-size: 14px;
  line-height: 20px;
  color: var(--td-text-color-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.conv-item--active .conv-item__title {
  color: var(--td-brand-color);
  font-weight: 600;
}

.conv-item__meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 18px;
  color: var(--td-text-color-secondary);
}

.conv-item__kb {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* Delete button stays hidden until the item is hovered or focused. */
.conv-item__delete {
  flex: none;
  opacity: 0;
  transition: opacity 0.2s;
}

.conv-item:hover .conv-item__delete,
.conv-item:focus-within .conv-item__delete {
  opacity: 1;
}

@media (hover: none) {
  .conv-item__delete {
    opacity: 1;
  }
}

.conv-list__pagination {
  display: flex;
  justify-content: center;
  padding: 12px 0 4px;
}

.conv-stream {
  flex: 1;
  min-width: 0;
  min-height: 480px;
  padding: 16px 20px;
}

.conv-stream__state {
  padding: 64px 0;
}

.conv-stream__loading {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.conv-stream__header {
  padding-bottom: 12px;
  margin-bottom: 16px;
  border-bottom: 1px solid var(--td-component-stroke);
}

.conv-stream__meta {
  margin: 0;
  font-size: 12px;
  color: var(--td-text-color-secondary);
}

.conv-messages {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.conv-msg-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  max-width: 72%;
}

.conv-msg-row--user {
  align-self: flex-end;
  flex-direction: row-reverse;
}

.conv-msg-row--assistant {
  align-self: flex-start;
}

.conv-msg__avatar {
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  font-size: 18px;
}

.conv-msg-row--user .conv-msg__avatar {
  background-color: var(--td-brand-color-light);
  color: var(--td-brand-color);
}

.conv-msg-row--assistant .conv-msg__avatar {
  background-color: var(--td-bg-color-container-hover);
  color: var(--td-text-color-secondary);
}

.conv-msg {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.conv-msg-row--user .conv-msg {
  align-items: flex-end;
}

.conv-msg-row--assistant .conv-msg {
  align-items: flex-start;
}

.conv-msg__bubble {
  padding: 12px 16px;
  border-radius: 10px;
  font-size: 14px;
  line-height: 22px;
}

.conv-msg-row--user .conv-msg__bubble {
  background-color: var(--td-brand-color-light);
  color: var(--td-text-color-primary);
}

.conv-msg-row--assistant .conv-msg__bubble {
  background-color: var(--td-bg-color-container-hover);
  color: var(--td-text-color-primary);
}

.conv-msg__content {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
}

.conv-msg__meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--td-text-color-placeholder);
}

.conv-msg__citations {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}
</style>
