import { dialogTrigger, useDialog } from '../hooks/useDialog'
import { useEffect, useState } from 'react'
import { UserRound, UsersRound, X } from 'lucide-react'
import { accessError, uuid, type AccessRow, type AccessService, type AccessView,
  type Grant, type Subject, type SubjectType } from '../api/access'
import type { Entry } from '../api/files'
import '../styles/access.css'

const roles = { owner: 'Владелец', viewer: 'Чтение', editor: 'Редактирование' }
const permissions = { read: 'Чтение', edit: 'Редактирование', manage: 'Управление' }

function subjectName(type: SubjectType, id: string, subjects?: Subject[]) {
  return subjects?.find(s => s.type === type && s.id === id)?.name ?? id
}

export function Permissions({ view, item, subjects, revoke, busy, ancestors }: {
  view: AccessView; ancestors?: Entry[]; item: Entry; subjects?: Subject[]; revoke: (grant: Grant) => void; busy: boolean
}) {
  function row({ relationship: r, source, inherited }: AccessRow, parent: boolean) {
    const Icon = r.subject_type === 'group' ? UsersRound : UserRound
    const { relation, subject_id, subject_type } = r
    return (
      <li key={[source, subject_type, subject_id, relation].join('/')}>
        <Icon aria-label={subject_type === 'group' ? 'Группа' : 'Пользователь'} />
        <div>{subjectName(subject_type, subject_id, subjects)}
          {parent && <small>Источник — {ancestors?.find(folder => folder.id === r.object_id)?.name ?? source}</small>}
        </div>
        <span>{roles[relation]}</span>
        {!parent && !inherited && r.object_id === item.id && r.object_type === item.type &&
          (relation === 'viewer' || relation === 'editor') &&
          <button disabled={busy} className="remove"
            onClick={dialogTrigger(() => revoke({ relation, subject_id, subject_type }))}>Отозвать</button>}
      </li>
    )
  }
  const { direct, inherited } = view.relationships
  return <>
    <h3>Прямой доступ</h3>
    <ul>{direct.map(entry => row(entry, false))}</ul>
    {!direct.some(entry => entry.relationship.relation !== 'owner') && <p>Прямых разрешений нет.</p>}
    <h3>Наследуемый доступ</h3>
    {inherited.length ? <>
      <p>Эти права действуют через родительские папки. Отозвать их можно только в папке-источнике.</p>
      <ul>{inherited.map(entry => row(entry, true))}</ul>
    </> : <p>Наследуемых разрешений нет.</p>}
    {view.userId && <div className="decisions">
      <strong>Права пользователя — {subjectName('user', view.userId, subjects)}</strong>
      {(['read', 'edit', 'manage'] as const).map(key =>
        <span key={key}>{permissions[key]} — {view.decisions[key]?.allowed ? 'да' : 'нет'}</span>)}
    </div>}
  </>
}

export function SubjectPicker({ type, subjects, value, change }: {
  type: SubjectType; subjects?: Subject[]; value: string; change: (id: string) => void
}) {
  const label = type === 'user' ? 'Пользователь' : 'Группа'
  return subjects ? (
    <select required aria-label={label} value={value} onChange={event => change(event.target.value)}>
      <option value="">Выберите {type === 'user' ? 'пользователя' : 'группу'}</option>
      {subjects.filter(s => s.type === type).map(s => <option key={s.id} value={s.id}>{s.name}</option>)}
    </select>
  ) : <input required value={value} aria-label={label + ' (UUID)'} placeholder="Введите UUID"
    onChange={event => change(event.target.value.trim())} />
}

function ConfirmRevoke({ name, grant, cancel, confirm }: {
  name: string; grant: Grant; cancel: () => void; confirm: () => void
}) {
  const ref = useDialog()
  return <dialog ref={ref} aria-labelledby="revoke-title" onCancel={event => { event.stopPropagation(); event.preventDefault(); cancel() }}>
    <h2 id="revoke-title">Отозвать прямое разрешение?</h2>
    <p>{name} · {roles[grant.relation]}</p>
    <p>Другие прямые и наследуемые права сохранятся.</p>
    <div className="file-actions">
      <button data-initial-focus onClick={cancel}>Отмена</button>
      <button className="danger" onClick={confirm}>Отозвать</button>
    </div>
  </dialog>
}

export default function AccessDialog({ item, service, subjects, close, ancestors }: {
  item: Entry; ancestors: Entry[]; service: AccessService; subjects?: Subject[]; close: () => void
}) {
  const dialog = useDialog()
  const [pending, setPending] = useState<Grant>()
  const [notice, setNotice] = useState('')
  const [view, setView] = useState<AccessView>()
  const [type, setType] = useState<SubjectType>('user')
  const [id, setId] = useState('')
  const [relation, setRelation] = useState<Grant['relation']>('viewer')
  const [query, setQuery] = useState<{ userId?: string }>({})
  const [busy, setBusy] = useState(true)
  const [error, setError] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    setBusy(true)
    setError('')
    setView(undefined)
    service.view(item, query.userId, controller.signal).then(result => {
      if (!controller.signal.aborted) setView(result)
    }).catch(reason => {
      if (!controller.signal.aborted) setError(accessError(reason))
    }).finally(() => {
      if (!controller.signal.aborted) setBusy(false)
    })
    return () => controller.abort()
  }, [item, service, query])

  async function mutate(method: 'grant' | 'revoke', grant: Grant) {
    if (busy) return
    setBusy(true)
    setNotice('')
    setError('')
    try {
      await service[method](item, grant)
      setNotice(method === 'grant' ? 'Доступ предоставлен.' : 'Прямое разрешение отозвано.')
      setQuery({ ...query })
    } catch (reason) {
      setError(accessError(reason))
      setBusy(false)
    }
  }

  return (
    <dialog className="access" ref={dialog} aria-labelledby="access-title" onCancel={event => { if (busy && view) event.preventDefault(); else close() }}>
      <div className="files-heading">
        <h2 id="access-title">Управление доступом</h2>
        <button disabled={busy && !!view} aria-label="Закрыть" onClick={close}><X /></button>
      </div>
      <p>{item.name}</p>
      {busy && <p role="status">{view ? 'Изменяем доступ…' : 'Загружаем права…'}</p>}
      {error && <p role="alert">{error} <button disabled={busy} onClick={() => { setNotice(''); setQuery({ ...query }) }}>Обновить список</button></p>}
      {notice && !busy && !error && <p role="status">{notice}</p>}
      {pending && <ConfirmRevoke grant={pending} name={subjectName(pending.subject_type, pending.subject_id, subjects)}
        cancel={() => setPending(undefined)} confirm={() => { setPending(undefined); mutate('revoke', pending) }} />}
      {view && <>
        <h3>Предоставить доступ</h3>
        <form onSubmit={event => {
          event.preventDefault()
          if (uuid.test(id)) mutate('grant', { subject_type: type, subject_id: id, relation })
        }}>
          <fieldset disabled={busy}>
            <select aria-label="Тип получателя" value={type} onChange={event => {
              setType(event.target.value as SubjectType)
              setId('')
            }}>
              <option value="user">Пользователь</option><option value="group">Группа</option>
            </select>
            <SubjectPicker type={type} value={id} subjects={subjects} change={setId} />
            <select aria-label="Уровень доступа" value={relation}
              onChange={event => setRelation(event.target.value as Grant['relation'])}>
              <option value="viewer">Чтение</option><option value="editor">Редактирование</option>
            </select>
            {id && !uuid.test(id) && <p role="alert">Введите корректный UUID.</p>}
            <div className="file-actions">
              {type === 'user' && <button type="button" disabled={!uuid.test(id)}
                onClick={() => { setNotice(''); setQuery({ userId: id }) }}>Проверить права</button>}
              <button className="primary" disabled={!uuid.test(id)}>Предоставить доступ</button>
            </div>
          </fieldset>
        </form>
        <Permissions ancestors={ancestors} view={view} item={item} subjects={subjects} busy={busy} revoke={setPending} />
      </>}
    </dialog>
  )
}
