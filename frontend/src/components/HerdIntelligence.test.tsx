import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import { canManageHerds, herdKpis, rationState } from '../lib/herd'
import type { Alert, AnimalGroup, GroupAnalytics, LivestockEvent, PenAnalytics } from '../types/api'
import { HerdKpis, HerdsTable, HerdTimeline, PensTable, SpeciesProfileSelect } from './HerdIntelligence'

const herd: AnimalGroup = {
  id: 'g1', code: 'DAIRY-A', name: 'Dairy A', species: 'cattle', penId: 'p1', headCount: 10, quarantined: true,
  withdrawalUntil: null, placedOn: null, ageDays: null, placedAgeDays: null,
}
const row: GroupAnalytics = {
  groupId: 'g1', runId: 'r1', date: '2026-06-02', status: 'completed', expectedFeedKg: 20, actualFeedKg: null,
  fcr: null, runwayDays: 4.5, activeCodes: ['FEED_INVENTORY_LOW'], moduleVersion: null, dmiKg: null, targetDmiKg: null,
  cpKg: null, targetCpKg: null, cpPctDm: null, energyBasis: null, energy: null, targetEnergy: null,
}
const pen: PenAnalytics = {
  penId: 'p1', code: 'P1', name: 'Barn 1', areaM2: 60,
  thi: { runId: 't1', date: '2026-06-02', status: 'completed', maxThi: 81.2, meanThi: 74, hoursMild: 2, hoursCritical: 1 },
  stocking: { runId: 's1', date: '2026-06-02', status: 'completed', totalHeads: 10, utilizationRatio: 0.67 },
}
const conflict = { code: 'RETROACTIVE_WITHDRAWAL_CONFLICT', details: { groupId: 'g1' } } as unknown as Alert
const none = () => {}

describe('herd figures', () => {
  it('shows a dash instead of zero when there is nothing to count', () => {
    expect(herdKpis([], [], [], [])).toEqual({ herds: null, heads: null, held: null, alerting: null })
    const html = renderToString(<HerdKpis kpis={herdKpis([], [], [], [])} locale="en" />)
    expect(html.match(/—/g)).toHaveLength(4)
  })

  it('counts held herds and herds with a ration or heat alert', () => {
    expect(herdKpis([herd], [row], [pen], [])).toEqual({ herds: 1, heads: 10, held: 1, alerting: 1 })
  })

  it('tells no run, incomplete, alert and fine apart', () => {
    expect(rationState(undefined)).toBe('nodata')
    expect(rationState({ ...row, activeCodes: [], status: 'incomplete' })).toBe('incomplete')
    expect(rationState(row)).toBe('alert')
    expect(rationState({ ...row, activeCodes: [] })).toBe('ok')
  })

  it('lets only a supervisor with the livestock scope change herds', () => {
    expect(canManageHerds('supervisor', ['livestock'])).toBe(true)
    expect(canManageHerds('owner', ['all'])).toBe(true)
    expect(canManageHerds('supervisor', ['crop'])).toBe(false)
    expect(canManageHerds('field_operator', ['all'])).toBe(false)
  })
})

describe('herd screen', () => {
  const table = (alerts: Alert[], locale: 'en' | 'id' = 'en') => renderToString(
    <HerdsTable groups={[herd]} analytics={[row]} pens={[pen]} alerts={alerts} locale={locale} onOpen={none} onTrace={none} />)

  it('flags quarantine and a late withdrawal conflict, and names the ration alert', () => {
    const html = table([conflict])
    expect(html).toContain('DAIRY-A')
    expect(html).toContain('Quarantine')
    expect(html).toContain('Produce left during withdrawal')
    expect(html).toContain('Feed stock running low')
    expect(table([])).not.toContain('Produce left during withdrawal')
    expect(table([], 'id')).toContain('Karantina')
  })

  it('shows each pen with its heat and space figures', () => {
    const html = renderToString(<PensTable pens={[pen]} groups={[herd]} quarantinePens={new Set(['p1'])}
      canManage={false} locale="en" onTrace={none} onEditArea={none} />)
    expect(html).toContain('81.2')
    expect(html).toContain('67%')
    expect(html).toContain('DAIRY-A')
    expect(html).not.toContain('Edit area')
  })

  it('shows detached sensor and day-ahead forecast warning badges', () => {
    const detached: PenAnalytics = {
      ...pen,
      sensorAttached: false,
      forecastWarning: {
        forecastDate: '2026-06-04',
        code: 'PEN_HEAT_FORECAST_WARN',
        severity: 'CRITICAL',
        projectedThi: 82.4,
        heatIndexC: 36.1,
        tempMaxC: 34,
        rhMeanPct: 75,
        rainMm: 0,
        thresholdThi: 76,
        isPlaceholder: true,
        species: ['POULTRY_BROILER'],
      },
    }
    const enHtml = renderToString(<PensTable pens={[detached]} groups={[herd]} quarantinePens={new Set()}
      canManage={false} locale="en" onTrace={none} onEditArea={none} />)
    expect(enHtml).toContain('Sensor detached')
    expect(enHtml).toContain('Forecast heat warn')
    expect(enHtml).toContain('82.4')
    const idHtml = renderToString(<PensTable pens={[detached]} groups={[herd]} quarantinePens={new Set()}
      canManage={false} locale="id" onTrace={none} onEditArea={none} />)
    expect(idHtml).toContain('Sensor terlepas')
    expect(idHtml).toContain('Peringatan panas prakiraan')
  })

  it('writes ledger events in words', () => {
    const event = { id: 'e1', type: 'mortality', head: 2, quantity: null, uom: null, item: null,
      observedAt: '2026-06-01T02:00:00Z' } as unknown as LivestockEvent
    expect(renderToString(<HerdTimeline events={[event]} locale="en" />)).toContain('Death')
    expect(renderToString(<HerdTimeline events={[event]} locale="id" />)).toContain('Kematian')
  })

  it('defaults species profile selector to Not set and filters by species', () => {
    const html = renderToString(<SpeciesProfileSelect
      species="poultry"
      value=""
      locale="en"
      onChange={none}
      profiles={[
        { versionId: 'v1', code: 'POULTRY_LAYER', name: 'Layer Poultry', speciesKey: 'poultry', purpose: 'egg', version: 1, harvestMode: 'recurring', gestationDays: null, oestrousCycleDays: null },
        { versionId: 'v2', code: 'CATTLE_BEEF', name: 'Beef Cattle', speciesKey: 'cattle', purpose: 'meat', version: 1, harvestMode: 'terminal', gestationDays: 283, oestrousCycleDays: 21 },
      ]}
    />)
    expect(html).toContain('Not set')
    expect(html).toContain('Layer Poultry')
    expect(html).not.toContain('Beef Cattle')
  })
})
