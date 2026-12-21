import { accessError, uuid } from './access'
import { ApiError, request } from './client'

export type Group = { id: string; name: string }

export interface GroupsService {
  create(name: string): Promise<Group>
  rename(groupId: string, name: string): Promise<Group>
  addMember(groupId: string, memberId: string): Promise<void>
  removeMember(groupId: string, memberId: string): Promise<void>
}

export function groupError(error: unknown) {
  if (error instanceof ApiError) {
    switch (error.status) {
      case 400: return 'Проверьте UUID и название группы (от 1 до 120 символов).'
      case 404: return 'Группа недоступна или пользователь не найден.'
      case 409: return 'Группа с таким названием уже существует.'
    }
  }
  return accessError(error)
}

export function groupName(value: string) {
  const name = value.trim()
  if (!name || name.length > 120) throw new ApiError(400)
  return name
}

function key(id: string) {
  if (!uuid.test(id)) throw new ApiError(400)
  return id
}

async function save(name: string, id?: string): Promise<Group> {
  const create = id === undefined
  const response = await request(create ? 'groups' : 'groups/' + key(id), {
    method: create ? 'POST' : 'PATCH',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ name: groupName(name) }),
  }, [create ? 201 : 200])
  const group: Group = await response.json()
  if (!uuid.test(group?.id) || typeof group.name !== 'string') throw new ApiError(400)
  return group
}

async function membership(method: 'PUT' | 'DELETE', group: string, user: string) {
  await request(`groups/${key(group)}/members/${key(user)}`, { method }, [204])
}

export const javaGroups: GroupsService = {
  create: name => save(name),
  rename: (id, name) => save(name, id),
  addMember: (id, user) => membership('PUT', id, user),
  removeMember: (id, user) => membership('DELETE', id, user),
}
