import { parameters, type AuditService } from '../api/audit'
import { ApiError } from '../api/client'
import { events, isAdmin } from './auditLog.ts'
export { actorName, labels } from './auditLog.ts'

export const service: AuditService = {
  async list(query, signal) {
    parameters(query)
    await new Promise(resolve => setTimeout(resolve, 120))
    signal?.throwIfAborted()
    if (!isAdmin()) throw new ApiError(403)
    const { type, from, before, offset = 0, limit = 50 } = query
    return structuredClone(events.filter(event =>
      (!type || type === event.type) &&
      (!from || Date.parse(event.createdAt) >= Date.parse(from)) &&
      (!before || Date.parse(event.createdAt) < Date.parse(before))
    ).slice(offset, offset + limit))
  },
}
