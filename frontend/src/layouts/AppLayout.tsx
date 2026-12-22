import { useAuth } from '../hooks/useAuth'
import { ClipboardList, FolderClosed, LogOut, UserRound, UsersRound } from 'lucide-react'
import { NavLink, Outlet } from 'react-router'
import Brand from '../components/Brand'

const navigation = [
  { to: '/files', label: 'Файлы', icon: FolderClosed },
  { to: '/groups', label: 'Группы', icon: UsersRound },
  { to: '/profile', label: 'Профиль', icon: UserRound },
  { to: '/admin/audit', label: 'Журнал безопасности', icon: ClipboardList },
]

export default function AppLayout() {
  const { state, logout, busy, logoutError } = useAuth()
  const admin = state.kind === "session" && (state.role === 'SECURITY_ADMIN' || state.auditAllowed)
  return (
    <div className="workspace">
      <aside>
        <Brand />
        <nav aria-label="Основная навигация">
          {navigation.filter(item => admin || item.to !== '/admin/audit').map(({ to, label, icon: Icon }) => (
            <NavLink key={to} to={to}><Icon size={19} />{label}</NavLink>
          ))}
        </nav>
      </aside>
      <div>
        <header>
          Рабочее пространство
          <button disabled={busy} onClick={logout}><LogOut size={18} />Выйти</button>
        </header>
        <main>{logoutError && <p role="alert">{logoutError}</p>}<Outlet /></main>
      </div>
    </div>
  )
}
