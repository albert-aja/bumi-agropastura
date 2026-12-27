import { describe, expect, it } from 'vitest'
import { canEditScopes, toggleScope } from './TeamScopes'
import type { Member } from '../types/api'

const member = (role: Member['role']): Member => ({ userId: 'u', role, displayName: null, scopes: ['all'] })

describe('toggleScope', () => {
  it('ticking all replaces the list', () => {
    expect(toggleScope(['crop', 'water'], 'all')).toEqual(['all'])
  })
  it('ticking a scope drops all', () => {
    expect(toggleScope(['all'], 'crop')).toEqual(['crop'])
  })
  it('adds and removes single scopes', () => {
    expect(toggleScope(['crop'], 'water')).toEqual(['crop', 'water'])
    expect(toggleScope(['crop', 'water'], 'crop')).toEqual(['water'])
  })
  it('never leaves the list empty', () => {
    expect(toggleScope(['crop'], 'crop')).toEqual(['crop'])
    expect(toggleScope(['all'], 'all')).toEqual(['all'])
  })
})

describe('canEditScopes', () => {
  it('only supervisors and field operators', () => {
    expect(canEditScopes(member('supervisor'))).toBe(true)
    expect(canEditScopes(member('field_operator'))).toBe(true)
    expect(canEditScopes(member('manager'))).toBe(false)
    expect(canEditScopes(member('owner'))).toBe(false)
  })
})
