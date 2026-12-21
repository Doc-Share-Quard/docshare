import test from 'node:test'
import assert from 'node:assert/strict'
import { service } from '../src/mocks/service.ts'

const password = 'demo1234'
const login = login => service.login({ login, password })

test('Обычный вход, роли, блокировка и ошибки', async () => {
  assert.equal((await login('user')).role, 'USER')
  assert.equal((await login('admin')).role, 'SECURITY_ADMIN')
  assert.equal((await login('blocked')).kind, 'blocked')
  assert.equal((await login('unknown')).kind, 'invalid')
  assert.equal((await service.login({ login: 'user', password: 'wrong' })).kind, 'invalid')
  await assert.rejects(login('error'))
})
