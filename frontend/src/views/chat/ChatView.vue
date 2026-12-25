<script setup lang="ts">
import { ChatIcon, CopyIcon, SendIcon, StopCircleIcon, UserIcon } from 'tdesign-icons-vue-next'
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
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import CitationList from '@/components/CitationList.vue'
import { useChatStore } from '@/stores/chat'
import { useConversationStore } from '@/stores/conversation'
import { toErrorMessage } from '@/stores/kb'
import type { MessageResponse, RetrievalMode } from '@/types/api'
import { formatDateTime, formatTime } from '@/utils/datetime'
import { renderMarkdown } from '@/utils/markdown'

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
const composerRef = ref<HTMLElement | null>(null)

// Auto-scroll only while the reader is already at the bottom; scrolling up pauses it.
const BOTTOM_THRESHOLD = 40
const stickToBottom = ref(true)

// Incomplete markdown while streaming is tolerated by markdown-it (rendered as literal text).
const streamingHtml = computed(() => renderMarkdown(chatStore.streamingContent))
const canSend = computed(
  () => !chatStore.streaming && input.value.trim().length > 0 && !!chatStore.selectedKbId,
)

function isNearBottom(el: HTMLElement): boolean {
  return el.scrollHeight - el.scrollTop - el.clientHeight <= BOTTOM_THRESHOLD
}

function scrollToBottom(): void {
  const el = messagesRef.value
  if (el) {
    el.scrollTop = el.scrollHeight
  }
}

function handleMessagesScroll(): void {
  const el = messagesRef.value
  if (el) {
    stickToBottom.value = isNearBottom(el)
  }
}

function focusInput(): void {
  composerRef.value?.querySelector('textarea')?.focus()
}

function handleKeydown(_value: string | number, context: { e: KeyboardEvent }): void {
  const event = context.e
  if (event.key !== 'Enter' || event.shiftKey || event.ctrlKey || event.metaKey || event.altKey) {
    return
  }
  // Enter that confirms an IME composition must not send the message.
  if (event.isComposing || event.keyCode === 229) {
    return
  }
  event.preventDefault()
  if (canSend.value) {
    void handleSend()
  }
}

async function writeClipboard(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
      return true
    }
  } catch {
    // Clipboard permission can be denied; fall back to the legacy copy path.
  }
  try {
    const textarea = document.createElement('textarea')
    textarea.value = text
    textarea.setAttribute('readonly', '')
    textarea.style.position = 'fixed'
    textarea.style.top = '-9999px'
    document.body.appendChild(textarea)
    textarea.select()
    const ok = document.execCommand('copy')
    document.body.removeChild(textarea)
    return ok
  } catch {
    return false
  }
}

async function copyMessage(message: MessageResponse): Promise<void> {
  const ok = await writeClipboard(message.content)
  if (ok) {
    MessagePlugin.success('已复制')
  } else {
    MessagePlugin.error('复制失败，请手动选择文本复制')
  }
}

function handleStop(): void {
  chatStore.stopStreaming()
  focusInput()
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
  // A new turn re-pins the transcript to the bottom.
  stickToBottom.value = true
  void nextTick(focusInput)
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
  } finally {
    focusInput()
  }
}

onMounted(() => {
  void nextTick(focusInput)
})

// Keep the message area pinned to the newest content while the reader stays at the bottom.
watch(
  [() => chatStore.messages.length, () => chatStore.streamingContent, () => chatStore.streaming],
  () => {
    if (stickToBottom.value) {
      scrollToBottom()
    }
  },
  { flush: 'post' },
)

// Opening a session (or starting a new chat) re-pins the view to the bottom.
watch(
  () => chatStore.sessionId,
  () => {
    if (chatStore.streaming) {
      return
    }
    stickToBottom.value = true
    void nextTick(scrollToBottom)
  },
  { flush: 'post' },
)
</script>

<template>
  <div class="chat-view">
    <div ref="messagesRef" class="chat-messages" @scroll="handleMessagesScroll">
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
              <p v-if="message.role === 'user'" class="chat-msg__content">
                {{ message.content }}
              </p>
              <div
                v-else
                class="chat-msg__content markdown-body"
                v-html="renderMarkdown(message.content)"
              ></div>
            </div>
            <div class="chat-msg__meta">
              <Tooltip :content="formatDateTime(message.createdAt)">
                <span>{{ formatTime(message.createdAt) }}</span>
              </Tooltip>
              <Tag v-if="message.role !== 'user' && message.mode" size="small" variant="light">
                {{ message.mode }}
              </Tag>
              <Button
                v-if="message.role !== 'user'"
                variant="text"
                shape="square"
                size="small"
                class="chat-msg__copy"
                aria-label="复制回答"
                title="复制回答"
                @click="copyMessage(message)"
              >
                <template #icon><CopyIcon /></template>
              </Button>
            </div>
            <CitationList
              v-if="message.role !== 'user' && message.citations && message.citations.length"
              :citations="message.citations"
            />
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
            <div
              class="chat-msg__bubble"
              :class="{ 'chat-msg__bubble--streaming': !!streamingHtml }"
            >
              <div
                v-if="streamingHtml"
                class="chat-msg__content markdown-body"
                v-html="streamingHtml"
              ></div>
              <p v-else class="chat-msg__content">
                <span class="chat-msg__waiting">正在检索并生成回答…</span>
                <span class="chat-msg__cursor" aria-hidden="true" />
              </p>
            </div>
            <CitationList
              v-if="chatStore.streamingCitations.length"
              :citations="chatStore.streamingCitations"
            />
          </div>
        </div>
      </div>
    </div>

    <footer ref="composerRef" class="chat-composer">
      <div class="chat-composer__inner">
        <div class="chat-composer__toolbar">
          <span class="chat-composer__label">检索模式</span>
          <Select v-model="mode" :options="MODE_OPTIONS" size="small" class="chat-composer__select" />
        </div>
        <div class="chat-composer__row">
          <Textarea
            v-model="input"
            class="chat-composer__input"
            placeholder="输入你的问题…（Enter 发送，Shift+Enter 换行）"
            :autosize="{ minRows: 2, maxRows: 6 }"
            @keydown="handleKeydown"
          />
          <Button
            v-if="chatStore.streaming"
            class="chat-composer__stop"
            aria-label="停止生成"
            @click="handleStop"
          >
            <template #icon><StopCircleIcon /></template>
            停止
          </Button>
          <Button
            v-else
            theme="primary"
            class="chat-composer__send"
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
  word-break: break-word;
}

/* Plain-text user bubbles keep their line breaks; markdown bodies use .markdown-body styles. */
.chat-msg__content:not(.markdown-body) {
  white-space: pre-wrap;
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

/* Streaming markdown: the blinking cursor rides at the end of the last block. */
.chat-msg__bubble--streaming .markdown-body > :last-child::after {
  content: '';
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

.chat-msg__copy {
  opacity: 0;
  transition: opacity 0.15s;
}

.chat-msg-row--assistant:hover .chat-msg__copy,
.chat-msg__copy:focus-visible {
  opacity: 1;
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

.chat-composer__stop {
  flex: none;
}
</style>
