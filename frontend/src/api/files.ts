import { ApiError, getJson, request } from './client'

export type Entry = { id: string; type: 'folder' | 'document'; name: string }

export interface FilesService {
  root(signal?: AbortSignal): Promise<Entry>
  children(id: string, signal?: AbortSignal): Promise<Entry[]>
  create(parent: string, name: string): Promise<Entry>
  upload(parent: string, file: File): Promise<Entry>
  download(id: string): Promise<Blob>
  rename(id: string, name: string): Promise<void>
  remove(entry: Entry): Promise<void>
}

const messages: Record<number, string> = {
  401: 'Необходимо войти в систему заново.',
  403: 'Недостаточно прав для этой операции.',
  404: 'Объект не найден.',
  409: 'Конфликт имён или попытка удалить непустую папку.',
  413: 'Размер файла превышает 25 МиБ.',
  415: 'Выберите PDF, PNG или JPEG с корректным расширением и содержимым.',
  503: 'Сервис временно недоступен.',
}

export function fileError(error: unknown) {
  return (error instanceof ApiError && messages[error.status]) || 'Не удалось выполнить запрос. Попробуйте ещё раз.'
}

export async function validateFile(file: File) {
  if (file.size > 25 * 1024 * 1024) throw new ApiError(413)
  const signature = /\.pdf$/i.test(file.name) ? [37, 80, 68, 70, 45]
    : /\.png$/i.test(file.name) ? [137, 80, 78, 71, 13, 10, 26, 10]
    : /\.jpe?g$/i.test(file.name) ? [255, 216, 255] : null
  const bytes = new Uint8Array(await file.slice(0, 8).arrayBuffer())
  if (!signature || !signature.every((byte, i) => bytes[i] === byte)) throw new ApiError(415)
}

function jsonName(name: string) {
  return { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ name }) }
}

function key(id: string) {
  if (!/^[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i.test(id)) throw new ApiError(404)
  return id
}

export const javaFiles: FilesService = {
  root: signal => getJson<Entry>('folders/root', signal),
  children: (id, signal) => getJson<Entry[]>(`folders/${key(id)}/children`, signal),
  async create(parent, name) {
    const response = await request(`folders/${key(parent)}/children`, { method: 'POST', ...jsonName(name) })
    return response.json()
  },
  async upload(parent, file) {
    await validateFile(file)
    const body = new FormData()
    body.append('file', file)
    const response = await request(`folders/${key(parent)}/documents`, { method: 'POST', body })
    return response.json()
  },
  async download(id) {
    return (await request(`documents/${key(id)}/download`)).blob()
  },
  async rename(id, name) {
    await request(`documents/${key(id)}`, { method: 'PATCH', ...jsonName(name) })
  },
  async remove({ id, type }) {
    await request(`${type === 'folder' ? 'folders' : 'documents'}/${key(id)}`, { method: 'DELETE' })
  },
}
