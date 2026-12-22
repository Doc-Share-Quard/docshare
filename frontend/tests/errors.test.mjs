import { after, test } from 'node:test'
import assert from 'node:assert/strict'
import { createServer } from 'vite'

const vite = await createServer({
  configFile: false,
  server: { middlewareMode: true, ws: false, hmr: false, watch: null },
  optimizeDeps: { noDiscovery: true },
})
after(() => vite.close())
const load = name => vite.ssrLoadModule('/src/api/' + name + '.ts')
const { ApiError, request, watchSession } = await load('client')
const { fileError, javaFiles } = await load('files')
const { groupError } = await load('groups')
const { accessError } = await load('access')
const { auditError } = await load('audit')

test('Безопасные сообщения во всех модулях и отдельная ошибка недоступности Go', () => {
  for (const format of [fileError, groupError, accessError, auditError]) {
    const fallback = format(new Error('JWT password trace'))
    assert.doesNotMatch(fallback, /JWT|password|trace/)
    for (const status of [400, 401, 403, 404, 409, 413, 415, 429, 503]) {
      assert.notEqual(format(new ApiError(status)), fallback)
    }
  }
  for (const format of [accessError, groupError, fileError]) {
    assert.equal(format(new ApiError(503)), 'Не удалось проверить права доступа. Операция не выполнена')
  }
  assert.match(fileError(new ApiError(503), true), /Сервис/)
})

test('Устаревший 401 не завершает новый сеанс, запрет не разлогинивает', async t => {
  globalThis.window = { location: { origin: 'http://localhost' } }
  t.after(() => { delete globalThis.window })
  let expired = 0
  let status = 401
  const http = t.mock.method(globalThis, 'fetch', async url => url.pathname.endsWith('/csrf')
    ? Response.json({ header: 'X-CSRF-TOKEN', token: 'test' }) : new Response('raw secret', { status }))
  const dispose = watchSession(() => expired++)
  const stale = request('folders/root')
  dispose()
  const clear = watchSession(() => expired++)
  t.after(clear)
  await assert.rejects(stale, { name: 'AbortError' })
  status = 403
  await assert.rejects(request('groups', { method: 'POST' }), { status: 403 })
  assert.equal(expired, 0)
  status = 401
  await assert.rejects(request('folders/root'), { status: 401 })
  assert.equal(expired, 1)
  assert.equal(http.mock.calls.length, 4)
})

test('Изменение не повторяется и не считается успешным при неожиданном статусе', async t => {
  globalThis.window = { location: { origin: 'http://localhost' } }
  t.after(() => { delete globalThis.window })
  const http = t.mock.method(globalThis, 'fetch', async url => url.pathname.endsWith('/csrf')
    ? Response.json({ header: 'X-CSRF-TOKEN', token: 'test' }) : new Response('ошибка', { status: 200 }))
  await assert.rejects(javaFiles.rename(crypto.randomUUID(), 'new.pdf'), { status: 200 })
  assert.equal(http.mock.calls.length, 2)
  assert.equal(http.mock.calls[1].arguments[1].redirect, 'error')
})
