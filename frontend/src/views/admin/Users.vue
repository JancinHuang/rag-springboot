<script setup lang="ts">
import { AddIcon, Edit1Icon, LockOnIcon, RefreshIcon } from 'tdesign-icons-vue-next'
import {
  Button,
  Dialog,
  Empty,
  Input,
  MessagePlugin,
  Pagination,
  Select,
  Switch,
  Table,
  Tag,
} from 'tdesign-vue-next'
import type { PrimaryTableCol } from 'tdesign-vue-next'
import { onMounted, reactive, ref, watch } from 'vue'

import * as adminUserApi from '@/api/adminUser'
import { toErrorMessage } from '@/stores/kb'
import type { AdminUserResponse, UserRole } from '@/types/api'
import { formatDateTime } from '@/utils/datetime'

const ROLE_OPTIONS = [
  { label: '全部角色', value: '' },
  { label: '管理员 ADMIN', value: 'ADMIN' },
  { label: '普通用户 USER', value: 'USER' },
]

const ENABLED_OPTIONS = [
  { label: '全部状态', value: '' },
  { label: '启用', value: 'true' },
  { label: '禁用', value: 'false' },
]

const FORM_ROLE_OPTIONS = [
  { label: '普通用户 USER', value: 'USER' },
  { label: '管理员 ADMIN', value: 'ADMIN' },
]

const columns: PrimaryTableCol[] = [
  { colKey: 'username', title: '用户名', minWidth: 180, cell: 'usernameCell' },
  { colKey: 'role', title: '角色', width: 120, cell: 'roleCell' },
  { colKey: 'enabled', title: '状态', width: 100, cell: 'enabledCell' },
  { colKey: 'createdAt', title: '创建时间', width: 180, cell: 'createdAtCell' },
  { colKey: 'operations', title: '操作', width: 200, cell: 'operationsCell' },
]

const keyword = ref('')
const appliedKeyword = ref('')
const roleFilter = ref<'' | UserRole>('')
const enabledFilter = ref<'' | 'true' | 'false'>('')
const page = ref(1)
const size = ref(20)
const total = ref(0)
const items = ref<AdminUserResponse[]>([])
const loading = ref(false)
const error = ref<string | null>(null)

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    const data = await adminUserApi.list({
      page: page.value,
      size: size.value,
      keyword: appliedKeyword.value,
      role: roleFilter.value,
      enabled: enabledFilter.value === '' ? '' : enabledFilter.value === 'true',
    })
    items.value = data.items
    total.value = data.total
    page.value = data.page
    size.value = data.size
  } catch (err) {
    error.value = toErrorMessage(err)
    MessagePlugin.error(error.value)
  } finally {
    loading.value = false
  }
}

function applyKeyword(): void {
  appliedKeyword.value = keyword.value.trim()
  page.value = 1
  void load()
}

watch([roleFilter, enabledFilter], () => {
  page.value = 1
  void load()
})

function handlePageChange(pageInfo: { current: number; pageSize: number }): void {
  const sizeChanged = pageInfo.pageSize !== size.value
  page.value = sizeChanged ? 1 : pageInfo.current
  size.value = pageInfo.pageSize
  void load()
}

// --- create dialog ---------------------------------------------------------

const createVisible = ref(false)
const saving = ref(false)
const createForm = reactive<{ username: string; password: string; role: UserRole }>({
  username: '',
  password: '',
  role: 'USER',
})

function openCreate(): void {
  createForm.username = ''
  createForm.password = ''
  createForm.role = 'USER'
  createVisible.value = true
}

function closeCreate(): void {
  if (saving.value) {
    return
  }
  createVisible.value = false
}

async function submitCreate(): Promise<void> {
  if (saving.value) {
    return
  }
  const username = createForm.username.trim()
  const password = createForm.password
  if (!username) {
    MessagePlugin.warning('请输入用户名')
    return
  }
  if (password.length < 8) {
    MessagePlugin.warning('密码至少 8 位')
    return
  }
  saving.value = true
  try {
    await adminUserApi.create({ username, password, role: createForm.role })
    MessagePlugin.success('用户创建成功')
    createVisible.value = false
    await load()
  } catch (err) {
    MessagePlugin.error(toErrorMessage(err))
  } finally {
    saving.value = false
  }
}

// --- edit dialog -----------------------------------------------------------

const editVisible = ref(false)
const editingUser = ref<AdminUserResponse | null>(null)
const editForm = reactive<{ role: UserRole; enabled: boolean }>({
  role: 'USER',
  enabled: true,
})

function openEdit(row: AdminUserResponse): void {
  editingUser.value = row
  editForm.role = row.role
  editForm.enabled = row.enabled
  editVisible.value = true
}

function closeEdit(): void {
  if (saving.value) {
    return
  }
  editVisible.value = false
}

async function submitEdit(): Promise<void> {
  if (saving.value || !editingUser.value) {
    return
  }
  saving.value = true
  try {
    await adminUserApi.update(editingUser.value.id, {
      role: editForm.role,
      enabled: editForm.enabled,
    })
    MessagePlugin.success('用户已更新')
    editVisible.value = false
    await load()
  } catch (err) {
    MessagePlugin.error(toErrorMessage(err))
  } finally {
    saving.value = false
  }
}

// --- reset password dialog -------------------------------------------------

const resetVisible = ref(false)
const resetTarget = ref<AdminUserResponse | null>(null)
const resetForm = reactive({ password: '', confirm: '' })

function openResetPassword(row: AdminUserResponse): void {
  resetTarget.value = row
  resetForm.password = ''
  resetForm.confirm = ''
  resetVisible.value = true
}

function closeReset(): void {
  if (saving.value) {
    return
  }
  resetVisible.value = false
}

async function submitReset(): Promise<void> {
  if (saving.value || !resetTarget.value) {
    return
  }
  if (resetForm.password.length < 8) {
    MessagePlugin.warning('新密码至少 8 位')
    return
  }
  if (resetForm.password !== resetForm.confirm) {
    MessagePlugin.warning('两次输入的密码不一致')
    return
  }
  saving.value = true
  try {
    await adminUserApi.resetPassword(resetTarget.value.id, resetForm.password)
    MessagePlugin.success('密码已重置')
    resetVisible.value = false
  } catch (err) {
    MessagePlugin.error(toErrorMessage(err))
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="page users-page">
    <header class="users-header">
      <div>
        <h1 class="page__title">用户管理</h1>
        <p class="page__desc">
          管理系统用户与角色；禁用用户后其无法再次登录（已签发 token 在过期前仍有效）。
        </p>
      </div>
      <div class="users-header__actions">
        <Button variant="outline" :loading="loading" @click="load">
          <template #icon><RefreshIcon /></template>
          刷新
        </Button>
        <Button theme="primary" @click="openCreate">
          <template #icon><AddIcon /></template>
          新建用户
        </Button>
      </div>
    </header>

    <div class="users-filters">
      <Input
        v-model="keyword"
        class="users-filters__keyword"
        placeholder="搜索用户名"
        clearable
        @enter="applyKeyword"
        @clear="applyKeyword"
      />
      <Select v-model="roleFilter" :options="ROLE_OPTIONS" class="users-filters__select" />
      <Select v-model="enabledFilter" :options="ENABLED_OPTIONS" class="users-filters__select" />
      <Button variant="outline" @click="applyKeyword">搜索</Button>
      <span class="users-filters__meta">共 {{ total }} 个用户</span>
    </div>

    <div class="users-table-card">
      <Table row-key="id" :data="items" :columns="columns" :loading="loading" hover>
        <template #usernameCell="{ row }">
          <span class="users-name">{{ row.username }}</span>
        </template>
        <template #roleCell="{ row }">
          <Tag size="small" variant="light" :theme="row.role === 'ADMIN' ? 'warning' : 'default'">
            {{ row.role === 'ADMIN' ? '管理员' : '普通用户' }}
          </Tag>
        </template>
        <template #enabledCell="{ row }">
          <Tag size="small" variant="light" :theme="row.enabled ? 'success' : 'danger'">
            {{ row.enabled ? '启用' : '禁用' }}
          </Tag>
        </template>
        <template #createdAtCell="{ row }">
          <span class="users-time">{{ formatDateTime(row.createdAt) }}</span>
        </template>
        <template #operationsCell="{ row }">
          <div class="users-actions">
            <Button variant="text" size="small" theme="primary" @click="openEdit(row)">
              <template #icon><Edit1Icon /></template>
              编辑
            </Button>
            <Button variant="text" size="small" theme="primary" @click="openResetPassword(row)">
              <template #icon><LockOnIcon /></template>
              重置密码
            </Button>
          </div>
        </template>
        <template #empty>
          <Empty v-if="error" title="加载用户失败" :description="error">
            <template #action>
              <Button theme="primary" variant="outline" @click="load">重试</Button>
            </template>
          </Empty>
          <Empty v-else title="暂无用户" description="点击「新建用户」创建账号，或让用户自行注册。" />
        </template>
      </Table>
    </div>

    <div v-if="total > 0" class="users-pagination">
      <Pagination
        :current="page"
        :page-size="size"
        :total="total"
        :page-size-options="[10, 20, 50]"
        show-page-size
        @change="handlePageChange"
      />
    </div>

    <Dialog
      v-model:visible="createVisible"
      header="新建用户"
      width="440px"
      :close-on-overlay-click="false"
      :confirm-btn="{ content: '创建', theme: 'primary', loading: saving }"
      :cancel-btn="{ content: '取消' }"
      @confirm="submitCreate"
      @close="closeCreate"
    >
      <div class="users-form">
        <label class="users-form__label">用户名</label>
        <Input
          v-model="createForm.username"
          placeholder="3-64 位字母、数字、下划线、点或短横线"
          clearable
        />
        <label class="users-form__label">初始密码</label>
        <Input v-model="createForm.password" type="password" placeholder="至少 8 位" />
        <label class="users-form__label">角色</label>
        <Select v-model="createForm.role" :options="FORM_ROLE_OPTIONS" />
      </div>
    </Dialog>

    <Dialog
      v-model:visible="editVisible"
      header="编辑用户"
      width="440px"
      :close-on-overlay-click="false"
      :confirm-btn="{ content: '保存', theme: 'primary', loading: saving }"
      :cancel-btn="{ content: '取消' }"
      @confirm="submitEdit"
      @close="closeEdit"
    >
      <div v-if="editingUser" class="users-form">
        <p class="users-form__hint">用户：{{ editingUser.username }}</p>
        <label class="users-form__label">角色</label>
        <Select v-model="editForm.role" :options="FORM_ROLE_OPTIONS" />
        <label class="users-form__label">状态</label>
        <div class="users-form__switch">
          <Switch v-model="editForm.enabled" />
          <span>{{ editForm.enabled ? '启用' : '禁用' }}</span>
        </div>
        <p class="users-form__hint">不能禁用自己；不能禁用或降级最后一个启用的管理员。</p>
      </div>
    </Dialog>

    <Dialog
      v-model:visible="resetVisible"
      header="重置密码"
      width="440px"
      :close-on-overlay-click="false"
      :confirm-btn="{ content: '重置', theme: 'primary', loading: saving }"
      :cancel-btn="{ content: '取消' }"
      @confirm="submitReset"
      @close="closeReset"
    >
      <div v-if="resetTarget" class="users-form">
        <p class="users-form__hint">用户：{{ resetTarget.username }}</p>
        <label class="users-form__label">新密码</label>
        <Input v-model="resetForm.password" type="password" placeholder="至少 8 位" />
        <label class="users-form__label">确认新密码</label>
        <Input v-model="resetForm.confirm" type="password" placeholder="请再次输入新密码" />
        <p class="users-form__hint">重置后旧 token 在过期前仍然有效（当前版本不校验 token_version）。</p>
      </div>
    </Dialog>
  </section>
</template>

<style scoped>
.users-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.users-header__actions {
  display: flex;
  gap: 8px;
  flex: none;
}

.users-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 14px;
}

.users-filters__keyword {
  width: 220px;
}

.users-filters__select {
  width: 150px;
}

.users-filters__meta {
  margin-left: auto;
  color: var(--td-text-color-secondary);
  font-size: 12px;
}

.users-table-card {
  border-radius: 8px;
  background-color: var(--td-bg-color-container);
  overflow: hidden;
}

.users-name {
  font-weight: 500;
  color: var(--td-text-color-primary);
}

.users-time {
  color: var(--td-text-color-secondary);
  font-size: 13px;
}

.users-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.users-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}

.users-form {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.users-form__label {
  margin-top: 6px;
  color: var(--td-text-color-secondary);
  font-size: 13px;
}

.users-form__hint {
  margin: 2px 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  line-height: 18px;
}

.users-form__switch {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
}
</style>
