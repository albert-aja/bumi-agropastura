import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { AquaStockBadge, AquaUnsettledFeedingsView } from './AquaUnsettledFeedings'

describe('AquaUnsettledFeedingsView', () => {
  it('shows Not checked badge for pre-077 feeding without stockStatus', () => {
    const html = renderToStaticMarkup(<AquaStockBadge status={null} locale="en" />)
    expect(html).toContain('Not checked')
  })

  it('shows correction prior ledger lines and settle actions for supervisor', () => {
    const html = renderToStaticMarkup(
      <AquaUnsettledFeedingsView
        locale="en"
        canSettle
        feedings={[
          {
            eventId: 'ev-2',
            cohortId: 'c-1',
            cohortCode: 'C-01',
            weightKg: 5,
            requestedKg: 5,
            issuedKg: 0,
            stockStatus: 'unlinked',
            heldStockPresent: true,
            correctsEventId: 'ev-1',
            itemId: 'item-1',
            eventAt: '2026-12-27T10:00:00Z',
            priorLedgerLines: [
              {
                ledgerId: 'led-1',
                itemId: 'item-1',
                itemCode: 'FD-01',
                itemName: 'Fish Pellet',
                quantity: 50,
                uomCode: 'kg',
                cohortId: 'c-1',
                cohortCode: 'C-01',
                linkedEventId: 'ev-1',
                createdAt: '2026-12-27T09:00:00Z',
              },
            ],
          },
        ]}
        unlinkedIssues={[]}
        onSettle={() => {}}
      />,
    )
    expect(html).toContain('C-01')
    expect(html).toContain('Correction of prior feeding')
    expect(html).toContain('FD-01')
    expect(html).toContain('Held stock exists for this item.')
    expect(html).toContain('Link existing issue')
    expect(html).toContain('Close without stock')
  })

  it('hides settle controls for field_operator', () => {
    const html = renderToStaticMarkup(
      <AquaUnsettledFeedingsView
        locale="en"
        canSettle={false}
        feedings={[
          {
            eventId: 'ev-3',
            cohortId: 'c-1',
            cohortCode: 'C-02',
            weightKg: 10,
            requestedKg: 10,
            issuedKg: 4,
            stockStatus: 'short',
            heldStockPresent: false,
            correctsEventId: null,
            itemId: 'item-1',
            eventAt: '2026-12-27T10:00:00Z',
            priorLedgerLines: [],
          },
        ]}
        unlinkedIssues={[]}
      />,
    )
    expect(html).toContain('Short stock')
    expect(html).not.toContain('Draw missing stock')
    expect(html).not.toContain('Close without stock')
  })
})

