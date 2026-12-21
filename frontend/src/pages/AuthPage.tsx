import { Link } from 'react-router'
import Brand from '../components/Brand'

const titles = {
  login: 'Вход',
  register: 'Регистрация',
  challenge: 'Подтверждение входа',
}

export default function AuthPage({ mode }: { mode: keyof typeof titles }) {
  return (
    <main className="auth">
      <section>
        <Brand />
        <h1>{titles[mode]}</h1>
        <p>Авторизация пока не подключена.</p>
        {mode === 'login'
          ? <Link to="/register">Регистрация</Link>
          : <Link to="/login">Ко входу</Link>}
        <Link to="/files">Открыть рабочее пространство</Link>
      </section>
    </main>
  )
}
