import { accessUnavailable, apiError, ApiError, getJson, request } from './client'
import type { Entry } from './files'

export type SubjectType = 'user' | 'group'
export type Subject = { id: string; type: SubjectType; name: string }
export type Grant = { subject_type: SubjectType; subject_id: string; relation: 'viewer' | 'editor' }
export type AccessRow = {
  source: string
  inherited: boolean
  relationship: Omit<Grant, 'relation'> & {
    relation: Grant['relation'] | 'owner'
    object_type: Entry['type']
    object_id: string
  }
}
export type AccessView = {
  relationships: { object: string; direct: AccessRow[]; inherited: AccessRow[] }
  userId: string | null
  decisions: Partial<Record<'read' | 'edit' | 'manage', { allowed: boolean }>>
}
export interface AccessService {
  view(item: Entry, userId?: string, signal?: AbortSignal): Promise<AccessView>
  grant(item: Entry, grant: Grant): Promise<void>
  revoke(item: Entry, grant: Grant): Promise<void>
}

export const uuid = /^[a-f\d]{8}-(?:[a-f\d]{4}-){3}[a-f\d]{12}$/i

export function accessError(error: unknown) {
  if (error instanceof ApiError) {
    switch (error.status) {
      case 400: return 'Проверьте UUID и параметры доступа.'
      case 404: return 'Объект, пользователь или группа не найдены.'
      case 409: return 'Конфликт при изменении прав. Обновите список разрешений.'
      case 503: return accessUnavailable
    }
  }
  return apiError(error)
}

function path(item: Entry) {
  if (!uuid.test(item.id)) throw new ApiError(400)
  return `objects/${item.type}/${item.id}/access`
}

async function change(method: 'PUT' | 'DELETE', item: Entry, grant: Grant) {
  const { relation, subject_type, subject_id } = grant
  if (!uuid.test(subject_id) || !['viewer', 'editor'].includes(relation) ||
    !['user', 'group'].includes(subject_type)) throw new ApiError(400)
  await request(`${path(item)}/${relation}/${subject_type}/${subject_id}`, { method }, [204])
}

function validRow(row: AccessRow, inherited: boolean) {
  const grant = row?.relationship
  return grant && row.inherited === inherited && uuid.test(grant.object_id) &&
    uuid.test(grant.subject_id) && ['user', 'group'].includes(grant.subject_type) &&
    ['folder', 'document'].includes(grant.object_type) && ['owner', 'viewer', 'editor'].includes(grant.relation) &&
    row.source === grant.object_type + ':' + grant.object_id
}

export const javaAccess: AccessService = {
  async view(item, userId, signal) {
    if (userId && !uuid.test(userId)) throw new ApiError(400)
    const query = userId ? '?userId=' + userId : ''
    const result = await getJson<AccessView>(path(item) + query, signal)
    if (result?.relationships?.object !== item.type + ':' + item.id ||
      !Array.isArray(result.relationships.direct) || !Array.isArray(result.relationships.inherited)
      || !result.relationships.direct.every(row => validRow(row, false) && row.source === result.relationships.object)
      || !result.relationships.inherited.every(row => validRow(row, true))
      || (userId && result.userId?.toLowerCase() !== userId.toLowerCase())
      || (userId && (['read', 'edit', 'manage'] as const).some(key =>
        typeof result.decisions?.[key]?.allowed !== 'boolean'))) throw new ApiError(503)
    return result
  },
  grant: (item, grant) => change('PUT', item, grant),
  revoke: (item, grant) => change('DELETE', item, grant),
}
