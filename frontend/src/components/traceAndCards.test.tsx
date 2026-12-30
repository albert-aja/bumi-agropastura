// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { alertRunId } from '../lib/alertRun'
import type { Alert, ZoneSummary } from '../types/api'

const runDetail = vi.hoisted(() => vi.fn())
vi.mock('../api/client', () => ({ api: { runDetail } }))
const { default: QueueCard } = await import('./QueueCard')
const { default: FeatureInspector } = await import('./map/FeatureInspector')
const { stepTitle } = await import('./TraceViewer')
const { TableCard } = await import('./ui')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true
let root: Root
let host: HTMLDivElement
beforeEach(() => {
  runDetail.mockReset().mockReturnValue(new Promise(() => {}))
  host = document.body.appendChild(document.createElement('div'))
  root = createRoot(host)
})
afterEach(async () => { await act(async () => root.unmount()); host.remove() })

const render = (node: React.ReactNode) => act(async () => root.render(node))
const button = (text: string) => Array.from(document.querySelectorAll('button')).find((b) => b.textContent === text)

const alert = {
  id: 'a1', zoneId: 'z1', code: 'WATER_STRESS', severity: 'WARNING', status: 'OPEN', message: 'm',
  details: {}, firstSeenDate: '2026-03-01', lastSeenDate: '2026-03-03', occurrenceCount: 2, resolvedAt: null,
} as Alert
const zone = {
  id: 'z1', farmId: 'f1', latestRunId: 'r9', latestSnapshotDate: '2026-03-03', areaM2: 100,
  cropCode: null, stage: null, latestWaterStatus: null, latestClosingMm: null, openAlertCount: 1,
} as ZoneSummary

describe('alertRunId', () => {
  it('uses the zone run only for a water alert last seen on that run date', () => {
    expect(alertRunId(alert, zone)).toBe('r9')
    expect(alertRunId({ ...alert, lastSeenDate: '2026-03-02' }, zone)).toBeNull()
    expect(alertRunId({ ...alert, code: 'FEED_STOCK_LOW' }, zone)).toBeNull()
    expect(alertRunId(alert)).toBeNull()
  })

  it('prefers a run id carried by the alert itself', () => {
    expect(alertRunId({ ...alert, code: 'FEED_STOCK_LOW', details: { runId: 'own' } }, zone)).toBe('own')
  })
})

describe('View trace', () => {
  const card = (runId: string | null) => (
    <QueueCard item={{ alert, farmId: 'f1', zoneCode: 'Z1', zoneName: 'Zone 1', runId }} locale="en" />
  )

  it('opens the trace drawer from an alert card', async () => {
    await render(card('r9'))
    await act(async () => button('View trace')!.click())
    expect(runDetail).toHaveBeenCalledWith('f1', 'r9')
    expect(document.body.textContent).toContain('Calculation trace')
  })

  it('offers no button when there is no run', async () => {
    await render(card(null))
    expect(button('View trace')).toBeUndefined()
  })

  it('opens the trace drawer from the map zone inspector', async () => {
    const noop = () => {}
    await render(
      <FeatureInspector locale="id" selected={{ subjectType: 'zone', subjectId: 'z1', code: 'Z1', name: 'Zone 1' }}
        history={[{ id: 'v1', version: 1, current: true, areaDiscrepancyPct: null, areaM2: null, perimeterM: null,
          lengthM: null, centroidLon: 0, centroidLat: 0, sourceSrid: 4326, calcSrid: null, sourceType: 'survey', changeReason: null } as never]}
        loading={false} zoneSummary={zone} canManage={false} syncingArea={false} previewVersionId={null}
        onClose={noop} onOpenFlora={noop} onSyncZoneArea={noop} onEditGeometry={noop} onPreviewVersion={noop} />,
    )
    await act(async () => button('Lihat perhitungan')!.click())
    expect(runDetail).toHaveBeenCalledWith('f1', 'r9')
  })
})

describe('stepTitle', () => {
  it('reads a step id as a localized title', () => {
    expect(stepTitle('crop_et', 'en')).toBe('Crop evapotranspiration')
    expect(stepTitle('crop_et', 'id')).toBe('Evapotranspirasi tanaman')
    expect(stepTitle('uptake_n', 'en')).toBe('Crop uptake N')
    expect(stepTitle('circular_credit_2', 'id')).toBe('Kredit hara daur ulang 2')
  })

  it('never shows the raw id of a step it does not know', () => {
    expect(stepTitle('brand_new_step', 'en')).toBe('Brand New Step')
  })
})

describe('stacked-card tables', () => {
  const table = (first: string, rows: string[]) => (
    <TableCard>
      <thead><tr><th>{first}</th><th>Area</th><th /></tr></thead>
      <tbody>
        {rows.map((r) => <tr key={r}><td>{r}</td><td>—</td><td><button type="button">Go</button></td></tr>)}
        <tr><td colSpan={3}>More</td></tr>
      </tbody>
    </TableCard>
  )
  const labels = () => Array.from(host.querySelectorAll('tbody td')).map((td) => td.getAttribute('data-label'))

  it('labels each cell with its column header and keeps a missing value as a dash', async () => {
    await render(table('Zone', ['Z1']))
    expect(host.querySelector('table')!.classList.contains('card-table')).toBe(true)
    expect(labels()).toEqual(['Zone', 'Area', null, null])
    expect(host.querySelectorAll('tbody td')[1].textContent).toBe('—')
  })

  it('follows rows added later and a change of language', async () => {
    await render(table('Zone', ['Z1']))
    await render(table('Zona', ['Z1', 'Z2']))
    await act(async () => { await Promise.resolve() })
    expect(labels()).toEqual(['Zona', 'Area', null, 'Zona', 'Area', null, null])
  })
})
