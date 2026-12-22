import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { after, test } from 'node:test'
import assert from 'node:assert/strict'
import { createServer } from 'vite'

const vite = await createServer({
  configFile: false,
  server: { middlewareMode: true, ws: false, hmr: false, watch: null },
  optimizeDeps: { noDiscovery: true },
})
after(() => vite.close())
const { mockFiles } = await vite.ssrLoadModule('/src/mocks/files.ts')
const { javaAccess, accessError } = await vite.ssrLoadModule('/src/api/access.ts')
const { Permissions, SubjectPicker } = await vite.ssrLoadModule('/src/components/AccessDialog.tsx')

test('Выдача и отзыв, права на дочернем документе и источник наследования', async () => {
  const files = mockFiles({})
  const { access, subjects } = files
  const root = await files.root()
  const folder = await files.create(root.id, 'Папка')
  const item = await files.upload(folder.id, new File(['%PDF-1.7'], 'doc.pdf'))
  const grant = { subject_type: 'user', subject_id: subjects[2].id, relation: 'editor' }
  const render = async () => renderToStaticMarkup(createElement(Permissions, {
    view: await access.view(item, grant.subject_id), item, subjects, busy: false, revoke() {},
  }))
  const initial = await render()
  assert.match(initial, /Прямых разрешений нет/)
  assert.match(initial, /Управление — нет/)
  assert.doesNotMatch(initial, />Отозвать</)
  await access.grant(folder, grant)
  const inherited = await render()
  assert.ok(inherited.includes('folder:' + folder.id))
  assert.match(inherited, /Редактирование — да/)
  assert.doesNotMatch(inherited, />Отозвать</)
  await access.grant(item, grant)
  assert.equal((await render()).match(/>Отозвать</g).length, 1)
  await access.revoke(item, grant)
  assert.equal(await render(), inherited)
  await access.revoke(folder, grant)
  assert.equal(await render(), initial)
  const group = { subject_type: 'group', subject_id: subjects[3].id, relation: 'viewer' }
  await access.grant(item, group)
  assert.ok((await render()).includes(subjects[3].name))
  await access.revoke(item, group)
  assert.equal(await render(), initial)
  await assert.rejects(access.grant(item, { ...grant, subject_id: crypto.randomUUID() }), { status: 404 })
})

test('Выбор получателя по UUID или из тестового списка', () => {
  const { subjects } = mockFiles({})
  const render = list => renderToStaticMarkup(createElement(SubjectPicker, {
    type: 'group', value: '', subjects: list, change() {},
  }))
  assert.match(render(), /Введите UUID/)
  assert.ok(render(subjects).includes(subjects[3].name))
  assert.ok(!render(subjects).includes(subjects[1].name))
})

test('Запросы Java, решения Go, пустые ответы 204 и отказ без подмены данных', async t => {
  globalThis.window = { location: { origin: 'http://localhost' } }
  t.after(() => { delete globalThis.window })
  const item = { type: 'document', id: crypto.randomUUID(), name: 'doc.pdf' }
  const userId = crypto.randomUUID()
  const grant = { relation: 'editor', subject_type: 'group', subject_id: crypto.randomUUID() }
  const path = '/api/v1/objects/document/' + item.id + '/access'
  const target = path + '/editor/group/' + grant.subject_id
  const calls = []
  let response
  t.mock.method(globalThis, 'fetch', async (url, init) => {
    if (url.pathname === '/api/v1/auth/csrf') return Response.json({ header: 'X-CSRF-TOKEN', token: 'test' })
    if (init.method) assert.equal(init.headers.get('X-CSRF-TOKEN'), 'test')
    assert.equal(init.credentials, 'include')
    assert.equal(init.body, undefined)
    calls.push([init.method ?? 'GET', url.pathname + url.search])
    return response
  })
  const relationships = { object: 'document:' + item.id, direct: [], inherited: [] }
  const decisions = { read: { allowed: true }, edit: { allowed: false }, manage: { allowed: false } }
  response = Response.json({ relationships, userId: null, decisions: {} })
  await javaAccess.view(item)
  response = Response.json({ relationships, userId, decisions })
  assert.deepEqual((await javaAccess.view(item, userId)).decisions, decisions)
  response = new Response(null, { status: 204 })
  await javaAccess.grant(item, grant)
  await javaAccess.revoke(item, grant)
  assert.deepEqual(calls, [['GET', path], ['GET', path + '?userId=' + userId], ['PUT', target], ['DELETE', target]])
  await assert.rejects(javaAccess.view(item, 'invalid'), { status: 400 })
  assert.equal(calls.length, 4)
  response = Response.json({ relationships, userId, decisions: {} })
  await assert.rejects(javaAccess.view(item, userId), { status: 503 })
  for (const status of [401, 403, 404, 409, 503]) {
    response = new Response(null, { status })
    for (const operation of ['grant', 'revoke']) {
      await assert.rejects(javaAccess[operation](item, grant), error => {
        assert.equal(error.status, status)
        if (status === 503) assert.equal(accessError(error), 'Не удалось проверить права доступа. Операция не выполнена')
        return accessError(error) !== accessError(null)
      })
    }
    await assert.rejects(javaAccess.view(item), { status })
  }
})
