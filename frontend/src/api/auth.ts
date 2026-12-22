// Модель состояний интерфейса. Преобразование серверных ответов выполняет адаптер.
export type Session = { kind: 'session'; role: 'USER' | 'SECURITY_ADMIN' | null; auditAllowed?: boolean }
export type Challenge = { kind: 'challenge'; number: string; expiresAt: number }
export type Failure = 'reauth' | 'limited' | 'blocked' | 'expired' | 'denied' | 'invalid' | 'taken' | 'error'
export type Onboarding = { kind: 'onboarding'; expiresAt?: number }
export type AuthState = Session | Challenge | Onboarding | { kind: 'guest' | Failure }
export type Credentials = { login: string; password: string }

export type Profile = {
  displayName: string
  login: string
  startedAt: number
  lastLogin?: number
  telegramLinked: boolean
}

export type Binding = { kind: 'waiting'; expiresAt: number; url?: string }
  | { kind: 'unlinked' | 'linked' | 'expired' | 'error' }

export interface AuthService {
  login(data: Credentials): Promise<Session | Challenge | Onboarding | { kind: 'invalid' | 'blocked' }>
  register(data: Credentials & { displayName: string; email?: string }): Promise<Onboarding | { kind: 'taken' }>
  poll(signal: AbortSignal): Promise<Session | { kind: 'waiting' } | { kind: 'denied' | 'expired' | 'blocked' }>
  refresh?(): Promise<Session>
  profile?(signal?: AbortSignal): Promise<Profile>
  startBinding(expiresAt?: number): Promise<Binding>
  checkBinding?(): Promise<Binding>
  logout(): Promise<void>
}
