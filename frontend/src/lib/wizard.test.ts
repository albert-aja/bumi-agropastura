import { describe, expect, it } from 'vitest'
import { ApiError } from '../api/client'
import {
  canOpen,
  hectaresToM2,
  nextStep,
  openChecklist,
  setupErrorKey,
  sharesOk,
  startScreen,
  TIME_ZONES,
} from './wizard'

const none = {
  location: false,
  blocks: 0,
  zones: 0,
  crops: 0,
  waterLines: 0,
  baseline: false,
  device: false,
  reading: false,
}

describe('wizard rules', () => {
  it('picks the right start screen', () => {
    expect(startScreen(2, [])).toBe('app')
    expect(startScreen(0, [])).toBe('code')
    expect(startScreen(0, [{ id: 'o', name: 'PT', role: 'owner' }])).toBe('farm')
    expect(startScreen(0, [{ id: 'o', name: 'PT', role: 'supervisor' }])).toBe('askOwner')
  })

  it('computes next step and step accessibility', () => {
    expect(nextStep(null)).toBe('farm')
    expect(nextStep(none)).toBe('blocks')
    expect(nextStep({ ...none, blocks: 1 })).toBe('zones')
    expect(nextStep({ ...none, zones: 1 })).toBe('crops')
    expect(nextStep({ ...none, zones: 1, crops: 1 })).toBe('water')
    expect(nextStep({ ...none, zones: 1, crops: 1, waterLines: 1 })).toBe('done')
    expect(canOpen('crops', none)).toBe(false)
    expect(canOpen('zones', none)).toBe(true)
    expect(canOpen('farm', null)).toBe(true)
    expect(canOpen('blocks', null)).toBe(false)
  })

  it('converts hectares and validates line shares', () => {
    expect(hectaresToM2(1.23456)).toBe(12345.6)
    expect(sharesOk([0.7, 0.2, 0.1])).toBe(true)
    expect(sharesOk([0.6, 0.5])).toBe(false)
    expect(sharesOk([])).toBe(false)
    expect(sharesOk([0])).toBe(false)
    expect(TIME_ZONES).toEqual(['Asia/Jakarta', 'Asia/Pontianak', 'Asia/Makassar', 'Asia/Jayapura'])
  })

  it('maps server errors and open checklist items', () => {
    expect(setupErrorKey(new ApiError(422, 'x', 'ZONE_OVERLAP'))).toBe('wizard.err.ZONE_OVERLAP')
    expect(setupErrorKey(new ApiError(409, 'already exists'))).toBe('wizard.err.duplicate')
    expect(setupErrorKey(new Error('offline'))).toBeNull()
    expect(openChecklist({ ...none, location: true })).toEqual(['baseline', 'device', 'reading'])
  })
})
