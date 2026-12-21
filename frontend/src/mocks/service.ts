import type { AuthService, Credentials } from '../api/auth'

const accounts = new Map<string, string>()
const names = ['user', 'admin', 'telegram', 'blocked', 'unlinked', 'error', 'offline']
const delay = () => new Promise(resolve => setTimeout(resolve, 350))
const bound = new Set<string>()
let pending = ''
let answer = 'waiting'
let number = ''
const session = { kind: 'session', role: 'USER' } as const

export const service: AuthService = {
  async register({ login, password }) {
    await delay()
    if (names.includes(login) || accounts.has(login)) return { kind: 'taken' }
    accounts.set(login, password)
    pending = login
    return { kind: 'onboarding' }
  },
  async login({ login, password }: Credentials) {
    await delay()
    if (login === 'error') throw new Error()
    if ((names.includes(login) ? 'demo1234' : accounts.get(login)) !== password) {
      return { kind: 'invalid' }
    }
    if (login === 'blocked') return { kind: 'blocked' }
    if (login === 'admin') return { kind: 'session', role: 'SECURITY_ADMIN' }
    if (login === 'user') return { ...session }
    pending = login
    if ((login === 'unlinked' || accounts.has(login)) && !bound.has(login)) {
      return { kind: 'onboarding' }
    }
    answer = 'waiting'
    number = String(10 + Math.floor(Math.random() * 90))
    return { kind: 'challenge', number, expiresAt: Date.now() + 120000 }
  },
  async poll(signal) {
    signal.throwIfAborted()
    if (!pending || !number) return { kind: 'expired' }
    if (pending === 'offline') throw new Error()
    if (answer === number) return { ...session }
    if (answer === 'waiting' || answer === 'blocked' || answer === 'expired') return { kind: answer }
    return { kind: 'denied' }
  },
  async linkTelegram() {
    bound.add(pending)
    pending = ''
  },
  async logout() {
    pending = ''
    number = ''
  },
}

export function respond(value: string) {
  answer = value
}
