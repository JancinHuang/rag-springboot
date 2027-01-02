import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import * as authApi from '@/api/auth'
import { clearAuth, readAuth, saveAuth } from '@/utils/authStorage'
import type { AuthResponse, AuthUser } from '@/types/api'

/**
 * Authentication state backed by localStorage ({ token, user, expiresAt }).
 * The token is sent as `Authorization: Bearer` by request.ts and chatStream.ts;
 * an expired session is treated as logged out.
 */
export const useAuthStore = defineStore('auth', () => {
  const token = ref('')
  const user = ref<AuthUser | null>(null)
  const expiresAt = ref(0)

  const isAuthenticated = computed(() => Boolean(token.value && user.value))
  const isAdmin = computed(() => isAuthenticated.value && user.value?.role === 'ADMIN')

  /** Restores the persisted session (called once before mounting the app). */
  function init(): void {
    const stored = readAuth()
    if (!stored) {
      token.value = ''
      user.value = null
      expiresAt.value = 0
      return
    }
    token.value = stored.token
    user.value = stored.user
    expiresAt.value = stored.expiresAt
  }

  /** Clears an expired session; returns whether a valid session remains. */
  function ensureValid(): boolean {
    if (!token.value || !user.value) {
      return false
    }
    if (expiresAt.value <= Date.now()) {
      logout()
      return false
    }
    return true
  }

  function apply(response: AuthResponse): void {
    const stored = {
      token: response.token,
      user: response.user,
      expiresAt: Date.now() + Math.max(0, response.expiresIn) * 1000,
    }
    saveAuth(stored)
    token.value = stored.token
    user.value = stored.user
    expiresAt.value = stored.expiresAt
  }

  async function login(username: string, password: string): Promise<void> {
    apply(await authApi.login({ username, password }))
  }

  async function register(username: string, password: string): Promise<void> {
    apply(await authApi.register({ username, password }))
  }

  function logout(): void {
    token.value = ''
    user.value = null
    expiresAt.value = 0
    clearAuth()
  }

  return {
    token,
    user,
    expiresAt,
    isAuthenticated,
    isAdmin,
    init,
    ensureValid,
    login,
    register,
    logout,
  }
})
