<script setup lang="ts">
import {
  ArrowLeftIcon,
  ChatIcon,
  MoonIcon,
  SunnyIcon,
} from 'tdesign-icons-vue-next'
import {
  Button,
  Empty,
  MessagePlugin,
  Select,
  Skeleton,
  Tooltip,
} from 'tdesign-vue-next'
import { computed, onMounted } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'

import { useChatStore } from '@/stores/chat'
import { useConversationStore } from '@/stores/conversation'
import { toErrorMessage, useKbStore } from '@/stores/kb'
import { useThemeStore } from '@/stores/theme'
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

function goAdmin(): void {
  void router.push('/admin/knowledge-bases')
}

function startNewChat(): void {
  if (chatStore.streaming) {
    MessagePlugin.info('正在回答中，请稍候')
    return
  }
  chatStore.startNewChat()
  if (route.path !== '/chat') {
    void router.push('/chat')
  }
}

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
})
</script>

<template>
  <div class="chat-layout">
    <header class="chat-header">
      <div class="chat-header__brand">
        <img src="/favicon.svg" alt="" class="chat-header__logo" />
        <span class="chat-header__name">智能知识库</span>
      </div>

      <div class="chat-header__actions">
        <div class="chat-header__kb">
          <span class="chat-header__kb-label">知识库</span>
          <Select
            v-model="chatStore.selectedKbId"
            :options="kbOptions"
            placeholder="请选择知识库"
            class="chat-header__kb-select"
          />
        </div>
        <Button variant="text" @click="goAdmin">
          <template #icon><ArrowLeftIcon /></template>
          返回管理端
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

    <div class="chat-body">
      <aside class="chat-sidebar">
        <Button theme="primary" block class="chat-sidebar__new" @click="startNewChat">
          <template #icon><ChatIcon /></template>
          新对话
        </Button>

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
            title="还没有会话"
            description="发起新对话后，历史会出现在这里。"
          />
          <ul v-else class="chat-history">
            <li
              v-for="conversation in conversationStore.items"
              :key="conversation.id"
              class="chat-history__item"
            >
              <ChatIcon class="chat-history__icon" />
              <div class="chat-history__main">
                <p class="chat-history__title" :title="conversation.title">
                  {{ conversation.title }}
                </p>
                <p class="chat-history__time">{{ fromNow(conversation.updatedAt) }}</p>
              </div>
            </li>
          </ul>
        </div>
      </aside>

      <main class="chat-main">
        <RouterView />
      </main>
    </div>
  </div>
</template>

<style scoped>
.chat-layout {
  display: flex;
  flex-direction: column;
  height: 100%;
  background-color: var(--td-bg-color-page);
}

.chat-header {
  flex: none;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  height: 56px;
  padding: 0 16px;
  border-bottom: 1px solid var(--td-component-stroke);
  background-color: var(--td-bg-color-container);
}

.chat-header__brand {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.chat-header__logo {
  width: 24px;
  height: 24px;
}

.chat-header__name {
  font-size: 16px;
  font-weight: 600;
  color: var(--td-text-color-primary);
  white-space: nowrap;
}

.chat-header__actions {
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

.chat-header__kb-select {
  width: 200px;
}

.chat-body {
  flex: 1;
  min-height: 0;
  display: flex;
}

.chat-sidebar {
  flex: 0 0 280px;
  width: 280px;
  display: flex;
  flex-direction: column;
  padding: 12px;
  border-right: 1px solid var(--td-component-stroke);
  background-color: var(--td-bg-color-container);
}

.chat-sidebar__new {
  flex: none;
}

.chat-sidebar__label {
  margin: 16px 4px 6px;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.chat-sidebar__list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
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
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 8px;
  border-radius: 6px;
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

.chat-main {
  flex: 1;
  min-width: 0;
  min-height: 0;
}
</style>
