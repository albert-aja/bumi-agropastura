import type { Role } from '../types/api'

const RANK: Record<Role, number> = {
  field_operator: 1,
  supervisor: 2,
  manager: 3,
  owner: 4,
  vet: 0,
  agronomist: 0,
}

export const isSpecialist = (role: Role | undefined) => role === 'vet' || role === 'agronomist'

/** UI hint only. The backend enforces the same rule and is the source of truth. */
export const atLeast = (role: Role | undefined, min: Role) =>
  role !== undefined && RANK[role] > 0 && RANK[min] > 0 && RANK[role] >= RANK[min]
