import { createContext, useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { apiError, ApiError, watchSession } from '../api/client'
import { javaAuth } from '../api/javaAuth'
import type { AuthService, AuthState, Binding, Credentials, Profile } from '../api/auth'

const mock = import.meta.env.DEV && import.meta.env.VITE_MOCK_AUTH === 'true'
  ? await import('../mocks/auth') : undefined

function useSession(service: AuthService) {
  const [state, setState] = useState<AuthState>({ kind: 'guest' })
  const [busy, setBusy] = useState(false)
  const generation = useRef(0)
  const [profile, setProfile] = useState<Profile>()
  const [profileError, setProfileError] = useState('')
  const [revision, setRevision] = useState(0)
  const [binding, setBinding] = useState<Binding>({ kind: 'unlinked' })
  const [authError, setAuthError] = useState('')
  const [refreshFailed, setRefreshFailed] = useState(false)
  const [bindingError, setBindingError] = useState('')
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
    if (!service.profile || state.kind !== 'session') return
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
    const deadline = state.kind === 'onboarding' && state.expiresAt ||
      (binding.kind === 'waiting' && binding.expiresAt)
    if (!deadline || binding.kind === 'expired') return
    const timer = setTimeout(() => setBinding({ kind: 'expired' }), deadline - Date.now())
    return () => clearTimeout(timer)
  }, [binding, state])

  async function updateBinding(start: boolean) {
    if (busy) return
    const id = generation.current
    setBusy(true)
    try {
      setBindingError('')
      const deadline = state.kind === 'onboarding' ? state.expiresAt : undefined
      if (!start && !service.checkBinding) return
      const result = await (start ? service.startBinding(deadline) : service.checkBinding!())
      if (id !== generation.current) return
      setBinding(result)
      if (result.kind === 'linked') {
        setProfile(previous => previous && { ...previous, telegramLinked: true })
      }
    } catch (reason) {
      if (id !== generation.current) return
      setBindingError(reason instanceof ApiError && reason.status === 403 ?
        'Запрос отклонён. Проверьте срок регистрации и попробуйте войти, если Telegram уже привязан.' :
        apiError(reason, 'Не удалось привязать Telegram. Попробуйте ещё раз.'))
      setBinding({ kind: 'error' })
    } finally {
      if (id === generation.current) setBusy(false)
    }
  }

  async function run(action: (api: AuthService) => Promise<AuthState>) {
    if (busy) return
    const id = ++generation.current
    setAuthError('')
    setBusy(true)
    try {
      const next = await action(service)
      if (id !== generation.current) return
      if (next.kind === 'session') setRefreshFailed(false)
      if (next.kind === 'onboarding') setBinding({ kind: 'unlinked' })
      setState(next)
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
    if (state.kind !== 'challenge' || busy) return
    const controller = new AbortController()
    const id = generation.current
    let timer: ReturnType<typeof setTimeout>
    const finish = (result: AuthState) => {
      if (controller.signal.aborted || generation.current !== id) return
      controller.abort()
      setState(Date.now() >= state.expiresAt ? { kind: 'expired' } : result)
    }
    const timeout = setTimeout(() => finish({ kind: 'expired' }), state.expiresAt - Date.now())
    async function poll() {
      if (controller.signal.aborted || id !== generation.current) return
      try {
        const result = await service.poll(controller.signal)
        if (result.kind !== 'waiting') finish(result)
        else if (!controller.signal.aborted) timer = setTimeout(poll, 2000)
      } catch (reason) {
        finish({ kind: reason instanceof ApiError && reason.status === 429 ? 'limited' : 'error' })
      }
    }
    timer = setTimeout(poll, 2000)
    return () => {
      controller.abort()
      clearTimeout(timeout)
      clearTimeout(timer)
    }
  }, [state, service, busy])

  return {
    bindingError,
    refresh: service.refresh && !refreshFailed ? () => run(async api => {
      try {
        return await api.refresh!()
      } catch (reason) {
        setRefreshFailed(true)
        if (!(reason instanceof ApiError && reason.status === 401)) {
          setAuthError('Не удалось подтвердить обновление сеанса. Войдите заново.')
          return { kind: 'error' }
        }
        return { kind: 'reauth' }
      }
    }) : undefined,
    authError, profile, profileError, retryProfile: () => setRevision(value => value + 1),
    binding, BindingBot: mock?.BindingBot, logoutError,
    startBinding: () => updateBinding(true),
    checkBinding: () => updateBinding(false),
    state, busy, Bot: mock?.Bot,
    login: (data: Credentials) => run(api => api.login(data)),
    register: (data: Credentials & { displayName: string; email?: string }) => run(api => api.register(data)),
    reset: () => { setAuthError(''); setState({ kind: 'guest' }) },
    logout: async () => {
      if (busy) return
      const id = ++generation.current
      setBusy(true)
      setLogoutError('')
      try {
        if (state.kind !== 'onboarding' || mock) await service.logout()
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
  const value = useSession(mock?.service ?? javaAuth)
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
