export class ApiError extends Error {
  constructor(status: number) {
    super(`Ошибка запроса (HTTP ${status})`)
    this.status = status
  }
  readonly status: number
}

type Csrf = { header: string; token: string }
let pendingCsrf: Promise<Csrf> | undefined

async function csrf(): Promise<Csrf> {
  const response = await fetch(new URL('/api/v1/auth/csrf', window.location.origin), {
    credentials: 'include', cache: 'no-store', redirect: 'error',
  })
  if (response.status !== 200) throw new ApiError(response.status)
  const { header, token } = await response.json()
  if (typeof header !== 'string' || !/^X-[a-z0-9-]+$/i.test(header) ||
      typeof token !== 'string' || !token) throw new Error('Некорректный контекст CSRF')
  return { header, token }
}

export async function request(path: string, options: RequestInit = {}, accepted?: number[]) {
  const url = new URL(path, window.location.origin + '/api/v1/')
  if (url.origin !== window.location.origin ||
    (!url.pathname.startsWith('/api/v1/') && !url.pathname.startsWith('/health/'))) throw new ApiError(400)
  const active = session
  function checkActive() {
    options.signal?.throwIfAborted()
    if (active && active !== session) throw new DOMException('Запрос отменён', 'AbortError')
  }
  const headers = new Headers(options.headers)
  if (['POST', 'PUT', 'PATCH', 'DELETE'].includes(options.method?.toUpperCase() ?? 'GET')) {
    pendingCsrf ??= csrf().finally(() => { pendingCsrf = undefined })
    const { header, token } = await pendingCsrf
    headers.set(header, token)
  }
  checkActive()
  const response = await fetch(url, { ...options, headers, credentials: 'include', redirect: 'error', cache: 'no-store' })
  checkActive()
  if (response.status === 401 && active && !url.pathname.startsWith('/api/v1/auth/') &&
    !url.pathname.startsWith('/health/')) active.expire()
  if (accepted ? !accepted.includes(response.status) : !response.ok) throw new ApiError(response.status)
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
