import { useEffect, useRef, useState } from 'react'
import type { Entry } from '../api/files'

export type Action = { kind: 'create' } | { kind: 'rename' | 'remove'; item: Entry }

export default function FileDialog({ action, busy, error, close, submit }: {
  action: Action
  busy: boolean
  error: string
  close: () => void
  submit: (name: string) => void
}) {
  const ref = useRef<HTMLDialogElement>(null)
  const [name, setName] = useState(action.kind === 'rename' ? action.item.name : '')
  useEffect(() => {
    const dialog = ref.current!
    dialog.showModal()
    return () => dialog.close()
  }, [])
  const removing = action.kind === 'remove'
  return (
    <dialog ref={ref} aria-labelledby="dialog-title" onCancel={event => {
      event.preventDefault()
      if (!busy) close()
    }}>
      <form onSubmit={event => { event.preventDefault(); submit(name.trim()) }}>
        <h2 id="dialog-title">{removing ? 'Подтвердите удаление' :
          action.kind === 'create' ? 'Новая папка' : 'Переименовать документ'}</h2>
        {removing ? <p>Удалить {action.item.type === 'folder' ? 'папку' : 'документ'} «{action.item.name}»?</p>
          : <label>Название<input autoFocus required value={name} disabled={busy}
              onChange={event => setName(event.target.value)} /></label>}
        {error && <p role="alert">{error}</p>}
        <div className="file-actions">
          <button type="button" disabled={busy} onClick={close}>Отмена</button>
          <button className={removing ? 'danger' : 'primary'} disabled={busy || (!removing && !name.trim())}>
            {busy ? 'Подождите…' : removing ? 'Удалить' : action.kind === 'create' ? 'Создать' : 'Сохранить'}
          </button>
        </div>
      </form>
    </dialog>
  )
}
