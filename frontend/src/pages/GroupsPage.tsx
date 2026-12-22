import { dialogTrigger, useDialog } from '../hooks/useDialog'
import { useState } from 'react'
import { Pencil, Plus, Search, UserMinus, UserPlus, UsersRound } from 'lucide-react'
import { type Subject, uuid } from '../api/access'
import { groupError, javaGroups, type Group, type GroupsService } from '../api/groups'
import { SubjectPicker } from '../components/AccessDialog'
import { useAuth } from '../hooks/useAuth'
import '../styles/files.css'
import '../styles/groups.css'

const mocks = import.meta.env.DEV && import.meta.env.VITE_MOCK_FILES === 'true'
  ? await import('../mocks/groups') : undefined

const actions = {
  create: 'Создать группу',
  rename: 'Переименовать группу',
  add: 'Добавить участника',
  remove: 'Исключить участника',
}
type Action = keyof typeof actions
type Operation = { action: Action; member?: Subject }

function GroupDialog({ operation, group, candidates, service, close, done }: {
  operation: Operation
  group?: Group
  candidates?: Subject[]
  service: GroupsService
  close: () => void
  done: (message: string, group?: Group) => void
}) {
  const { action, member } = operation
  const naming = action === 'create' || action === 'rename'
  const [value, setValue] = useState(action === 'rename' ? group?.name ?? '' : member?.id ?? '')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const ref = useDialog()

  async function submit() {
    setBusy(true)
    setError('')
    try {
      if (action === 'create') return done('Группа создана.', await service.create(value))
      if (!group) return
      if (action === 'rename') return done('Название изменено.', await service.rename(group.id, value))
      if (action === 'add') {
        await service.addMember(group.id, value)
        done('Участник добавлен.')
      } else {
        await service.removeMember(group.id, value)
        done('Участник исключён.')
      }
    } catch (reason) {
      setError(groupError(reason))
      setBusy(false)
    }
  }

  return (
    <dialog ref={ref} aria-labelledby="group-title" onCancel={event => {
      event.preventDefault()
      if (!busy) close()
    }}>
      <form onSubmit={event => { event.preventDefault(); if (!busy) submit() }}>
        <h2 id="group-title">{actions[action]}</h2>
        {action !== 'create' && <p>Группа «{group?.name || group?.id}»</p>}
        {naming ? <label>Название группы
          <input required data-initial-focus maxLength={120} disabled={busy} value={value}
            onChange={event => setValue(event.target.value)} />
        </label> : member ? <strong>{member.name}</strong> :
          <fieldset disabled={busy}>
            <SubjectPicker type="user" subjects={candidates} value={value} change={setValue} />
            {value && !uuid.test(value) && <p role="alert">Введите корректный UUID пользователя.</p>}
          </fieldset>}
        {action === 'remove' && <p>После исключения пользователь потеряет доступ, полученный через эту группу. Остальные разрешения сохранятся.</p>}
        {error && <p role="alert">{error}</p>}
        <div className="file-actions">
          <button type="button" disabled={busy} onClick={close}>Отмена</button>
          <button className={action === 'remove' ? 'danger' : 'primary'}
            disabled={busy || (naming ? !value.trim() : !uuid.test(value))}>
            {busy ? 'Сохраняем…' : actions[action]}
          </button>
        </div>
      </form>
    </dialog>
  )
}

function Filter({ label, value, change }: { label: string; value: string; change: (text: string) => void }) {
  return <label className="file-search"><Search /><input type="search" aria-label={label}
    placeholder={label} value={value} onChange={event => change(event.target.value)} /></label>
}

function matches(item: Group, query: string) {
  return item.name.toLowerCase().includes(query.trim().toLowerCase())
}

export default function GroupsPage() {
  const { state } = useAuth()
  const directory = mocks?.mockGroups(state)
  const groups = directory?.subjects.filter(s => s.type === 'group') ?? []
  const [selected, setSelected] = useState<Group>()
  const [groupQuery, setGroupQuery] = useState('')
  const [memberQuery, setMemberQuery] = useState('')
  const [operation, setOperation] = useState<Operation>()
  const [message, setMessage] = useState('')
  const current = selected ?? groups[0]
  const users = directory?.subjects.filter(s => s.type === 'user')
  const members = users?.filter(user => current && directory?.hasMember(current.id, user.id)) ?? []
  const candidates = users?.filter(user => !members.includes(user))
  const visible = groups.filter(group => matches(group, groupQuery))
  const shown = members.filter(user => matches(user, memberQuery))

  function open(operation: Operation) {
    setMessage('')
    setOperation(operation)
  }

  function select(group: Group) {
    setSelected(group)
    setMemberQuery('')
    setMessage('')
  }

  return (
    <div className="files groups">
      <div className="files-heading">
        <h1>Группы</h1>
        <button className="primary" onClick={dialogTrigger(() => open({ action: 'create' }))}><Plus />Создать группу</button>
      </div>
      {message && <p role="status">{message}</p>}
      <div className="group-columns">
        <div className="group-panel">
          {directory ? <>
            <Filter label="Поиск групп" value={groupQuery} change={setGroupQuery} />
            {visible.map(group => <button key={group.id} aria-pressed={group.id === current?.id}
              onClick={() => select(group)}><UsersRound />{group.name}</button>)}
            {!visible.length && <p>{groups.length ? 'Группы не найдены.' : 'Групп пока нет.'}</p>}
          </> : <>
            <h2>Открыть по UUID</h2>
            <p>Сервер пока не возвращает списки групп, участников и пользователей. Для изменений нужны их UUID.</p>
            <input aria-label="UUID группы" placeholder="UUID группы" value={groupQuery}
              onChange={event => setGroupQuery(event.target.value.trim())} />
            {groupQuery && !uuid.test(groupQuery) && <p role="alert">Проверьте UUID группы.</p>}
            <button disabled={!uuid.test(groupQuery)} onClick={() => select({ id: groupQuery, name: '' })}>
              Выбрать группу
            </button>
          </>}
        </div>
        <div className="group-panel">
          {current ? <>
            <div className="files-heading">
              <h2>{current.name || 'Выбранная группа'}</h2>
              <button onClick={dialogTrigger(() => open({ action: 'rename' }))}><Pencil />Переименовать</button>
            </div>
            <small>UUID группы — {current.id}</small>
            <div className="files-heading">
              <h3>Участники{directory && ' · ' + members.length}</h3>
              <button disabled={candidates?.length === 0} onClick={dialogTrigger(() => open({ action: 'add' }))}>
                <UserPlus />Добавить участника
              </button>
            </div>
            {directory ? <>
              {members.length > 0 && <Filter label="Поиск участников" value={memberQuery} change={setMemberQuery} />}
              {shown.map(user => <div className="member-row" key={user.id}>
                {user.name}
                <button className="remove" aria-label={'Исключить участника — ' + user.name}
                  onClick={dialogTrigger(() => open({ action: 'remove', member: user }))}><UserMinus />Исключить</button>
              </div>)}
              {!shown.length && <p>{members.length ? 'Участники не найдены.' : 'В группе пока нет участников.'}</p>}
              {!candidates?.length && <p>Все доступные пользователи уже в группе.</p>}
            </> : <button className="remove" onClick={dialogTrigger(() => open({ action: 'remove' }))}>
              <UserMinus />Исключить по UUID
            </button>}
          </> : <p>Выберите или создайте группу.</p>}
        </div>
      </div>
      {operation && <GroupDialog operation={operation} group={current} candidates={candidates}
        service={directory?.service ?? javaGroups} close={() => setOperation(undefined)}
        done={(notice, group) => {
          if (group) {
            select(group)
            setGroupQuery('')
          }
          setMemberQuery('')
          setMessage(notice)
          setOperation(undefined)
        }} />}
    </div>
  )
}
