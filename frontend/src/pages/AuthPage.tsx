import { useState, type FormEvent } from 'react'
import { Eye, EyeOff } from 'lucide-react'
import { Link } from 'react-router'
import Brand from '../components/Brand'
import { useAuth } from '../hooks/useAuth'
import { apiError, ApiError } from '../api/client'
import type { Failure } from '../api/auth'

const errors: Record<Failure, string> = {
  reauth: apiError(new ApiError(401)),
  limited: 'Слишком много попыток входа. Попробуйте позже.',
  invalid: 'Неверный логин или пароль.',
  taken: 'Этот логин или адрес уже занят.',
  blocked: 'Вход отклонён. Проверьте привязку Telegram и повторите вход. При повторном отказе обратитесь к администратору.',
  denied: 'Подтверждение входа отклонено. Повторите вход.',
  expired: 'Время подтверждения истекло. Войдите заново.',
  error: 'Не удалось выполнить запрос. Попробуйте ещё раз.',
}

export default function AuthPage({ register = false }: { register?: boolean }) {
  const auth = useAuth()
  const [visible, setVisible] = useState(false)
  const [validation, setValidation] = useState('')
  const kind = auth.state.kind
  const message = auth.busy ? '' : validation || (kind === 'error' && auth.authError) || (kind in errors ? errors[kind as Failure] : '')

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (auth.busy) return
    const form = new FormData(event.currentTarget)
    const login = String(form.get('login')).trim()
    const password = String(form.get('password'))
    const displayName = String(form.get('displayName') ?? '').trim()
    if (!login || !password.trim() || (register && !displayName)) {
      setValidation('Заполните все поля. Поле не может состоять только из пробелов.')
      return
    }
    if (register && (/\s/.test(login) || login.length > 80 || displayName.length > 120 || new TextEncoder().encode(password).length > 72)) {
      setValidation('Логин без пробелов до 80 символов, имя до 120 символов, пароль до 72 байт.')
      return
    }
    setValidation('')
    if (register) auth.register({ login, password, displayName, email: String(form.get('email') ?? '').trim() })
    else auth.login({ login, password })
  }

  return (
    <main className="auth">
      <section>
        <Brand />
        <h1>{register ? 'Регистрация' : 'Вход'}</h1>
        {auth.Bot && <small>Тестовый режим · Используйте только тестовые данные</small>}
        <form onSubmit={submit} aria-busy={auth.busy}>
          <label>Логин<input required name="login" autoComplete="username" /></label>
          {register && <label>Отображаемое имя<input required name="displayName" autoComplete="nickname" /></label>}
          {register && !auth.Bot && <label>Электронная почта (необязательно)
            <input name="email" type="email" maxLength={254} autoComplete="email" />
          </label>}
          <div className="password">
            <label>Пароль
              <input required name="password" type={visible ? 'text' : 'password'}
                autoComplete={register ? 'new-password' : 'current-password'} />
            </label>
            <button type="button" onClick={() => setVisible(!visible)}
              aria-label={visible ? 'Скрыть пароль' : 'Показать пароль'}>
              {visible ? <EyeOff size={19} /> : <Eye size={19} />}
            </button>
          </div>
          {message && <p role="alert">{message}</p>}
          <button className="primary" disabled={auth.busy}>
            {auth.busy ? 'Подождите…' : register ? 'Зарегистрироваться' : 'Войти'}
          </button>
        </form>
        {!register && auth.refresh && <button disabled={auth.busy} onClick={auth.refresh}>Продолжить сохранённый сеанс</button>}
        {!auth.busy && <Link onClick={auth.reset} to={register ? '/login' : '/register'}>
          {register ? 'Вернуться ко входу' : 'Создать учётную запись'}
        </Link>}
      </section>
    </main>
  )
}
