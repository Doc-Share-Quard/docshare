import { after, test } from 'node:test'
import assert from 'node:assert/strict'
import { createServer } from 'vite'

const vite = await createServer({
  configFile: false,
  server: { middlewareMode: true, ws: false, hmr: false, watch: null },
  optimizeDeps: { noDiscovery: true },
})
after(() => vite.close())
const { javaAuth } = await vite.ssrLoadModule('/src/api/javaAuth.ts')
const { request } = await vite.ssrLoadModule('/src/api/client.ts')
const credentials = { login: 'example', password: 'example' }

function server(t, handle) {
  globalThis.window = { location: { origin: 'https://app.test' } }
  t.after(() => { delete globalThis.window })
  let csrf = 0
  return t.mock.method(globalThis, 'fetch', async (url, init) => {
    assert.equal(url.origin, window.location.origin)
    assert.equal(init.credentials, 'include')
    assert.equal(init.redirect, 'error')
    if (url.pathname === '/api/v1/auth/csrf') {
      return Response.json({ header: 'X-XSRF-TOKEN', token: String(++csrf) })
    }
    if (init.method) assert.equal(init.headers.get('X-XSRF-TOKEN'), String(csrf))
    return handle(url.pathname, init)
  })
}

test('Регистрация, ограниченная привязка, безопасный URL и завершение сеанса', async t => {
  let link = 'https://t.me/DocShareBot?start=' + 'x'.repeat(43)
  server(t, (path, init) => {
    assert.equal(init.method, 'POST')
    if (path === '/api/v1/auth/register') {
      assert.deepEqual(JSON.parse(init.body), { username: 'example', password: 'example', displayName: 'Имя' })
      return Response.json({ id: crypto.randomUUID() }, { status: 201 })
    }
    if (path === '/api/v1/auth/telegram/link') return Response.json({ url: link })
    assert.equal(path, '/api/v1/auth/logout')
    return new Response(null, { status: 204 })
  })
  const result = await javaAuth.register({ ...credentials, displayName: 'Имя' })
  assert.equal(result.kind, 'onboarding')
  assert.ok(Math.abs(result.expiresAt - Date.now() - 900000) < 1000)
  assert.equal((await javaAuth.startBinding(result.expiresAt)).url, link)
  link = 'https://t.me.evil.invalid/start'
  await assert.rejects(javaAuth.startBinding(result.expiresAt))
  assert.equal((await javaAuth.startBinding(Date.now() - 1)).kind, 'expired')
  await javaAuth.logout()
})

test('Ожидание без числа при опросе, подтверждение и отказ без подстановки роли', async t => {
  let status = 202
  server(t, (path, init) => {
    if (path === '/api/v1/admin/security-events') return new Response(null, { status: 403 })
    if (path.endsWith('/login')) assert.deepEqual(JSON.parse(init.body), { username: 'example', password: 'example' })
    else assert.equal(path, '/api/v1/auth/challenge')
    return Response.json({ status: status === 202 ? 'PENDING' : status === 200 ? 'AUTHENTICATED' : 'DENIED',
      number: path.endsWith('/login') ? 42 : null }, { status })
  })
  const pending = await javaAuth.login(credentials)
  assert.equal(pending.number, '42')
  assert.ok(Math.abs(pending.expiresAt - Date.now() - 120000) < 1000)
  const poll = () => javaAuth.poll(new AbortController().signal)
  assert.equal((await poll()).kind, 'waiting')
  status = 200
  assert.deepEqual(await poll(), { kind: 'session', role: null, auditAllowed: false })
  status = 403
  assert.equal((await poll()).kind, 'denied')
  assert.equal((await javaAuth.login(credentials)).kind, 'blocked')
  status = 401
  assert.equal((await javaAuth.login(credentials)).kind, 'invalid')
})

test('Одна ротация при конкурентных вызовах, без повторов при потере ответа', async t => {
  const previous = Object.getOwnPropertyDescriptor(navigator, 'locks')
  let occupied = false
  Object.defineProperty(navigator, 'locks', { configurable: true, value: {
    request: async (_, options, action) => {
      assert.equal(options.ifAvailable, true)
      return action(occupied ? null : {})
    },
  } })
  t.after(() => {
    if (previous) Object.defineProperty(navigator, 'locks', previous)
    else delete navigator.locks
  })
  let attempts = 0
  server(t, path => {
    if (path.endsWith('/security-events')) return Response.json([])
    assert.equal(path, '/api/v1/auth/refresh')
    if (++attempts > 1) throw new TypeError('network')
    return new Response(null, { status: 204 })
  })
  const [a, b] = await Promise.all([javaAuth.refresh(), javaAuth.refresh()])
  assert.equal(a.auditAllowed, true)
  assert.equal(a, b)
  assert.equal(attempts, 1)
  await assert.rejects(javaAuth.refresh())
  assert.equal(attempts, 2)
  occupied = true
  await assert.rejects(javaAuth.refresh(), { status: 409 })
  assert.equal(attempts, 2)
})

test('Сбой CSRF останавливает POST, чужой origin запрещён', async t => {
  globalThis.window = { location: { origin: 'https://app.test' } }
  t.after(() => { delete globalThis.window })
  const http = t.mock.method(globalThis, 'fetch', async () => new Response(null, { status: 503 }))
  await assert.rejects(javaAuth.login(credentials), { status: 503 })
  await assert.rejects(request('https://other.invalid/api/v1/groups'), { status: 400 })
  assert.equal(http.mock.calls.length, 1)
})
