import { apiError, ApiError, getJson } from './client'

export type SecurityEvent = {
  id: string
  actorId: string | null
  type: string
  outcome: string
  targetType: string | null
  targetId: string | null
  riskScore: number | null
  createdAt: string
  reasonCodes: string[]
}

export type AuditQuery = {
  type?: string
  from?: string
  before?: string
  limit?: number
  offset?: number
}

export interface AuditService {
  list(query: AuditQuery, signal?: AbortSignal): Promise<SecurityEvent[]>
}

export function parameters({ type, from, before, limit = 50, offset = 0 }: AuditQuery) {
  if (!Number.isInteger(limit) || limit < 1 || limit > 100 || !Number.isInteger(offset) || offset < 0 ||
    (from && before && Date.parse(from) >= Date.parse(before))) throw new ApiError(400)
  const params = new URLSearchParams()
  if (type) params.set('type', type)
  if (from) params.set('from', from)
  if (before) params.set('before', before)
  params.set('limit', String(limit))
  params.set('offset', String(offset))
  return params
}

export const javaAudit: AuditService = {
  async list(query, signal) {
    return getJson<SecurityEvent[]>('admin/security-events?' + parameters(query), signal)
  },
}

export function auditError(error: unknown) {
  if (error instanceof ApiError) {
    switch (error.status) {
      case 400: return 'Проверьте тип события и период.'
      case 401: return 'Войдите в систему заново.'
      case 403: return 'Нет прав на просмотр журнала безопасности.'
      case 503: return 'Журнал временно недоступен.'
    }
  }
  return apiError(error, 'Не удалось загрузить журнал. Повторите запрос.')
}
