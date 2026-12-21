import test from 'node:test'
import assert from 'node:assert/strict'
import { service, respond, simulateBinding } from '../src/mocks/service.ts'

const password = 'demo1234'
const login = login => service.login({ login, password })
const poll = () => service.poll(new AbortController().signal)

test('Обычный вход, роли, блокировка и ошибки', async () => {
  assert.equal((await login('user')).role, 'USER')
  assert.equal((await login('admin')).role, 'SECURITY_ADMIN')
  assert.equal((await login('blocked')).kind, 'blocked')
  assert.equal((await login('unknown')).kind, 'invalid')
  assert.equal((await service.login({ login: 'user', password: 'wrong' })).kind, 'invalid')
  await assert.rejects(login('error'))
})

test('Ожидание, ручной выбор числа и завершение проверки', async () => {
  for (const result of ['denied', 'blocked', 'expired', 'session']) {
    const challenge = await login('telegram')
    assert.equal(challenge.kind, 'challenge')
    assert.ok(Math.abs(challenge.expiresAt - Date.now() - 120000) < 1000)
    assert.equal((await poll()).kind, 'waiting')
    respond(result === 'session' ? challenge.number : result === 'denied' ? '00' : result)
    assert.equal((await poll()).kind, result)
    await service.logout()
    assert.equal((await poll()).kind, "expired")
  }
  await login('offline')
  await assert.rejects(poll())
})

test('Регистрация и привязка без выдачи полной сессии', async () => {
  const data = { login: 'new', password, displayName: 'Тест' }
  assert.equal((await service.register(data)).kind, 'onboarding')
  assert.equal((await service.register(data)).kind, 'taken')
  assert.equal((await login('new')).kind, 'onboarding')
  await service.startBinding()
  simulateBinding('linked')
  assert.equal((await service.checkBinding()).kind, 'linked')
  await service.logout()
  assert.equal((await login('new')).kind, 'challenge')
})
