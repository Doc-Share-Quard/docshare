// Модель состояний интерфейса. Преобразование серверных ответов будет в адаптере.
export type Session = { kind: 'session'; role: 'USER' | 'SECURITY_ADMIN' }
export type Challenge = { kind: 'challenge'; number: string; expiresAt: number }
export type Failure = 'reauth' | 'limited' | 'blocked' | 'expired' | 'denied' | 'invalid' | 'taken' | 'error'
export type AuthState = Session | Challenge | { kind: 'guest' | 'onboarding' | Failure }
export type Credentials = { login: string; password: string }

export type Profile = {
  displayName: string
  login: string
  startedAt: number
  lastLogin?: number
  telegramLinked: boolean
}

export type Binding = { kind: 'waiting'; expiresAt: number }
  | { kind: 'unlinked' | 'linked' | 'expired' | 'error' }

export interface AuthService {
  login(data: Credentials): Promise<Session | Challenge | { kind: 'invalid' | 'blocked' | 'onboarding' }>
  register(data: Credentials & { displayName: string }): Promise<{ kind: 'onboarding' | 'taken' }>
  poll(signal: AbortSignal): Promise<Session | { kind: 'waiting' } | { kind: 'denied' | 'expired' | 'blocked' }>
  profile(signal?: AbortSignal): Promise<Profile>
  startBinding(): Promise<Binding>
  checkBinding(): Promise<Binding>
  logout(): Promise<void>
}
