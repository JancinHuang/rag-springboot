import type { AuthUser } from '@/types/api'

const TOKEN_KEY = 'rag-auth-token'
const USER_KEY = 'rag-auth-user'
const EXPIRES_AT_KEY = 'rag-auth-expires-at'

export interface StoredAuth {
  token: string
  user: AuthUser
  expiresAt: number
}

function storage(): Storage | null {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

/** Reads the persisted session; an expired session is cleared and treated as logged out. */
export function readAuth(): StoredAuth | null {
  const store = storage()
  if (!store) {
    return null
  }
  try {
    const token = store.getItem(TOKEN_KEY)
    const userRaw = store.getItem(USER_KEY)
    const expiresAtRaw = store.getItem(EXPIRES_AT_KEY)
    if (!token || !userRaw) {
      return null
    }
    const user = JSON.parse(userRaw) as AuthUser
    const expiresAt = Number(expiresAtRaw ?? '0')
    if (!user || typeof user.username !== 'string' || !user.role) {
      return null
    }
    if (!Number.isFinite(expiresAt) || expiresAt <= Date.now()) {
      clearAuth()
      return null
    }
    return { token, user, expiresAt }
  } catch {
    return null
  }
}

export function saveAuth(auth: StoredAuth): void {
  const store = storage()
  if (!store) {
    return
  }
  try {
    store.setItem(TOKEN_KEY, auth.token)
    store.setItem(USER_KEY, JSON.stringify(auth.user))
    store.setItem(EXPIRES_AT_KEY, String(auth.expiresAt))
  } catch {
    // Storage can be unavailable (e.g. privacy mode); the in-memory session still works.
  }
}

export function clearAuth(): void {
  const store = storage()
  if (!store) {
    return
  }
  try {
    store.removeItem(TOKEN_KEY)
    store.removeItem(USER_KEY)
    store.removeItem(EXPIRES_AT_KEY)
  } catch {
    // ignore
  }
}

/** Returns the current token when the stored session is still valid, else null. */
export function getToken(): string | null {
  const auth = readAuth()
  return auth ? auth.token : null
}
