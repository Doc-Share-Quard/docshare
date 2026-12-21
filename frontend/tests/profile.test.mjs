import { after, test } from 'node:test'
import assert from 'node:assert/strict'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { createServer } from 'vite'
import { service, simulateBinding, respond } from '../src/mocks/service.ts'

const vite = await createServer({
  configFile: false,
  server: { middlewareMode: true, ws: false, hmr: false, watch: null },
  optimizeDeps: { noDiscovery: true },
})
after(() => vite.close())
const { AuthContext } = await vite.ssrLoadModule('/src/context/AuthContext.tsx')
const { default: ProfilePage } = await vite.ssrLoadModule('/src/pages/ProfilePage.tsx')
const login = login => service.login({ login, password: 'demo1234' })

function render(value) {
  return renderToStaticMarkup(createElement(AuthContext.Provider, { value }, createElement(ProfilePage)))
}

test('Профиль, инициалы, роль, предыдущий вход и состояния загрузки', async () => {
  const state = await login('admin')
  assert.match(render({ state }), /Загружаем профиль/)
  assert.match(render({ state, profileError: true }), /Не удалось загрузить профиль/)
  const profile = await service.profile()
  const binding = { kind: 'linked' }
  const html = render({ state, profile, binding })
  for (const text of ['Мария Белова', 'МБ', 'admin', 'Администратор безопасности',
    'Telegram привязан', 'Начало сеанса', 'Завершить текущий сеанс']) assert.ok(html.includes(text))
  assert.doesNotMatch(html, /Предыдущий вход/)
  await service.logout()
  await login('admin')
  const next = await service.profile()
  assert.equal(next.lastLogin, profile.startedAt)
  assert.match(render({ state, profile: next, binding }), /Предыдущий вход/)
  await service.logout()
})

test('Ожидание, истечение, ошибка, ручная привязка и завершение сеанса', async () => {
  const state = await login('user')
  const profile = await service.profile()
  assert.equal(profile.telegramLinked, false)
  const waiting = await service.startBinding()
  assert.equal(waiting.kind, 'waiting')
  assert.match(render({ state, profile, binding: waiting }), /Ожидаем привязки/)
  assert.equal((await service.checkBinding()).kind, 'waiting')
  simulateBinding('expired')
  assert.equal((await service.checkBinding()).kind, 'expired')
  await service.startBinding()
  simulateBinding('error')
  await assert.rejects(service.checkBinding())
  assert.equal((await service.profile()).telegramLinked, false)
  await service.startBinding()
  simulateBinding('linked')
  assert.equal((await service.checkBinding()).kind, 'linked')
  assert.equal((await service.profile()).telegramLinked, true)
  await service.logout()
  await assert.rejects(service.profile())
  await assert.rejects(service.checkBinding())
  assert.equal(render({ state: { kind: 'guest' } }), '')
  await login('user')
  assert.equal((await service.profile()).telegramLinked, true)
  await service.logout()
})

test('Привязка при регистрации не открывает профиль до подтверждения входа', async () => {
  const data = { login: 'test-profile', password: 'demo1234', displayName: 'Анна Орлова' }
  await service.register(data)
  await service.startBinding()
  simulateBinding('linked')
  await service.checkBinding()
  await assert.rejects(service.profile())
  await service.logout()
  const challenge = await login(data.login)
  assert.equal(challenge.kind, 'challenge')
  respond(challenge.number)
  await service.poll(new AbortController().signal)
  const profile = await service.profile()
  assert.equal(profile.displayName, data.displayName)
  assert.equal(profile.telegramLinked, true)
  await service.logout()
})
