import { dialogTrigger, useDialog } from '../hooks/useDialog'
import { useEffect, useState } from 'react'
import { ChevronLeft, ChevronRight, RefreshCw, X } from 'lucide-react'
import { auditError, javaAudit, type AuditQuery, type SecurityEvent } from '../api/audit'
import { uuid } from '../api/access'
import '../styles/audit.css'

const mock = import.meta.env.DEV && import.meta.env.VITE_MOCK_AUTH === 'true'
  ? await import('../mocks/audit') : undefined
const service = mock?.service ?? javaAudit
const labels: Record<string, string> = mock?.labels ?? {
  REGISTRATION: 'Регистрация', LOGIN: 'Вход', LOGIN_RISK: 'Оценка риска', LOGIN_BLOCKED: 'Блокировка входа',
  TELEGRAM_BIND: 'Привязка Telegram', TELEGRAM_NOTIFICATION: 'Уведомление Telegram',
  CHALLENGE: 'Подтверждение входа', LOGOUT: 'Выход', REFRESH_REUSE: 'Повторное использование refresh',
  ACCESS_GRANTED: 'Выдача доступа', ACCESS_REVOKED: 'Отзыв доступа', ACCESS_DENIED: 'Отказ в доступе',
  MEMBER_ADDED: 'Добавление участника', MEMBER_REMOVED: 'Исключение участника',
}
const results: Record<string, [string, string]> = {
  ALLOW: ['Разрешено', 'success'], BLOCK: ['Блокировка', 'blocked'], CHALLENGE: ['Подтверждение', 'neutral'],
  PENDING: ['Ожидание', 'neutral'], CONFIRMED: ['Подтверждено', 'success'], REJECTED: ['Отклонено', 'denied'],
  RATE_LIMITED: ['Лимит попыток', 'blocked'], CONSUMED: ['Использовано', 'success'],
  FOREIGN: ['Чужой аккаунт', 'denied'], REPLAY: ['Повтор', 'denied'],
  SUCCESS: ['Успешно', 'success'], ALLOWED: ['Разрешено', 'success'],
  DENIED: ['Отказ', 'denied'], FAILED: ['Ошибка', 'denied'], FAILURE: ['Ошибка', 'denied'],
  BLOCKED: ['Блокировка', 'blocked'], EXPIRED: ['Срок истёк', 'denied'],
}
const targets: Record<string, string> = {
  document: 'Документ', folder: 'Папка', group: 'Группа', user: 'Пользователь',
}

// Показываем только короткие символьные коды и UUID, без произвольного текста ответа.
function code(value: string) {
  return typeof value === 'string' && /^[a-z][a-z0-9_-]{0,31}([.:][a-z][a-z0-9_-]{0,24})?$/i.test(value)
    && !/(password|secret|token|jwt|otp|bearer|^eyJ)/i.test(value) ? value : '—'
}
function identifier(value: string | null) {
  return value && uuid.test(value) ? value : '—'
}
function actor(id: string | null) {
  return id && mock?.actorName(id) || identifier(id)
}
function target(event: SecurityEvent) {
  const name = code(event.targetType ?? '').toLowerCase()
  return Object.hasOwn(targets, name) ? targets[name] : name
}
function title(value: string) {
  return Object.hasOwn(labels, value) ? labels[value] : code(value)
}
function Outcome({ value }: { value: string }) {
  const key = code(value).toUpperCase()
  const [text, style] = Object.hasOwn(results, key) ? results[key] : [code(value), 'neutral']
  return <span className={'audit-result ' + style}>{text}</span>
}
function time(value: string) {
  return Number.isFinite(Date.parse(value)) ? new Date(value).toLocaleString('ru-RU') : '—'
}
function risk(event: SecurityEvent) {
  return Number.isInteger(event.riskScore) ? event.riskScore : '—'
}
function reasons(event: SecurityEvent) {
  return Array.isArray(event.reasonCodes) && event.reasonCodes.length ? event.reasonCodes.map(code).join(', ') : '—'
}

export function EventDetails({ event }: { event: SecurityEvent }) {
  return <dl>
    <dt>Событие</dt><dd>{title(event.type)}</dd>
    <dt>Код события</dt><dd>{code(event.type)}</dd>
    <dt>Дата и время</dt><dd>{time(event.createdAt)}</dd>
    <dt>Пользователь</dt><dd>{actor(event.actorId)}</dd>
    <dt>Объект</dt><dd>{target(event)} {identifier(event.targetId)}</dd>
    <dt>Результат</dt><dd><Outcome value={event.outcome} /></dd>
    <dt>Оценка риска</dt><dd>{risk(event)}</dd>
    <dt>Коды причин</dt><dd>{reasons(event)}</dd>
    <dt>ID события</dt><dd>{identifier(event.id)}</dd>
  </dl>
}

function DetailsDialog({ event, close }: { event: SecurityEvent; close: () => void }) {
  const ref = useDialog()
  return <dialog ref={ref} aria-labelledby="audit-title" onCancel={close}>
    <div className="audit-bar">
      <h2 id="audit-title">Подробности события</h2>
      <button onClick={close} aria-label="Закрыть"><X /></button>
    </div>
    <EventDetails event={event} />
  </dialog>
}

export function period(from: string, through: string) {
  const end = through ? new Date(through + 'T00:00:00') : undefined
  if (end) end.setDate(end.getDate() + 1)
  return {
    from: from ? new Date(from + 'T00:00:00').toISOString() : undefined,
    before: end?.toISOString(),
  }
}

const initial = { offset: 0, size: 50 }
type Page = Omit<AuditQuery, 'limit' | 'offset'> & typeof initial

export default function AuditPage() {
  const [page, setPage] = useState<Page>(initial)
  const [rows, setRows] = useState<SecurityEvent[]>()
  const [error, setError] = useState('')
  const [details, setDetails] = useState<SecurityEvent>()
  const [from, setFrom] = useState('')
  const [through, setThrough] = useState('')
  const [types, setTypes] = useState(Object.keys(labels))
  const { offset, size } = page

  function load(next: Page) {
    setRows(undefined)
    setDetails(undefined)
    setError('')
    setPage({ ...next })
  }

  useEffect(() => {
    const controller = new AbortController()
    const { size, ...filters } = page
    service.list({ ...filters, limit: size + 1 }, controller.signal).then(events => {
      if (controller.signal.aborted) return
      if (!Array.isArray(events) || events.some(event => !event || !uuid.test(event.id) ||
        typeof event.createdAt !== 'string' || !Array.isArray(event.reasonCodes))) throw new Error()
      const observed = events.map(event => code(event.type)).filter(type => type !== '—')
      setTypes(previous => [...new Set([...previous, ...observed])])
      setRows(events)
    }).catch(reason => {
      if (!controller.signal.aborted) setError(auditError(reason))
    })
    return () => controller.abort()
  }, [page])

  return <div className="audit">
    <div className="audit-bar">
      <h1>Журнал безопасности</h1>
      <button onClick={() => load(page)} disabled={!rows && !error}><RefreshCw size={17} />Обновить</button>
    </div>
    <form onSubmit={event => {
      event.preventDefault()
      const fields = new FormData(event.currentTarget)
      load({ offset: 0, size: Number(fields.get('size')), type: String(fields.get('type')).trim(), ...period(from, through) })
    }} onReset={() => { setFrom(''); setThrough(''); load(initial) }}>
      <label>Тип события
        {mock ? <select name="type">
          <option value="">Все события</option>
          {types.map(type => <option key={type} value={type}>{title(type)}</option>)}
        </select> : <>
          <input name="type" list="event-types" placeholder="Все события" maxLength={64} />
          <datalist id="event-types">{types.map(type => <option key={type} value={type} />)}</datalist>
        </>}
      </label>
      <label>С<input type="date" value={from} max={through || undefined} onChange={e => setFrom(e.target.value)} /></label>
      <label>По включительно<input type="date" value={through} min={from || undefined} onChange={e => setThrough(e.target.value)} /></label>
      <label>На странице<select name="size" defaultValue="50">
        {[10, 25, 50].map(n => <option key={n}>{n}</option>)}
      </select></label>
      <button className="primary">Применить</button>
      <button type="reset">Сбросить</button>
    </form>
    {error ? <section role="alert">{error}</section> : !rows ? <section role="status">Загружаем события…</section> : <>
      {!rows.length ? <section>За выбранный период событий нет.</section> :
        <div className="audit-scroll" tabIndex={0} role="region" aria-label="Прокручиваемая таблица событий">
          <table aria-label="События безопасности">
            <thead><tr><th>Дата и время</th><th>Событие</th><th>Пользователь</th>
              <th>Объект</th><th>Результат</th><th>Риск</th></tr></thead>
            <tbody>{rows.slice(0, size).map(event => (
              <tr key={event.id}>
                <td>{time(event.createdAt)}</td>
                <td><button onClick={dialogTrigger(() => setDetails(event))}>{title(event.type)}</button></td>
                <td>{actor(event.actorId)}</td>
                <td>{target(event)}{event.targetId && <small>{identifier(event.targetId)}</small>}</td>
                <td><Outcome value={event.outcome} /></td>
                <td>{risk(event)}{event.reasonCodes?.length > 0 && <small>{reasons(event)}</small>}</td>
              </tr>
            ))}</tbody>
          </table>
        </div>}
      <div className="audit-bar">
        <button disabled={!offset} onClick={() => load({ ...page, offset: offset - size })}><ChevronLeft />Назад</button>
        <span>Страница {offset / size + 1}</span>
        <button disabled={rows.length <= size} onClick={() => load({ ...page, offset: offset + size })}>Далее<ChevronRight /></button>
      </div>
    </>}
    {details && <DetailsDialog event={details} close={() => setDetails(undefined)} />}
  </div>
}
