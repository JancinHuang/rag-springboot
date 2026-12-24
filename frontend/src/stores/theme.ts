import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

export type ThemeMode = 'light' | 'dark'

const STORAGE_KEY = 'ragkb-theme-mode'

function readStoredMode(): ThemeMode {
  try {
    const stored = localStorage.getItem(STORAGE_KEY)
    if (stored === 'light' || stored === 'dark') {
      return stored
    }
  } catch {
    // localStorage can throw in private windows / blocked site data; fall through.
  }
  return 'light'
}

/**
 * Dark-mode state backed by TDesign's `theme-mode` attribute on <html>.
 * TDesign Vue Next switches its design tokens from that attribute, so no
 * extra stylesheet is needed for component colours.
 */
export const useThemeStore = defineStore('theme', () => {
  const mode = ref<ThemeMode>(readStoredMode())
  const isDark = computed(() => mode.value === 'dark')

  function apply(next: ThemeMode): void {
    mode.value = next
    const root = document.documentElement
    if (next === 'dark') {
      root.setAttribute('theme-mode', 'dark')
    } else {
      root.removeAttribute('theme-mode')
    }
    try {
      localStorage.setItem(STORAGE_KEY, next)
    } catch {
      // Persisting the preference is best-effort only.
    }
  }

  function toggle(): void {
    apply(mode.value === 'dark' ? 'light' : 'dark')
  }

  /** Called once from main.ts so a reload keeps the stored theme. */
  function init(): void {
    apply(mode.value)
  }

  return { mode, isDark, apply, toggle, init }
})
