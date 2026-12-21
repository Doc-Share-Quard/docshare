import { ClipboardList, FileQuestion, UserRound } from 'lucide-react'
import { Link } from 'react-router'
import Placeholder from '../components/Placeholder'

export function ProfilePage() {
  return (
    <Placeholder title="Профиль" icon={UserRound}>
      <p>Здесь появятся данные учётной записи и настройки безопасности.</p>
    </Placeholder>
  )
}

export function AuditPage() {
  return (
    <Placeholder title="Журнал аудита" icon={ClipboardList}>
      <p>Здесь появится история событий безопасности.</p>
    </Placeholder>
  )
}

export function NotFoundPage() {
  return (
    <Placeholder title="Страница не найдена" icon={FileQuestion}>
      <Link to="/files">Ко всем файлам</Link>
    </Placeholder>
  )
}
