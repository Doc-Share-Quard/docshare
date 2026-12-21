import { FileQuestion } from 'lucide-react'
import { Link } from 'react-router'
import Placeholder from '../components/Placeholder'

export function NotFoundPage() {
  return (
    <Placeholder title="Страница не найдена" icon={FileQuestion}>
      <Link to="/files">Ко всем файлам</Link>
    </Placeholder>
  )
}
