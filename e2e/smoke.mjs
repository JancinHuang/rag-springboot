// Lightweight UI smoke test for the built dev servers (backend 8080 + frontend 5173).
// Usage: node e2e/smoke.mjs   (requires Chrome at the default Windows path)
import { spawn } from 'node:child_process'

const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
const PORT = 9421
const BASE = process.env.FRONTEND_URL || 'http://127.0.0.1:5173'
const chrome = spawn(
  CHROME,
  [
    '--headless=new',
    '--disable-gpu',
    '--no-proxy-server',
    '--hide-scrollbars',
    `--remote-debugging-port=${PORT}`,
    '--window-size=1440,900',
    '--user-data-dir=' + process.env.TEMP + '/cdp-profile-e2e-smoke',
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

let failures = 0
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

if (exceptions.length > 0) {
  failures += 1
  console.log('FAIL runtime exceptions:', JSON.stringify(exceptions))
} else {
  console.log('PASS no runtime exceptions')
}

ws.close()
chrome.kill()
process.exit(failures > 0 ? 1 : 0)
