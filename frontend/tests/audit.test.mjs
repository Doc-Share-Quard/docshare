import { after, test } from 'node:test'
import assert from 'node:assert/strict'
import { createElement as h } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { MemoryRouter } from 'react-router'
import { createServer } from 'vite'

const vite = await createServer({
  configFile: false,
  server: { middlewareMode: true, ws: false, hmr: false, watch: null },
  optimizeDeps: { noDiscovery: true },
})
after(() => vite.close())
const load = path => vite.ssrLoadModule('/src/' + path)
const { javaAudit, auditError } = await load('api/audit.ts')
const { service: audit, actorName } = await load('mocks/audit.ts')
const { service: auth, simulateBinding } = await load('mocks/service.ts')
const { mockFiles } = await load('mocks/files.ts')
const { mockGroups } = await load('mocks/groups.ts')
const { EventDetails, period } = await load('pages/AuditPage.tsx')
const { AuthRoutes } = await load('App.tsx')
const { AuthContext } = await load('context/AuthContext.tsx')

test('Маршрут и навигация открыты только администратору безопасности', () => {
  function render(role, path) {
    return renderToStaticMarkup(h(MemoryRouter, { initialEntries: [path] },
      h(AuthContext.Provider, { value: { state: { kind: 'session', role } } }, h(AuthRoutes))))
  }
  assert.doesNotMatch(render('USER', '/admin/audit'), /Загружаем события|admin\/audit/)
  assert.doesNotMatch(render('USER', '/groups'), /admin\/audit/)
  assert.match(render('SECURITY_ADMIN', '/groups'), /admin\/audit/)
  assert.match(render('SECURITY_ADMIN', '/admin/audit'), /Загружаем события/)
})

test('Параметры Java, часовой пояс, пределы и серверный запрет', async t => {
  globalThis.window = { location: { origin: 'http://localhost' } }
  t.after(() => { delete globalThis.window })
  const fetchMock = t.mock.method(globalThis, 'fetch', async () => Response.json([]))
  const range = period('2026-12-01', '2026-12-01')
  assert.equal(range.from, new Date(2026, 11, 1).toISOString())
  assert.equal(range.before, new Date(2026, 11, 2).toISOString())
  await javaAudit.list({ type: 'EVENT', ...range, limit: 51, offset: 50 })
  const [url, options] = fetchMock.mock.calls[0].arguments
  assert.equal(url.pathname, '/api/v1/admin/security-events')
  assert.equal(options.credentials, 'include')
  assert.deepEqual(Object.fromEntries(url.searchParams), { ...range, type: 'EVENT', limit: '51', offset: '50' })
  for (const invalid of [{ limit: 0 }, { limit: 101 }, { offset: -1 }, { ...range, before: range.from }]) {
    await assert.rejects(javaAudit.list(invalid), { status: 400 })
  }
  fetchMock.mock.mockImplementation(async () => new Response(null, { status: 403 }))
  await assert.rejects(javaAudit.list({}), e => e.status === 403 && auditError(e).includes('Нет прав'))
})

test('Действия разных аккаунтов, границы периода, тип и смещение', async () => {
  const login = login => auth.login({ login, password: 'demo1234' })
  const state = await login('user')
  await assert.rejects(audit.list({}), { status: 403 })
  await auth.startBinding()
  simulateBinding('linked')
  await auth.checkBinding()
  const files = mockFiles(state)
  const groups = mockGroups(state)
  const group = await groups.service.create('Отдел')
  const user = groups.subjects[1].id
  await groups.service.addMember(group.id, user)
  const item = await files.create((await files.root()).id, 'Проект')
  const grant = { relation: 'viewer', subject_type: 'group', subject_id: group.id }
  await files.access.grant(item, grant)
  await files.access.revoke(item, grant)
  await groups.service.removeMember(group.id, user)
  await auth.logout()
  await login('admin')
  const first = await audit.list({})
  assert.equal(first.length, 50)
  assert.deepEqual(first.slice(0, 8).map(e => e.type),
    ['LOGIN', 'MEMBER_REMOVE', 'REVOKE', 'GRANT', 'MEMBER_ADD', 'GROUP_CREATE', 'TELEGRAM_LINK', 'LOGIN'])
  assert.equal(actorName(first[3].actorId), 'user')
  assert.equal(first[3].targetId, item.id)
  assert.equal((await audit.list({ type: 'GRANT' }))[0].id, first[3].id)
  assert.deepEqual(await audit.list({ offset: 10, limit: 10 }), first.slice(10, 20))
  assert.deepEqual(await audit.list({ from: first[15].createdAt, before: first[12].createdAt }), first.slice(13, 16))
  assert.deepEqual(await audit.list({ type: 'ABSENT' }), [])
  await auth.logout()
  await assert.rejects(audit.list({}), { status: 403 })
})

test('Подробности ограничены полями DTO и скрывают секреты', () => {
  const html = renderToStaticMarkup(h(EventDetails, { event: {
    id: crypto.randomUUID(), type: 'RISK', outcome: 'BLOCKED', createdAt: new Date().toISOString(),
    riskScore: 0, reasonCodes: ['NEW_DEVICE', '123456', 'eyJabc.def.ghi', 'password=xyz', '123456:botsecret'],
    details: { password: 'hide-me', token: 'refresh-value' }, targetType: null, targetId: null, actorId: null,
  } }))
  assert.match(html, /NEW_DEVICE/)
  assert.match(html, /Блокировка/)
  assert.match(html, /<dd>0<\/dd>/)
  assert.doesNotMatch(html, /123456|eyJabc|botsecret|xyz|hide-me|refresh-value/)
})
