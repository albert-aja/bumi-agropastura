import { renderToString } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { t, type Locale } from '../i18n'
import { fmtNum } from '../lib/locale'
import { FERT } from '../lib/fertilizer'
import { MANURE, gasReady, lotsFor, manureActions, recordId, usableLots } from '../lib/manure'
import type { Farm, ManureLot } from '../types/api'
import ManurePanel from './ManurePanel'

const farm = (role: Farm['role']): Farm => ({
  id: 'f1',
  organizationId: 'org-1',
  code: 'ALPHA',
  name: 'Alpha Farm',
  timezone: 'Asia/Jakarta',
  latitude: -6.2,
  longitude: 106.8,
  elevationM: 50,
  utmSrid: 32748,
  provinceCode: null,
  role,
})

const makeLot = (overrides: Partial<ManureLot> = {}): ManureLot => ({
  id: 'lot-1',
  traceLotId: 'trace-1',
  lotCode: 'M-A1-20261220-3fa2b1c0',
  kind: 'manure',
  penId: 'pen-1',
  digesterId: null,
  collectedOn: '2026-12-20',
  form: 'solid',
  uomCode: 'kg',
  quantity: 1000,
  onHand: 400,
  basis: 'measured',
  nPct: 1.5,
  pPct: null,
  kPct: null,
  held: false,
  voided: false,
  note: null,
  qrPayload: 'bumi://v1/manure_lot/lot-1',
  ...overrides,
})

describe('ManurePanel and manure form rules', () => {
  for (const locale of ['en', 'id'] as Locale[]) {
    it(`renders ManurePanel in ${locale} with no raw manure.* keys`, () => {
      const html = renderToString(<ManurePanel farm={farm('field_operator')} locale={locale} />)
      expect(html).toContain(t(locale, 'manure.heading').replace(/&/g, '&amp;'))
      expect(html).not.toMatch(/manure\.[a-zA-Z.]+/)
    })

    it(`translates all MANURE action labels and field keys in ${locale}`, () => {
      for (const [action, spec] of Object.entries(MANURE)) {
        expect(t(locale, `manure.action.${action}`)).not.toBe(`manure.action.${action}`)
        expect(t(locale, `manure.help.${action}`)).not.toBe(`manure.help.${action}`)
        for (const field of spec.fields) {
          const key = `manure.field.${field.key}`
          expect(t(locale, key)).not.toBe(key)
        }
      }
    })
  }

  it('formats null values as em-dash, never 0', () => {
    expect(fmtNum(null, 'en', 4)).toBe('—')
    expect(fmtNum(undefined, 'id', 4)).toBe('—')
    expect(fmtNum(0, 'en', 4)).toBe('0')
  })

  it('hides release, void, discard and digester actions from field_operator', () => {
    const ops = manureActions('field_operator')
    expect(ops).toEqual(['collect', 'feed', 'digestate', 'gas'])
    expect(ops).not.toContain('release')
    expect(ops).not.toContain('void')
    expect(ops).not.toContain('discard')
    expect(ops).not.toContain('digester')

    const sup = manureActions('supervisor')
    expect(sup).toContain('digester')
    expect(sup).toContain('discard')
    expect(sup).toContain('void')
    expect(sup).not.toContain('release')

    expect(manureActions('manager')).toContain('release')
  })

  it('filters held, voided, and empty lots properly for each action', () => {
    const ok = makeLot({ id: 'ok', onHand: 400, quantity: 1000 })
    const untouched = makeLot({ id: 'untouched', onHand: 1000, quantity: 1000 })
    const held = makeLot({ id: 'held', held: true, onHand: 60, quantity: 60 })
    const empty = makeLot({ id: 'empty', onHand: 0, quantity: 100 })
    const voided = makeLot({ id: 'voided', voided: true, onHand: 100, quantity: 100 })
    const all = [ok, untouched, held, empty, voided]

    expect(usableLots(all).map((l) => l.id)).toEqual(['ok', 'untouched'])
    expect(lotsFor('feed', all).map((l) => l.id)).toEqual(['ok', 'untouched'])
    expect(lotsFor('release', all).map((l) => l.id)).toEqual(['held'])
    expect(lotsFor('void', all).map((l) => l.id)).toEqual(['untouched', 'held'])
    expect(lotsFor('discard', all).map((l) => l.id)).toEqual(['ok', 'untouched', 'held'])
  })

  it('requires gasM3 or electricityKwh for gas log; 0 counts as a value', () => {
    expect(gasReady({})).toBe(false)
    expect(gasReady({ gasM3: 0 })).toBe(true)
    expect(gasReady({ electricityKwh: 0 })).toBe(true)
    expect(gasReady({ gasM3: 12.5, electricityKwh: 3.1 })).toBe(true)
  })

  it('keeps fertilizer batch sourceTraceLotId and optional drawQuantity fields', () => {
    const lineFields = FERT.batch.lines?.fields ?? []
    const lotField = lineFields.find((f) => f.key === 'sourceTraceLotId')
    const drawField = lineFields.find((f) => f.key === 'drawQuantity')
    expect(lotField?.optional).toBe(true)
    expect(drawField?.optional).toBe(true)
  })

  it('produces stable UUIDs from retry keys', () => {
    const uuid = '11111111-2222-4333-8444-555555555555'
    expect(recordId(uuid)).toBe(uuid)
    const fallback1 = recordId('retry-key-abc')
    const fallback2 = recordId('retry-key-abc')
    expect(fallback1).toBe(fallback2)
    expect(fallback1).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[0-9a-f]{4}-[0-9a-f]{12}$/i)
  })
})
