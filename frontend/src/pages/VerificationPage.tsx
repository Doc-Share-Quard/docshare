import { useEffect, useState } from 'react'
import Brand from '../components/Brand'
import { useAuth } from '../hooks/useAuth'

function Countdown({ expiresAt }: { expiresAt: number }) {
  const [now, setNow] = useState(Date.now)
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [])
  const seconds = Math.max(0, Math.ceil((expiresAt - now) / 1000))
  return <p role="timer">Осталось {Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}</p>
}

export default function VerificationPage() {
  const { state, Bot, busy, logout, link } = useAuth()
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
          <p>Telegram не привязан. Привяжите аккаунт и войдите повторно для подтверждения.</p>
          <button className="primary" disabled={busy} onClick={link}>
            {import.meta.env.DEV && Bot ? 'Имитировать привязку Telegram' : 'Привязать Telegram'}
          </button>
        </>}
        <button disabled={busy} onClick={logout}>Отменить вход</button>
      </section>
    </main>
  )
}
