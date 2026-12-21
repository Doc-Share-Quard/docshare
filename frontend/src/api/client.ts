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
  const response = await fetch(url, { ...options, credentials: 'include' })
  if (accepted ? !accepted.includes(response.status) : !response.ok) {
    throw new ApiError(response.status)
  }
  return response
}

export async function getJson<T>(path: string, signal?: AbortSignal, accepted = [200]): Promise<T> {
  const response = await request(path, { signal, headers: { Accept: 'application/json' } }, accepted)
  return response.json()
}
