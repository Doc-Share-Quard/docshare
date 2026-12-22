import Countdown from '../components/Countdown'
import TelegramBinding from '../components/TelegramBinding'
import Brand from '../components/Brand'
import { useAuth } from '../hooks/useAuth'

export default function VerificationPage() {
  const { state, Bot, busy, logout, binding, logoutError } = useAuth()
  return (
    <main className="auth">
      <section>
        <Brand />
        {state.kind === 'challenge' && <>
          <h1>Подтвердите вход</h1>
          <p>Откройте сообщение от бота в Telegram и выберите это число.</p>
          <strong className="number">{state.number}</strong>
          <Countdown expiresAt={state.expiresAt} />
          <p role="status">Ожидаем подтверждения…</p>
          {Bot && <Bot number={state.number} />}
        </>}
        {state.kind === 'onboarding' && <>
          <h1>Привязка Telegram</h1>
          {state.expiresAt && <p>Регистрация даёт 15 минут на привязку Telegram. Файлы будут доступны после входа.</p>}
          <TelegramBinding />
          {binding.kind === 'linked' && <p>Войдите повторно, чтобы подтвердить вход.</p>}
        </>}
        {logoutError && <p role="alert">{logoutError}</p>}
        <button disabled={busy} onClick={logout}>
          {binding.kind === 'linked' || state.kind === 'onboarding' ? 'Перейти ко входу' : 'Отменить вход'}
        </button>
      </section>
    </main>
  )
}
