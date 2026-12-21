import { createContext, useEffect, useRef, useState, type ReactNode } from 'react'
import type { AuthService, AuthState, Binding, Credentials, Profile } from '../api/auth'

const mock = import.meta.env.DEV && import.meta.env.VITE_MOCK_AUTH === 'true'
  ? await import('../mocks/auth') : undefined

function useSession(service?: AuthService) {
  const [state, setState] = useState<AuthState>({ kind: 'guest' })
  const [busy, setBusy] = useState(false)
  const generation = useRef(0)
  const [profile, setProfile] = useState<Profile>()
  const [profileError, setProfileError] = useState(false)
  const [revision, setRevision] = useState(0)
  const [binding, setBinding] = useState<Binding>({ kind: 'unlinked' })
  const [logoutError, setLogoutError] = useState('')

  useEffect(() => {
    if (!service || state.kind !== 'session') return
    const controller = new AbortController()
    setProfileError(false)
    service.profile(controller.signal).then(data => {
      if (controller.signal.aborted) return
      setProfile(data)
      setBinding({ kind: data.telegramLinked ? 'linked' : 'unlinked' })
    }).catch(() => {
      if (!controller.signal.aborted) setProfileError(true)
    })
    return () => controller.abort()
  }, [service, state, revision])

  useEffect(() => {
    if (binding.kind !== 'waiting') return
    const timer = setTimeout(() => setBinding({ kind: 'expired' }), binding.expiresAt - Date.now())
    return () => clearTimeout(timer)
  }, [binding])

  async function updateBinding(start: boolean) {
    if (!service || busy) return
    setBusy(true)
    try {
      const result = await (start ? service.startBinding() : service.checkBinding())
      setBinding(result)
      if (result.kind === 'linked') {
        setProfile(previous => previous && { ...previous, telegramLinked: true })
      }
    } catch {
      setBinding({ kind: 'error' })
    } finally {
      setBusy(false)
    }
  }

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
    profile, profileError, retryProfile: () => setRevision(value => value + 1),
    binding, BindingBot: mock?.BindingBot, logoutError,
    startBinding: () => updateBinding(true),
    checkBinding: () => updateBinding(false),
    state, busy, available: !!service, Bot: mock?.Bot,
    login: (data: Credentials) => run(api => api.login(data)),
    register: (data: Credentials & { displayName: string }) => run(api => api.register(data)),
    reset: () => setState({ kind: 'guest' }),
    logout: async () => {
      if (!service || busy) return
      ++generation.current
      setBusy(true)
      setLogoutError('')
      try {
        await service.logout()
        setProfile(undefined)
        setProfileError(false)
        setBinding({ kind: 'unlinked' })
        setState({ kind: 'guest' })
      } catch {
        setLogoutError('Не удалось завершить сеанс. Попробуйте ещё раз.')
      } finally {
        setBusy(false)
      }
    },
  }
}

export const AuthContext = createContext<ReturnType<typeof useSession> | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const value = useSession(mock?.service)
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
