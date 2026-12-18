import type { Role } from '../types/api'

const RANK: Record<Role, number> = { field_operator: 1, supervisor: 2, manager: 3, owner: 4 }

/** UI hint only. The backend enforces the same rule and is the source of truth. */
export const atLeast = (role: Role | undefined, min: Role) => role !== undefined && RANK[role] >= RANK[min]
