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
const { javaFiles, validateFile, fileError } = await vite.ssrLoadModule('/src/api/files.ts')
const file = new File(['%PDF-1.7\nexample'], 'test.pdf', { type: 'application/pdf' })

test('Структура, изоляция сеансов, изменения и скачивание', async () => {
  const session = {}
  const service = mockFiles(session)
  const root = await service.root()
  const folder = await service.create(root.id, 'Папка')
  assert.equal((await mockFiles(session).children(folder.id)).length, 0)
  await assert.rejects(mockFiles({}).children(folder.id), { status: 404 })
  await assert.rejects(service.create(root.id, 'Папка'), { status: 409 })
  const doc = await service.upload(folder.id, file)
  await assert.rejects(service.remove(folder), { status: 409 })
  await service.rename(doc.id, 'Новый.pdf')
  assert.equal((await service.children(folder.id))[0].name, 'Новый.pdf')
  assert.deepEqual(await (await service.download(doc.id)).bytes(), await file.bytes())
  await service.remove(doc)
  await assert.rejects(service.download(doc.id), { status: 404 })
  await service.remove(folder)
  await assert.rejects(service.children(folder.id), { status: 404 })
  await assert.rejects(service.remove(root), { status: 403 })
})

test('Ограничение размера, расширения и сигнатуры', async () => {
  await validateFile(new File([Uint8Array.of(255, 216, 255)], 'Фото.JPEG'))
  await validateFile(new File([Uint8Array.of(137, 80, 78, 71, 13, 10, 26, 10)], 'a.png'))
  await assert.rejects(validateFile(new File(['wrong'], 'a.pdf')), { status: 415 })
  await assert.rejects(validateFile(new File([file], 'a.exe')), { status: 415 })
  const limit = 25 * 1024 * 1024
  const exact = new File([file, new Uint8Array(limit - file.size)], 'a.pdf')
  await validateFile(exact)
  await assert.rejects(validateFile(new File([exact, 'x'], 'b.pdf')), { status: 413 })
})

test('Java API — пути, JSON, multipart, бинарный ответ, 204 и ошибки', async t => {
  globalThis.window = { location: { origin: 'http://localhost' } }
  t.after(() => { delete globalThis.window })
  const id = crypto.randomUUID()
  const root = { id, type: 'folder', name: 'Работа' }
  const doc = { id: crypto.randomUUID(), type: 'document', name: file.name }
  const calls = []
  let response
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url.pathname === '/api/v1/auth/csrf') return Response.json({ header: 'X-CSRF-TOKEN', token: 'test' })
    if (options.method) assert.equal(options.headers.get('X-CSRF-TOKEN'), 'test')
    calls.push([options.method ?? 'GET', url.pathname])
    assert.equal(options.credentials, 'include')
    return response
  })
  response = Response.json(root)
  assert.deepEqual(await javaFiles.root(), root)
  response = Response.json([doc])
  assert.deepEqual(await javaFiles.children(id), [doc])
  response = Response.json(root, { status: 201 })
  await javaFiles.create(id, root.name)
  assert.deepEqual(JSON.parse(fetch.mock.calls.at(-1).arguments[1].body), { name: root.name })
  response = Response.json(doc, { status: 201 })
  await javaFiles.upload(id, file)
  const upload = fetch.mock.calls.at(-1).arguments[1]
  assert.equal(upload.body.get('file').name, file.name)
  assert.equal(upload.headers.has('Content-Type'), false)
  response = new Response(file)
  assert.deepEqual(await (await javaFiles.download(doc.id)).bytes(), await file.bytes())
  response = new Response(null, { status: 204 })
  await javaFiles.rename(doc.id, 'new.pdf')
  assert.deepEqual(JSON.parse(fetch.mock.calls.at(-1).arguments[1].body), { name: 'new.pdf' })
  await javaFiles.remove(doc)
  await javaFiles.remove(root)
  assert.deepEqual(calls, [
    ['GET', '/api/v1/folders/root'], ['GET', '/api/v1/folders/' + id + '/children'],
    ['POST', '/api/v1/folders/' + id + '/children'], ['POST', '/api/v1/folders/' + id + '/documents'],
    ['GET', '/api/v1/documents/' + doc.id + '/download'], ['PATCH', '/api/v1/documents/' + doc.id],
    ['DELETE', '/api/v1/documents/' + doc.id], ['DELETE', '/api/v1/folders/' + id],
  ])
  for (const status of [401, 403, 404, 409, 413, 415, 503]) {
    response = new Response(null, { status })
    await assert.rejects(javaFiles.root(), error =>
      error.status === status && fileError(error) !== fileError(null))
  }
})
