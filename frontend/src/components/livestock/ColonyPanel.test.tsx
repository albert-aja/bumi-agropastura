import { describe, expect, it } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import type { Colony, ColonyList } from '../../types/api'
import { ColonyTable, harvestTime } from './ColonyPanel'

const colony = (over: Partial<Colony>): Colony => ({
  id: 'h1', groupId: 'g1', tag: 'HIVE-1', status: 'active', parentColonyId: null, parentTag: null, startedOn: null,
  honeyKg: null, lastHarvestOn: null, lastInspection: null, ...over,
})

const list: ColonyList = {
  from: '2026-01-02', to: '2027-01-01',
  herds: [{ id: 'g1', code: 'BEE-1', name: 'Trigona yard', colonyCount: 2 }],
  colonies: [
    colony({ honeyKg: 0.7, lastHarvestOn: '2026-12-20' }),
    colony({ id: 'h2', tag: 'HIVE-2', parentColonyId: 'h1', parentTag: 'HIVE-1', startedOn: '2026-12-01',
      lastInspection: { id: 'i', inspectedOn: '2026-12-28', queenSeen: false, brood: 'low', stores: null,
        temperament: 'calm', pestNote: 'phorid flies', note: null } }),
  ],
}

const render = (locale: 'en' | 'id', over: Partial<Parameters<typeof ColonyTable>[0]> = {}) =>
  renderToStaticMarkup(<ColonyTable list={list} locale={locale} canRecord canSplit onAction={() => {}} {...over} />)

/** The table row that starts with this hive's name. */
const row = (html: string, tag: string) => html.split('<tr').find((r) => r.includes(`<strong>${tag}</strong>`)) ?? ''

describe('ColonyTable', () => {
  it('shows honey per hive and a dash for a hive without a known weight', () => {
    const html = render('en')
    expect(row(html, 'HIVE-1')).toContain('0.7 kg')
    expect(row(html, 'HIVE-2')).not.toContain('0 kg')
    expect(row(html, 'HIVE-2')).toContain('—')
  })

  it('names the hive a split came from and what the last inspection saw', () => {
    const html = row(render('en'), 'HIVE-2')
    expect(html).toContain('HIVE-1')
    expect(html).toContain('Queen not seen')
    expect(html).toContain('Brood: low')
    expect(html).toContain('phorid flies')
    expect(html).not.toContain('Food stores')
  })

  it('reads in Indonesian', () => {
    const html = render('id')
    expect(html).toContain('Ratu tidak terlihat')
    expect(html).not.toMatch(/Queen|Brood|Split|Inspect|Honey/)
  })

  it('offers no split to a field operator and no action on a lost hive', () => {
    expect(render('en', { canSplit: false })).not.toContain('Split')
    expect(render('en', { canRecord: false })).not.toContain('<button')
    const lost = render('en', { list: { ...list, colonies: [colony({ status: 'dead' })] } })
    expect(lost).toContain('Lost')
    expect(lost).not.toContain('<button')
    expect(render('id', { list: { ...list, colonies: [colony({ status: 'moved' })] } })).toContain('Dipindahkan')
  })
})

describe('harvestTime', () => {
  const now = new Date('2027-01-01T03:30:00Z')
  it('is now for today, so a harvest is never stored in the future', () => {
    expect(harvestTime('2027-01-01', '2027-01-01', now)).toBe(now.toISOString())
  })
  it('is noon of a past day', () => {
    expect(harvestTime('2026-12-20', '2027-01-01', now)).toBe(new Date('2026-12-20T12:00:00').toISOString())
  })
})
