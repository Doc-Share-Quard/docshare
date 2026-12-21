import { record, setActor } from './auditLog.ts'
import type { AuthService, Binding, Credentials, Profile } from '../api/auth'

const accounts = new Map<string, { password: string; displayName: string }>()
const names = ['user', 'admin', 'telegram', 'blocked', 'unlinked', 'error', 'offline']
const delay = () => new Promise(resolve => setTimeout(resolve, 350))
const bound = new Set(['telegram', 'offline', 'admin'])
const displayNames = new Map([
  ['user', 'Алексей Смирнов'], ['admin', 'Мария Белова'],
  ['telegram', 'Андрей Петров'], ['unlinked', 'Елена Крылова'],
])
const logins = new Map<string, number>()
let current: Profile | undefined
let binding: Binding = { kind: 'unlinked' }
let outcome: 'linked' | 'expired' | 'error' | undefined

function clearSession() {
  setActor()
  current = undefined
  binding = { kind: 'unlinked' }
  outcome = undefined
  pending = ''
  number = ''
}

function openSession(login: string) {
  const startedAt = Date.now()
  current = {
    login, startedAt, lastLogin: logins.get(login), telegramLinked: bound.has(login),
    displayName: accounts.get(login)?.displayName ?? displayNames.get(login) ?? login,
  }
  setActor(login)
  record('LOGIN')
  logins.set(login, startedAt)
  pending = ''
  number = ''
  return login === 'admin' ? { kind: 'session', role: 'SECURITY_ADMIN' } as const : { ...session }
}

export function simulateBinding(result: typeof outcome) {
  outcome = result
}

let pending = ''
let answer = 'waiting'
let number = ''
const session = { kind: 'session', role: 'USER' } as const

export const service: AuthService = {
  async register({ login, password, displayName }) {
    await delay()
    if (names.includes(login) || accounts.has(login)) return { kind: 'taken' }
    clearSession()
    record('REGISTER', { login })
    accounts.set(login, { password, displayName })
    pending = login
    return { kind: 'onboarding' }
  },
  async login({ login, password }: Credentials) {
    await delay()
    clearSession()
    if (login === 'error') throw new Error()
    if ((names.includes(login) ? 'demo1234' : accounts.get(login)?.password) !== password) {
      record('LOGIN_FAILED', { login: names.includes(login) || accounts.has(login) ? login : undefined })
      return { kind: 'invalid' }
    }
    if (login === 'blocked') {
      record('BLOCKED', { login })
      return { kind: 'blocked' }
    }
    if (login === 'admin' || login === 'user') return openSession(login)
    pending = login
    if ((login === 'unlinked' || accounts.has(login)) && !bound.has(login)) {
      return { kind: 'onboarding' }
    }
    record('CHALLENGE', { login })
    answer = 'waiting'
    number = String(10 + Math.floor(Math.random() * 90))
    return { kind: 'challenge', number, expiresAt: Date.now() + 120000 }
  },
  async poll(signal) {
    signal.throwIfAborted()
    if (!pending || !number) return { kind: 'expired' }
    if (pending === 'offline') throw new Error()
    if (answer !== 'waiting') {
      record('CHALLENGE_RESULT', { login: pending, outcome: answer === number ? 'SUCCESS' :
        answer === 'blocked' ? 'BLOCKED' : answer === 'expired' ? 'EXPIRED' : 'DENIED' })
    }
    if (answer === number) return openSession(pending)
    if (answer === 'waiting' || answer === 'blocked' || answer === 'expired') return { kind: answer }
    return { kind: 'denied' }
  },
  async profile(signal) {
    await delay()
    signal?.throwIfAborted()
    if (!current) throw new Error()
    return { ...current }
  },
  async startBinding() {
    await delay()
    const login = current?.login ?? pending
    if (!login || number) throw new Error()
    outcome = undefined
    binding = bound.has(login) ? { kind: 'linked' } : { kind: 'waiting', expiresAt: Date.now() + 120000 }
    return binding
  },
  async checkBinding() {
    const login = current?.login ?? pending
    if (!login || binding.kind !== 'waiting') throw new Error()
    if (Date.now() >= binding.expiresAt || outcome === 'expired') binding = { kind: 'expired' }
    else if (outcome === 'error') throw new Error()
    else if (outcome === 'linked') {
      record('TELEGRAM_LINK', { login })
      bound.add(login)
      if (current) current.telegramLinked = true
      binding = { kind: 'linked' }
    }
    return binding
  },
  async logout() {
    clearSession()
  },
}

export function respond(value: string) {
  answer = value
}
