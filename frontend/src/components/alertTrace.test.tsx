// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { Farm, QueueAlert, ZoneSummary } from '../types/api'

const runDetail = vi.hoisted(() => vi.fn())
vi.mock('../api/client', () => ({ api: { runDetail } }))
const { default: ActionQueue } = await import('./ActionQueue')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true
let root: Root
let host: HTMLDivElement
beforeEach(() => {
  runDetail.mockReset().mockReturnValue(new Promise(() => {}))
  host = document.body.appendChild(document.createElement('div'))
  root = createRoot(host)
})
afterEach(async () => { await act(async () => root.unmount()); host.remove() })

const { buildQueue } = await import('./ActionQueue')

const alert = (id: string, zoneId: string | null, lastRunId: string | null) => ({
  id, zoneId, farmId: 'f1', code: 'WATER_STRESS', severity: 'WARNING', status: 'OPEN', message: 'm',
  details: {}, firstSeenDate: '2026-03-01', lastSeenDate: '2026-03-03', occurrenceCount: 1, resolvedAt: null, lastRunId,
}) as QueueAlert
const zones = [{ id: 'z1', farmId: 'f1', code: 'Z1', name: 'Zone 1', latestRunId: 'other', latestSnapshotDate: '2026-03-03' } as ZoneSummary]
const farms = [{ id: 'f1', name: 'Farm 1' } as Farm]

const render = (a: QueueAlert, locale: 'en' | 'id' = 'en') => act(async () => root.render(
  <ActionQueue items={buildQueue([a], zones, farms)} canAct={() => false} onOpen={() => {}} onAct={() => {}} locale={locale} />,
))
const button = (text: string) => Array.from(document.querySelectorAll('button')).find((b) => b.textContent === text)

describe('trace button on any alert with a run', () => {
  it.each([['zone', 'z1'], ['farm-level', null]])('opens that run from a %s alert', async (_, zoneId) => {
    await render(alert('a1', zoneId, 'r7'))
    await act(async () => button('View trace')!.click())
    expect(runDetail).toHaveBeenCalledWith('f1', 'r7')
  })

  it('is labelled in Indonesian', async () => {
    await render(alert('a1', 'z1', 'r7'), 'id')
    expect(button('Lihat perhitungan')).toBeDefined()
  })

  it('is hidden from someone who may not open traces on that farm', () => {
    expect(buildQueue([alert('a1', 'z1', 'r7')], zones, farms, () => false)[0].runId).toBeNull()
    expect(buildQueue([alert('a1', null, 'r7')], zones, farms, () => false)[0].runId).toBeNull()
  })

  it('is hidden without a run, even when the zone has one', async () => {
    await render(alert('a1', 'z1', null))
    expect(button('View trace')).toBeUndefined()
  })
})
