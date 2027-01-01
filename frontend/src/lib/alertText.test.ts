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

describe('antiparasitic review alert text', () => {
  const alert = { code: 'PARASITE_CONTROL_DUE', message: 'server fallback', details: { groupName: 'Layer flock 1', cueType: 'SEASONAL', state: 'DUE_SOON', nextDueDate: '2027-03-31' } }

  it('is worded in the reader\'s language', () => {
    expect(alertText(alert, 'en')).toBe('Seasonal antiparasitic review due soon for herd Layer flock 1 (due 31 Mar 2027).')
    expect(alertText(alert, 'id')).toBe('Tinjauan antiparasit musiman untuk kelompok Layer flock 1 segera jatuh tempo (31 Mar 2027).')
  })
  it('says when it is overdue, and when there is no earlier treatment', () => {
    expect(alertText({ ...alert, details: { ...alert.details, state: 'OVERDUE', cueType: 'INTERVAL' } }, 'en'))
      .toBe('Antiparasitic review overdue for herd Layer flock 1 (due 31 Mar 2027).')
    expect(alertText({ ...alert, details: { groupName: 'Layer flock 1', cueType: 'PADDOCK_MOVE', state: 'DUE_SOON' } }, 'en'))
      .toBe('Post-paddock-move antiparasitic review due soon for herd Layer flock 1 (no prior treatment recorded).')
  })
  it('falls back to the server sentence without the details', () => {
    expect(alertText({ ...alert, details: {} }, 'id')).toBe('server fallback')
  })
})
