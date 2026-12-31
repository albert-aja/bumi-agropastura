import { describe, expect, it } from 'vitest'
import { alertText } from './alertText'

describe('nutrient plan shortfall alert', () => {
  const alert = {
    code: 'NUTRIENT_PLAN_SHORT',
    message: 'server fallback',
    details: { blockCode: 'B1', season: '2027 A', shortN: 12.5, shortP: 0, shortK: 0 },
  }
  it('names only the nutrients that are short, in the reader\'s number format', () => {
    expect(alertText(alert, 'en')).toBe(
      'Block B1, 2027 A: still short N 12.5 kg. Hold more fertilizer for this block.')
    expect(alertText(alert, 'id')).toBe(
      'Blok B1, 2027 A: masih kurang N 12,5 kg. Sisihkan lebih banyak pupuk untuk blok ini.')
  })
  it('lists every short nutrient', () => {
    const all = { ...alert, details: { ...alert.details, shortP: 3, shortK: 1 } }
    expect(alertText(all, 'en')).toContain('N 12.5 kg, P 3 kg, K 1 kg')
  })
  it('falls back to the server sentence without the amounts', () => {
    expect(alertText({ ...alert, details: { blockCode: 'B1', season: '2027 A' } }, 'en')).toBe('server fallback')
  })
})

describe('vet follow-up alert text', () => {
  const alert = { code: 'VET_FOLLOW_UP_DUE', message: 'server fallback', details: { followUpDate: '2026-12-29', reason: 'Lameness' } }

  it('names the animal or herd when there is one', () => {
    const text = alertText({ ...alert, details: { ...alert.details, target: 'DAIRY-A' } }, 'en')
    expect(text).toContain('Follow-up for DAIRY-A was due on')
    expect(text).toContain('Lameness')
  })

  it('has wording for a visit without one', () => {
    expect(alertText(alert, 'en')).toContain('A vet follow-up was due on')
    expect(alertText(alert, 'id')).toContain('Tindak lanjut dokter hewan jatuh tempo pada')
  })
})
