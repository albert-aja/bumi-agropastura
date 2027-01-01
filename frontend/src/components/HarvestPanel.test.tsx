import { renderToStaticMarkup } from 'react-dom/server'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { WaitingFruit } from './HarvestPanel'
import { sinceHarvest } from '../lib/sinceHarvest'
import type { CareCue } from '../types/api'

const cue = (targetHours: number | null): CareCue => ({
  id: 'c1',
  code: 'SINCE_HARVEST',
  subjectType: 'block',
  subjectId: 'b1',
  subjectLabel: 'Block A',
  showFrom: '2026-12-31T00:00:00Z',
  showUntil: '2027-01-03T00:00:00Z',
  params: { commodity: 'palm_ffb', harvestedAt: '2026-12-31T00:00:00Z', targetHours },
  placeholder: false,
})

describe('waiting fruit', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-31T05:30:00Z'))
  })
  afterEach(() => vi.useRealTimers())

  it('labels the oldest harvest not yet loaded, without a judgement when no target is set', () => {
    const html = renderToStaticMarkup(<WaitingFruit cues={[cue(null)]} locale="en" />)
    expect(html).toContain('Oldest harvest not yet loaded: 5 hours')
    expect(html).not.toContain('target')
  })

  it('warns once the target has passed', () => {
    const html = renderToStaticMarkup(<WaitingFruit cues={[cue(4)]} locale="en" />)
    expect(html).toContain('Past the 4-hour target')
  })

  it('uses days from 48 hours, and always for a date', () => {
    const now = new Date('2027-01-02T00:00:00Z')
    expect(sinceHarvest({ harvestedAt: '2026-12-31T01:00:00Z' }, now)).toEqual({ value: 47, unit: 'hours' })
    expect(sinceHarvest({ harvestedAt: '2026-12-31T00:00:00Z' }, now)).toEqual({ value: 2, unit: 'days' })
    expect(sinceHarvest({ harvestedOn: '2026-12-31' }, new Date(2027, 0, 1, 1))).toEqual({ value: 1, unit: 'days' })
  })
})
