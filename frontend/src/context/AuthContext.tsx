import { createContext, useRef, useState, type ReactNode } from 'react'
import type { AuthService, AuthState, Credentials } from '../api/auth'

const mock = import.meta.env.DEV && import.meta.env.VITE_MOCK_AUTH === 'true'
  ? await import('../mocks/service') : undefined

function useSession(service?: AuthService) {
  const [state, setState] = useState<AuthState>({ kind: 'guest' })
  const [busy, setBusy] = useState(false)
  const generation = useRef(0)

  async function run(action: (api: AuthService) => Promise<AuthState>) {
    if (!service || busy) return
    const id = ++generation.current
    setBusy(true)
    try {
      const next = await action(service)
      if (id === generation.current) setState(next)
    } catch {
      if (id === generation.current) setState({ kind: 'error' })
    } finally {
      if (id === generation.current) setBusy(false)
    }
  }

  return {
    state, busy, available: !!service, isMock: !!mock,
    login: (data: Credentials) => run(api => api.login(data)),
    register: (data: Credentials & { displayName: string }) => run(api => api.register(data)),
    reset: () => setState({ kind: 'guest' }),
    logout: () => run(async api => {
      await api.logout()
      return { kind: 'guest' }
    }),
  }
}

export const AuthContext = createContext<ReturnType<typeof useSession> | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const value = useSession(mock?.service)
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
