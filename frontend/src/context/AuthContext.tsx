import { createContext, useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { apiError, ApiError, watchSession } from '../api/client'
import type { AuthService, AuthState, Binding, Credentials, Profile } from '../api/auth'

const mock = import.meta.env.DEV && import.meta.env.VITE_MOCK_AUTH === 'true'
  ? await import('../mocks/auth') : undefined

function useSession(service?: AuthService) {
  const [state, setState] = useState<AuthState>({ kind: 'guest' })
  const [busy, setBusy] = useState(false)
  const generation = useRef(0)
  const [profile, setProfile] = useState<Profile>()
  const [profileError, setProfileError] = useState('')
  const [revision, setRevision] = useState(0)
  const [binding, setBinding] = useState<Binding>({ kind: 'unlinked' })
  const [authError, setAuthError] = useState('')
  const [logoutError, setLogoutError] = useState('')

  function endSession(kind: 'guest' | 'reauth') {
    ++generation.current
    setBusy(false)
    setAuthError('')
    setProfile(undefined)
    setProfileError('')
    setBinding({ kind: 'unlinked' })
    setLogoutError('')
    setState({ kind })
  }

  useLayoutEffect(() => {
    if (state.kind === 'session') return watchSession(() => endSession('reauth'))
  }, [state])

  useEffect(() => {
    if (!service || state.kind !== 'session') return
    const controller = new AbortController()
    setProfileError('')
    service.profile(controller.signal).then(data => {
      if (controller.signal.aborted) return
      setProfile(data)
      setBinding({ kind: data.telegramLinked ? 'linked' : 'unlinked' })
    }).catch(reason => {
      if (!controller.signal.aborted) setProfileError(apiError(reason, 'Не удалось загрузить профиль.'))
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
    const id = generation.current
    setBusy(true)
    try {
      const result = await (start ? service.startBinding() : service.checkBinding())
      if (id !== generation.current) return
      setBinding(result)
      if (result.kind === 'linked') {
        setProfile(previous => previous && { ...previous, telegramLinked: true })
      }
    } catch {
      if (id === generation.current) setBinding({ kind: 'error' })
    } finally {
      if (id === generation.current) setBusy(false)
    }
  }

  async function run(action: (api: AuthService) => Promise<AuthState>) {
    if (!service || busy) return
    const id = ++generation.current
    setAuthError('')
    setBusy(true)
    try {
      const next = await action(service)
      if (id === generation.current) setState(next)
    } catch (reason) {
      if (id !== generation.current) return
      // Неверные учётные данные определяет адаптер входа, а не произвольный HTTP 401.
      if (reason instanceof ApiError && reason.status !== 401) setAuthError(apiError(reason))
      setState({ kind: reason instanceof ApiError && reason.status === 429 ? 'limited' : 'error' })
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
      } catch (reason) {
        finish({ kind: reason instanceof ApiError && reason.status === 429 ? 'limited' : 'error' })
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
    authError, profile, profileError, retryProfile: () => setRevision(value => value + 1),
    binding, BindingBot: mock?.BindingBot, logoutError,
    startBinding: () => updateBinding(true),
    checkBinding: () => updateBinding(false),
    state, busy, available: !!service, Bot: mock?.Bot,
    login: (data: Credentials) => run(api => api.login(data)),
    register: (data: Credentials & { displayName: string }) => run(api => api.register(data)),
    reset: () => { setAuthError(''); setState({ kind: 'guest' }) },
    logout: async () => {
      if (!service || busy) return
      const id = ++generation.current
      setBusy(true)
      setLogoutError('')
      try {
        await service.logout()
        if (generation.current === id) endSession('guest')
      } catch (reason) {
        if (generation.current === id) setLogoutError(apiError(reason, 'Не удалось завершить сеанс. Попробуйте ещё раз.'))
      } finally {
        if (id === generation.current) setBusy(false)
      }
    },
  }
}

export const AuthContext = createContext<ReturnType<typeof useSession> | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const value = useSession(mock?.service)
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
