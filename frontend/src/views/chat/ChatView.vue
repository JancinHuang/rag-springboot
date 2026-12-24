<script setup lang="ts">
import { ChatIcon, SendIcon, UserIcon } from 'tdesign-icons-vue-next'
import {
  Button,
  Empty,
  MessagePlugin,
  Select,
  Skeleton,
  Tag,
  Textarea,
  Tooltip,
} from 'tdesign-vue-next'
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { useChatStore } from '@/stores/chat'
import { useConversationStore } from '@/stores/conversation'
import { toErrorMessage } from '@/stores/kb'
import type { ChatCitation, MessageResponse, RetrievalMode } from '@/types/api'
import { formatDateTime, formatTime } from '@/utils/datetime'

const route = useRoute()
const router = useRouter()
const chatStore = useChatStore()
const conversationStore = useConversationStore()

const MODE_OPTIONS: Array<{ label: string; value: RetrievalMode }> = [
  { label: 'VECTOR · 向量检索', value: 'VECTOR' },
  { label: 'BM25 · 关键词检索', value: 'BM25' },
  { label: 'HYBRID_RRF · 混合检索（RRF 融合）', value: 'HYBRID_RRF' },
  { label: 'HYBRID_RRF_RERANK · 混合检索 + 精排', value: 'HYBRID_RRF_RERANK' },
]

const mode = ref<RetrievalMode>('HYBRID_RRF_RERANK')
const input = ref('')
const messagesRef = ref<HTMLElement | null>(null)

const streamingText = computed(() => assistantText(chatStore.streamingContent))
const canSend = computed(
  () => !chatStore.streaming && input.value.trim().length > 0 && !!chatStore.selectedKbId,
)

/** Same lightweight plain-text cleanup as the admin conversation page. */
function assistantText(content: string): string {
  return content
    .replace(/\*\*([^*]+)\*\*/g, '$1')
    .replace(/^(\s*)-\s+/gm, '$1• ')
}

function messageText(message: MessageResponse): string {
  return message.role === 'user' ? message.content : assistantText(message.content)
}

function citationLabel(citation: ChatCitation): string {
  return `[${citation.rank}] ${citation.parentId.slice(0, 8)} · chunk#${citation.chunkIndex}`
}

function citationTooltip(citation: ChatCitation): string {
  return `parentId: ${citation.parentId} · chunkIndex: ${citation.chunkIndex}`
}

async function handleSend(): Promise<void> {
  if (chatStore.streaming) {
    return
  }
  if (!chatStore.selectedKbId) {
    MessagePlugin.warning('请先选择知识库')
    return
  }
  const question = input.value.trim()
  if (!question) {
    return
  }
  input.value = ''
  try {
    await chatStore.sendMessage(chatStore.selectedKbId, question, mode.value, chatStore.sessionId)
    const sessionId = chatStore.sessionId
    if (sessionId && route.params.sessionId !== sessionId) {
      // First message of a fresh conversation: reflect the created session in the URL.
      void router.replace(`/chat/${encodeURIComponent(sessionId)}`)
    }
    // Refresh the sidebar list so the new/updated conversation appears on top.
    try {
      await conversationStore.load()
    } catch {
      // Sidebar refresh is best-effort; the reply itself already succeeded.
    }
  } catch (error) {
    MessagePlugin.error(toErrorMessage(error))
  }
}

// Keep the message area pinned to the newest content while streaming.
watch(
  [() => chatStore.messages.length, () => chatStore.streamingContent, () => chatStore.streaming],
  () => {
    const el = messagesRef.value
    if (el) {
      el.scrollTop = el.scrollHeight
    }
  },
  { flush: 'post' },
)
</script>

<template>
  <div class="chat-view">
    <div ref="messagesRef" class="chat-messages">
      <div v-if="chatStore.loadingSession" class="chat-messages__loading">
        <Skeleton v-for="n in 3" :key="n" theme="paragraph" />
      </div>

      <div
        v-else-if="chatStore.messages.length === 0 && !chatStore.streaming"
        class="chat-messages__empty"
      >
        <Empty
          title="开始新对话"
          description="在下方输入问题，系统会基于所选知识库检索并生成带引用的回答。"
        />
      </div>

      <div v-else class="chat-messages__list">
        <div
          v-for="message in chatStore.messages"
          :key="message.id"
          class="chat-msg-row"
          :class="message.role === 'user' ? 'chat-msg-row--user' : 'chat-msg-row--assistant'"
        >
          <span class="chat-msg__avatar">
            <component :is="message.role === 'user' ? UserIcon : ChatIcon" />
          </span>
          <div class="chat-msg">
            <div class="chat-msg__bubble">
              <p class="chat-msg__content">{{ messageText(message) }}</p>
            </div>
            <div class="chat-msg__meta">
              <Tooltip :content="formatDateTime(message.createdAt)">
                <span>{{ formatTime(message.createdAt) }}</span>
              </Tooltip>
              <Tag v-if="message.role !== 'user' && message.mode" size="small" variant="light">
                {{ message.mode }}
              </Tag>
            </div>
            <div
              v-if="message.role !== 'user' && message.citations && message.citations.length"
              class="chat-msg__citations"
            >
              <Tooltip
                v-for="citation in message.citations"
                :key="`${citation.parentId}#${citation.chunkIndex}-${citation.rank}`"
                :content="citationTooltip(citation)"
              >
                <Tag size="small" variant="light">{{ citationLabel(citation) }}</Tag>
              </Tooltip>
            </div>
            <p
              v-if="
                message.role !== 'user' &&
                message.id === chatStore.lastAssistantMessageId &&
                chatStore.lastTelemetry
              "
              class="chat-msg__telemetry"
            >
              recall {{ chatStore.lastTelemetry.recall_ms }} ms · rerank
              {{ chatStore.lastTelemetry.rerank_ms }} ms · ttft
              {{ chatStore.lastTelemetry.ttft_ms }} ms · total
              {{ chatStore.lastTelemetry.total_ms }} ms
            </p>
          </div>
        </div>

        <!-- In-flight assistant message: deltas stream in with a typewriter cursor. -->
        <div v-if="chatStore.streaming" class="chat-msg-row chat-msg-row--assistant">
          <span class="chat-msg__avatar"><ChatIcon /></span>
          <div class="chat-msg">
            <div class="chat-msg__bubble">
              <p class="chat-msg__content">
                <template v-if="streamingText">{{ streamingText }}</template>
                <span v-else class="chat-msg__waiting">正在检索并生成回答…</span>
                <span class="chat-msg__cursor" aria-hidden="true" />
              </p>
            </div>
            <div
              v-if="chatStore.streamingCitations.length"
              class="chat-msg__citations"
            >
              <Tooltip
                v-for="citation in chatStore.streamingCitations"
                :key="`${citation.parentId}#${citation.chunkIndex}-${citation.rank}`"
                :content="citationTooltip(citation)"
              >
                <Tag size="small" variant="light">{{ citationLabel(citation) }}</Tag>
              </Tooltip>
            </div>
          </div>
        </div>
      </div>
    </div>

    <footer class="chat-composer">
      <div class="chat-composer__inner">
        <div class="chat-composer__toolbar">
          <span class="chat-composer__label">检索模式</span>
          <Select v-model="mode" :options="MODE_OPTIONS" size="small" class="chat-composer__select" />
        </div>
        <div class="chat-composer__row">
          <Textarea
            v-model="input"
            class="chat-composer__input"
            placeholder="输入你的问题…"
            :autosize="{ minRows: 2, maxRows: 6 }"
            :disabled="chatStore.streaming"
          />
          <Button
            theme="primary"
            class="chat-composer__send"
            :loading="chatStore.streaming"
            :disabled="!canSend"
            @click="handleSend"
          >
            <template #icon><SendIcon /></template>
            发送
          </Button>
        </div>
      </div>
    </footer>
  </div>
</template>

<style scoped>
.chat-view {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}

.chat-messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 24px;
}

.chat-messages__empty {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100%;
}

.chat-messages__loading {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 860px;
  margin: 0 auto;
}

.chat-messages__list {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 860px;
  margin: 0 auto;
}

.chat-msg-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  max-width: 72%;
}

.chat-msg-row--user {
  align-self: flex-end;
  flex-direction: row-reverse;
}

.chat-msg-row--assistant {
  align-self: flex-start;
}

.chat-msg__avatar {
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  font-size: 18px;
}

.chat-msg-row--user .chat-msg__avatar {
  background-color: var(--td-brand-color-light);
  color: var(--td-brand-color);
}

.chat-msg-row--assistant .chat-msg__avatar {
  background-color: var(--td-bg-color-container-hover);
  color: var(--td-text-color-secondary);
}

.chat-msg {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.chat-msg-row--user .chat-msg {
  align-items: flex-end;
}

.chat-msg-row--assistant .chat-msg {
  align-items: flex-start;
}

.chat-msg__bubble {
  padding: 12px 16px;
  border-radius: 10px;
  font-size: 14px;
  line-height: 22px;
}

.chat-msg-row--user .chat-msg__bubble {
  background-color: var(--td-brand-color-light);
  color: var(--td-text-color-primary);
}

.chat-msg-row--assistant .chat-msg__bubble {
  background-color: var(--td-bg-color-container-hover);
  color: var(--td-text-color-primary);
}

.chat-msg__content {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
}

.chat-msg__waiting {
  color: var(--td-text-color-secondary);
}

.chat-msg__cursor {
  display: inline-block;
  width: 2px;
  height: 1em;
  margin-left: 2px;
  vertical-align: text-bottom;
  background-color: var(--td-brand-color);
  animation: chat-cursor-blink 1s steps(2, start) infinite;
}

@keyframes chat-cursor-blink {
  to {
    visibility: hidden;
  }
}

.chat-msg__meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--td-text-color-placeholder);
}

.chat-msg__citations {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.chat-msg__telemetry {
  margin: 4px 0 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.chat-composer {
  flex: none;
  padding: 12px 24px 20px;
  border-top: 1px solid var(--td-component-stroke);
  background-color: var(--td-bg-color-container);
}

.chat-composer__inner {
  max-width: 860px;
  margin: 0 auto;
}

.chat-composer__toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}

.chat-composer__label {
  color: var(--td-text-color-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.chat-composer__select {
  width: 280px;
}

.chat-composer__row {
  display: flex;
  align-items: flex-end;
  gap: 8px;
}

.chat-composer__input {
  flex: 1;
  min-width: 0;
}

.chat-composer__send {
  flex: none;
}
</style>
