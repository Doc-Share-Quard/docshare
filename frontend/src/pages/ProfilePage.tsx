import { LogOut, Monitor, Send } from 'lucide-react'
import TelegramBinding from '../components/TelegramBinding'
import { useAuth } from '../hooks/useAuth'
import '../styles/profile.css'

function date(timestamp: number) {
  return new Date(timestamp).toLocaleString('ru-RU', { dateStyle: 'long', timeStyle: 'short' })
}

export default function ProfilePage() {
  const { state, profile, profileError, retryProfile, busy, logout, refresh } = useAuth()
  if (state.kind !== 'session') return null
  return (
    <div className="profile">
      <h1>Профиль</h1>
      {state.role === null ? <section>
        <h2><Monitor size={21} />Текущий сеанс</h2>
        <p>Вход выполнен. Данные профиля, роль и статус Telegram пока недоступны.</p>
        {refresh && <button disabled={busy} onClick={refresh}>Обновить сеанс</button>}
        <button disabled={busy} onClick={logout}><LogOut size={18} />Завершить текущий сеанс</button>
      </section> : profileError ? <section>
        <p role="alert">{typeof profileError === 'string' ? profileError : 'Не удалось загрузить профиль.'}</p>
        <button onClick={retryProfile} disabled={busy}>Повторить</button>
      </section> : !profile ? <section role="status">Загружаем профиль…</section> : <>
        <section className="identity">
          <div className="avatar" aria-hidden="true">
            {profile.displayName.trim().split(/\s+/).slice(0, 2).map(word => word[0]).join('').toUpperCase()}
          </div>
          <div>
            <h2>{profile.displayName}</h2>
            <p>Логин — {profile.login}</p>
            <p>{state.role === 'SECURITY_ADMIN' ? 'Администратор безопасности' : 'Пользователь'}</p>
          </div>
        </section>
        <div className="profile-cards">
          <section>
            <h2><Send size={21} />Telegram</h2>
            <TelegramBinding />
          </section>
          <section>
            <h2><Monitor size={21} />Текущий сеанс</h2>
            <p>Начало сеанса — {date(profile.startedAt)}</p>
            {profile.lastLogin !== undefined && <p>Предыдущий вход — {date(profile.lastLogin)}</p>}
            <button disabled={busy} onClick={logout}><LogOut size={18} />Завершить текущий сеанс</button>
          </section>
        </div>
      </>}
    </div>
  )
}
