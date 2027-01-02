// Lightweight UI smoke test for the built dev servers (backend 8080 + frontend 5173).
// Usage: node e2e/smoke.mjs   (requires Chrome at the default Windows path)
// Reads ADMIN_USERNAME / ADMIN_PASSWORD from the repo-root .env (or process env) to log in.
import { spawn } from 'node:child_process'
import { existsSync, readFileSync, rmSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const REPO_ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..')

function readEnvFile(path) {
  const env = {}
  if (!existsSync(path)) {
    return env
  }
  for (const rawLine of readFileSync(path, 'utf-8').split(/\r?\n/)) {
    const line = rawLine.trim()
    if (!line || line.startsWith('#') || !line.includes('=')) {
      continue
    }
    const eq = line.indexOf('=')
    const key = line.slice(0, eq).trim()
    let value = line.slice(eq + 1).trim()
    if (
      value.length >= 2 &&
      ((value.startsWith('"') && value.endsWith('"')) ||
        (value.startsWith("'") && value.endsWith("'")))
    ) {
      value = value.slice(1, -1)
    }
    env[key] = value
  }
  return env
}

const env = readEnvFile(resolve(REPO_ROOT, '.env'))
const ADMIN_USERNAME = (process.env.ADMIN_USERNAME || env.ADMIN_USERNAME || 'admin').trim()
const ADMIN_PASSWORD = process.env.ADMIN_PASSWORD || env.ADMIN_PASSWORD || ''
if (!ADMIN_PASSWORD) {
  console.error(
    'ADMIN_PASSWORD is empty: set ADMIN_USERNAME / ADMIN_PASSWORD in the repo-root .env before running the smoke test.',
  )
  process.exit(2)
}

const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const PORT = 9421
const BASE = process.env.FRONTEND_URL || 'http://127.0.0.1:5173'
// Always start from a clean profile so a persisted login session never breaks the login-page case.
const PROFILE_DIR = process.env.TEMP + '/cdp-profile-e2e-smoke'
rmSync(PROFILE_DIR, { recursive: true, force: true })
const chrome = spawn(
  CHROME,
  [
    '--headless=new',
    '--disable-gpu',
    '--no-proxy-server',
    '--hide-scrollbars',
    `--remote-debugging-port=${PORT}`,
    '--window-size=1440,900',
    '--user-data-dir=' + PROFILE_DIR,
    'about:blank',
  ],
  { stdio: 'ignore' },
)
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
async function targetWs() {
  for (let i = 0; i < 60; i++) {
    try {
      const list = await (await fetch(`http://127.0.0.1:${PORT}/json/list`)).json()
      const page = list.find((t) => t.type === 'page')
      if (page?.webSocketDebuggerUrl) return page.webSocketDebuggerUrl
    } catch {}
    await sleep(250)
  }
  throw new Error('Chrome DevTools target not found')
}

const ws = new WebSocket(await targetWs())
let id = 0
const pending = new Map()
const exceptions = []
ws.addEventListener('message', (ev) => {
  const m = JSON.parse(ev.data)
  if (m.id && pending.has(m.id)) {
    pending.get(m.id)(m)
    pending.delete(m.id)
    return
  }
  if (m.method === 'Runtime.exceptionThrown') {
    exceptions.push(
      (
        m.params.exceptionDetails.exception?.description ||
        m.params.exceptionDetails.text ||
        ''
      ).slice(0, 300),
    )
  }
})
await new Promise((r) => ws.addEventListener('open', r))
const send = (method, params = {}) =>
  new Promise((resolve) => {
    const mid = ++id
    pending.set(mid, resolve)
    ws.send(JSON.stringify({ id: mid, method, params }))
  })
const evalJs = async (expression) => {
  const r = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })
  if (r.result?.exceptionDetails) return null
  return r.result?.result?.value
}
await send('Page.enable')
await send('Runtime.enable')

async function setInputValue(selector, value) {
  return evalJs(`(() => {
    const root = document.querySelector(${JSON.stringify(selector)});
    const input = root && (root.matches('input') ? root : root.querySelector('input'));
    if (!input) return false;
    const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
    setter.call(input, ${JSON.stringify(value)});
    input.dispatchEvent(new Event('input', { bubbles: true }));
    return true;
  })()`)
}

async function apiLoginFallback() {
  return evalJs(`(async () => {
    const res = await fetch('/api/v1/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: ${JSON.stringify(ADMIN_USERNAME)}, password: ${JSON.stringify(ADMIN_PASSWORD)} }),
    });
    if (!res.ok) return false;
    const body = await res.json();
    const data = body && body.data;
    if (!data || !data.token || !data.user) return false;
    localStorage.setItem('rag-auth-token', data.token);
    localStorage.setItem('rag-auth-user', JSON.stringify(data.user));
    localStorage.setItem('rag-auth-expires-at', String(Date.now() + Number(data.expiresIn || 0) * 1000));
    return true;
  })()`)
}

let failures = 0

// --- mandatory login-page case (UI login; never skipped) --------------------
await send('Page.navigate', { url: `${BASE}/login` })
await sleep(2500)
const loginFormVisible = await evalJs(
  `!!document.querySelector('.login-page') && !!document.querySelector('.login-form__username') && !!document.querySelector('.login-form__password')`,
)
const filled =
  loginFormVisible &&
  (await setInputValue('.login-form__username', ADMIN_USERNAME)) &&
  (await setInputValue('.login-form__password', ADMIN_PASSWORD))
if (filled) {
  await evalJs(`document.querySelector('.login-form__submit')?.click()`)
  await sleep(3500)
}
const uiLoginPassed = await evalJs(
  `location.pathname === '/admin/dashboard' && !!localStorage.getItem('rag-auth-token') && document.querySelectorAll('.kpi-card').length >= 1`,
)
if (uiLoginPassed) {
  console.log('PASS login page UI login (/admin/dashboard)')
} else {
  failures += 1
  const path = await evalJs('location.pathname')
  console.log(`FAIL login page UI login (${path})`)
  const fallback = await apiLoginFallback()
  if (fallback) {
    console.log('INFO API login fallback succeeded; continuing remaining cases')
  } else {
    failures += 1
    console.log('FAIL API login fallback')
  }
}

const CASES = [
  {
    name: 'root redirects to dashboard',
    url: '/',
    wait: 4500,
    check: `location.pathname === '/admin/dashboard' && document.querySelectorAll('.kpi-card').length >= 1`,
  },
  {
    name: 'admin knowledge bases',
    url: '/admin/knowledge-bases',
    wait: 3500,
    check: `document.querySelector('.page__title')?.innerText.trim() === '知识库'`,
  },
  {
    name: 'admin users',
    url: '/admin/users',
    wait: 4000,
    check: `document.querySelector('.page__title')?.innerText.trim() === '用户管理' && !!document.querySelector('.users-table-card')`,
  },
  {
    name: 'admin retrieval logs',
    url: '/admin/retrieval-logs',
    wait: 4000,
    check: `!!document.querySelector('.logs-table')`,
  },
  {
    name: 'admin retrieval debug',
    url: '/admin/retrieval',
    wait: 3500,
    check: `!!document.querySelector('.rd-form')`,
  },
  {
    name: 'admin sample questions',
    url: '/admin/sample-questions',
    wait: 4000,
    check: `!!document.querySelector('.sq-page')`,
  },
  {
    name: 'admin feedback records',
    url: '/admin/feedback',
    wait: 4000,
    check: `!!document.querySelector('.fb-page')`,
  },
  {
    name: 'admin audit logs',
    url: '/admin/audit-logs',
    wait: 4000,
    check: `!!document.querySelector('.audit-page')`,
  },
  {
    name: 'admin system settings',
    url: '/admin/settings',
    wait: 4000,
    check: `document.querySelectorAll('.settings-section').length === 5`,
  },
  {
    name: 'old conversations route redirects',
    url: '/admin/conversations',
    wait: 2500,
    check: `location.pathname === '/admin/knowledge-bases'`,
  },
  {
    name: 'chat welcome screen',
    url: '/chat',
    wait: 4500,
    check: `!!document.querySelector('.chat-sidebar') && !!document.querySelector('.chat-composer__box') && (!!document.querySelector('.chat-messages__empty') || !!document.querySelector('.chat-msg-row'))`,
  },
]

for (const testCase of CASES) {
  await send('Page.navigate', { url: `${BASE}${testCase.url}` })
  await sleep(testCase.wait)
  const passed = await evalJs(`Boolean(${testCase.check})`)
  const path = await evalJs(`location.pathname`)
  if (passed) {
    console.log(`PASS ${testCase.name} (${path})`)
  } else {
    failures += 1
    console.log(`FAIL ${testCase.name} (${path})`)
  }
}

// --- chat send regression: SSE must stream without redirecting to /login ---
// Guards against native fetch in chatStream.ts missing the Authorization header (401 -> /login).
const CHAT_TEST_QUESTION = 'e2e 冒烟测试：ESP32 芯片采用什么制造工艺？'
await send('Page.navigate', { url: `${BASE}/chat` })
await sleep(4500)
const chatTyped = await evalJs(`(() => {
  const root = document.querySelector('.chat-composer__input');
  const el = root && (root.matches('textarea') ? root : root.querySelector('textarea'));
  if (!el) return false;
  const setter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value').set;
  setter.call(el, ${JSON.stringify(CHAT_TEST_QUESTION)});
  el.dispatchEvent(new Event('input', { bubbles: true }));
  return true;
})()`)
await sleep(500)
const chatClicked = chatTyped
  ? await evalJs(`(() => {
      const btn = document.querySelector('.chat-composer__send');
      if (!btn || btn.disabled) return false;
      btn.click();
      return true;
    })()`)
  : false
let chatOk = false
let chatRedirected = false
for (let i = 0; i < 90; i += 1) {
  await sleep(1000)
  const state = await evalJs(`(() => ({
    path: location.pathname,
    token: !!localStorage.getItem('rag-auth-token'),
    assistant: Array.from(document.querySelectorAll('.chat-msg-row--assistant .chat-msg__content')).some((el) => (el.innerText || '').trim().length > 0),
    streaming: !!document.querySelector('.chat-composer__stop'),
  }))()`)
  if (state && state.path.startsWith('/login')) {
    chatRedirected = true
    break
  }
  if (state && state.path.startsWith('/chat') && state.token && state.assistant && !state.streaming) {
    chatOk = true
    break
  }
}
const chatPath = await evalJs('location.pathname')
if (chatOk && !chatRedirected && chatPath && chatPath.startsWith('/chat')) {
  console.log(`PASS chat send streams reply without login redirect (${chatPath})`)
} else {
  failures += 1
  console.log(`FAIL chat send streams reply without login redirect (path=${chatPath}, clicked=${chatClicked}, redirected=${chatRedirected})`)
}

if (exceptions.length > 0) {
  failures += 1
  console.log('FAIL runtime exceptions:', JSON.stringify(exceptions))
} else {
  console.log('PASS no runtime exceptions')
}

ws.close()
chrome.kill()
process.exit(failures > 0 ? 1 : 0)
