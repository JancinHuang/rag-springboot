<script setup lang="ts">
import { Button, Input, MessagePlugin } from 'tdesign-vue-next'
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { useAuthStore } from '@/stores/auth'
import { toErrorMessage } from '@/stores/kb'
import { safeRedirect } from '@/utils/redirect'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

type Mode = 'login' | 'register'
const mode = ref<Mode>('login')
const username = ref('')
const password = ref('')
const confirmPassword = ref('')
const submitting = ref(false)
const error = ref<string | null>(null)

function switchMode(next: Mode): void {
  mode.value = next
  error.value = null
}

async function handleSubmit(): Promise<void> {
  if (submitting.value) {
    return
  }
  error.value = null
  const name = username.value.trim()
  const pwd = password.value
  if (!name || !pwd) {
    error.value = '请输入用户名和密码'
    return
  }
  if (mode.value === 'register') {
    if (pwd.length < 8) {
      error.value = '密码至少 8 位'
      return
    }
    if (pwd !== confirmPassword.value) {
      error.value = '两次输入的密码不一致'
      return
    }
  }
  submitting.value = true
  try {
    if (mode.value === 'login') {
      await auth.login(name, pwd)
    } else {
      await auth.register(name, pwd)
    }
    // Only same-origin relative paths are accepted; anything else falls back to the role home.
    const redirect = safeRedirect(route.query.redirect)
    await router.replace(redirect ?? (auth.isAdmin ? '/admin/dashboard' : '/chat'))
  } catch (err) {
    error.value = toErrorMessage(err)
    MessagePlugin.error(error.value)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <div class="login-card">
      <div class="login-brand">
        <img src="/favicon.svg" alt="" class="login-brand__mark" />
        <div>
          <h1 class="login-brand__title">智能知识库</h1>
          <p class="login-brand__desc">登录以使用知识库问答与管理后台</p>
        </div>
      </div>

      <div class="login-tabs" role="tablist">
        <button
          type="button"
          role="tab"
          class="login-tabs__btn"
          :class="{ 'login-tabs__btn--active': mode === 'login' }"
          :aria-selected="mode === 'login'"
          @click="switchMode('login')"
        >
          登录
        </button>
        <button
          type="button"
          role="tab"
          class="login-tabs__btn"
          :class="{ 'login-tabs__btn--active': mode === 'register' }"
          :aria-selected="mode === 'register'"
          @click="switchMode('register')"
        >
          注册
        </button>
      </div>

      <form class="login-form" @submit.prevent="handleSubmit">
        <label class="login-form__label" for="login-username">用户名</label>
        <Input
          id="login-username"
          v-model="username"
          class="login-form__username"
          placeholder="3-64 位字母、数字、下划线、点或短横线"
          autocomplete="username"
          clearable
        />

        <label class="login-form__label" for="login-password">密码</label>
        <Input
          id="login-password"
          v-model="password"
          class="login-form__password"
          type="password"
          placeholder="至少 8 位"
          autocomplete="current-password"
        />

        <template v-if="mode === 'register'">
          <label class="login-form__label" for="login-confirm">确认密码</label>
          <Input
            id="login-confirm"
            v-model="confirmPassword"
            class="login-form__confirm"
            type="password"
            placeholder="请再次输入密码"
            autocomplete="new-password"
          />
        </template>

        <p v-if="error" class="login-form__error" role="alert">{{ error }}</p>

        <Button
          theme="primary"
          block
          type="submit"
          class="login-form__submit"
          :loading="submitting"
        >
          {{ mode === 'login' ? '登录' : '注册并登录' }}
        </Button>
      </form>

      <p class="login-hint">管理员账号由服务端初始化配置创建；普通用户可自行注册。</p>
    </div>
  </div>
</template>

<style scoped>
.login-page {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  padding: 24px;
  background:
    radial-gradient(circle at 20% 20%, var(--td-brand-color-light) 0%, transparent 45%),
    var(--td-bg-color-page);
}

.login-card {
  display: flex;
  flex-direction: column;
  gap: 18px;
  width: 100%;
  max-width: 400px;
  padding: 32px 30px 26px;
  border: 1px solid var(--td-component-border);
  border-radius: 12px;
  background-color: var(--td-bg-color-container);
  box-shadow: 0 12px 36px rgb(0 0 0 / 8%);
}

.login-brand {
  display: flex;
  align-items: center;
  gap: 12px;
}

.login-brand__mark {
  flex: none;
  width: 40px;
  height: 40px;
}

.login-brand__title {
  margin: 0;
  color: var(--td-text-color-primary);
  font-size: 20px;
  font-weight: 600;
  line-height: 28px;
}

.login-brand__desc {
  margin: 2px 0 0;
  color: var(--td-text-color-secondary);
  font-size: 13px;
  line-height: 20px;
}

.login-tabs {
  display: flex;
  gap: 6px;
  padding: 4px;
  border-radius: 8px;
  background-color: var(--td-bg-color-secondarycontainer);
}

.login-tabs__btn {
  flex: 1;
  padding: 7px 0;
  border: none;
  border-radius: 6px;
  background-color: transparent;
  color: var(--td-text-color-secondary);
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color 0.15s ease,
    color 0.15s ease;
}

.login-tabs__btn--active {
  background-color: var(--td-bg-color-container);
  color: var(--td-brand-color);
  box-shadow: 0 1px 4px rgb(0 0 0 / 8%);
}

.login-form {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.login-form__label {
  margin-top: 8px;
  color: var(--td-text-color-secondary);
  font-size: 13px;
  line-height: 20px;
}

.login-form__error {
  margin: 8px 0 0;
  padding: 8px 10px;
  border-radius: 6px;
  background-color: var(--td-error-color-1);
  color: var(--td-error-color);
  font-size: 13px;
  line-height: 18px;
}

.login-form__submit {
  margin-top: 16px;
}

.login-hint {
  margin: 0;
  color: var(--td-text-color-placeholder);
  font-size: 12px;
  line-height: 18px;
  text-align: center;
}
</style>
