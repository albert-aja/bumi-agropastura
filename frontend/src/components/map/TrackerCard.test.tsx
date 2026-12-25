import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import type { Tracker } from '../../types/api'
import TrackerCard from './TrackerCard'

const base: Tracker = {
  deviceId: 'd1', kind: 'animal', subjectId: 'a1', label: 'COW-01', batteryV: 4.1, stale: false, outside: true,
  latest: { ts: '2026-12-25T03:00:00Z', lat: -6.9, lon: 107.6, accuracyM: 4 },
}
const html = (t: Tracker, locale: 'en' | 'id') =>
  renderToString(<TrackerCard tracker={t} locale={locale} onClose={() => {}} />).replace(/<!-- -->/g, '')

describe('TrackerCard', () => {
  it('shows who, when, battery and the paddock warning in both languages', () => {
    const en = html(base, 'en')
    for (const text of ['COW-01', 'Last seen', 'Battery 4.1 V', 'Outside its paddock']) expect(en).toContain(text)
    const id = html(base, 'id')
    for (const text of ['Terakhir terlihat', 'Baterai 4.1 V', 'Di luar padang']) expect(id).toContain(text)
  })
  it('says there is no position yet', () => {
    const h = html({ ...base, latest: null, batteryV: null, outside: false, stale: true }, 'en')
    expect(h).toContain('No position yet')
    expect(h).not.toContain('Battery')
  })
})
