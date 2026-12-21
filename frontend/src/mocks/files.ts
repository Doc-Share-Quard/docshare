import { mockGroups, type Directory } from './groups'
import { createAccess } from './access'
import type { AccessService } from '../api/access'
import { ApiError } from '../api/client'
import { validateFile, type Entry, type FilesService } from '../api/files'

type MockFiles = FilesService & { access: AccessService; subjects: Directory['subjects'] }
const sessions = new WeakMap<object, MockFiles>()

export function mockFiles(session: object): MockFiles {
  const existing = sessions.get(session)
  if (existing) return existing
  const directory = mockGroups(session)
  const root: Entry = { id: crypto.randomUUID(), name: 'Мои файлы', type: 'folder' }
  const parents = new Map<string, Entry>()
  const folders = new Map<string, Entry[]>([[root.id, []]])
  const blobs = new Map<string, Blob>()

  function children(id: string) {
    const list = folders.get(id)
    if (!list) throw new ApiError(404)
    return list
  }

  function locate(id: string) {
    for (const list of folders.values()) {
      const item = list.find(entry => entry.id === id)
      if (item) return { list, item }
    }
    throw new ApiError(404)
  }

  function add(parent: string, name: string, blob?: Blob) {
    const list = children(parent)
    if (list.some(item => item.name === name)) throw new ApiError(409)
    const id = crypto.randomUUID()
    const item: Entry = { id, name, type: blob ? 'document' : 'folder' }
    if (blob) blobs.set(id, blob)
    else folders.set(id, [])
    parents.set(id, parent === root.id ? root : locate(parent).item)
    list.push(item)
    return { ...item }
  }

  const project = add(root.id, 'Проекты')
  const archive = add(project.id, 'Архив')
  add(root.id, 'Черновики')
  const png = new Blob([Uint8Array.from(atob('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII='), c => c.charCodeAt(0))], { type: 'image/png' })
  add(root.id, 'Образец.png', png)
  add(archive.id, 'Миниатюра.png', png)

  const service: MockFiles = {
    access: createAccess(parents, project, directory), subjects: directory.subjects,
    async root() { return { ...root } },
    async children(id, signal) {
      await new Promise(resolve => setTimeout(resolve, 180))
      signal?.throwIfAborted()
      return structuredClone(children(id))
    },
    async create(parent, name) { return add(parent, name) },
    async upload(parent, file) {
      await validateFile(file)
      return add(parent, file.name, file)
    },
    async download(id) {
      const blob = blobs.get(id)
      if (!blob) throw new ApiError(404)
      return blob
    },
    async rename(id, name) {
      const { list, item } = locate(id)
      if (item.type !== 'document') throw new ApiError(404)
      if (list.some(other => other !== item && other.name === name)) throw new ApiError(409)
      item.name = name
    },
    async remove({ id }) {
      if (id === root.id) throw new ApiError(403)
      const { list, item } = locate(id)
      if (item.type === 'folder' && children(id).length) throw new ApiError(409)
      parents.delete(id)
      folders.delete(id)
      blobs.delete(id)
      list.splice(list.indexOf(item), 1)
    },
  }
  sessions.set(session, service)
  return service
}
