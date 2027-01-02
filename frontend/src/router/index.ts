import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'

import AdminLayout from '@/layouts/AdminLayout.vue'
import { useAuthStore } from '@/stores/auth'

const routes: RouteRecordRaw[] = [
  {
    path: '/',
    redirect: '/admin/dashboard',
  },
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/LoginView.vue'),
    meta: { title: '登录', public: true },
  },
  {
    path: '/chat',
    component: () => import('@/layouts/ChatLayout.vue'),
    meta: { title: '对话', requiresAuth: true },
    children: [
      {
        path: '',
        name: 'ChatView',
        component: () => import('@/views/chat/ChatView.vue'),
        meta: { title: '对话' },
      },
      {
        // Reserved for 5C: opening a specific conversation in the chat UI.
        path: ':sessionId',
        name: 'ChatSession',
        component: () => import('@/views/chat/ChatView.vue'),
        meta: { title: '对话' },
      },
    ],
  },
  {
    path: '/admin',
    component: AdminLayout,
    redirect: '/admin/dashboard',
    meta: { requiresAuth: true, roles: ['ADMIN'] },
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('@/views/admin/Dashboard.vue'),
        meta: { requiresAuth: true, title: '运行概览' },
      },
      {
        path: 'knowledge-bases',
        name: 'KnowledgeBaseList',
        component: () => import('@/views/admin/KnowledgeBaseList.vue'),
        meta: { requiresAuth: true, title: '知识库' },
      },
      {
        // Documents of one knowledge base; the list page links here per card.
        path: 'knowledge-bases/:kbId/documents',
        name: 'KnowledgeBaseDocuments',
        component: () => import('@/views/admin/DocumentManage.vue'),
        meta: { requiresAuth: true, title: '文档管理' },
      },
      {
        // Conversation management lives in the chat sidebar; old links fall through
        // to the catch-all redirect below (/admin/knowledge-bases).
        path: 'conversations',
        redirect: '/admin/knowledge-bases',
      },
      {
        path: 'users',
        name: 'Users',
        component: () => import('@/views/admin/Users.vue'),
        meta: { requiresAuth: true, title: '用户管理' },
      },
      {
        path: 'retrieval-logs',
        name: 'RetrievalLogs',
        component: () => import('@/views/admin/RetrievalLogs.vue'),
        meta: { requiresAuth: true, title: '检索日志' },
      },
      {
        path: 'retrieval',
        name: 'RetrievalDebug',
        component: () => import('@/views/admin/RetrievalDebug.vue'),
        meta: { requiresAuth: true, title: '检索调试' },
      },
      {
        path: 'sample-questions',
        name: 'SampleQuestions',
        component: () => import('@/views/admin/SampleQuestions.vue'),
        meta: { requiresAuth: true, title: '示例问题' },
      },
      {
        path: 'feedback',
        name: 'FeedbackRecords',
        component: () => import('@/views/admin/FeedbackRecords.vue'),
        meta: { requiresAuth: true, title: '回答反馈' },
      },
      {
        path: 'audit-logs',
        name: 'AuditLogs',
        component: () => import('@/views/admin/AuditLogs.vue'),
        meta: { requiresAuth: true, title: '审计日志' },
      },
      {
        path: 'settings',
        name: 'SystemSettings',
        component: () => import('@/views/admin/SystemSettings.vue'),
        meta: { requiresAuth: true, title: '系统设置' },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/admin/knowledge-bases',
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

// Route guard: /login is public; /chat requires any authenticated user; /admin requires ADMIN.
// An expired or missing session redirects to /login?redirect=<internal path>.
router.beforeEach((to, _from, next) => {
  const title = to.meta.title as string | undefined
  document.title = title ? `${title} | 智能知识库系统` : '智能知识库系统'

  const auth = useAuthStore()
  const valid = auth.ensureValid()
  const isPublic = to.matched.some((record) => record.meta.public)
  const requiresAuth = to.matched.some((record) => record.meta.requiresAuth)
  const requiredRoles = to.matched.flatMap(
    (record) => (record.meta.roles as string[] | undefined) ?? [],
  )

  if (isPublic) {
    if (valid) {
      next(auth.isAdmin ? '/admin/dashboard' : '/chat')
      return
    }
    next()
    return
  }
  if (requiresAuth && !valid) {
    next({ path: '/login', query: { redirect: to.fullPath } })
    return
  }
  if (requiredRoles.length > 0 && !requiredRoles.some((role) => auth.user?.role === role)) {
    next(auth.isAdmin ? '/admin/dashboard' : '/chat')
    return
  }
  next()
})

export default router
