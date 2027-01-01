import { describe, expect, it } from 'vitest'
import type { MenuAccessContext } from './menuRegistry'
import { canViewPassport, passportTarget } from './passportAccess'

const ctx: MenuAccessContext = {
  role: 'field_operator',
  scopes: ['livestock'],
  modules: { livestock: true, crop_plantation: true },
  activeFarmId: 'f1',
}

describe('passportTarget', () => {
  it('maps supported subjects, including legacy group names', () => {
    expect(passportTarget({ subjectType: 'zone', subjectId: 'z1' })).toEqual({ type: 'zone', id: 'z1' })
    expect(passportTarget({ subjectType: 'animal_group', subjectId: 'g1' })).toEqual({ type: 'herd', id: 'g1' })
  })
  it('has no target for unsupported subjects or a missing id', () => {
    for (const subjectType of ['farm', 'batch', 'herd_pen', 'aqua_cohort']) {
      expect(passportTarget({ subjectType, subjectId: 'x' })).toBeNull()
    }
    expect(passportTarget({ subjectType: 'zone', subjectId: '' })).toBeNull()
  })
})

describe('canViewPassport', () => {
  it('needs the scope and the module', () => {
    expect(canViewPassport('herd', ctx)).toBe(true)
    expect(canViewPassport('zone', ctx)).toBe(false)
    expect(canViewPassport('herd', { ...ctx, modules: {} })).toBe(false)
    expect(canViewPassport('herd', { ...ctx, modules: undefined })).toBe(false)
  })
  it('lets a vet see animals but not zones', () => {
    const vet: MenuAccessContext = { ...ctx, role: 'vet', scopes: ['all'] }
    expect(canViewPassport('animal', vet)).toBe(true)
    expect(canViewPassport('zone', vet)).toBe(false)
  })
})
