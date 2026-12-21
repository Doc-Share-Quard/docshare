import { FolderOpen } from 'lucide-react'
import { Link, useParams } from 'react-router'
import Placeholder from '../components/Placeholder'

export default function FilesPage() {
  const { folderId } = useParams()
  return (
    <Placeholder title={folderId ? 'Папка' : 'Файлы'} icon={FolderOpen}>
      {folderId && <strong>Идентификатор папки — {folderId}</strong>}
      <p>Здесь появятся документы и папки.</p>
      {folderId && <Link to="/files">Ко всем файлам</Link>}
    </Placeholder>
  )
}
