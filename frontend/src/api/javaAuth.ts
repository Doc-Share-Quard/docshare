import { ApiError, request } from './client'
import type { AuthService, Session } from './auth'
import { uuid } from './access'

function post(action: string, accepted: number[], data?: object, signal?: AbortSignal) {
  return request('auth/' + action, {
    method: 'POST', signal,
    ...(data && { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) }),
  }, accepted)
}

// У Java нет /me. Проверяем только возможность чтения журнала, не назначая роль.
async function session(signal?: AbortSignal): Promise<Session> {
  let auditAllowed = false
  try {
    await request('admin/security-events?limit=1', { signal }, [200])
    auditAllowed = true
  } catch (reason) {
    if (signal?.aborted || (reason instanceof ApiError && reason.status === 401)) throw reason
  }
  return { kind: 'session', role: null, auditAllowed }
}

let refreshing: Promise<Session> | undefined
async function rotate() {
  await post('refresh', [204])
  return session()
}

function refresh() {
  if (!refreshing) {
    const locks = globalThis.navigator?.locks
    // Без межвкладочной блокировки безопаснее запросить новый вход.
    if (!locks) return Promise.reject(new ApiError(409))
    const operation = locks.request('docshare-refresh', { ifAvailable: true }, lock => {
      if (!lock) throw new ApiError(409)
      return rotate()
    })
    refreshing = Promise.resolve(operation).finally(() => { refreshing = undefined })
  }
  return refreshing
}

export const javaAuth: AuthService = {
  async register({ login, displayName, password, email }) {
    const started = Date.now()
    const result = await post('register', [201, 409], { username: login, displayName, password, email: email || undefined })
    if (result.status === 409) return { kind: 'taken' }
    if (!uuid.test((await result.json()).id)) throw new ApiError(503)
    return { kind: 'onboarding', expiresAt: started + 15 * 60_000 }
  },
  async startBinding(expiresAt) {
    if (!expiresAt || Date.now() >= expiresAt) return { kind: 'expired' }
    const result = await post('telegram/link', [200])
    const { url } = await result.json()
    if (typeof url !== 'string' || !/^https:\/\/t\.me\/[a-zA-Z0-9_]{5,32}\?start=[a-zA-Z0-9_-]{43}$/.test(url)) {
      throw new ApiError(503)
    }
    return Date.now() >= expiresAt ? { kind: 'expired' } : { kind: 'waiting', expiresAt, url }
  },
  async login({ login, password }) {
    const result = await post('login', [200, 202, 401, 403], { username: login, password })
    if (result.status === 401) return { kind: 'invalid' }
    if (result.status === 403) return { kind: 'blocked' }
    const { status, number } = await result.json()
    if (result.status === 200 && status === 'AUTHENTICATED') return session()
    if (result.status === 202 && status === 'PENDING' && Number.isInteger(number) && number >= 10 && number <= 99) {
      return { kind: 'challenge', number: String(number), expiresAt: Date.now() + 120_000 }
    }
    throw new ApiError(503)
  },
  async poll(signal) {
    const result = await post('challenge', [200, 202, 403], undefined, signal)
    if (result.status === 403) {
      const body = await result.json().catch(() => null)
      return { kind: body?.status === 'EXPIRED' ? 'expired' : 'denied' }
    }
    const { status } = await result.json()
    if (result.status === 202 && status === 'PENDING') return { kind: 'waiting' }
    if (result.status === 200 && status === 'AUTHENTICATED') return session(signal)
    throw new ApiError(503)
  },
  refresh,
  async logout() { await post('logout', [204]) },
}
