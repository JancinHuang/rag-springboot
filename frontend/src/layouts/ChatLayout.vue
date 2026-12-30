<script setup lang="ts">
import {
  ArrowLeftIcon,
  ChatIcon,
  CloseIcon,
  MenuFoldIcon,
  MenuIcon,
  MenuUnfoldIcon,
  MoonIcon,
  MoreIcon,
  SearchIcon,
  SunnyIcon,
} from 'tdesign-icons-vue-next'
import {
  Button,
  Breadcrumb,
  BreadcrumbItem,
  Dialog,
  Dropdown,
  Empty,
  Input,
  MessagePlugin,
  Popconfirm,
  Select,
  Skeleton,
  Tooltip,
} from 'tdesign-vue-next'
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'

import * as conversationApi from '@/api/conversation'
import { useChatStore } from '@/stores/chat'
import { useConversationStore } from '@/stores/conversation'
import { toErrorMessage, useKbStore } from '@/stores/kb'
import { useThemeStore } from '@/stores/theme'
import type { ConversationResponse } from '@/types/api'
import { fromNow } from '@/utils/datetime'

const route = useRoute()
const router = useRouter()
const kbStore = useKbStore()
const conversationStore = useConversationStore()
const chatStore = useChatStore()
const themeStore = useThemeStore()

const kbOptions = computed(() => kbStore.items.map((kb) => ({ label: kb.name, value: kb.id })))
const showSkeleton = computed(
  () => conversationStore.loading && conversationStore.items.length === 0,
)

// The KB is bound to the conversation once it starts (first message or opened
// history), so switching mid-conversation is blocked until 「新对话」.
const KB_LOCK_TIP = '会话进行中，请先点「新对话」再切换知识库'
const kbLocked = computed(() => chatStore.sessionId !== null || chatStore.messages.length > 0)

// Header breadcrumb mirrors the admin layout: 对话端 > 新对话 / current conversation title.
const chatBreadcrumbTitle = computed(() => {
  if (!chatStore.sessionId) {
    return '新对话'
  }
  const conversation = conversationStore.items.find((item) => item.id === chatStore.sessionId)
  const title = conversation?.title || '历史对话'
  return title.length > 22 ? `${title.slice(0, 22)}…` : title
})

// Sidebar history filter (client-side, by conversation title).
const historyKeyword = ref('')
const filteredConversations = computed(() => {
  const keyword = historyKeyword.value.trim().toLowerCase()
  if (!keyword) {
    return conversationStore.items
  }
  return conversationStore.items.filter((conversation) =>
    conversation.title.toLowerCase().includes(keyword),
  )
})

const SIDEBAR_STORAGE_KEY = 'rag-chat-sidebar-collapsed'

function readSidebarCollapsed(): boolean {
  try {
    return window.localStorage.getItem(SIDEBAR_STORAGE_KEY) === '1'
  } catch {
    // Storage can be unavailable (e.g. privacy mode); fall back to expanded.
    return false
  }
}

const sidebarCollapsed = ref(readSidebarCollapsed())

function toggleSidebar(): void {
  const next = !sidebarCollapsed.value
  sidebarCollapsed.value = next
  try {
    window.localStorage.setItem(SIDEBAR_STORAGE_KEY, next ? '1' : '0')
  } catch {
    // Persisting is best-effort; the toggle still works for this visit.
  }
}

// Mobile (< 768px): the history sidebar becomes an overlay drawer. Its open state is
// independent of the desktop collapse preference stored above.
const MOBILE_QUERY = '(max-width: 767px)'
const layoutRef = ref<HTMLElement | null>(null)
const isMobile = ref(false)
const mobileNavOpen = ref(false)
let mobileQuery: MediaQueryList | null = null

function syncViewportHeight(): void {
  const el = layoutRef.value
  if (!el) return
  if (isMobile.value && window.visualViewport) {
    // Follow the visual viewport so the composer stays above the on-screen keyboard.
    el.style.setProperty('--chat-vh', `${Math.round(window.visualViewport.height)}px`)
  } else {
    el.style.removeProperty('--chat-vh')
  }
}

function handleMobileQueryChange(event: MediaQueryListEvent): void {
  isMobile.value = event.matches
  if (!event.matches) {
    mobileNavOpen.value = false
  }
  syncViewportHeight()
}

onMounted(() => {
  mobileQuery = window.matchMedia(MOBILE_QUERY)
  isMobile.value = mobileQuery.matches
  mobileQuery.addEventListener('change', handleMobileQueryChange)
  syncViewportHeight()
  window.visualViewport?.addEventListener('resize', syncViewportHeight)
  window.addEventListener('resize', syncViewportHeight)
})

onUnmounted(() => {
  mobileQuery?.removeEventListener('change', handleMobileQueryChange)
  window.visualViewport?.removeEventListener('resize', syncViewportHeight)
  window.removeEventListener('resize', syncViewportHeight)
})

const sidebarHidden = computed<boolean>(() =>
  isMobile.value ? !mobileNavOpen.value : sidebarCollapsed.value,
)

function closeMobileNav(): void {
  mobileNavOpen.value = false
  if (isMobile.value) {
    // Drop focus from the history list so reopening the drawer starts from the top.
    ;(document.activeElement as HTMLElement | null)?.blur()
  }
}

function goAdmin(): void {
  void router.push('/admin/knowledge-bases')
}

function startNewChat(): void {
  if (chatStore.streaming) {
    MessagePlugin.info('正在回答中，请稍候')
    return
  }
  closeMobileNav()
  chatStore.startNewChat()
  if (route.path !== '/chat') {
    void router.push('/chat')
  }
}

function conversationPath(sessionId: string): string {
  return `/chat/${encodeURIComponent(sessionId)}`
}

function handleSelectConversation(conversation: ConversationResponse): void {
  if (chatStore.streaming) {
    MessagePlugin.info('正在回答中，请稍候')
    return
  }
  if (chatStore.sessionId === conversation.id) {
    closeMobileNav()
    if (route.params.sessionId !== conversation.id) {
      void router.push(conversationPath(conversation.id))
    }
    return
  }
  void (async () => {
    try {
      await chatStore.openSession(conversation.id)
      closeMobileNav()
      if (route.params.sessionId !== conversation.id) {
        void router.push(conversationPath(conversation.id))
      }
    } catch (error) {
      MessagePlugin.error(toErrorMessage(error))
    }
  })()
}

// Per-conversation actions (hover "..." menu): rename dialog + delete popconfirm.
const CONVERSATION_MENU_OPTIONS = [
  { content: '重命名', value: 'rename' },
  { content: '删除', value: 'delete', theme: 'error' as const },
]

const renameVisible = ref(false)
const renameTarget = ref<ConversationResponse | null>(null)
const renameTitle = ref('')
const renameSubmitting = ref(false)

const deleteTarget = ref<ConversationResponse | null>(null)

function handleConversationMenu(item: { value?: unknown }, conversation: ConversationResponse): void {
  if (chatStore.streaming) {
    MessagePlugin.info('正在回答中，请稍候')
    return
  }
  const action = String(item?.value ?? '')
  if (action === 'rename') {
    renameTarget.value = conversation
    renameTitle.value = conversation.title
    renameVisible.value = true
  } else if (action === 'delete') {
    deleteTarget.value = conversation
  }
}

function closeRenameDialog(): void {
  if (renameSubmitting.value) {
    return
  }
  renameVisible.value = false
  renameTarget.value = null
}

async function submitRename(): Promise<void> {
  const target = renameTarget.value
  if (!target || renameSubmitting.value) {
    return
  }
  const title = renameTitle.value.trim()
  if (!title) {
    MessagePlugin.warning('会话标题不能为空')
    return
  }
  if (title.length > 255) {
    MessagePlugin.warning('会话标题不能超过 255 个字符')
    return
  }
  renameSubmitting.value = true
  try {
    await conversationApi.rename(target.id, title)
    renameVisible.value = false
    renameTarget.value = null
    await conversationStore.load()
    MessagePlugin.success('重命名成功')
  } catch (error) {
    MessagePlugin.error(toErrorMessage(error))
  } finally {
    renameSubmitting.value = false
  }
}

async function confirmDelete(): Promise<void> {
  const target = deleteTarget.value
  if (!target) {
    return
  }
  try {
    await conversationStore.remove(target.id)
    deleteTarget.value = null
    if (chatStore.sessionId === target.id) {
      chatStore.startNewChat()
      if (route.path !== '/chat') {
        void router.push('/chat')
      }
    }
    MessagePlugin.success('会话已删除')
  } catch (error) {
    MessagePlugin.error(toErrorMessage(error))
  }
}

function handleDeleteVisibleChange(visible: boolean, conversation: ConversationResponse): void {
  if (
    !visible &&
    deleteTarget.value?.id === conversation.id &&
    conversationStore.removing !== conversation.id
  ) {
    deleteTarget.value = null
  }
}

/** Keeps the chat state in sync with the /chat/:sessionId URL (incl. deep links). */
async function syncRouteSession(raw: unknown): Promise<void> {
  const sid = typeof raw === 'string' ? raw : ''
  if (!sid) {
    // /chat means "new conversation": drop the previously opened one.
    if (!chatStore.streaming && chatStore.sessionId) {
      chatStore.startNewChat()
    }
    return
  }
  if (sid === chatStore.sessionId) {
    return
  }
  if (chatStore.streaming) {
    MessagePlugin.info('正在回答中，请稍候')
    const current = chatStore.sessionId
    void router.replace(current ? conversationPath(current) : '/chat')
    return
  }
  try {
    await chatStore.openSession(sid)
  } catch (error) {
    MessagePlugin.error(toErrorMessage(error))
  }
}

watch(
  () => route.params.sessionId,
  (raw) => {
    void syncRouteSession(raw)
  },
  { immediate: true },
)

onMounted(async () => {
  if (kbStore.items.length === 0) {
    try {
      await kbStore.load()
    } catch (error) {
      MessagePlugin.error(toErrorMessage(error))
    }
  }
  if (!chatStore.selectedKbId && kbStore.items.length > 0) {
    chatStore.selectedKbId = kbStore.items[0].id
  }
  try {
    // Reuses the conversation store's list loading (ordered by updatedAt DESC).
    await conversationStore.load()
  } catch (error) {
    MessagePlugin.error(toErrorMessage(error))
  }
  // Deep link /chat/:sessionId: the session list (and its kbId) may arrive after
  // the initial openSession() ran; adopt the conversation's KB once it is known.
  const sid = typeof route.params.sessionId === 'string' ? route.params.sessionId : ''
  if (sid) {
    const conversation = conversationStore.items.find((c) => c.id === sid)
    if (conversation?.kbId) {
      chatStore.selectedKbId = conversation.kbId
    }
  }
})
</script>

<template>
  <div ref="layoutRef" class="chat-layout">
    <div
      v-if="mobileNavOpen"
      class="chat-sidebar-overlay"
      aria-hidden="true"
      @click="closeMobileNav"
    />

    <aside
      class="chat-sidebar"
      :class="{
        'chat-sidebar--collapsed': sidebarCollapsed,
        'chat-sidebar--mobile-open': mobileNavOpen,
      }"
      :aria-hidden="sidebarHidden"
    >
      <div class="chat-sidebar__inner">
        <div class="chat-sidebar__logo">
          <img src="/favicon.svg" alt="" class="chat-sidebar__logo-mark" />
          <span class="chat-sidebar__logo-text">智能知识库</span>
          <Tooltip content="收起侧边栏">
            <Button
              variant="text"
              shape="square"
              class="chat-sidebar__collapse"
              aria-label="收起侧边栏"
              @click="toggleSidebar"
            >
              <template #icon><MenuFoldIcon /></template>
            </Button>
          </Tooltip>
          <Button
            variant="text"
            shape="square"
            class="chat-sidebar__close"
            aria-label="关闭历史对话菜单"
            @click="closeMobileNav"
          >
            <template #icon><CloseIcon /></template>
          </Button>
        </div>

        <div class="chat-sidebar__body">
          <div class="chat-sidebar__head">
            <Button theme="primary" block class="chat-sidebar__new" @click="startNewChat">
              <template #icon><ChatIcon /></template>
              新对话
            </Button>
          </div>

          <div class="chat-sidebar__search">
            <Input
              v-model="historyKeyword"
              size="small"
              clearable
              placeholder="搜索历史对话"
              aria-label="搜索历史对话"
            >
              <template #prefix-icon><SearchIcon /></template>
            </Input>
          </div>

          <p class="chat-sidebar__label">历史对话</p>

          <div class="chat-sidebar__list">
            <div v-if="showSkeleton" class="chat-sidebar__skeleton">
              <Skeleton
                v-for="n in 4"
                :key="n"
                theme="text"
                :row-col="[{ width: '70%', height: '16px' }]"
              />
            </div>
            <Empty
              v-else-if="conversationStore.isEmpty"
              title="暂无历史对话"
              description="发起新对话后，历史会出现在这里。"
            />
            <Empty
              v-else-if="filteredConversations.length === 0"
              title="未找到匹配的对话"
              description="换个关键词试试。"
            />
            <ul v-else class="chat-history">
              <li
                v-for="conversation in filteredConversations"
                :key="conversation.id"
                class="chat-history__item"
                :class="{ 'chat-history__item--active': conversation.id === chatStore.sessionId }"
                role="button"
                tabindex="0"
                @click="handleSelectConversation(conversation)"
                @keydown.enter="handleSelectConversation(conversation)"
              >
                <ChatIcon class="chat-history__icon" />
                <div class="chat-history__main">
                  <p class="chat-history__title" :title="conversation.title">
                    {{ conversation.title }}
                  </p>
                  <p class="chat-history__time">{{ fromNow(conversation.updatedAt) }}</p>
                </div>
                <Dropdown
                  :options="CONVERSATION_MENU_OPTIONS"
                  trigger="click"
                  placement="bottom-right"
                  @click="(item) => handleConversationMenu(item, conversation)"
                >
                  <Button
                    :id="`conv-more-${conversation.id}`"
                    variant="text"
                    shape="square"
                    size="small"
                    class="chat-history__more"
                    aria-label="会话操作"
                    title="更多操作"
                    @click.stop
                    @keydown.stop
                  >
                    <template #icon><MoreIcon /></template>
                  </Button>
                </Dropdown>
                <Popconfirm
                  theme="danger"
                  content="删除会话及其消息（检索日志保留）"
                  :confirm-btn="{
                    content: '删除',
                    theme: 'danger',
                    loading: conversationStore.removing === conversation.id,
                  }"
                  :visible="deleteTarget?.id === conversation.id"
                  placement="bottom-right"
                  @confirm="confirmDelete"
                  @visible-change="(visible) => handleDeleteVisibleChange(visible, conversation)"
                >
                  <span class="chat-history__delete-anchor" aria-hidden="true" />
                </Popconfirm>
              </li>
            </ul>
          </div>
        </div>
      </div>
    </aside>

    <div class="chat-layout__main">
      <header class="chat-header">
        <div class="chat-header__left">
          <Button
            v-if="isMobile"
            shape="square"
            variant="text"
            class="chat-header__hamburger"
            aria-label="打开历史对话菜单"
            :aria-expanded="mobileNavOpen"
            @click="mobileNavOpen = true"
          >
            <template #icon><MenuIcon /></template>
          </Button>
          <Tooltip v-if="!isMobile && sidebarCollapsed" content="展开侧边栏">
            <Button
              shape="circle"
              variant="text"
              class="chat-header__expand"
              aria-label="展开侧边栏"
              @click="toggleSidebar"
            >
              <template #icon><MenuUnfoldIcon /></template>
            </Button>
          </Tooltip>
          <Breadcrumb class="chat-header__breadcrumb">
            <BreadcrumbItem v-if="!isMobile" to="/chat">对话端</BreadcrumbItem>
            <BreadcrumbItem>{{ chatBreadcrumbTitle }}</BreadcrumbItem>
          </Breadcrumb>
        </div>

        <div class="chat-header__actions">
          <div class="chat-header__kb">
            <span class="chat-header__kb-label">知识库</span>
            <Tooltip
              :content="kbLocked ? KB_LOCK_TIP : ''"
              :disabled="!kbLocked"
              placement="bottom"
            >
              <span class="chat-header__kb-select-wrap">
                <Select
                  v-model="chatStore.selectedKbId"
                  :options="kbOptions"
                  :disabled="kbLocked"
                  placeholder="请选择知识库"
                  class="chat-header__kb-select"
                />
              </span>
            </Tooltip>
          </div>
          <Button
            variant="text"
            class="chat-header__admin-btn"
            aria-label="返回管理端"
            @click="goAdmin"
          >
            <template #icon><ArrowLeftIcon /></template>
            <span class="chat-header__admin-text">返回管理端</span>
          </Button>
          <Tooltip :content="themeStore.isDark ? '切换到浅色模式' : '切换到深色模式'">
            <Button
              shape="circle"
              variant="text"
              :aria-label="themeStore.isDark ? '切换到浅色模式' : '切换到深色模式'"
              @click="themeStore.toggle()"
            >
              <template #icon>
                <component :is="themeStore.isDark ? SunnyIcon : MoonIcon" />
              </template>
            </Button>
          </Tooltip>
        </div>
      </header>

      <main class="chat-main">
        <RouterView />
      </main>
    </div>

    <Dialog
      v-model:visible="renameVisible"
      header="重命名会话"
      width="440px"
      :confirm-btn="{ content: '保存', loading: renameSubmitting }"
      @confirm="submitRename"
      @close="closeRenameDialog"
    >
      <Input
        v-model="renameTitle"
        :maxlength="255"
        placeholder="请输入会话标题"
        aria-label="会话标题"
        @enter="submitRename"
      />
    </Dialog>
  </div>
</template>

<style scoped>
.chat-layout {
  display: flex;
  height: 100%;
  background-color: var(--td-bg-color-page);
}

.chat-sidebar {
  display: flex;
  flex-direction: column;
  flex: 0 0 248px;
  width: 248px;
  overflow: hidden;
  border-right: 1px solid var(--td-component-border);
  background-color: var(--td-bg-color-container);
  transition:
    flex-basis 0.2s ease,
    width 0.2s ease,
    border-right-width 0.2s ease;
}

.chat-sidebar--collapsed {
  flex-basis: 0;
  width: 0;
  border-right-width: 0;
}

.chat-sidebar__inner {
  display: flex;
  flex-direction: column;
  flex: none;
  width: 248px;
  height: 100%;
  transition:
    opacity 0.15s ease,
    transform 0.2s ease,
    visibility 0s linear 0s;
}

.chat-sidebar--collapsed .chat-sidebar__inner {
  opacity: 0;
  transform: translateX(-16px);
  visibility: hidden;
  pointer-events: none;
  transition:
    opacity 0.15s ease,
    transform 0.2s ease,
    visibility 0s linear 0.2s;
}

.chat-sidebar__logo {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 56px;
  padding: 0 12px 0 20px;
  border-bottom: 1px solid var(--td-component-border);
}

.chat-sidebar__logo-mark {
  flex: none;
  width: 24px;
  height: 24px;
}

.chat-sidebar__logo-text {
  font-size: 16px;
  font-weight: 600;
  color: var(--td-text-color-primary);
  white-space: nowrap;
}

.chat-sidebar__collapse {
  flex: none;
  margin-left: auto;
}

.chat-sidebar__body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 12px;
}

.chat-sidebar__head {
  flex: none;
}

.chat-sidebar__new {
  width: 100%;
}

.chat-sidebar__search {
  flex: none;
  margin-top: 10px;
}

.chat-sidebar__label {
  margin: 12px 4px 6px;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.chat-sidebar__list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.chat-layout__main {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.chat-header {
  flex: none;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  height: 56px;
  padding: 0 20px;
  border-bottom: 1px solid var(--td-component-border);
  background-color: var(--td-bg-color-container);
}

.chat-header__left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.chat-header__breadcrumb {
  min-width: 0;
  overflow: hidden;
  white-space: nowrap;
}

.chat-header__expand {
  flex: none;
  animation: chat-expand-in 0.15s ease;
}

@keyframes chat-expand-in {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}

.chat-header__actions {
  flex: none;
  display: flex;
  align-items: center;
  gap: 8px;
}

.chat-header__kb {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-right: 8px;
}

.chat-header__kb-label {
  color: var(--td-text-color-secondary);
  font-size: 13px;
  white-space: nowrap;
}

.chat-header__kb-select-wrap {
  display: inline-flex;
}

.chat-header__kb-select {
  width: 200px;
}

.chat-sidebar__skeleton {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 12px 4px;
}

.chat-history {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.chat-history__item {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 8px;
  border-radius: 6px;
  cursor: pointer;
  transition: background-color 0.15s;
}

.chat-history__item:hover {
  background-color: var(--td-bg-color-container-hover);
}

.chat-history__item:focus-visible {
  outline: 2px solid var(--td-brand-color);
  outline-offset: -2px;
}

.chat-history__item--active,
.chat-history__item--active:hover {
  background-color: var(--td-brand-color-light);
}

.chat-history__item--active .chat-history__title {
  color: var(--td-brand-color);
  font-weight: 600;
}

.chat-history__icon {
  flex: none;
  margin-top: 2px;
  color: var(--td-text-color-secondary);
  font-size: 15px;
}

.chat-history__main {
  min-width: 0;
  flex: 1;
}

.chat-history__title {
  margin: 0;
  color: var(--td-text-color-primary);
  font-size: 13px;
  line-height: 20px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-history__time {
  margin: 2px 0 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  line-height: 16px;
}

.chat-history__more {
  flex: none;
  align-self: center;
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.15s;
}

/* Invisible anchor for the delete Popconfirm, sitting where the "..." button is. */
.chat-history__delete-anchor {
  position: absolute;
  top: 50%;
  right: 18px;
  width: 1px;
  height: 1px;
  pointer-events: none;
}

.chat-history__item:hover .chat-history__more,
.chat-history__item:focus-within .chat-history__more,
.chat-history__more:focus-visible {
  opacity: 1;
  pointer-events: auto;
}

.chat-main {
  flex: 1;
  min-width: 0;
  min-height: 0;
}

.chat-sidebar__close {
  display: none;
}

/* Tablet (768-1023px): keep the header and composer within the narrower main area. */
@media (max-width: 1023px) and (min-width: 768px) {
  .chat-header {
    gap: 12px;
    padding: 0 16px;
  }

  .chat-header__kb {
    margin-right: 0;
  }

  .chat-header__kb-label {
    display: none;
  }

  .chat-header__kb-select {
    width: 150px;
  }
}

/* Phone (< 768px): history sidebar becomes an overlay drawer; the layout follows
   the dynamic viewport height so the composer stays above the mobile keyboard. */
@media (max-width: 767px) {
  .chat-layout {
    height: 100dvh;
    height: var(--chat-vh, 100dvh);
    overflow: hidden;
  }

  .chat-sidebar,
  .chat-sidebar--collapsed {
    position: fixed;
    top: 0;
    bottom: 0;
    left: 0;
    z-index: 1001;
    flex: none;
    width: min(300px, 84vw);
    border-right: 1px solid var(--td-component-border);
    visibility: hidden;
    pointer-events: none;
    transform: translateX(-100%);
    transition:
      transform 0.25s ease,
      visibility 0s linear 0.25s;
  }

  .chat-sidebar--mobile-open {
    visibility: visible;
    pointer-events: auto;
    transform: translateX(0);
    box-shadow: 4px 0 24px rgb(0 0 0 / 18%);
    transition:
      transform 0.25s ease,
      visibility 0s linear 0s;
  }

  .chat-sidebar__inner,
  .chat-sidebar--collapsed .chat-sidebar__inner {
    width: 100%;
    opacity: 1;
    transform: none;
    visibility: visible;
    pointer-events: auto;
    transition: none;
  }

  .chat-sidebar-overlay {
    position: fixed;
    inset: 0;
    z-index: 1000;
    background-color: var(--td-mask-active);
  }

  .chat-sidebar__collapse {
    display: none;
  }

  .chat-sidebar__close {
    display: inline-flex;
    flex: none;
    margin-left: auto;
  }

  .chat-sidebar__logo {
    height: calc(56px + env(safe-area-inset-top));
    padding: env(safe-area-inset-top) 12px 0 16px;
  }

  .chat-sidebar__body {
    padding: 10px;
  }

  /* Touch devices have no hover: keep the per-conversation menu reachable. */
  .chat-history__more {
    opacity: 1;
    pointer-events: auto;
  }

  .chat-header {
    gap: 8px;
    height: calc(52px + env(safe-area-inset-top));
    padding: env(safe-area-inset-top) 8px 0 10px;
  }

  .chat-header__left {
    flex: 1;
    min-width: 0;
    gap: 4px;
  }

  .chat-header__hamburger {
    flex: none;
  }

  .chat-header__expand {
    display: none;
  }

  .chat-header__breadcrumb {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    white-space: nowrap;
  }

  .chat-header__breadcrumb :deep(.t-breadcrumb__item) {
    min-width: 0;
  }

  .chat-header__breadcrumb :deep(.t-breadcrumb__item:last-child .t-breadcrumb__inner) {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .chat-header__actions {
    gap: 2px;
  }

  .chat-header__kb {
    gap: 0;
    margin-right: 0;
  }

  .chat-header__kb-label {
    display: none;
  }

  .chat-header__kb-select {
    width: 108px;
  }

  .chat-header__admin-text {
    display: none;
  }

  .chat-header__admin-btn {
    padding: 0 8px;
  }
}
</style>
