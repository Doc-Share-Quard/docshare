import { ClipboardList, FolderClosed, LogIn, UserRound, UsersRound } from 'lucide-react'
import { Link, NavLink, Outlet } from 'react-router'
import Brand from '../components/Brand'

const navigation = [
  { to: '/files', label: 'Файлы', icon: FolderClosed },
  { to: '/groups', label: 'Группы', icon: UsersRound },
  { to: '/profile', label: 'Профиль', icon: UserRound },
  { to: '/admin/audit', label: 'Журнал аудита', icon: ClipboardList },
]

export default function AppLayout() {
  return (
    <div className="workspace">
      <aside>
        <Brand />
        <nav aria-label="Основная навигация">
          {navigation.map(({ to, label, icon: Icon }) => (
            <NavLink key={to} to={to}><Icon size={19} />{label}</NavLink>
          ))}
        </nav>
      </aside>
      <div>
        <header>
          Рабочее пространство
          <Link to="/login"><LogIn size={18} />Войти</Link>
        </header>
        <main><Outlet /></main>
      </div>
    </div>
  )
}
