/**
 * Accepts only same-origin relative paths as post-login redirect targets.
 * Rejects absolute URLs, protocol-relative URLs (//evil.com), backslashes and control chars.
 */
export function safeRedirect(raw: unknown): string | null {
  if (typeof raw !== 'string') {
    return null
  }
  const value = raw.trim()
  if (!value) {
    return null
  }
  if (!value.startsWith('/') || value.startsWith('//')) {
    return null
  }
  if (value.includes('\\') || /[\u0000-\u001f\u007f]/.test(value)) {
    return null
  }
  try {
    const url = new URL(value, window.location.origin)
    if (url.origin !== window.location.origin) {
      return null
    }
    return `${url.pathname}${url.search}${url.hash}`
  } catch {
    return null
  }
}
