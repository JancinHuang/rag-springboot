<script setup lang="ts">
import {
  ArrowRightIcon,
  ChatIcon,
  CopyIcon,
  FilePdfIcon,
  SendIcon,
  StopCircleIcon,
  ThumbDownIcon,
  ThumbUpIcon,
  UserIcon,
} from 'tdesign-icons-vue-next'
import {
  Button,
  MessagePlugin,
  Select,
  Skeleton,
  Tag,
  Textarea,
  Tooltip,
} from 'tdesign-vue-next'
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import type { FeedbackRating } from '@/api/message'
import * as messageApi from '@/api/message'
import * as sampleQuestionApi from '@/api/sampleQuestion'
import CitationList from '@/components/CitationList.vue'
import { useChatStore } from '@/stores/chat'
import { useConversationStore } from '@/stores/conversation'
import { toErrorMessage } from '@/stores/kb'
import type { MessageResponse, RetrievalMode, SampleQuestionResponse } from '@/types/api'
import { documentName } from '@/utils/citationMeta'
import { groupCitationsByDocument } from '@/utils/citations'
import { formatDateTime, formatTime } from '@/utils/datetime'
import { renderMarkdown, stripCitationMarkers } from '@/utils/markdown'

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

// Locally tracked feedback selection per message id; persisted values from the
// messages API are merged in below so history reloads keep the highlighted thumb.
const feedbackByMessage = reactive<Record<string, FeedbackRating>>({})
const feedbackSubmitting = ref<string | null>(null)

watch(
  () => chatStore.messages,
  (messages) => {
    for (const message of messages) {
      if (message.feedback && !feedbackByMessage[message.id]) {
        feedbackByMessage[message.id] = message.feedback
      }
    }
  },
  { deep: true, immediate: true },
)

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
  const ok = await writeClipboard(stripCitationMarkers(message.content))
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

// Configurable example questions for the selected KB (admin-managed; empty -> nothing shown).
const sampleQuestions = ref<SampleQuestionResponse[]>([])

watch(
  () => chatStore.selectedKbId,
  async (kbId) => {
    if (!kbId) {
      sampleQuestions.value = []
      return
    }
    const requested = kbId
    try {
      const list = await sampleQuestionApi.listForKb(requested)
      if (chatStore.selectedKbId === requested) {
        sampleQuestions.value = list
      }
    } catch {
      if (chatStore.selectedKbId === requested) {
        sampleQuestions.value = []
      }
    }
  },
  { immediate: true },
)

function fillExample(question: string): void {
  if (chatStore.streaming) {
    return
  }
  input.value = question
  void nextTick(focusInput)
}

/** Suggested follow-up questions for a message: live store value for the latest answer, persisted otherwise. */
function suggestionsFor(message: MessageResponse): string[] {
  if (message.role === 'user') {
    return []
  }
  if (message.id === chatStore.lastAssistantMessageId && chatStore.lastSuggestedQuestions.length) {
    return chatStore.lastSuggestedQuestions
  }
  return message.suggestedQuestions ?? []
}

/** Suggested follow-up chip: fill the composer and send immediately. */
async function askSuggested(question: string): Promise<void> {
  if (chatStore.streaming) {
    MessagePlugin.info('正在回答中，请稍候')
    return
  }
  input.value = question
  await handleSend()
}

async function submitFeedback(message: MessageResponse, rating: FeedbackRating): Promise<void> {
  if (feedbackSubmitting.value) {
    return
  }
  feedbackSubmitting.value = message.id
  try {
    await messageApi.feedback(message.id, rating)
    feedbackByMessage[message.id] = rating
    MessagePlugin.success(rating === 'UP' ? '感谢您的反馈' : '已记录反馈')
  } catch (error) {
    MessagePlugin.error(toErrorMessage(error))
  } finally {
    feedbackSubmitting.value = null
  }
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
        <div class="chat-empty">
          <div class="chat-empty__badge" aria-hidden="true">
            <ChatIcon />
          </div>
          <h2 class="chat-empty__title">开始新的对话</h2>
          <p class="chat-empty__desc">
            在下方输入你的问题，系统会基于所选知识库检索相关内容，并生成带参考来源的回答。
          </p>
          <div class="chat-empty__hints">
            <span class="chat-empty__hint">
              <FilePdfIcon />
              回答下方可直接查看参考来源 PDF 原文
            </span>
            <span class="chat-empty__hint">
              <ArrowRightIcon />
              可点击推荐追问继续深入
            </span>
          </div>
          <div v-if="sampleQuestions.length" class="chat-examples">
            <span class="chat-examples__label">试试这些问题</span>
            <div class="chat-examples__chips">
              <button
                v-for="item in sampleQuestions"
                :key="item.id"
                type="button"
                class="chat-example"
                @click="fillExample(item.question)"
              >
                <ArrowRightIcon class="chat-example__icon" />
                <span class="chat-example__text">{{ item.question }}</span>
              </button>
            </div>
          </div>
        </div>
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
              <Tag
                v-if="message.role !== 'user' && message.mode"
                size="small"
                variant="light"
                class="chat-msg__mode"
              >
                {{ message.mode }}
              </Tag>
            </div>
            <CitationList
              v-if="message.role !== 'user' && message.citations && message.citations.length"
              :citations="message.citations"
              :kb-id="chatStore.selectedKbId"
            />

            <details
              v-if="
                message.role !== 'user' &&
                message.id === chatStore.lastAssistantMessageId &&
                chatStore.lastTelemetry
              "
              class="chat-retrieval"
            >
              <summary class="chat-retrieval__summary">检索过程</summary>
              <div class="chat-retrieval__body">
                <div class="chat-retrieval__metrics">
                  <span>recall {{ chatStore.lastTelemetry.recall_ms }} ms</span>
                  <span>rerank {{ chatStore.lastTelemetry.rerank_ms }} ms</span>
                  <span>ttft {{ chatStore.lastTelemetry.ttft_ms }} ms</span>
                  <span>total {{ chatStore.lastTelemetry.total_ms }} ms</span>
                </div>
                <ul
                  v-if="message.citations && message.citations.length"
                  class="chat-retrieval__sources"
                >
                  <li
                    v-for="group in groupCitationsByDocument(message.citations)"
                    :key="group.docId"
                  >
                    <span class="chat-retrieval__rank">•</span>
                    {{ documentName(group.docId) }} · 命中 {{ group.citations.length }} 个片段 ·
                    最高分 {{ group.bestScore.toFixed(4) }}
                  </li>
                </ul>
              </div>
            </details>

            <div
              v-if="message.role !== 'user' && suggestionsFor(message).length"
              class="chat-suggestions"
            >
              <span class="chat-suggestions__label">继续追问</span>
              <div class="chat-suggestions__chips">
                <button
                  v-for="(question, index) in suggestionsFor(message)"
                  :key="`${message.id}-suggestion-${index}`"
                  type="button"
                  class="chat-suggestion"
                  @click="askSuggested(question)"
                >
                  <ArrowRightIcon class="chat-suggestion__icon" />
                  <span class="chat-suggestion__text">{{ question }}</span>
                </button>
              </div>
            </div>

            <div v-if="message.role !== 'user'" class="chat-msg__feedback">
              <Tooltip content="复制回答">
                <Button
                  variant="text"
                  shape="square"
                  size="small"
                  class="chat-msg__copy"
                  aria-label="复制回答"
                  @click="copyMessage(message)"
                >
                  <template #icon><CopyIcon /></template>
                </Button>
              </Tooltip>
              <template v-if="!message.id.startsWith('local-')">
                <span class="chat-msg__actions-divider" aria-hidden="true" />
                <Tooltip content="有帮助">
                  <Button
                    variant="text"
                    shape="square"
                    size="small"
                    class="chat-msg__feedback-btn"
                    :class="{
                      'chat-msg__feedback-btn--active': feedbackByMessage[message.id] === 'UP',
                    }"
                    :disabled="feedbackSubmitting === message.id"
                    :aria-label="'回答有帮助'"
                    :aria-pressed="feedbackByMessage[message.id] === 'UP'"
                    @click="submitFeedback(message, 'UP')"
                  >
                    <template #icon><ThumbUpIcon /></template>
                  </Button>
                </Tooltip>
                <Tooltip content="没帮助">
                  <Button
                    variant="text"
                    shape="square"
                    size="small"
                    class="chat-msg__feedback-btn"
                    :class="{
                      'chat-msg__feedback-btn--active': feedbackByMessage[message.id] === 'DOWN',
                    }"
                    :disabled="feedbackSubmitting === message.id"
                    :aria-label="'回答没帮助'"
                    :aria-pressed="feedbackByMessage[message.id] === 'DOWN'"
                    @click="submitFeedback(message, 'DOWN')"
                  >
                    <template #icon><ThumbDownIcon /></template>
                  </Button>
                </Tooltip>
              </template>
            </div>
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
              <p v-else class="chat-msg__content chat-msg__waiting-row">
                <span class="chat-msg__waiting">正在检索并生成回答</span>
                <span class="chat-msg__dots" aria-hidden="true"><i /><i /><i /></span>
              </p>
            </div>
          </div>
        </div>
      </div>
    </div>

    <footer ref="composerRef" class="chat-composer">
      <div class="chat-composer__inner">
        <div class="chat-composer__box">
          <Textarea
            v-model="input"
            class="chat-composer__input"
            placeholder="输入你的问题…"
            :autosize="{ minRows: 2, maxRows: 8 }"
            @keydown="handleKeydown"
          />
          <div class="chat-composer__bar">
            <div class="chat-composer__toolbar">
              <span class="chat-composer__label">检索模式</span>
              <Select
                v-model="mode"
                :options="MODE_OPTIONS"
                size="small"
                class="chat-composer__select"
              />
            </div>
            <div class="chat-composer__actions">
              <span class="chat-composer__hint">Enter 发送 · Shift+Enter 换行</span>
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
        </div>
        <p class="chat-composer__disclaimer">
          回答由 AI 基于知识库生成，请点击「参考来源」核对原文。
        </p>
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
  background-color: var(--td-bg-color-page);
}

.chat-messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 28px 24px 16px;
}

.chat-messages__empty {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100%;
}

.chat-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  max-width: 520px;
  padding: 0 16px;
  text-align: center;
}

.chat-empty__badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 64px;
  height: 64px;
  margin-bottom: 6px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 20px;
  background: linear-gradient(135deg, var(--td-brand-color-light), var(--td-bg-color-container));
  box-shadow: 0 8px 24px rgb(0 82 217 / 8%);
  color: var(--td-brand-color);
  font-size: 30px;
}

.chat-empty__title {
  margin: 0;
  color: var(--td-text-color-primary);
  font-size: 22px;
  font-weight: 600;
  line-height: 30px;
  letter-spacing: 0.2px;
}

.chat-empty__desc {
  margin: 0;
  color: var(--td-text-color-secondary);
  font-size: 14px;
  line-height: 24px;
}

.chat-empty__hints {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 8px;
  margin-top: 8px;
}

.chat-empty__hint {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 10px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 999px;
  background-color: var(--td-bg-color-container);
  color: var(--td-text-color-secondary);
  font-size: 12px;
  line-height: 18px;
}

.chat-empty__hint svg {
  color: var(--td-brand-color);
  font-size: 14px;
}

.chat-examples {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  width: 100%;
  margin-top: 6px;
}

.chat-examples__label {
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.chat-examples__chips {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 8px;
}

.chat-example {
  display: inline-flex;
  align-items: flex-start;
  gap: 6px;
  max-width: 100%;
  padding: 7px 12px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 10px;
  background-color: var(--td-bg-color-container);
  color: var(--td-text-color-primary);
  font-size: 13px;
  line-height: 20px;
  text-align: left;
  white-space: normal;
  word-break: break-word;
  cursor: pointer;
  transition:
    border-color 0.15s ease,
    color 0.15s ease,
    background-color 0.15s ease,
    transform 0.15s ease,
    box-shadow 0.15s ease;
}

.chat-example__icon {
  flex: none;
  margin-top: 3px;
  color: var(--td-brand-color);
  font-size: 13px;
  transition: transform 0.15s ease;
}

.chat-example:hover {
  border-color: var(--td-brand-color);
  background-color: var(--td-brand-color-light);
  color: var(--td-brand-color);
  transform: translateY(-1px);
  box-shadow: 0 3px 10px rgb(0 82 217 / 10%);
}

.chat-example:hover .chat-example__icon {
  transform: translateX(2px);
}

.chat-example:focus-visible {
  outline: 2px solid var(--td-brand-color);
  outline-offset: 1px;
}

.chat-messages__loading {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 900px;
  margin: 0 auto;
}

.chat-messages__list {
  display: flex;
  flex-direction: column;
  gap: 24px;
  max-width: 900px;
  margin: 0 auto;
}

.chat-msg-row {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  max-width: 82%;
  animation: chat-msg-in 0.2s ease-out;
}

@keyframes chat-msg-in {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.chat-msg-row--user {
  align-self: flex-end;
  flex-direction: row-reverse;
  max-width: 74%;
}

.chat-msg-row--assistant {
  align-self: stretch;
  width: 100%;
  max-width: 100%;
}

.chat-msg__avatar {
  flex: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border-radius: 11px;
  font-size: 18px;
  box-shadow: 0 1px 2px rgb(0 0 0 / 4%);
}

.chat-msg-row--user .chat-msg__avatar {
  background-color: var(--td-brand-color);
  color: #fff;
}

.chat-msg-row--assistant .chat-msg__avatar {
  border: 1px solid var(--td-component-stroke);
  background-color: var(--td-bg-color-container);
  color: var(--td-brand-color);
}

.chat-msg {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.chat-msg-row--user .chat-msg {
  align-items: flex-end;
}

.chat-msg-row--assistant .chat-msg {
  flex: 1;
  align-items: flex-start;
  width: 100%;
}

.chat-msg__bubble {
  padding: 12px 16px;
  border-radius: 14px;
  font-size: 14px;
  line-height: 24px;
}

.chat-msg-row--user .chat-msg__bubble {
  padding: 10px 15px;
  border-radius: 14px 14px 4px 14px;
  background-color: var(--td-brand-color);
  color: #fff;
  box-shadow: 0 4px 14px rgb(0 82 217 / 20%);
}

.chat-msg-row--assistant .chat-msg__bubble {
  box-sizing: border-box;
  width: 100%;
  padding: 14px 18px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 14px 14px 14px 4px;
  background-color: var(--td-bg-color-container);
  color: var(--td-text-color-primary);
  box-shadow:
    0 1px 2px rgb(0 0 0 / 3%),
    0 6px 18px rgb(0 0 0 / 4%);
}

.chat-msg__content {
  margin: 0;
  word-break: break-word;
}

/* Plain-text user bubbles keep their line breaks; markdown bodies use .markdown-body styles. */
.chat-msg__content:not(.markdown-body) {
  white-space: pre-wrap;
}

.chat-msg__waiting-row {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.chat-msg__waiting {
  color: var(--td-text-color-secondary);
}

.chat-msg__dots {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.chat-msg__dots i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background-color: var(--td-brand-color);
  animation: chat-dot-bounce 1.2s ease-in-out infinite;
}

.chat-msg__dots i:nth-child(2) {
  animation-delay: 0.15s;
}

.chat-msg__dots i:nth-child(3) {
  animation-delay: 0.3s;
}

@keyframes chat-dot-bounce {
  0%,
  60%,
  100% {
    opacity: 0.25;
    transform: translateY(0);
  }
  30% {
    opacity: 1;
    transform: translateY(-3px);
  }
}

/* Streaming markdown: the blinking cursor rides at the end of the last block. */
.chat-msg__bubble--streaming .markdown-body > :last-child::after {
  content: '';
  display: inline-block;
  width: 2px;
  height: 1em;
  margin-left: 3px;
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
  padding: 0 2px;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.chat-msg__mode {
  border: none;
}

.chat-suggestions {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
  margin-top: 6px;
}

.chat-suggestions__label {
  color: var(--td-text-color-secondary);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.2px;
}

.chat-suggestions__chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.chat-suggestion {
  display: inline-flex;
  align-items: flex-start;
  gap: 6px;
  max-width: 100%;
  padding: 7px 12px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 10px;
  background-color: var(--td-bg-color-container);
  color: var(--td-text-color-primary);
  font-size: 13px;
  line-height: 20px;
  text-align: left;
  white-space: normal;
  word-break: break-word;
  cursor: pointer;
  transition:
    border-color 0.15s ease,
    color 0.15s ease,
    background-color 0.15s ease,
    transform 0.15s ease,
    box-shadow 0.15s ease;
}

.chat-suggestion__icon {
  flex: none;
  margin-top: 3px;
  color: var(--td-brand-color);
  font-size: 13px;
  transition: transform 0.15s ease;
}

.chat-suggestion:hover {
  border-color: var(--td-brand-color);
  background-color: var(--td-brand-color-light);
  color: var(--td-brand-color);
  transform: translateY(-1px);
  box-shadow: 0 3px 10px rgb(0 82 217 / 10%);
}

.chat-suggestion:hover .chat-suggestion__icon {
  transform: translateX(2px);
}

.chat-suggestion:focus-visible {
  outline: 2px solid var(--td-brand-color);
  outline-offset: 1px;
}

.chat-msg__feedback {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-top: 2px;
  margin-left: -4px;
}

.chat-msg__copy,
.chat-msg__feedback-btn {
  color: var(--td-text-color-secondary);
  transition:
    color 0.15s ease,
    background-color 0.15s ease;
}

.chat-msg__copy:hover,
.chat-msg__feedback-btn:hover {
  color: var(--td-brand-color);
  background-color: var(--td-brand-color-light);
}

.chat-msg__feedback-btn--active,
.chat-msg__feedback-btn--active:hover {
  color: var(--td-brand-color);
  background-color: var(--td-brand-color-light);
}

.chat-msg__actions-divider {
  width: 1px;
  height: 14px;
  margin: 0 4px;
  background-color: var(--td-component-stroke);
}

.chat-retrieval {
  width: 100%;
  margin-top: 2px;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
}

.chat-retrieval__summary {
  width: fit-content;
  cursor: pointer;
  user-select: none;
  color: var(--td-text-color-secondary);
  transition: color 0.15s ease;
}

.chat-retrieval__summary:hover {
  color: var(--td-brand-color);
}

.chat-retrieval__body {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 8px;
  padding: 10px 12px;
  border: 1px solid var(--td-component-stroke);
  border-radius: 10px;
  background-color: var(--td-bg-color-container);
}

.chat-retrieval__metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 14px;
  color: var(--td-text-color-secondary);
}

.chat-retrieval__sources {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
  line-height: 18px;
  word-break: break-word;
}

.chat-retrieval__rank {
  color: var(--td-brand-color);
}

.chat-composer {
  flex: none;
  padding: 6px 24px 14px;
  background-color: var(--td-bg-color-page);
}

.chat-composer__inner {
  max-width: 900px;
  margin: 0 auto;
}

.chat-composer__box {
  padding: 12px 14px 10px;
  border: 1px solid var(--td-component-border);
  border-radius: 16px;
  background-color: var(--td-bg-color-container);
  box-shadow: 0 2px 10px rgb(0 0 0 / 4%);
  transition:
    border-color 0.15s ease,
    box-shadow 0.15s ease;
}

.chat-composer__box:focus-within {
  border-color: var(--td-brand-color);
  box-shadow:
    0 0 0 3px var(--td-brand-color-light),
    0 6px 20px rgb(0 0 0 / 6%);
}

.chat-composer__input {
  width: 100%;
}

.chat-composer__input :deep(.t-textarea) {
  background-color: transparent;
}

.chat-composer__input :deep(.t-textarea__inner) {
  padding: 0;
  border: none;
  border-radius: 0;
  background-color: transparent;
  box-shadow: none;
  font-size: 14px;
  line-height: 22px;
  resize: none;
}

.chat-composer__input :deep(.t-textarea__inner:hover),
.chat-composer__input :deep(.t-textarea__inner:focus) {
  border: none;
  box-shadow: none;
}

.chat-composer__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--td-component-stroke);
}

.chat-composer__toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.chat-composer__label {
  color: var(--td-text-color-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.chat-composer__select {
  width: 250px;
}

.chat-composer__select :deep(.t-input) {
  border-color: transparent;
  border-radius: 8px;
  background-color: var(--td-bg-color-secondarycontainer);
}

.chat-composer__select :deep(.t-input:hover) {
  border-color: var(--td-component-border);
}

.chat-composer__select :deep(.t-input.t-is-focused) {
  border-color: var(--td-brand-color);
  background-color: var(--td-bg-color-container);
}

.chat-composer__actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: none;
}

.chat-composer__hint {
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  white-space: nowrap;
}

.chat-composer__send,
.chat-composer__stop {
  flex: none;
  min-width: 84px;
  height: 36px;
  border-radius: 10px;
}

.chat-composer__disclaimer {
  margin: 8px 0 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  line-height: 18px;
  text-align: center;
}

/* Phone (< 768px): compact transcript, and a composer pinned to the bottom that
   respects the dynamic viewport height and the home-indicator safe area. */
@media (max-width: 767px) {
  .chat-messages {
    padding: 16px 12px 12px;
    -webkit-overflow-scrolling: touch;
  }

  .chat-messages__list {
    gap: 18px;
  }

  .chat-empty {
    gap: 8px;
    padding: 0 4px;
  }

  .chat-empty__badge {
    width: 52px;
    height: 52px;
    margin-bottom: 2px;
    border-radius: 16px;
    font-size: 24px;
  }

  .chat-empty__title {
    font-size: 19px;
    line-height: 26px;
  }

  .chat-empty__desc {
    font-size: 13px;
    line-height: 21px;
  }

  .chat-empty__hint {
    padding: 4px 8px;
    font-size: 11px;
  }

  .chat-msg-row {
    gap: 8px;
    max-width: 92%;
  }

  .chat-msg-row--user {
    max-width: 88%;
  }

  .chat-msg__avatar {
    width: 28px;
    height: 28px;
    border-radius: 9px;
    font-size: 15px;
  }

  .chat-msg__bubble {
    padding: 10px 12px;
    border-radius: 12px;
    font-size: 14px;
    line-height: 22px;
  }

  .chat-msg-row--user .chat-msg__bubble {
    padding: 9px 12px;
    border-radius: 12px 12px 4px 12px;
  }

  .chat-msg-row--assistant .chat-msg__bubble {
    padding: 12px 14px;
    border-radius: 12px 12px 12px 4px;
  }

  .chat-composer {
    position: sticky;
    bottom: 0;
    z-index: 5;
    padding: 6px 12px calc(10px + env(safe-area-inset-bottom));
    background-color: var(--td-bg-color-page);
  }

  .chat-composer__box {
    padding: 10px 12px 8px;
    border-radius: 14px;
  }

  .chat-composer__input :deep(.t-textarea__inner) {
    /* 16px avoids iOS Safari zooming into the textarea on focus. */
    font-size: 16px;
    line-height: 22px;
  }

  .chat-composer__bar {
    gap: 8px;
    margin-top: 6px;
    padding-top: 6px;
  }

  .chat-composer__toolbar {
    flex: 1;
    gap: 6px;
  }

  .chat-composer__label {
    display: none;
  }

  .chat-composer__select {
    flex: 1;
    width: auto;
    min-width: 0;
  }

  .chat-composer__hint {
    display: none;
  }

  .chat-composer__send,
  .chat-composer__stop {
    min-width: 68px;
    height: 36px;
  }

  .chat-composer__disclaimer {
    margin-top: 6px;
    font-size: 11px;
    line-height: 16px;
  }
}
</style>
