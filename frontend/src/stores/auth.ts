import { defineStore } from 'pinia'
import { ref } from 'vue'

export interface AuthUser {
  id: string
  username: string
  displayName?: string
}

/**
 * Authentication state placeholder.
 *
 * The backend has no auth endpoints yet (docs/api-contract.md declares none), so
 * this store only defines the shape the layout and router guard will use later.
 * Do not call login/logout from views until the endpoints exist.
 */
export const useAuthStore = defineStore('auth', () => {
  const token = ref<string>('')
  const user = ref<AuthUser | null>(null)
  const isAuthenticated = ref(false)

  async function login(_username: string, _password: string): Promise<void> {
    throw new Error('login is not implemented: the backend exposes no auth endpoint yet')
  }

  function logout(): void {
    token.value = ''
    user.value = null
    isAuthenticated.value = false
  }

  return { token, user, isAuthenticated, login, logout }
})
