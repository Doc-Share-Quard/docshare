import { dialogTrigger } from '../hooks/useDialog'
import { useEffect, useRef, useState } from 'react'
import { Link, useLocation, useParams } from 'react-router'
import { ArrowLeft, ChevronRight, Download, Ellipsis, FileImage, FileText, Folder, FolderOpen,
  FolderPlus, Pencil, UsersRound, Search, Trash2, Upload } from 'lucide-react'
import { fileError, javaFiles, type Entry, type FilesService } from '../api/files'
import { useAuth } from '../hooks/useAuth'
import FileDialog, { type Action } from '../components/FileDialog'
import '../styles/files.css'
import AccessDialog from '../components/AccessDialog'
import { javaAccess, type AccessService, type Subject } from '../api/access'

const mocks = import.meta.env.DEV && import.meta.env.VITE_MOCK_FILES === 'true'
  ? await import('../mocks/files') : undefined

export default function FilesPage() {
  const { state } = useAuth()
  const mock = mocks?.mockFiles(state)
  const { folderId } = useParams()
  return <Directory key={folderId ?? '/'} folderId={folderId} service={mock ?? javaFiles}
    access={mock?.access ?? javaAccess} subjects={mock?.subjects} />
}

function Directory({ folderId, service, access, subjects }: {
  folderId?: string; service: FilesService; access: AccessService; subjects?: Subject[]
}) {
  const location = useLocation()
  const trail: Entry[] = folderId ? location.state?.trail ?? [{ id: folderId, name: 'Текущая папка', type: 'folder' }] : []
  const [folder, setFolder] = useState('')
  const [items, setItems] = useState<Entry[]>([])
  const [query, setQuery] = useState('')
  const [revision, setRevision] = useState(0)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [action, setAction] = useState<Action>()
  const [sharing, setSharing] = useState<Entry>()
  const [menu, setMenu] = useState('')
  const [notice, setNotice] = useState('')
  const downloadRequest = useRef<AbortController | null>(null)
  useEffect(() => () => downloadRequest.current?.abort(), [])
  const picker = useRef<HTMLInputElement>(null)

  useEffect(() => {
    const controller = new AbortController()
    const { signal } = controller
    async function load() {
      setLoading(true)
      setError('')
      setFolder('')
      try {
        const id = folderId ?? (await service.root(signal)).id
        if (signal.aborted) return
        const entries = await service.children(id, signal)
        if (!signal.aborted) {
          setItems(entries)
          setFolder(id)
        }
      } catch (reason) {
        if (!signal.aborted) setError(fileError(reason))
      } finally {
        if (!signal.aborted) setLoading(false)
      }
    }
    load()
    return () => controller.abort()
  }, [folderId, service, revision])

  useEffect(() => {
    if (!menu) return
    function outside(event: Event) {
      if (!(event.target as Element).closest('.object-menu')) setMenu('')
    }
    function escape(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        document.querySelector<HTMLButtonElement>('.object-menu [aria-expanded="true"]')?.focus()
        setMenu('')
      }
    }
    document.addEventListener('pointerdown', outside)
    document.addEventListener('keydown', escape)
    return () => {
      document.removeEventListener('pointerdown', outside)
      document.removeEventListener('keydown', escape)
    }
  }, [menu])

  function show(next?: Action) {
    setError('')
    setMenu('')
    setNotice('')
    setAction(next)
  }

  async function run(operation: () => Promise<unknown>, refresh = true) {
    if (busy) return
    setBusy(true)
    setNotice('')
    setMenu('')
    setError('')
    try {
      await operation()
      setAction(undefined)
      if (refresh) {
        setNotice(action?.kind === 'create' ? 'Папка создана.' : action?.kind === 'remove' ?
          'Объект удалён.' : action?.kind === 'rename' ? 'Документ переименован.' : 'Файл загружен.')
        setQuery('')
        setRevision(value => value + 1)
      }
    } catch (reason) {
      setError(fileError(reason, !action))
    } finally {
      setBusy(false)
    }
  }

  function download(item: Entry) {
    run(async () => {
      const controller = new AbortController()
      downloadRequest.current = controller
      const blob = await service.download(item.id, controller.signal)
      if (controller.signal.aborted) return
      const url = URL.createObjectURL(blob)
      const anchor = document.createElement('a')
      anchor.href = url
      anchor.download = item.name
      anchor.click()
      setTimeout(() => URL.revokeObjectURL(url), 0)
    }, false)
  }

  function crumb(depth: number) {
    return {
      to: depth ? '/files/' + trail[depth - 1].id : '/files',
      state: { trail: trail.slice(0, depth) },
    }
  }
  const visible = items.filter(item => item.name.toLowerCase().includes(query.trim().toLowerCase()))
    .sort((a, b) => a.type === b.type ? a.name.localeCompare(b.name, 'ru') : a.type === 'folder' ? -1 : 1)
  const disabled = !folder || busy || loading

  return (
    <div className="files">
      <div className="files-heading">
        <h1>Файлы</h1>
        <div className="file-actions">
          <button disabled={disabled} onClick={dialogTrigger(() => show({ kind: 'create' }))}><FolderPlus />Создать папку</button>
          <button className="primary" disabled={disabled} onClick={() => picker.current?.click()}><Upload />Загрузить файл</button>
          <input hidden ref={picker} type="file" accept=".pdf,.png,.jpeg,.jpg" onChange={event => {
            const file = event.target.files?.[0]
            event.target.value = ''
            if (file) run(() => service.upload(folder, file))
          }} />
        </div>
      </div>
      <p className="formats">PDF, PNG, JPEG · до 25 МиБ</p>
      <div className="files-tools">
        <nav className="crumbs" aria-label="Путь к папке">
          {trail.length > 0 && <Link {...crumb(trail.length - 1)} aria-label="На уровень выше"><ArrowLeft /></Link>}
          <Link {...crumb(0)}>Мои файлы</Link>
          {trail.map((item, index) => <span key={item.id}><ChevronRight />
            {index === trail.length - 1 ? item.name : <Link {...crumb(index + 1)}>{item.name}</Link>}
          </span>)}
        </nav>
        <label className="file-search"><Search /><input type="search" aria-label="Поиск по имени"
          placeholder="Поиск в папке" value={query} onChange={event => setQuery(event.target.value)} /></label>
      </div>
      {error && !action && <p role="alert">{error}
        {!folder && <button onClick={() => { setError(''); setLoading(true); setRevision(value => value + 1) }}>Повторить</button>}</p>}
      {notice && !busy && !loading && !error && <p role="status">{notice}</p>}
      {busy && !action && <p role="status">Выполняем операцию…</p>}
      {loading ? <section role="status">Загружаем файлы…</section> : folder && (
        visible.length === 0 ? <section><FolderOpen /><p>{items.length ? 'Ничего не найдено' : 'Папка пуста'}</p></section> :
        <table aria-label="Содержимое папки">
          <thead><tr><th>Название</th><th>Тип</th><th aria-label="Действия" /></tr></thead>
          <tbody>{visible.map(item => {
            const directory = item.type === 'folder'
            const Icon = directory ? Folder : /\.jpe?g$|\.png$/i.test(item.name) ? FileImage : FileText
            return (
              <tr key={item.id} onContextMenu={event => {
                if (!disabled) {
                  event.preventDefault()
                  event.currentTarget.querySelector<HTMLButtonElement>('.object-menu > button')?.focus()
                  setMenu(item.id)
                }
              }}>
                <td>{directory
                  ? <Link to={'/files/' + item.id} state={{ trail: [...trail, item] }}><Icon />{item.name}</Link>
                  : <button disabled={busy} onClick={() => download(item)}><Icon />{item.name}</button>}</td>
                <td>{directory ? 'Папка' : 'Документ'}</td>
                <td className="object-menu">
                  <button disabled={busy} aria-label={'Действия для ' + item.name} aria-expanded={menu === item.id}
                    onClick={() => setMenu(menu === item.id ? '' : item.id)}><Ellipsis /></button>
                  {menu === item.id && <div onClickCapture={event => {
                    event.currentTarget.parentElement?.querySelector('button')?.focus()
                  }}>
                    {!directory && <>
                      <button onClick={() => download(item)}><Download />Скачать</button>
                      <button onClick={() => show({ kind: 'rename', item })}><Pencil />Переименовать</button>
                    </>}
                    <button onClick={() => { setMenu(''); setSharing(item) }}><UsersRound />Управление доступом</button>
                    <button className="remove" onClick={() => show({ kind: 'remove', item })}><Trash2 />Удалить</button>
                  </div>}
                </td>
              </tr>
            )
          })}</tbody>
        </table>
      )}
      {sharing && <AccessDialog item={sharing} ancestors={trail} service={access} subjects={subjects} close={() => setSharing(undefined)} />}
      {action && <FileDialog action={action} busy={busy} error={error} close={() => show()}
        submit={name => run(() => {
          if (action.kind === 'create') return service.create(folder, name)
          if (action.kind === 'rename') return service.rename(action.item.id, name)
          return service.remove(action.item)
        })} />}
    </div>
  )
}
