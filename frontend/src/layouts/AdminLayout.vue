<script setup lang="ts">
import {
  BookOpenIcon,
  ChatIcon,
  MoonIcon,
  SearchIcon,
  SunnyIcon,
} from 'tdesign-icons-vue-next'
import { computed, type Component } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'
import { Breadcrumb, BreadcrumbItem, Button, Menu, MenuItem, Tooltip } from 'tdesign-vue-next'

import { useThemeStore } from '@/stores/theme'

interface NavItem {
  path: string
  label: string
  icon: Component
}

const NAV_ITEMS: NavItem[] = [
  { path: '/admin/knowledge-bases', label: '知识库', icon: BookOpenIcon },
  { path: '/admin/conversations', label: '会话记录', icon: ChatIcon },
  { path: '/admin/retrieval', label: '检索调试', icon: SearchIcon },
]

const route = useRoute()
const router = useRouter()
const themeStore = useThemeStore()

// The active menu item follows the current route (deep links and reloads work).
// Documents pages (/admin/knowledge-bases/:kbId/documents) keep "知识库" active
// since document management is entered from a knowledge base card.
const activeMenu = computed<string>(() => {
  if (route.path.startsWith('/admin/knowledge-bases')) {
    return '/admin/knowledge-bases'
  }
  return route.path
})

// Breadcrumb placeholder: the first crumb is fixed, the second uses the route title.
// Nested resource pages (e.g. a KB's documents) will push extra crumbs later.
const pageTitle = computed<string>(() => (route.meta.title as string | undefined) ?? '')

function handleMenuChange(value: unknown): void {
  const path = String(value)
  if (path !== route.path) {
    void router.push(path)
  }
}

function goChat(): void {
  void router.push('/chat')
}
</script>

<template>
  <div class="admin-layout">
    <aside class="admin-layout__aside">
      <div class="admin-layout__logo">
        <img src="/favicon.svg" alt="" class="admin-layout__logo-mark" />
        <span class="admin-layout__logo-text">智能知识库</span>
      </div>
      <Menu
        :value="activeMenu"
        :on-change="handleMenuChange"
        theme="light"
        class="admin-layout__menu"
      >
        <MenuItem v-for="item in NAV_ITEMS" :key="item.path" :value="item.path">
          <template #icon>
            <component :is="item.icon" />
          </template>
          {{ item.label }}
        </MenuItem>
      </Menu>
    </aside>

    <div class="admin-layout__main">
      <header class="admin-layout__header">
        <Breadcrumb class="admin-layout__breadcrumb">
          <BreadcrumbItem>管理后台</BreadcrumbItem>
          <BreadcrumbItem v-if="pageTitle">{{ pageTitle }}</BreadcrumbItem>
        </Breadcrumb>

        <div class="admin-layout__actions">
          <Button variant="text" @click="goChat">
            <template #icon><ChatIcon /></template>
            进入对话端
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

      <main class="admin-layout__content">
        <RouterView />
      </main>
    </div>
  </div>
</template>

<style scoped>
.admin-layout {
  display: flex;
  height: 100%;
  background-color: var(--td-bg-color-page);
}

.admin-layout__aside {
  display: flex;
  flex-direction: column;
  flex: 0 0 232px;
  width: 232px;
  border-right: 1px solid var(--td-component-border);
  background-color: var(--td-bg-color-container);
}

.admin-layout__logo {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 56px;
  padding: 0 20px;
  border-bottom: 1px solid var(--td-component-border);
}

.admin-layout__logo-mark {
  width: 24px;
  height: 24px;
}

.admin-layout__logo-text {
  font-size: 16px;
  font-weight: 600;
  color: var(--td-text-color-primary);
  white-space: nowrap;
}

.admin-layout__menu {
  flex: 1;
  overflow-y: auto;
  border-right: none;
}

.admin-layout__main {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.admin-layout__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 56px;
  padding: 0 24px;
  border-bottom: 1px solid var(--td-component-border);
  background-color: var(--td-bg-color-container);
}

.admin-layout__actions {
  display: flex;
  align-items: center;
  gap: 4px;
}

.admin-layout__content {
  flex: 1;
  overflow-y: auto;
}
</style>
