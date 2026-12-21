import { accessUnavailable, apiError, ApiError, getJson, request } from './client'

export type Entry = { id: string; type: 'folder' | 'document'; name: string }

export interface FilesService {
  root(signal?: AbortSignal): Promise<Entry>
  children(id: string, signal?: AbortSignal): Promise<Entry[]>
  create(parent: string, name: string): Promise<Entry>
  upload(parent: string, file: File): Promise<Entry>
  download(id: string, signal?: AbortSignal): Promise<Blob>
  rename(id: string, name: string): Promise<void>
  remove(entry: Entry): Promise<void>
}

export function fileError(error: unknown, storage = false) {
  if (error instanceof ApiError && error.status === 503 && !storage) return accessUnavailable
  if (error instanceof ApiError && error.status === 409) return 'Конфликт имён или попытка удалить непустую папку.'
  return apiError(error)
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

function entry(value: Entry) {
  if (!value || typeof value.name !== 'string' || !['folder', 'document'].includes(value.type)) throw new ApiError(400)
  key(value.id)
  return value
}

export const javaFiles: FilesService = {
  async root(signal) {
    const root = entry(await getJson<Entry>('folders/root', signal))
    if (root.type !== 'folder') throw new ApiError(400)
    return root
  },
  async children(id, signal) {
    const list = await getJson<Entry[]>(`folders/${key(id)}/children`, signal)
    return list.map(entry)
  },
  async create(parent, name) {
    const response = await request(`folders/${key(parent)}/children`, { method: 'POST', ...jsonName(name) }, [201])
    return entry(await response.json())
  },
  async upload(parent, file) {
    await validateFile(file)
    const body = new FormData()
    body.append('file', file)
    const response = await request(`folders/${key(parent)}/documents`, { method: 'POST', body }, [201])
    return entry(await response.json())
  },
  async download(id, signal) {
    return (await request(`documents/${key(id)}/download`, { signal }, [200])).blob()
  },
  async rename(id, name) {
    await request(`documents/${key(id)}`, { method: 'PATCH', ...jsonName(name) }, [204])
  },
  async remove({ id, type }) {
    await request(`${type === 'folder' ? 'folders' : 'documents'}/${key(id)}`, { method: 'DELETE' }, [204])
  },
}
