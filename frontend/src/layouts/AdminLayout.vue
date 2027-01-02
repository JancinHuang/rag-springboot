<script setup lang="ts">
import {
  BookOpenIcon,
  ChatIcon,
  DashboardIcon,
  FileSearchIcon,
  HistoryIcon,
  LightbulbIcon,
  LogoutIcon,
  MenuFoldIcon,
  MenuUnfoldIcon,
  MoonIcon,
  SearchIcon,
  SettingIcon,
  SunnyIcon,
  ThumbUpIcon,
  UserIcon,
} from 'tdesign-icons-vue-next'
import { computed, ref, type Component } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'
import { Breadcrumb, BreadcrumbItem, Button, Menu, MenuItem, Tooltip } from 'tdesign-vue-next'

import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'

interface NavItem {
  path: string
  label: string
  icon: Component
}

const NAV_ITEMS: NavItem[] = [
  { path: '/admin/dashboard', label: '运行概览', icon: DashboardIcon },
  { path: '/admin/knowledge-bases', label: '知识库', icon: BookOpenIcon },
  { path: '/admin/users', label: '用户管理', icon: UserIcon },
  { path: '/admin/retrieval-logs', label: '检索日志', icon: HistoryIcon },
  { path: '/admin/retrieval', label: '检索调试', icon: SearchIcon },
  { path: '/admin/sample-questions', label: '示例问题', icon: LightbulbIcon },
  { path: '/admin/feedback', label: '回答反馈', icon: ThumbUpIcon },
  { path: '/admin/audit-logs', label: '审计日志', icon: FileSearchIcon },
  { path: '/admin/settings', label: '系统设置', icon: SettingIcon },
]

const route = useRoute()
const router = useRouter()
const themeStore = useThemeStore()
const authStore = useAuthStore()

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

interface Crumb {
  label: string
  to?: string
}

const breadcrumbItems = computed<Crumb[]>(() => {
  const items: Crumb[] = [{ label: '管理后台', to: '/admin/dashboard' }]
  if (route.path.startsWith('/admin/knowledge-bases/')) {
    items.push({ label: '知识库', to: '/admin/knowledge-bases' })
  }
  if (pageTitle.value) {
    items.push({ label: pageTitle.value })
  }
  return items
})

function handleMenuChange(value: unknown): void {
  const path = String(value)
  if (path !== route.path) {
    void router.push(path)
  }
}

function goChat(): void {
  void router.push('/chat')
}

function handleLogout(): void {
  authStore.logout()
  void router.push('/login')
}

// Independent from the chat sidebar's key: the admin and chat layouts keep
// their own collapse preferences.
const SIDEBAR_STORAGE_KEY = 'rag-admin-sidebar-collapsed'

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
</script>

<template>
  <div class="admin-layout">
    <aside
      class="admin-layout__aside"
      :class="{ 'admin-layout__aside--collapsed': sidebarCollapsed }"
      :aria-hidden="sidebarCollapsed"
    >
      <div class="admin-layout__aside-inner">
        <div class="admin-layout__logo">
          <img src="/favicon.svg" alt="" class="admin-layout__logo-mark" />
          <span class="admin-layout__logo-text">智能知识库</span>
          <Tooltip content="收起侧边栏">
            <Button
              variant="text"
              shape="square"
              class="admin-layout__collapse"
              aria-label="收起侧边栏"
              @click="toggleSidebar"
            >
              <template #icon><MenuFoldIcon /></template>
            </Button>
          </Tooltip>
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
      </div>
    </aside>

    <div class="admin-layout__main">
      <header class="admin-layout__header">
        <div class="admin-layout__header-left">
          <Tooltip v-if="sidebarCollapsed" content="展开侧边栏">
            <Button
              shape="circle"
              variant="text"
              class="admin-layout__expand"
              aria-label="展开侧边栏"
              @click="toggleSidebar"
            >
              <template #icon><MenuUnfoldIcon /></template>
            </Button>
          </Tooltip>
          <Breadcrumb class="admin-layout__breadcrumb">
            <BreadcrumbItem
              v-for="(item, index) in breadcrumbItems"
              :key="`${item.label}-${index}`"
              :to="item.to"
            >
              {{ item.label }}
            </BreadcrumbItem>
          </Breadcrumb>
        </div>

        <div class="admin-layout__actions">
          <span class="admin-layout__user" :title="authStore.user?.username">
            {{ authStore.user?.username }}
          </span>
          <Button variant="text" @click="goChat">
            <template #icon><ChatIcon /></template>
            进入对话端
          </Button>
          <Button variant="text" @click="handleLogout">
            <template #icon><LogoutIcon /></template>
            退出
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

.admin-layout__aside--collapsed {
  flex-basis: 0;
  width: 0;
  border-right-width: 0;
}

.admin-layout__aside-inner {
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

.admin-layout__aside--collapsed .admin-layout__aside-inner {
  opacity: 0;
  transform: translateX(-16px);
  visibility: hidden;
  pointer-events: none;
  transition:
    opacity 0.15s ease,
    transform 0.2s ease,
    visibility 0s linear 0.2s;
}

.admin-layout__logo {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 56px;
  padding: 0 12px 0 20px;
  border-bottom: 1px solid var(--td-component-border);
}

.admin-layout__logo-mark {
  flex: none;
  width: 24px;
  height: 24px;
}

.admin-layout__logo-text {
  font-size: 16px;
  font-weight: 600;
  color: var(--td-text-color-primary);
  white-space: nowrap;
}

.admin-layout__collapse {
  flex: none;
  margin-left: auto;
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
  gap: 16px;
  height: 56px;
  padding: 0 20px;
  border-bottom: 1px solid var(--td-component-border);
  background-color: var(--td-bg-color-container);
}

.admin-layout__header-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.admin-layout__expand {
  flex: none;
  animation: admin-expand-in 0.15s ease;
}

@keyframes admin-expand-in {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}

.admin-layout__actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.admin-layout__user {
  max-width: 140px;
  overflow: hidden;
  color: var(--td-text-color-secondary);
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.admin-layout__content {
  flex: 1;
  overflow-y: auto;
}
</style>
