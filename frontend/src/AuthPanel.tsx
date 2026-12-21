import { useEffect, useState, type FormEvent } from 'react'

async function post(action: string, input?: FormData, signal?: AbortSignal) {
  const csrf = await fetch('/api/v1/auth/csrf', { signal, cache: 'no-store' })
  if (!csrf.ok) throw new Error('Сервис недоступен')
  const { header, token } = await csrf.json()
  const fields: Record<string, FormDataEntryValue> = {}
  input?.forEach((value, key) => { fields[key] = value })
  const response = await fetch('/api/v1/auth/' + action, {
    method: 'POST', signal,
    headers: { [header]: token, 'Content-Type': 'application/json' },
    body: input ? JSON.stringify(fields) : undefined,
  })
  if (!response.ok) {
    const errors: Record<number, string> = {
      400: 'Проверьте поля и длину пароля (до 72 байт).',
      401: 'Неверный логин или пароль.',
      403: 'Запрос отклонён. Проверьте привязку Telegram и повторите вход.',
      409: 'Этот логин или адрес уже занят.',
      429: 'Слишком много попыток. Подождите минуту.',
    }
    throw new Error(errors[response.status] ?? 'Сервис временно недоступен.')
  }
  return response.status === 204 ? {} : response.json()
}

type Step = 'register' | 'bind' | 'login' | 'pending' | 'active'

export default function AuthPanel() {
  const [step, setStep] = useState<Step>('login')
  const [number, setNumber] = useState<number>()
  const [link, setLink] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (step !== 'pending') return
    const controller = new AbortController()
    const deadline = Date.now() + 120000
    let timer: number
    async function poll() {
      try {
        if (Date.now() >= deadline) throw new Error('Время подтверждения истекло.')
        const result = await post('challenge', undefined, controller.signal)
        if (controller.signal.aborted) return
        if (result.status === 'AUTHENTICATED') setStep('active')
        else timer = window.setTimeout(poll, 2000)
      } catch {
        if (controller.signal.aborted) return
        setError('Подтверждение не получено. Повторите вход.')
        setStep('login')
      }
    }
    timer = window.setTimeout(poll, 2000)
    return () => { controller.abort(); window.clearTimeout(timer) }
  }, [step])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const data = new FormData(form)
    if (data.get('email') === '') data.delete('email')
    setBusy(true)
    setError('')
    try {
      if (step === 'register') {
        await post('register', data)
        setStep('bind')
      } else if (step === 'bind') {
        const { url } = await post('telegram/link')
        if (!url.startsWith('https://t.me/')) throw new Error('Некорректная ссылка.')
        setLink(url)
      } else if (step === 'login') {
        const result = await post('login', data)
        if (result.status === 'PENDING') {
          setNumber(result.number)
          setStep('pending')
        } else if (result.status === 'AUTHENTICATED') setStep('active')
      } else if (step === 'active') {
        await post('logout')
        setStep('login')
      }
      form.reset()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Запрос не выполнен.')
    } finally {
      setBusy(false)
    }
  }

  const register = step === 'register'
  return <section className="auth">
    <h2>{{ register: 'Регистрация', login: 'Вход', bind: 'Привязка Telegram',
      pending: 'Подтверждение входа', active: 'Вы вошли в DocShare Guard' }[step]}</h2>
    <form onSubmit={submit} key={step}>
      {(register || step === 'login') && <>
        <label>Логин<input name="username" required maxLength={80} autoComplete="username" /></label>
        {register && <>
          <label>Имя<input name="displayName" required maxLength={120} autoComplete="name" /></label>
          <label>Электронная почта (необязательно)<input name="email" type="email" maxLength={254} /></label>
        </>}
        <label>Пароль<input name="password" type="password" required
          autoComplete={register ? 'new-password' : 'current-password'} /></label>
        <button disabled={busy}>{register ? 'Зарегистрироваться' : 'Войти'}</button>
        <button className="secondary" type="button" disabled={busy}
          onClick={() => { setError(''); setStep(register ? 'login' : 'register') }}>
          {register ? 'Назад ко входу' : 'Создать аккаунт'}
        </button>
      </>}
      {step === 'bind' && <>
        <p>Аккаунт создан. В течение 15 минут откройте бота и нажмите Start.</p>
        {link ? <a href={link} target="_blank" rel="noreferrer">Открыть Telegram</a>
          : <button disabled={busy}>Получить одноразовую ссылку</button>}
        <button className="secondary" type="button" disabled={busy}
          onClick={() => { setLink(''); setError(''); setStep('login') }}>Перейти ко входу</button>
      </>}
      {step === 'pending' && <p role="status">Выберите в Telegram число <strong>{number}</strong> в течение 120 секунд.</p>}
      {step === 'active' && <button disabled={busy}>Выйти</button>}
    </form>
    {error && <p role="alert">{error}</p>}
  </section>
}
