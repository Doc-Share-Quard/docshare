import type { AuthService, Credentials } from '../api/auth'

const accounts = new Map<string, string>()
const names = ['user', 'admin', 'blocked', 'error']
const delay = () => new Promise(resolve => setTimeout(resolve, 350))
const session = { kind: 'session', role: 'USER' } as const

export const service: AuthService = {
  async register({ login, password }) {
    await delay()
    if (names.includes(login) || accounts.has(login)) return { kind: 'taken' }
    accounts.set(login, password)
    return { kind: 'guest' }
  },
  async login({ login, password }: Credentials) {
    await delay()
    if (login === 'error') throw new Error()
    if ((names.includes(login) ? 'demo1234' : accounts.get(login)) !== password) {
      return { kind: 'invalid' }
    }
    if (login === 'blocked') return { kind: 'blocked' }
    if (login === 'admin') return { kind: 'session', role: 'SECURITY_ADMIN' }
    return { ...session }
  },
  async logout() {},
}
