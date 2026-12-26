import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'

import AdminLayout from '@/layouts/AdminLayout.vue'

const routes: RouteRecordRaw[] = [
  {
    path: '/',
    redirect: '/admin/dashboard',
  },
  {
    path: '/chat',
    component: () => import('@/layouts/ChatLayout.vue'),
    meta: { title: '对话' },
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
    meta: { requiresAuth: true },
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

// Route guard hook: authentication is not implemented yet (the backend has no
// auth endpoints), so `requiresAuth` is declarative only. When auth lands, add:
//   if (to.meta.requiresAuth && !useAuthStore().isAuthenticated) return '/login'
router.beforeEach((to, _from, next) => {
  const title = to.meta.title as string | undefined
  document.title = title ? `${title} | 智能知识库系统` : '智能知识库系统'
  next()
})

export default router
