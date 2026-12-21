import type { SecurityEvent } from '../api/audit'

// Демонстрационные коды. Java-контракт не определяет перечисление типов.
export const labels = {
  REGISTER: 'Регистрация',
  LOGIN: 'Успешный вход',
  LOGIN_FAILED: 'Неудачный вход',
  RISK: 'Оценка риска',
  CHALLENGE: 'Запрос подтверждения в Telegram',
  CHALLENGE_RESULT: 'Результат подтверждения в Telegram',
  BLOCKED: 'Блокировка входа',
  TELEGRAM_LINK: 'Привязка Telegram',
  GRANT: 'Выдача доступа',
  REVOKE: 'Отзыв доступа',
  MEMBER_ADD: 'Добавление участника',
  MEMBER_REMOVE: 'Исключение участника',
  GROUP_CREATE: 'Создание группы',
  GROUP_RENAME: 'Переименование группы',
  DENIED: 'Отказ в доступе',
}
type Code = keyof typeof labels
const actors = new Map<string, string>([['user', '00000000-0000-4000-8000-000000000001']])
const known = new Set(['user', 'admin', 'telegram', 'blocked', 'unlinked', 'offline'])
export function actorName(id: string) {
  for (const [login, key] of actors) if (key === id && known.has(login)) return login
}
let actor: string | undefined
export function setActor(login?: string) { actor = login }
export function isAdmin() { return actor === 'admin' }

export const events: SecurityEvent[] = []
export function record(type: Code, options: {
  login?: string
  target?: { type: string; id: string }
  outcome?: string
  time?: number
} = {}) {
  const { login = actor, target, time = Date.now() } = options
  if (login && !actors.has(login)) actors.set(login, crypto.randomUUID())
  const denied = type === 'DENIED' || type === 'LOGIN_FAILED'
  const risk = type === 'RISK' || type === 'BLOCKED'
  events.unshift({
    id: crypto.randomUUID(), actorId: login ? actors.get(login)! : null,
    type, outcome: options.outcome ?? (denied ? 'DENIED' : type === 'BLOCKED' ? 'BLOCKED' : 'SUCCESS'),
    targetType: target?.type ?? null, targetId: target?.id ?? null,
    riskScore: risk ? (type === 'RISK' ? 45 : 95) : null,
    reasonCodes: risk ? ['NEW_DEVICE', 'UNUSUAL_LOCATION'] : [],
    createdAt: new Date(time).toISOString(),
  })
}

const types = Object.keys(labels) as Code[]
const now = Date.now()
for (let i = 59; i >= 0; i--) {
  const type = types[i % types.length]
  const targetType = type.startsWith('GROUP') || type.startsWith('MEMBER') ? 'group' :
    ['GRANT', 'REVOKE', 'DENIED'].includes(type) ? 'document' : undefined
  record(type, { login: i % 2 ? 'user' : 'telegram', time: now - (i + 1) * 3600000,
    target: targetType ? { type: targetType, id: crypto.randomUUID() } : undefined })
}
