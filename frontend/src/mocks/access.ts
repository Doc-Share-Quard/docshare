import { record } from './auditLog.ts'
import { ApiError } from '../api/client'
import type { AccessRow, AccessService, Grant } from '../api/access'
import type { Directory } from './groups'
import type { Entry } from '../api/files'

export function createAccess(parents: Map<string, Entry>, project: Entry, directory: Directory) {
  const { subjects, hasMember } = directory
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
    record(add ? 'GRANT' : 'REVOKE', { target: item })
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
      const matches = [...direct, ...inherited].filter(({ relationship: grant }) =>
        grant.subject_type === 'user' ? grant.subject_id === userId :
          !!userId && hasMember(grant.subject_id, userId))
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
