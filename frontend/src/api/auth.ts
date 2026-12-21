// Модель состояний интерфейса. Преобразование серверных ответов будет в адаптере.
export type Session = { kind: 'session'; role: 'USER' | 'SECURITY_ADMIN' }
export type Failure = 'blocked' | 'invalid' | 'taken' | 'error'
export type AuthState = Session | { kind: 'guest' | Failure }
export type Credentials = { login: string; password: string }

export interface AuthService {
  login(data: Credentials): Promise<Session | { kind: 'invalid' | 'blocked' }>
  register(data: Credentials & { displayName: string }): Promise<{ kind: 'guest' | 'taken' }>
  logout(): Promise<void>
}
