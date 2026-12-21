import { record } from './auditLog.ts'
import { ApiError } from '../api/client'
import { groupName, type GroupsService } from '../api/groups'
import type { Subject } from '../api/access'

const seed: Subject[] = [
  { type: 'user', id: '00000000-0000-4000-8000-000000000001', name: 'Владелец (user)' },
  { type: 'user', id: '00000000-0000-4000-8000-000000000002', name: 'Анна Волкова' },
  { type: 'user', id: '00000000-0000-4000-8000-000000000003', name: 'Илья Орлов' },
  { type: 'group', id: '00000000-0000-4000-8000-000000000101', name: 'Проектный отдел' },
  { type: 'group', id: '00000000-0000-4000-8000-000000000102', name: 'Бухгалтерия' },
]

function createDirectory() {
  const subjects = structuredClone(seed)
  const members = new Map<string, Set<string>>([
    [subjects[3].id, new Set([subjects[2].id])],
    [subjects[4].id, new Set()],
  ])

  function checkName(input: string, except?: string) {
    const name = groupName(input)
    if (subjects.some(s => s.type === 'group' && s.id !== except && s.name === name)) {
      throw new ApiError(409)
    }
    return name
  }

  function roster(group: string, user: string) {
    const ids = members.get(group)
    if (!ids || !subjects.some(s => s.type === 'user' && s.id === user)) throw new ApiError(404)
    return ids
  }

  const service: GroupsService = {
    async create(input) {
      const group = { id: crypto.randomUUID(), name: checkName(input) }
      subjects.push({ ...group, type: 'group' })
      members.set(group.id, new Set())
      record('GROUP_CREATE', { target: { type: 'group', id: group.id } })
      return group
    },
    async rename(id, input) {
      const group = subjects.find(s => s.type === 'group' && s.id === id)
      if (!group) throw new ApiError(404)
      group.name = checkName(input, id)
      record('GROUP_RENAME', { target: group })
      return { id, name: group.name }
    },
    async addMember(id, user) {
      const ids = roster(id, user)
      if (!ids.has(user)) record('MEMBER_ADD', { target: { type: 'group', id } })
      ids.add(user)
    },
    async removeMember(id, user) {
      if (roster(id, user).delete(user)) record('MEMBER_REMOVE', { target: { type: 'group', id } })
    },
  }
  return { subjects, service, hasMember: (id: string, user: string) => members.get(id)?.has(user) ?? false }
}

export type Directory = ReturnType<typeof createDirectory>
const sessions = new WeakMap<object, Directory>()

export function mockGroups(session: object) {
  let directory = sessions.get(session)
  if (!directory) {
    directory = createDirectory()
    sessions.set(session, directory)
  }
  return directory
}
