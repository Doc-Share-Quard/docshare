import { createContext, useEffect, useRef, useState, type ReactNode } from 'react'
import type { AuthService, AuthState, Credentials } from '../api/auth'

const mock = import.meta.env.DEV && import.meta.env.VITE_MOCK_AUTH === 'true'
  ? await import('../mocks/auth') : undefined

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

  useEffect(() => {
    if (!service || state.kind !== 'challenge' || busy) return
    const controller = new AbortController()
    const id = generation.current
    let polling = false
    const finish = (result: AuthState) => {
      if (controller.signal.aborted || generation.current !== id) return
      controller.abort()
      setState(Date.now() >= state.expiresAt ? { kind: 'expired' } : result)
    }
    const timeout = setTimeout(() => finish({ kind: 'expired' }), state.expiresAt - Date.now())
    const interval = setInterval(async () => {
      if (polling || controller.signal.aborted) return
      polling = true
      try {
        const result = await service.poll(controller.signal)
        if (result.kind !== 'waiting') finish(result)
      } catch {
        finish({ kind: 'error' })
      } finally {
        polling = false
      }
    }, 2000)
    return () => {
      controller.abort()
      clearTimeout(timeout)
      clearInterval(interval)
    }
  }, [state, service, busy])

  return {
    state, busy, available: !!service, Bot: mock?.Bot,
    login: (data: Credentials) => run(api => api.login(data)),
    register: (data: Credentials & { displayName: string }) => run(api => api.register(data)),
    reset: () => setState({ kind: 'guest' }),
    logout: () => run(async api => {
      await api.logout()
      return { kind: 'guest' }
    }),
    link: () => run(async api => {
      await api.linkTelegram()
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
