import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it, vi } from 'vitest'
import { UnsettledFeedingsView, missingKgOf } from './UnsettledFeedings'
import type { UnsettledFeeding } from '../../types/api'

const sample: UnsettledFeeding = {
  eventId: 'ev-1',
  groupId: 'g-1',
  groupCode: 'G1',
  groupName: 'Dairy Herd',
  itemText: 'Corn',
  itemId: 'i-1',
  quantity: 10,
  uom: 'kg',
  requestedKg: 10,
  issuedKg: 4,
  stockStatus: 'short',
  observedAt: '2026-12-27T08:00:00Z',
}

describe('UnsettledFeedingsView', () => {
  it('shows asked, drawn and missing kg', () => {
    expect(missingKgOf(sample)).toBe(6)
    const html = renderToStaticMarkup(
      <UnsettledFeedingsView
        locale="en"
        canSettle
        feedings={[sample]}
        unlinkedIssues={[]}
      />,
    )
    expect(html).toContain('>10<')
    expect(html).toContain('>4<')
    expect(html).toContain('>6<')
    expect(html).toContain('short')
  })

  it('hides settle buttons from field operators', () => {
    const html = renderToStaticMarkup(
      <UnsettledFeedingsView
        locale="en"
        canSettle={false}
        feedings={[sample]}
        unlinkedIssues={[]}
      />,
    )
    expect(html).not.toContain('Draw remaining')
    expect(html).not.toContain('No stock used')
  })

  it('asks for a reason when stock was not used', () => {
    const onSettle = vi.fn()
    const html = renderToStaticMarkup(
      <UnsettledFeedingsView
        locale="en"
        canSettle
        feedings={[sample]}
        unlinkedIssues={[]}
        error="Enter a reason before closing without stock."
        onSettle={onSettle}
      />,
    )
    expect(html).toContain('Enter a reason before closing without stock.')
    expect(html).toContain('Reason (required when no stock was used)')
    expect(onSettle).not.toHaveBeenCalled()
  })
})
