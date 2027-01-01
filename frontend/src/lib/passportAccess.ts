import { createContext } from 'react'
import type { PassportAssetType, Role, RunDetail } from '../types/api'
import type { MenuAccessContext, ModuleKey, ScopeToken } from './menuRegistry'
import { atLeast } from './roles'

/** Set by the app shell. Without it (isolated renders) the backend guard alone decides. */
export const PassportAccessContext = createContext<((farmId: string) => MenuAccessContext) | null>(null)

// 'group' and 'animal_group' are older names for a herd.
const SUBJECT_TYPES: Record<string, PassportAssetType> = {
  block: 'block',
  zone: 'zone',
  herd: 'herd',
  group: 'herd',
  animal_group: 'herd',
  animal: 'animal',
  water_unit: 'water_unit',
}

/** The passport of a run's subject, or null when the subject has none. */
export function passportTarget(run: Pick<RunDetail, 'subjectType' | 'subjectId'>): { type: PassportAssetType; id: string } | null {
  const type = SUBJECT_TYPES[run.subjectType]
  return type && run.subjectId ? { type, id: run.subjectId } : null
}

const RULES: Record<PassportAssetType, { module: ModuleKey; scopes: ScopeToken[]; specialist?: Role }> = {
  block: { module: 'crop_plantation', scopes: ['crop', 'water'], specialist: 'agronomist' },
  zone: { module: 'crop_plantation', scopes: ['crop', 'water'], specialist: 'agronomist' },
  animal: { module: 'livestock', scopes: ['livestock'], specialist: 'vet' },
  herd: { module: 'livestock', scopes: ['livestock'], specialist: 'vet' },
  water_unit: { module: 'aquaculture', scopes: ['aquaculture'] },
}

/** UX mirror of PassportController's role, scope and module guard. */
export function canViewPassport(type: PassportAssetType, ctx: MenuAccessContext): boolean {
  const rule = RULES[type]
  const roleAllowed = atLeast(ctx.role, 'field_operator') || (ctx.role !== undefined && ctx.role === rule.specialist)
  const scopeAllowed = ctx.scopes.includes('all') || rule.scopes.some((s) => ctx.scopes.includes(s))
  return roleAllowed && scopeAllowed && ctx.modules?.[rule.module] === true
}
