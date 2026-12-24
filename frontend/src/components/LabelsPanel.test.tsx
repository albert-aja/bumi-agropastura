import { describe, expect, it, vi } from 'vitest'
import { renderToString } from 'react-dom/server'
import { labelPayload, toLabels } from '../lib/labels'

vi.mock('../api/client', () => ({ api: {} }))
const { LabelSheet } = await import('./LabelsPanel')

const id = '00000000-0000-0000-0012-000000000101'

describe('QR labels', () => {
  it('uses the exact content the phone scanner accepts', () => {
    expect(labelPayload('work_order', id)).toBe(`bumi://v1/work_order/${id}`)
  })
  it('skips retired equipment and closed work orders', () => {
    const rows = [
      { id: 'a', code: 'TR-01', name: 'Tractor', status: 'under_repair' },
      { id: 'b', name: 'Old', status: 'retired' },
      { id: 'c', title: 'Done', status: 'completed' },
      { id: 'd', title: 'Fix fence', status: 'assigned' },
    ]
    expect(toLabels(rows)).toEqual([
      { id: 'a', title: 'Tractor', code: 'TR-01' },
      { id: 'd', title: 'Fix fence', code: '' },
    ])
  })
  it('prints a QR image with a readable name in the chosen language', () => {
    const h = renderToString(<LabelSheet type="group" locale="id" labels={[{ id, title: 'Dairy herd A', code: 'DAIRY-A' }]} />)
    expect(h).toContain('data:image/gif;base64,')
    expect(h).toContain('Dairy herd A')
    expect(h).toContain('DAIRY-A')
    expect(h).toContain('Kelompok ternak')
  })
})
