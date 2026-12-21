const base = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api/v1'

export class ApiError extends Error {
  constructor(status: number) {
    super(`Ошибка запроса (HTTP ${status})`)
    this.status = status
  }
  readonly status: number
}

export async function request(path: string, options: RequestInit = {}, accepted?: number[]) {
  const url = new URL(path, new URL(base.replace(/\/+$/, '') + '/', window.location.origin))
  // После согласования CSRF добавлять заголовок здесь для изменяющих запросов.
  const active = session
  const response = await fetch(url, { ...options, credentials: 'include', redirect: 'error' })
  if (options.signal?.aborted || (active && active !== session)) throw new DOMException('Запрос отменён', 'AbortError')
  if (response.status === 401 && active && !path.startsWith('/health/')) active.expire()
  if (accepted ? !accepted.includes(response.status) : !response.ok) {
    throw new ApiError(response.status)
  }
  return response
}

export async function getJson<T>(path: string, signal?: AbortSignal, accepted = [200]): Promise<T> {
  const response = await request(path, { signal, headers: { Accept: 'application/json' } }, accepted)
  return response.json()
}

export const accessUnavailable = 'Не удалось проверить права доступа. Операция не выполнена'

const messages: Record<number, string> = {
  400: 'Проверьте введённые данные.',
  401: 'Необходима повторная авторизация. Войдите заново.',
  403: 'Недостаточно прав для этой операции.',
  404: 'Объект не найден.',
  409: 'Конфликт операции. Обновите данные.',
  413: 'Размер файла превышает 25 МиБ.',
  415: 'Выберите PDF, PNG или JPEG с корректным расширением и содержимым.',
  429: 'Слишком много запросов. Попробуйте позже.',
  503: 'Сервис временно недоступен.',
}

export function apiError(error: unknown, fallback = 'Не удалось выполнить запрос. Попробуйте ещё раз.') {
  return (error instanceof ApiError && messages[error.status]) || fallback
}

// Только запросы текущего рабочего сеанса могут потребовать повторного входа.
let session: { expire: () => void } | undefined
export function watchSession(expire: () => void) {
  const active = { expire }
  session = active
  return () => { if (session === active) session = undefined }
}
