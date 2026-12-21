const base = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api/v1'

export async function getJson<T>(path: string, signal?: AbortSignal, accepted = [200]): Promise<T> {
  const url = new URL(path, new URL(base.replace(/\/+$/, '') + '/', window.location.origin))
  const response = await fetch(url, { signal, headers: { Accept: 'application/json' } })
  if (!accepted.includes(response.status)) {
    throw new Error(`Ошибка запроса ${path} (HTTP ${response.status})`)
  }
  return response.json()
}
