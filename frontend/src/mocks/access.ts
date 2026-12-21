import { ApiError } from '../api/client'
import type { AccessRow, AccessService, Grant, Subject } from '../api/access'
import type { Entry } from '../api/files'

export const subjects: Subject[] = [
  { type: 'user', id: '00000000-0000-4000-8000-000000000001', name: 'Владелец (user)' },
  { type: 'user', id: '00000000-0000-4000-8000-000000000002', name: 'Анна Волкова' },
  { type: 'user', id: '00000000-0000-4000-8000-000000000003', name: 'Илья Орлов' },
  { type: 'group', id: '00000000-0000-4000-8000-000000000101', name: 'Проектный отдел' },
  { type: 'group', id: '00000000-0000-4000-8000-000000000102', name: 'Бухгалтерия' },
]

export function createAccess(parents: Map<string, Entry>, project: Entry) {
  const owner = subjects[0].id
  const grants = new Map<string, Grant[]>([[project.id, [
    { subject_id: subjects[3].id, subject_type: 'group', relation: 'viewer' },
    { subject_id: subjects[1].id, subject_type: 'user', relation: 'editor' },
  ]]])

  function change(item: Entry, grant: Grant, add: boolean) {
    if (!parents.has(item.id) || !subjects.some(s => s.id === grant.subject_id && s.type === grant.subject_type)) {
      throw new ApiError(404)
    }
    const list = (grants.get(item.id) ?? []).filter(g =>
      g.subject_id !== grant.subject_id || g.subject_type !== grant.subject_type || g.relation !== grant.relation)
    if (add) list.push({ ...grant })
    grants.set(item.id, list)
  }

  const service: AccessService = {
    async view(item, userId, signal) {
      await new Promise(resolve => setTimeout(resolve, 150))
      signal?.throwIfAborted()
      if (!parents.has(item.id)) throw new ApiError(404)
      function rows(source: Entry): AccessRow[] {
        const entries = [{ subject_type: 'user', subject_id: owner, relation: 'owner' } as const,
          ...grants.get(source.id) ?? []]
        return entries.map(entry => ({
          relationship: { ...entry, object_type: source.type, object_id: source.id },
          inherited: source.id !== item.id,
          source: source.type + ':' + source.id,
        }))
      }
      const direct = rows(item)
      const inherited: AccessRow[] = []
      for (let parent = parents.get(item.id); parent; parent = parents.get(parent.id)) {
        inherited.push(...rows(parent))
      }
      const matches = [...direct, ...inherited].filter(row => row.relationship.subject_id === userId)
      return {
        relationships: { object: item.type + ':' + item.id, direct, inherited },
        userId: userId ?? null,
        decisions: userId ? {
          read: { allowed: matches.length > 0 },
          edit: { allowed: matches.some(row => row.relationship.relation !== 'viewer') },
          manage: { allowed: userId === owner },
        } : {},
      }
    },
    async grant(item, grant) { change(item, grant, true) },
    async revoke(item, grant) { change(item, grant, false) },
  }
  return service
}
