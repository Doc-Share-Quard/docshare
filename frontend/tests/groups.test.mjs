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
const { mockGroups } = await vite.ssrLoadModule('/src/mocks/groups.ts')
const { javaGroups, groupError } = await vite.ssrLoadModule('/src/api/groups.ts')

test('Группы и ACL работают с одним справочником только внутри своего сеанса', async () => {
  const session = {}
  const files = mockFiles(session)
  const { service, subjects, hasMember } = mockGroups(session)
  assert.equal(subjects, files.subjects)
  const group = await service.create('  Дизайн  ')
  const entry = files.subjects.find(subject => subject.id === group.id)
  assert.equal(entry.name, 'Дизайн')
  assert.equal(entry.type, 'group')
  await assert.rejects(service.create('Дизайн'), { status: 409 })
  await assert.rejects(service.rename(group.id, 'Бухгалтерия'), { status: 409 })
  await assert.rejects(service.create(' '), { status: 400 })
  await assert.rejects(service.create('а'.repeat(121)), { status: 400 })
  await service.rename(group.id, 'Редакция')
  assert.equal(entry.name, 'Редакция')
  assert.ok(!mockGroups({}).subjects.some(s => s.id === group.id))
  const user = subjects[2].id
  await service.addMember(group.id, user)
  assert.ok(hasMember(group.id, user))
  await service.removeMember(group.id, user)
  assert.ok(!hasMember(group.id, user))
  await assert.rejects(service.addMember(group.id, crypto.randomUUID()), { status: 404 })
})

test('После исключения сохраняются только независимые прямые и наследуемые права', async () => {
  const session = {}
  const { service, subjects } = mockGroups(session)
  const files = mockFiles(session)
  const folder = await files.create((await files.root()).id, 'Работа')
  const item = await files.upload(folder.id, new File(['%PDF-1.7'], 'doc.pdf'))
  const user = subjects[2].id
  const group = await service.create('Отдел')
  const other = await service.create('Команда')
  const grant = { subject_type: 'group', subject_id: group.id, relation: 'editor' }
  const direct = { subject_type: 'user', subject_id: user, relation: 'viewer' }
  const check = async (read, edit) => {
    const { decisions } = await files.access.view(item, user)
    assert.deepEqual(decisions, { read: { allowed: read }, edit: { allowed: edit }, manage: { allowed: false } })
  }
  await files.access.grant(folder, grant)
  await check(false, false)
  await service.addMember(group.id, user)
  await service.rename(group.id, 'Новый отдел')
  await check(true, true)
  await service.removeMember(group.id, user)
  await check(false, false)
  await files.access.grant(item, direct)
  await service.addMember(group.id, user)
  await check(true, true)
  await service.removeMember(group.id, user)
  await check(true, false)
  await files.access.revoke(item, direct)
  await files.access.grant(folder, { ...grant, subject_id: other.id, relation: 'viewer' })
  await service.addMember(other.id, user)
  await service.addMember(group.id, user)
  await service.removeMember(group.id, user)
  await check(true, false)
  await service.removeMember(other.id, user)
  await check(false, false)
})

test('Контракт Java для групп, статусы, ошибки и проверка UUID', async t => {
  globalThis.window = { location: { origin: 'http://localhost' } }
  t.after(() => { delete globalThis.window })
  const id = crypto.randomUUID()
  const user = crypto.randomUUID()
  const path = '/api/v1/groups'
  const member = path + '/' + id + '/members/' + user
  const calls = []
  let response
  t.mock.method(globalThis, 'fetch', async (url, init) => {
    if (url.pathname === '/api/v1/auth/csrf') return Response.json({ header: 'X-CSRF-TOKEN', token: 'test' })
    if (init.method) assert.equal(init.headers.get('X-CSRF-TOKEN'), 'test')
    assert.equal(init.credentials, 'include')
    if (init.body) assert.equal(init.headers.get('Content-Type'), 'application/json')
    calls.push([init.method, url.pathname, init.body])
    return response
  })
  response = Response.json({ id, name: 'A' }, { status: 201 })
  assert.deepEqual(await javaGroups.create(' A '), { id, name: 'A' })
  response = Response.json({ id, name: 'B' })
  assert.deepEqual(await javaGroups.rename(id, 'B'), { id, name: 'B' })
  response = new Response(null, { status: 204 })
  await javaGroups.addMember(id, user)
  await javaGroups.removeMember(id, user)
  await assert.rejects(javaGroups.addMember(id, 'не UUID'), { status: 400 })
  await assert.rejects(javaGroups.rename('', 'Имя'), { status: 400 })
  assert.deepEqual(calls, [
    ['POST', path, '{"name":"A"}'], ['PATCH', path + '/' + id, '{"name":"B"}'],
    ['PUT', member, undefined], ['DELETE', member, undefined],
  ])
  for (const status of [400, 401, 403, 404, 409, 503]) {
    response = new Response(null, { status })
    await assert.rejects(javaGroups.addMember(id, user), error =>
      error.status === status && groupError(error) !== groupError(null))
  }
})
