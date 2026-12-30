<script setup lang="ts">
import {
  BookOpenIcon,
  ChatIcon,
  CloseIcon,
  DashboardIcon,
  FileSearchIcon,
  HistoryIcon,
  LightbulbIcon,
  MenuFoldIcon,
  MenuIcon,
  MenuUnfoldIcon,
  MoonIcon,
  SearchIcon,
  SettingIcon,
  SunnyIcon,
  ThumbUpIcon,
} from 'tdesign-icons-vue-next'
import { computed, onMounted, onUnmounted, ref, type Component } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'
import { Breadcrumb, BreadcrumbItem, Button, Menu, MenuItem, Tooltip } from 'tdesign-vue-next'

import { useThemeStore } from '@/stores/theme'

interface NavItem {
  path: string
  label: string
  icon: Component
}

const NAV_ITEMS: NavItem[] = [
  { path: '/admin/dashboard', label: '运行概览', icon: DashboardIcon },
  { path: '/admin/knowledge-bases', label: '知识库', icon: BookOpenIcon },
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
  closeMobileNav()
  if (path !== route.path) {
    void router.push(path)
  }
}

function goChat(): void {
  void router.push('/chat')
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

// Mobile (< 768px): the sidebar leaves the layout flow and becomes an overlay drawer.
// This state is deliberately separate from the desktop collapse preference above so
// neither toggle changes the other.
const MOBILE_QUERY = '(max-width: 767px)'
const isMobile = ref(false)
const mobileNavOpen = ref(false)
let mobileQuery: MediaQueryList | null = null

function handleMobileQueryChange(event: MediaQueryListEvent): void {
  isMobile.value = event.matches
  if (!event.matches) {
    mobileNavOpen.value = false
  }
}

onMounted(() => {
  mobileQuery = window.matchMedia(MOBILE_QUERY)
  isMobile.value = mobileQuery.matches
  mobileQuery.addEventListener('change', handleMobileQueryChange)
})

onUnmounted(() => {
  mobileQuery?.removeEventListener('change', handleMobileQueryChange)
})

// On phones the breadcrumb collapses to the current page title only.
const visibleBreadcrumbItems = computed<Crumb[]>(() => {
  if (isMobile.value) {
    return pageTitle.value ? [{ label: pageTitle.value }] : []
  }
  return breadcrumbItems.value
})

const sidebarHidden = computed<boolean>(() =>
  isMobile.value ? !mobileNavOpen.value : sidebarCollapsed.value,
)

function closeMobileNav(): void {
  mobileNavOpen.value = false
}
</script>

<template>
  <div class="admin-layout">
    <div
      v-if="mobileNavOpen"
      class="admin-layout__drawer-overlay"
      aria-hidden="true"
      @click="closeMobileNav"
    />

    <aside
      class="admin-layout__aside"
      :class="{
        'admin-layout__aside--collapsed': sidebarCollapsed,
        'admin-layout__aside--mobile-open': mobileNavOpen,
      }"
      :aria-hidden="sidebarHidden"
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
          <Button
            variant="text"
            shape="square"
            class="admin-layout__close"
            aria-label="关闭导航菜单"
            @click="closeMobileNav"
          >
            <template #icon><CloseIcon /></template>
          </Button>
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
          <Button
            shape="square"
            variant="text"
            class="admin-layout__hamburger"
            aria-label="打开导航菜单"
            :aria-expanded="mobileNavOpen"
            @click="mobileNavOpen = true"
          >
            <template #icon><MenuIcon /></template>
          </Button>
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
              v-for="(item, index) in visibleBreadcrumbItems"
              :key="`${item.label}-${index}`"
              :to="item.to"
            >
              {{ item.label }}
            </BreadcrumbItem>
          </Breadcrumb>
        </div>

        <div class="admin-layout__actions">
          <Button variant="text" class="admin-layout__chat-btn" aria-label="进入对话端" @click="goChat">
            <template #icon><ChatIcon /></template>
            <span class="admin-layout__chat-text">进入对话端</span>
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

.admin-layout__content {
  flex: 1;
  overflow-y: auto;
}

/* Mobile-only chrome: hidden on tablet and desktop. */
.admin-layout__hamburger,
.admin-layout__close,
.admin-layout__drawer-overlay {
  display: none;
}

/* Breakpoints: desktop >= 1024px, tablet 768-1023px, phone < 768px. */
@media (max-width: 767px) {
  .admin-layout__aside,
  .admin-layout__aside--collapsed {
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

  .admin-layout__aside--mobile-open {
    visibility: visible;
    pointer-events: auto;
    transform: translateX(0);
    box-shadow: 4px 0 24px rgb(0 0 0 / 18%);
    transition:
      transform 0.25s ease,
      visibility 0s linear 0s;
  }

  .admin-layout__aside-inner,
  .admin-layout__aside--collapsed .admin-layout__aside-inner {
    width: 100%;
    opacity: 1;
    transform: none;
    visibility: visible;
    pointer-events: auto;
    transition: none;
  }

  .admin-layout__drawer-overlay {
    display: block;
    position: fixed;
    inset: 0;
    z-index: 1000;
    background-color: var(--td-mask-active);
  }

  .admin-layout__collapse,
  .admin-layout__expand {
    display: none;
  }

  .admin-layout__hamburger,
  .admin-layout__close {
    display: inline-flex;
    flex: none;
    margin-left: auto;
  }

  .admin-layout__header {
    gap: 8px;
    height: calc(52px + env(safe-area-inset-top));
    padding: env(safe-area-inset-top) 12px 0;
  }

  .admin-layout__logo {
    height: calc(56px + env(safe-area-inset-top));
    padding-top: env(safe-area-inset-top);
  }

  .admin-layout__header-left {
    flex: 1;
    gap: 4px;
  }

  .admin-layout__breadcrumb {
    min-width: 0;
    overflow: hidden;
    white-space: nowrap;
  }

  .admin-layout__breadcrumb :deep(.t-breadcrumb__item) {
    min-width: 0;
  }

  .admin-layout__breadcrumb :deep(.t-breadcrumb__item:last-child .t-breadcrumb__inner) {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .admin-layout__actions {
    flex: none;
    gap: 2px;
  }

  .admin-layout__chat-text {
    display: none;
  }

  .admin-layout__content {
    -webkit-overflow-scrolling: touch;
  }
}
</style>
